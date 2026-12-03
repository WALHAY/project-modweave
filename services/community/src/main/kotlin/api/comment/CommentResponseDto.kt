package git.walhay.modweave.api.comment

import com.fasterxml.jackson.annotation.JsonIgnore
import git.walhay.modweave.api.common.ApiModel
import git.walhay.modweave.api.common.ApiResource
import git.walhay.modweave.api.common.ApiViewer
import git.walhay.modweave.api.common.PublicRoutes
import git.walhay.modweave.api.common.apiLink
import git.walhay.modweave.domain.comment.Comment
import java.time.LocalDateTime
import java.util.UUID
import org.springframework.http.HttpMethod

data class CommentResponseDto(
    val id: UUID,
    val content: String,
    val publishDate: LocalDateTime,
    val authorId: String,
    @get:JsonIgnore val modId: String,
) : ApiResource {
  override fun toModel(viewer: ApiViewer): ApiModel =
      ApiModel(
          this,
          buildMap {
            put("self", apiLink(CommentController::getComment, id))
            put("mod", apiLink(HttpMethod.GET, PublicRoutes.MOD, modId))
            put("author", apiLink(HttpMethod.GET, PublicRoutes.USER, authorId))
            if (viewer.canManage(authorId))
                put("delete", apiLink(CommentController::removeComment, id))
          })

  companion object {
    fun fromComment(comment: Comment): CommentResponseDto =
        CommentResponseDto(
            id = comment.id.value,
            content = comment.content,
            publishDate = comment.publishDate,
            authorId = comment.authorId.value,
            modId = comment.modId.value,
        )
  }
}
