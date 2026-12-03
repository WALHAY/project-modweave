package git.walhay.services.common

import git.walhay.modweave.domain.common.paging.Page
import java.time.LocalDateTime
import java.util.UUID

object InternalRoutes {
  const val ACCOUNT = "/internal/v2/identity/users/{username}"
  const val MODS = "/internal/v2/catalog/mods"
  const val MOD = "$MODS/{id}"
  const val USER_MODS = "/internal/v2/catalog/users/{username}/mods"
  const val USER_COLLECTIONS = "/internal/v2/community/users/{username}/collections"
}

data class AccountView(
    val username: String,
    val name: String,
    val email: String,
    val isAdmin: Boolean,
    val registerDate: LocalDateTime,
)

data class ModView(
    val id: String,
    val name: String,
    val description: String?,
    val imagePath: String,
    val creationDate: LocalDateTime,
    val publisherId: String,
    val gameId: String,
    val categories: List<String>,
)

data class ModListView(val content: List<ModView>) {
  companion object {
    const val MAX_IDS = 50
  }
}

data class ModPageView(
    val content: List<ModView>,
    val page: Int,
    val size: Int,
    val totalElements: Long,
    val totalPages: Int,
) {
  fun toPage() = Page(content, page, size, totalElements, totalPages)
}

data class CollectionView(
    val id: UUID,
    val name: String,
    val description: String?,
    val owner: String,
)

data class CollectionPageView(
    val content: List<CollectionView>,
    val page: Int,
    val size: Int,
    val totalElements: Long,
    val totalPages: Int,
) {
  fun toPage() = Page(content, page, size, totalElements, totalPages)
}
