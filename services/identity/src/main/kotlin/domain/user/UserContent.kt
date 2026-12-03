package git.walhay.modweave.domain.user

import git.walhay.modweave.domain.common.paging.Page
import git.walhay.modweave.domain.common.paging.SortOrder
import git.walhay.services.common.CollectionView
import git.walhay.services.common.ModView

fun interface UserModQueries {
  fun findModsOfUser(id: UserId, page: Int, size: Int, sort: List<SortOrder>): Page<ModView>
}

fun interface UserCollectionQueries {
  fun findCollectionsOfUser(
      id: UserId,
      page: Int,
      size: Int,
      sort: List<SortOrder>
  ): Page<CollectionView>
}
