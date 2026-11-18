package git.walhay.services.common

import git.walhay.modweave.domain.collection.*
import git.walhay.modweave.domain.collection.Collection
import git.walhay.modweave.domain.common.paging.*
import git.walhay.modweave.domain.game.GameId
import git.walhay.modweave.domain.mod.Mod
import git.walhay.modweave.domain.mod.ModId
import git.walhay.modweave.domain.user.*
import java.sql.ResultSet
import java.util.UUID
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.annotation.Transactional

private fun sqlSort(orders: List<SortOrder>, allowed: Set<String>, fallback: String): String =
    orders
        .ifEmpty { listOf(SortOrder(fallback)) }
        .joinToString(", ") {
          require(it.property in allowed) { "Unsupported sort field" }
          val column =
              if (it.ignoreCase && it.property != "id") "lower(${it.property})" else it.property
          "$column ${it.direction.name}"
        }

/** Owns only users; user publications are obtained over the catalogue contract. */
@Transactional
class IdentityUserRepository(private val jdbc: JdbcTemplate) : UserRepository {
  private fun user(rs: ResultSet) =
      User(
          UserId(rs.getString("username")),
          rs.getString("name"),
          rs.getString("email"),
          rs.getString("password"),
          rs.getTimestamp("register_date").toLocalDateTime(),
          rs.getBoolean("is_admin"))

  override fun findByUsername(userId: UserId): User? =
      jdbc
          .query(
              "SELECT * FROM modweave.users WHERE lower(username)=lower(?)",
              { rs, _ -> user(rs) },
              userId.value)
          .firstOrNull()

  override fun existsByUsername(userId: UserId) = findByUsername(userId) != null

  override fun existsByEmail(email: String) =
      (jdbc.queryForObject(
          "SELECT count(*) FROM modweave.users WHERE lower(email)=lower(?)",
          Long::class.java,
          email) ?: 0) > 0

  override fun findAll(pageRequest: PageRequest): Page<User> = users(null, pageRequest)

  override fun findAll(name: String, pageRequest: PageRequest): Page<User> =
      users(name, pageRequest)

  private fun users(name: String?, request: PageRequest): Page<User> {
    val where = if (name == null) "" else "WHERE strpos(lower(username),lower(?)) > 0"
    val args = if (name == null) emptyArray<Any>() else arrayOf<Any>(name)
    val total =
        jdbc.queryForObject("SELECT count(*) FROM modweave.users $where", Long::class.java, *args)
            ?: 0
    val order = sqlSort(request.sort, setOf("username", "name"), "username")
    val content =
        jdbc.query(
            "SELECT * FROM modweave.users $where ORDER BY $order LIMIT ? OFFSET ?",
            { rs, _ -> user(rs) },
            *args,
            request.size,
            request.page.toLong() * request.size)
    return Page(
        content,
        request.page,
        request.size,
        total,
        ((total + request.size - 1) / request.size).toInt())
  }

  override fun save(user: User): User {
    jdbc.update(
        """INSERT INTO modweave.users(username,name,email,password,register_date,is_admin)
        VALUES(?,?,?,?,?,?) ON CONFLICT(username) DO UPDATE SET name=excluded.name,email=excluded.email,
        password=excluded.password,is_admin=excluded.is_admin""",
        user.username.value.trim().lowercase(),
        user.name,
        user.email.trim().lowercase(),
        user.password,
        user.registerDate,
        user.isAdmin)
    return findByUsername(user.username)!!
  }
}

/** Memberships contain catalogue IDs, never directly hydrate another service's entities. */
@Transactional
class CommunityCollectionRepository(private val jdbc: JdbcTemplate) : CollectionRepository {
  private fun collection(rs: ResultSet): Collection {
    val id = rs.getObject("id", UUID::class.java)
    val ids =
        jdbc.query(
            "SELECT mod_id FROM modweave.collections_mods WHERE collection_id=? ORDER BY order_index",
            { row, _ -> row.getString("mod_id") },
            id)
    return Collection(
        CollectionId(id),
        rs.getString("name"),
        rs.getString("description"),
        UserId(rs.getString("owner")),
        ids.map {
              Mod(ModId(it), "", imagePath = "", publisherId = UserId(""), gameId = GameId(""))
            }
            .toMutableList())
  }

  override fun findById(id: CollectionId): Collection? =
      jdbc
          .query(
              "SELECT * FROM modweave.collections WHERE id=?",
              { rs, _ -> collection(rs) },
              id.value)
          .firstOrNull()

  override fun findAllByUser(username: UserId, request: PageRequest): Page<Collection> {
    val total =
        jdbc.queryForObject(
            "SELECT count(*) FROM modweave.collections WHERE owner=?",
            Long::class.java,
            username.value) ?: 0
    val order = sqlSort(request.sort, setOf("name", "id"), "id")
    val content =
        jdbc.query(
            "SELECT * FROM modweave.collections WHERE owner=? ORDER BY $order LIMIT ? OFFSET ?",
            { rs, _ -> collection(rs) },
            username.value,
            request.size,
            request.page.toLong() * request.size)
    return Page(
        content,
        request.page,
        request.size,
        total,
        ((total + request.size - 1) / request.size).toInt())
  }

  override fun save(collection: Collection): Collection {
    jdbc.query(
        "SELECT id FROM modweave.collections WHERE id=? FOR UPDATE",
        { rs, _ -> rs.getObject(1, UUID::class.java) },
        collection.id.value)
    jdbc.update(
        """INSERT INTO modweave.collections(id,name,description,owner) VALUES(?,?,?,?)
        ON CONFLICT(id) DO UPDATE SET name=excluded.name,description=excluded.description""",
        collection.id.value,
        collection.name,
        collection.description,
        collection.owner.value)
    jdbc.update("DELETE FROM modweave.collections_mods WHERE collection_id=?", collection.id.value)
    collection.mods.forEachIndexed { index, mod ->
      jdbc.update(
          "INSERT INTO modweave.collections_mods(collection_id,order_index,mod_id) VALUES(?,?,?)",
          collection.id.value,
          index,
          mod.id.value)
    }
    return findById(collection.id)!!
  }

  override fun deleteById(id: CollectionId) {
    jdbc.update("DELETE FROM modweave.collections WHERE id=?", id.value)
  }
}
