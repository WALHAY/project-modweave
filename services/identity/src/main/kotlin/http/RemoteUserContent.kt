package git.walhay.services.identity.http

import git.walhay.modweave.domain.common.paging.SortOrder
import git.walhay.modweave.domain.user.UserCollectionQueries
import git.walhay.modweave.domain.user.UserId
import git.walhay.modweave.domain.user.UserModQueries
import git.walhay.services.common.CollectionPageView
import git.walhay.services.common.InternalRoutes
import git.walhay.services.common.ModPageView
import git.walhay.services.common.ServiceHttpClient
import git.walhay.services.common.pageQuery
import org.springframework.stereotype.Component

@Component
class RemoteUserContent(private val client: ServiceHttpClient) :
    UserModQueries, UserCollectionQueries {
  override fun findModsOfUser(id: UserId, page: Int, size: Int, sort: List<SortOrder>) =
      client
          .get(
              "catalog",
              InternalRoutes.USER_MODS,
              ModPageView::class.java,
              pageQuery(page, size, sort),
              pathVariables = mapOf("username" to id.value))
          .toPage()

  override fun findCollectionsOfUser(id: UserId, page: Int, size: Int, sort: List<SortOrder>) =
      client
          .get(
              "community",
              InternalRoutes.USER_COLLECTIONS,
              CollectionPageView::class.java,
              pageQuery(page, size, sort),
              pathVariables = mapOf("username" to id.value))
          .toPage()
}
