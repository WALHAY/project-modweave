package git.walhay.modweave.api.mod

import git.walhay.modweave.api.common.ApiModel
import git.walhay.modweave.api.common.ApiResource
import git.walhay.modweave.api.common.ApiViewer
import git.walhay.modweave.api.common.PublicRoutes
import git.walhay.modweave.api.common.apiLink
import git.walhay.services.common.ModView
import java.time.LocalDateTime
import org.springframework.http.HttpMethod.*

data class ModResponseDto(
    val id: String,
    val name: String,
    val description: String?,
    val imagePath: String,
    val creationDate: LocalDateTime,
    val publisherId: String,
    val gameId: String,
    val categories: List<String>,
) : ApiResource {
  override fun toModel(viewer: ApiViewer): ApiModel =
      ApiModel(
          this,
          buildMap {
            put("self", apiLink(GET, PublicRoutes.MOD, id))
            put("image", apiLink(GET, PublicRoutes.MOD_IMAGE, id))
            put("game", apiLink(GET, PublicRoutes.GAME, gameId))
            put("publisher", apiLink(GET, PublicRoutes.USER, publisherId))
            put("versions", apiLink(GET, "${PublicRoutes.VERSIONS}?page=0&size=20", id))
            put(
                "comments",
                apiLink(GET, "${PublicRoutes.COMMENTS}?modId={modId}&page=0&size=20", id))
            if (viewer.canManage(publisherId)) {
              put("create-version", apiLink(POST, PublicRoutes.VERSIONS, id))
              put("delete", apiLink(DELETE, PublicRoutes.MOD, id))
            }
          })

  companion object {
    fun fromView(mod: ModView): ModResponseDto =
        ModResponseDto(
            mod.id,
            mod.name,
            mod.description,
            apiLink(GET, PublicRoutes.MOD_IMAGE, mod.id).href,
            mod.creationDate,
            mod.publisherId,
            mod.gameId,
            mod.categories)
  }
}
