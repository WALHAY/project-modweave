package git.walhay.modweave.api.collection

import git.walhay.modweave.domain.collection.Collection
import git.walhay.services.common.CollectionView

fun Collection.toCollectionView(): CollectionView =
    CollectionView(id.value, name, description, owner.value)

fun Collection.toCollectionResponseDto(): CollectionResponseDto =
    CollectionResponseDto.fromView(toCollectionView())
