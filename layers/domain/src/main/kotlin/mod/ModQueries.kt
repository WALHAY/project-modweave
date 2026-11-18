package git.walhay.modweave.domain.mod

import git.walhay.modweave.domain.collection.CollectionId
import git.walhay.modweave.domain.common.paging.Page
import git.walhay.modweave.domain.common.paging.SortOrder
import git.walhay.modweave.domain.user.UserId

interface ModQueries {
  fun findModById(modId: ModId): Mod

  fun findModsOfUser(id: UserId, page: Int, size: Int, sort: List<SortOrder>): Page<Mod>

  fun findModsInCollection(id: CollectionId, page: Int, size: Int, sort: List<SortOrder>): Page<Mod>

  fun findPublishedMods(ids: List<ModId>): List<Mod>
}
