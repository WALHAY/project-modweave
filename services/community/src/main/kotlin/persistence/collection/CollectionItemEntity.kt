package git.walhay.modweave.persistence.collection

import jakarta.persistence.*
import java.util.UUID

@Entity
@Table(schema = "modweave", name = "collections_mods")
@IdClass(CollectionItemId::class)
class CollectionItemEntity(
    @Id @Column("order_index") val index: Int,
    @Id @Column("collection_id", nullable = false) val collectionId: UUID,
    @Column("mod_id", nullable = false) val modId: String,
) {
  constructor() : this(0, UUID.randomUUID(), "")
}
