package git.walhay.modweave.api.collection

import com.fasterxml.jackson.annotation.JsonIgnore
import git.walhay.modweave.api.common.ApiModel
import git.walhay.modweave.api.common.ApiResource
import git.walhay.modweave.api.common.ApiViewer
import git.walhay.modweave.api.common.PublicRoutes
import git.walhay.modweave.api.common.apiLink
import git.walhay.services.common.CollectionView
import java.util.UUID
import org.springframework.http.HttpMethod.*

data class CollectionResponseDto(
    val id: UUID,
    val name: String,
    val description: String?,
    @get:JsonIgnore val ownerId: String,
) : ApiResource {
  override fun toModel(viewer: ApiViewer): ApiModel =
      ApiModel(
          this,
          buildMap {
            put("self", apiLink(GET, PublicRoutes.COLLECTION, id))
            put("mods", apiLink(GET, "${PublicRoutes.MEMBERS}?page=0&size=20", id))
            if (viewer.canManage(ownerId)) {
              put("add-mod", apiLink(POST, PublicRoutes.MEMBERS, id))
              put("delete", apiLink(DELETE, PublicRoutes.COLLECTION, id))
            }
          })

  companion object {
    fun fromView(collection: CollectionView): CollectionResponseDto =
        CollectionResponseDto(
            collection.id, collection.name, collection.description, collection.owner)
  }
}
