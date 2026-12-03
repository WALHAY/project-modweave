package git.walhay.modweave.domain.collection

import git.walhay.modweave.domain.catalog.CommunityCatalog
import git.walhay.modweave.domain.common.paging.Page
import git.walhay.modweave.domain.common.paging.PageRequest
import git.walhay.modweave.domain.common.paging.PageSizePolicy
import git.walhay.modweave.domain.common.paging.SortDirection
import git.walhay.modweave.domain.common.paging.SortOrder
import git.walhay.modweave.domain.mod.ModId
import git.walhay.modweave.domain.user.UserId
import git.walhay.services.common.ModView
import mu.KLogger
import mu.KotlinLogging
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional
class CollectionService(
    private val collectionRepository: CollectionRepository,
    private val pageSizePolicy: PageSizePolicy,
    private val catalog: CommunityCatalog,
) {
  private val logger: KLogger = KotlinLogging.logger {}

  fun getCollectionById(id: CollectionId): Collection {
    logger.debug { "Fetching collection by id: $id" }
    return collectionRepository.findById(id) ?: throw CollectionNotFoundException(id)
  }

  @PreAuthorize("@accessSecurity.isSelf(#p0)")
  fun createCollection(
      userId: UserId,
      command: CollectionCreateCommand,
  ): Collection {
    logger.info { "Creating new collection: ${command.name} for user: $userId" }
    return command
        .let { (name, description) -> Collection(name, description, userId) }
        .let { collectionRepository.save(it) }
        .also { logger.info { "Collection created successfully: ${it.id}" } }
  }

  @PreAuthorize("@communityAccessSecurity.isCollectionOwnerOrAdmin(#p0, #p1)")
  fun deleteCollection(
      userId: UserId,
      collectionId: CollectionId,
  ) {
    logger.info { "Deleting collection: $collectionId for user: $userId" }
    collectionRepository.deleteById(collectionId)
    logger.info { "Collection deleted successfully: $collectionId" }
  }

  @PreAuthorize("@communityAccessSecurity.isCollectionOwnerOrAdmin(#p0, #p1)")
  fun addModToCollection(
      userId: UserId,
      collectionId: CollectionId,
      modId: ModId,
      index: Int?,
  ): Collection {
    logger.info {
      "Adding mod: $modId to collection: $collectionId for user: $userId at index: $index"
    }
    val collection =
        collectionRepository.findByIdForUpdate(collectionId)
            ?: throw CollectionNotFoundException(collectionId)

    require(modId !in collection.modIds) { "Mod already belongs to the collection" }
    val insertionIndex = index ?: collection.modIds.size
    require(insertionIndex in 0..collection.modIds.size) { "Collection index is out of bounds" }
    catalog.requireVisibleMod(modId)
    collection.modIds.add(insertionIndex, modId)
    val result = collectionRepository.save(collection)
    logger.info { "Mod added successfully to collection: $collectionId" }
    return result
  }

  @PreAuthorize("@communityAccessSecurity.isCollectionOwnerOrAdmin(#p0, #p1)")
  fun deleteModFromCollection(
      userId: UserId,
      collectionId: CollectionId,
      modId: ModId,
  ) {
    logger.info { "Deleting mod: $modId from collection: $collectionId for user: $userId" }
    val collection =
        collectionRepository.findByIdForUpdate(collectionId)
            ?: throw CollectionNotFoundException(collectionId)
    collection.modIds.remove(modId)
    collectionRepository.save(collection)
  }

  @Transactional(readOnly = true)
  fun findModsInCollection(
      id: CollectionId,
      page: Int,
      size: Int,
      sort: List<SortOrder>,
  ): Page<ModView> {
    val request = PageRequest(page, pageSizePolicy.normalize(size), sort)
    val ids = getCollectionById(id).modIds
    val ordered =
        if (request.sort.firstOrNull()?.direction == SortDirection.DESC) ids.asReversed() else ids
    val visible = catalog.findPublishedMods(ordered)
    val offset = (request.page.toLong() * request.size).coerceAtMost(visible.size.toLong()).toInt()
    return Page(
        visible.drop(offset).take(request.size),
        request.page,
        request.size,
        visible.size.toLong(),
        ((visible.size.toLong() + request.size - 1) / request.size).toInt())
  }

  fun findCollectionsOfUser(
      id: UserId,
      page: Int,
      size: Int,
      sort: List<SortOrder>,
  ): Page<Collection> =
      collectionRepository.findAllByUser(
          id, PageRequest(page, pageSizePolicy.normalize(size), sort))
}
