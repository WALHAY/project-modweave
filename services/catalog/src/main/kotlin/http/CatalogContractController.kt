package git.walhay.services.catalog.http

import git.walhay.modweave.api.common.toSortOrders
import git.walhay.modweave.api.mod.toModView
import git.walhay.modweave.domain.mod.ModId
import git.walhay.modweave.domain.mod.ModService
import git.walhay.modweave.domain.user.UserId
import git.walhay.services.common.InternalRoutes
import git.walhay.services.common.ModListView
import git.walhay.services.common.ModPageView
import org.springframework.data.domain.Sort
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseBody

@Controller
class CatalogContractController(private val mods: ModService) {
  @GetMapping(InternalRoutes.MOD)
  @ResponseBody
  fun mod(@PathVariable id: String) = mods.findModById(ModId(id)).toModView()

  @GetMapping(InternalRoutes.MODS)
  @ResponseBody
  fun published(@RequestParam ids: List<String>): ModListView {
    require(ids.size <= ModListView.MAX_IDS) { "Too many mod IDs" }
    return ModListView(mods.findPublishedMods(ids.map(::ModId)).map { it.toModView() })
  }

  @GetMapping(InternalRoutes.USER_MODS)
  @ResponseBody
  fun userMods(
      @PathVariable username: String,
      @RequestParam page: Int,
      @RequestParam size: Int,
      sort: Sort,
  ): ModPageView {
    val result = mods.findModsOfUser(UserId(username), page, size, sort.toSortOrders("name", "id"))
    return ModPageView(
        result.content.map { it.toModView() },
        result.page,
        result.size,
        result.totalElements,
        result.totalPages)
  }
}
