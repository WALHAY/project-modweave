package git.walhay.services.common

import git.walhay.modweave.domain.collection.*
import git.walhay.modweave.domain.collection.Collection
import git.walhay.modweave.domain.common.paging.*
import git.walhay.modweave.domain.mod.*
import git.walhay.modweave.domain.user.*

fun encodeSort(sort: List<SortOrder>) =
    sort.map {
      "${it.property},${it.direction.name.lowercase()}${if (it.ignoreCase) ",ignorecase" else ""}"
    }

class RemoteUserDirectory(private val client: ServiceHttpClient) : UserDirectory {
  override fun findUserForAuthentication(userId: UserId): User =
      try {
        client
            .get("identity", "/internal/v2/identity/users/${userId.value}", AccountView::class.java)
            .toDomain()
      } catch (_: RemoteResourceNotFound) {
        throw UserNotFoundException(userId)
      }

  override fun findUserByUsername(userId: UserId): User = findUserForAuthentication(userId)
}

class RemoteModQueries(
    private val client: ServiceHttpClient,
    private val pageSizePolicy: PageSizePolicy,
    private val collections: CollectionRepository? = null
) : ModQueries {
  override fun findModById(modId: ModId): Mod =
      try {
        client
            .get("catalog", "/internal/v2/catalog/mods/${modId.value}", ModView::class.java)
            .toDomain()
      } catch (_: RemoteResourceNotFound) {
        throw ModNotFoundException(modId)
      }

  override fun findPublishedMods(ids: List<ModId>): List<Mod> =
      if (ids.isEmpty()) emptyList()
      else
          client
              .get(
                  "catalog",
                  "/internal/v2/catalog/mods",
                  ModListView::class.java,
                  mapOf("ids" to ids.map { it.value }))
              .content
              .map { it.toDomain() }

  override fun findModsOfUser(id: UserId, page: Int, size: Int, sort: List<SortOrder>): Page<Mod> =
      client
          .get(
              "catalog",
              "/internal/v2/catalog/users/${id.value}/mods",
              ModPageView::class.java,
              mapOf(
                  "page" to listOf(page.toString()),
                  "size" to listOf(size.toString()),
                  "sort" to encodeSort(sort)))
          .toDomain()

  override fun findModsInCollection(
      id: CollectionId,
      page: Int,
      size: Int,
      sort: List<SortOrder>
  ): Page<Mod> {
    val collection = collections?.findById(id) ?: throw CollectionNotFoundException(id)
    var ids = collection.mods.map { it.id }
    if (sort.firstOrNull()?.direction == SortDirection.DESC) ids = ids.reversed()
    val visible = findPublishedMods(ids)
    val normalizedSize = pageSizePolicy.normalize(size)
    return Page(
        visible
            .drop((page.toLong() * normalizedSize).coerceAtMost(visible.size.toLong()).toInt())
            .take(normalizedSize),
        page,
        normalizedSize,
        visible.size.toLong(),
        (visible.size + normalizedSize - 1) / normalizedSize)
  }
}

class RemoteCollectionQueries(private val client: ServiceHttpClient) : CollectionQueries {
  override fun findCollectionsOfUser(
      id: UserId,
      page: Int,
      size: Int,
      sort: List<SortOrder>
  ): Page<Collection> =
      client
          .get(
              "community",
              "/internal/v2/community/users/${id.value}/collections",
              CollectionPageView::class.java,
              mapOf(
                  "page" to listOf(page.toString()),
                  "size" to listOf(size.toString()),
                  "sort" to encodeSort(sort)))
          .toDomain()
}
