package git.walhay.services.common

import git.walhay.modweave.domain.category.CategoryId
import git.walhay.modweave.domain.collection.Collection
import git.walhay.modweave.domain.collection.CollectionId
import git.walhay.modweave.domain.common.paging.Page
import git.walhay.modweave.domain.game.GameId
import git.walhay.modweave.domain.mod.Mod
import git.walhay.modweave.domain.mod.ModId
import git.walhay.modweave.domain.user.User
import git.walhay.modweave.domain.user.UserId
import java.time.LocalDateTime
import java.util.UUID

/** Internal contracts deliberately omit passwords, JPA objects and authorization tokens. */
data class AccountView(
    val username: String,
    val name: String,
    val email: String,
    val isAdmin: Boolean,
    val registerDate: LocalDateTime
) {
  fun toDomain() = User(UserId(username), name, email, "", registerDate, isAdmin)

  companion object {
    fun from(user: User) =
        AccountView(user.username.value, user.name, user.email, user.isAdmin, user.registerDate)
  }
}

data class ModView(
    val id: String,
    val name: String,
    val description: String?,
    val imagePath: String,
    val creationDate: LocalDateTime,
    val publisherId: String,
    val gameId: String,
    val categories: List<String>
) {
  fun toDomain() =
      Mod(
          ModId(id),
          name,
          description,
          imagePath,
          creationDate,
          UserId(publisherId),
          GameId(gameId),
          categories.map(::CategoryId).toSet())

  companion object {
    fun from(mod: Mod) =
        ModView(
            mod.id.value,
            mod.name,
            mod.description,
            mod.imagePath,
            mod.creationDate,
            mod.publisherId.value,
            mod.gameId.value,
            mod.categories.map { it.value })
  }
}

data class ModListView(val content: List<ModView>)

data class ModPageView(
    val content: List<ModView>,
    val page: Int,
    val size: Int,
    val totalElements: Long,
    val totalPages: Int
) {
  fun toDomain() = Page(content.map { it.toDomain() }, page, size, totalElements, totalPages)

  companion object {
    fun from(page: Page<Mod>) =
        ModPageView(
            page.content.map(ModView::from),
            page.page,
            page.size,
            page.totalElements,
            page.totalPages)
  }
}

data class CollectionView(
    val id: UUID,
    val name: String,
    val description: String?,
    val owner: String
) {
  fun toDomain() = Collection(CollectionId(id), name, description, UserId(owner))

  companion object {
    fun from(collection: Collection) =
        CollectionView(
            collection.id.value, collection.name, collection.description, collection.owner.value)
  }
}

data class CollectionPageView(
    val content: List<CollectionView>,
    val page: Int,
    val size: Int,
    val totalElements: Long,
    val totalPages: Int
) {
  fun toDomain() = Page(content.map { it.toDomain() }, page, size, totalElements, totalPages)

  companion object {
    fun from(page: Page<Collection>) =
        CollectionPageView(
            page.content.map(CollectionView::from),
            page.page,
            page.size,
            page.totalElements,
            page.totalPages)
  }
}
