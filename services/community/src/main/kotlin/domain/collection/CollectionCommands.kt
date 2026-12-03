package git.walhay.modweave.domain.collection

import git.walhay.modweave.domain.common.ResourceNotFoundException

data class CollectionCreateCommand(
    val name: String,
    val description: String?,
)

class CollectionNotFoundException(
    collectionId: CollectionId,
) : ResourceNotFoundException("Collection with id=\"$collectionId\" not found")
