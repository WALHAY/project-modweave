package git.walhay.modweave.persistence.collection

import git.walhay.modweave.domain.collection.Collection
import git.walhay.modweave.domain.collection.CollectionId
import git.walhay.modweave.domain.collection.CollectionRepository
import git.walhay.modweave.domain.common.paging.Page
import git.walhay.modweave.domain.common.paging.PageRequest
import git.walhay.modweave.domain.user.UserId
import git.walhay.modweave.persistence.common.paging.toDomainPage
import git.walhay.modweave.persistence.common.paging.toSpringPageable
import jakarta.persistence.EntityManager
import jakarta.persistence.LockModeType
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

@Repository
@Transactional
class JpaCollectionRepository(
    private val repository: SpringDataCollectionRepository,
    private val entityManager: EntityManager,
) : CollectionRepository {
  override fun findById(id: CollectionId): Collection? =
      repository.findByIdOrNull(id.value)?.toDomain()

  override fun findByIdForUpdate(id: CollectionId): Collection? {
    val entity =
        entityManager.find(CollectionEntity::class.java, id.value, LockModeType.PESSIMISTIC_WRITE)
            ?: return null
    entityManager.refresh(entity)
    return entity.toDomain()
  }

  override fun findAllByUser(username: UserId, pageRequest: PageRequest): Page<Collection> =
      repository.findAllByOwner(username.value, pageRequest.toSpringPageable()).toDomainPage {
        it.toDomain()
      }

  override fun save(collection: Collection): Collection {
    // Flush removal before insertion so reordering cannot violate the two unique keys.
    entityManager.find(
        CollectionEntity::class.java, collection.id.value, LockModeType.PESSIMISTIC_WRITE)
    repository.saveAndFlush(
        CollectionEntity(
            collection.id.value, collection.name, collection.description, collection.owner.value))
    entityManager
        .createQuery("delete from CollectionItemEntity ci where ci.collectionId = :id")
        .setParameter("id", collection.id.value)
        .executeUpdate()
    entityManager.clear()
    collection.modIds.forEachIndexed { index, modId ->
      entityManager.persist(CollectionItemEntity(index, collection.id.value, modId.value))
    }
    entityManager.flush()
    val entity = entityManager.find(CollectionEntity::class.java, collection.id.value)
    entityManager.refresh(entity)
    return entity.toDomain()
  }

  override fun deleteById(id: CollectionId) = repository.deleteById(id.value)
}
