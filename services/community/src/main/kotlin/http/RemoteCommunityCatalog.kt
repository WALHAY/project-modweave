package git.walhay.services.community.http

import git.walhay.modweave.domain.catalog.CatalogModNotFound
import git.walhay.modweave.domain.catalog.CommunityCatalog
import git.walhay.modweave.domain.mod.ModId
import git.walhay.services.common.InternalRoutes
import git.walhay.services.common.ModListView
import git.walhay.services.common.ModView
import git.walhay.services.common.RemoteResourceNotFound
import git.walhay.services.common.ServiceHttpClient
import org.springframework.stereotype.Component

@Component
class RemoteCommunityCatalog(private val client: ServiceHttpClient) : CommunityCatalog {
  override fun requireVisibleMod(id: ModId) {
    try {
      client.get(
          "catalog",
          InternalRoutes.MOD,
          ModView::class.java,
          pathVariables = mapOf("id" to id.value))
    } catch (_: RemoteResourceNotFound) {
      throw CatalogModNotFound(id)
    }
  }

  override fun findPublishedMods(ids: List<ModId>): List<ModView> =
      ids.chunked(ModListView.MAX_IDS).flatMap { batch ->
        client
            .get(
                "catalog",
                InternalRoutes.MODS,
                ModListView::class.java,
                query = mapOf("ids" to batch.map { it.value }))
            .content
      }
}
