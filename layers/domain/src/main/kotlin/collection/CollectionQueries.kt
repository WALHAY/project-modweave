package git.walhay.modweave.domain.collection

import git.walhay.modweave.domain.common.paging.Page
import git.walhay.modweave.domain.common.paging.SortOrder
import git.walhay.modweave.domain.user.UserId

interface CollectionQueries {
  fun findCollectionsOfUser(
      id: UserId,
      page: Int,
      size: Int,
      sort: List<SortOrder>
  ): Page<Collection>
}
