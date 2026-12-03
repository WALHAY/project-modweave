package git.walhay.modweave.repository

import git.walhay.modweave.domain.collection.Collection
import git.walhay.modweave.domain.collection.CollectionRepository
import git.walhay.modweave.domain.game.Game
import git.walhay.modweave.domain.mod.Mod
import git.walhay.modweave.domain.mod.ModId
import git.walhay.modweave.domain.user.User
import git.walhay.modweave.domain.user.UserRepository
import git.walhay.modweave.persistence.collection.JpaCollectionRepository
import git.walhay.modweave.persistence.game.JpaGameRepository
import git.walhay.modweave.persistence.mod.JpaModRepository
import git.walhay.modweave.persistence.user.JpaUserRepository
import git.walhay.modweave.testutils.PostgresTestTemplate
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Import

@Import(
    JpaCollectionRepository::class,
    JpaUserRepository::class,
    JpaGameRepository::class,
    JpaModRepository::class,
)
class CollectionRepositoryTest : PostgresTestTemplate() {
  @Autowired lateinit var collectionRepository: CollectionRepository

  @Autowired lateinit var userRepository: UserRepository

  @Autowired lateinit var gameRepository: git.walhay.modweave.domain.game.GameRepository

  @Autowired lateinit var modRepository: git.walhay.modweave.domain.mod.ModRepository

  private fun seedUser(): User =
      userRepository.save(User("owner", "owner", "owner@mail.ru", "pass"))

  private fun seedGame(): Game =
      gameRepository.save(Game(name = "Game", description = null, imagePath = "img.png"))

  private fun seedMod(
      owner: User,
      game: Game,
  ): Mod =
      modRepository.save(
          Mod(
              id = ModId("mod1"),
              name = "Mod 1",
              description = null,
              imagePath = "img.png",
              publisherId = owner.username,
              gameId = game.id,
          ),
      )

  private fun seedCollection(): Collection {
    val owner = seedUser()
    val game = seedGame()
    val mod = seedMod(owner, game)

    return collectionRepository.save(
        Collection(
            name = "Favorites",
            description = "fav mods",
            owner = owner.username,
            modIds = mutableListOf(mod.id),
        ),
    )
  }

  @Test
  fun `create collection`() {
    val created = seedCollection()
    assertNotNull(created)
    assertNotEquals(java.util.UUID(0, 0), created.id.value)
  }

  @Test
  fun `read collection`() {
    val created = seedCollection()

    val found = collectionRepository.findById(created.id)
    assertNotNull(found)
    assertEquals(created.name, found!!.name)
  }

  @Test
  fun `update collection`() {
    val created = seedCollection()

    val updated = collectionRepository.save(created.copy(name = "Favorites 2"))
    assertNotNull(updated)
    assertEquals(created.id.value, updated.id.value)

    val refetched = collectionRepository.findById(updated.id)
    assertNotNull(refetched)
    assertEquals("Favorites 2", refetched!!.name)
  }

  @Test
  fun `delete collection`() {
    val created = seedCollection()

    collectionRepository.deleteById(created.id)

    val after = collectionRepository.findById(created.id)
    assertNull(after)
  }

  @Autowired lateinit var entityManager: jakarta.persistence.EntityManager

  @Test
  fun `reordering and removing collection items survives reload`() {
    val collection = seedCollection()
    val originalId = collection.modIds.single()
    val original = modRepository.findById(originalId)!!
    val second = modRepository.save(original.copy(id = ModId("mod2"), name = "Mod 2"))
    collection.modIds.add(0, second.id)
    collectionRepository.save(collection)
    entityManager.flush()
    entityManager.clear()
    assertEquals(
        listOf(second.id, original.id), collectionRepository.findById(collection.id)!!.modIds)
    collection.modIds.removeAt(1)
    collectionRepository.save(collection)
    entityManager.flush()
    entityManager.clear()
    assertEquals(listOf(second.id), collectionRepository.findById(collection.id)!!.modIds)
    assertNotNull(modRepository.findById(original.id))
  }

  @Test
  fun `one mod may belong to multiple collections`() {
    val first = seedCollection()
    val second =
        collectionRepository.save(
            Collection("Other", null, first.owner, first.modIds.toMutableList()))
    entityManager.flush()
    entityManager.clear()
    assertEquals(first.modIds.single(), collectionRepository.findById(second.id)!!.modIds.single())
  }
}
