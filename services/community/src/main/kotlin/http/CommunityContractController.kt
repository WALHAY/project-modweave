package git.walhay.services.community.http

import git.walhay.modweave.api.collection.toCollectionView
import git.walhay.modweave.api.common.toSortOrders
import git.walhay.modweave.domain.collection.CollectionService
import git.walhay.modweave.domain.user.UserId
import git.walhay.services.common.CollectionPageView
import git.walhay.services.common.InternalRoutes
import org.springframework.data.domain.Sort
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseBody

@Controller
class CommunityContractController(private val collections: CollectionService) {
  @GetMapping(InternalRoutes.USER_COLLECTIONS)
  @ResponseBody
  fun collections(
      @PathVariable username: String,
      @RequestParam page: Int,
      @RequestParam size: Int,
      sort: Sort,
  ): CollectionPageView {
    val result =
        collections.findCollectionsOfUser(
            UserId(username), page, size, sort.toSortOrders("name", "id"))
    return CollectionPageView(
        result.content.map { it.toCollectionView() },
        result.page,
        result.size,
        result.totalElements,
        result.totalPages)
  }
}
