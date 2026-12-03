package git.walhay.modweave.api.user

import git.walhay.modweave.api.common.ApiModel
import git.walhay.modweave.api.common.ApiResource
import git.walhay.modweave.api.common.ApiViewer
import git.walhay.modweave.api.common.apiLink
import git.walhay.modweave.domain.user.User
import java.time.LocalDateTime

data class UserResponseDto(
    val username: String,
    val name: String,
    val registerDate: LocalDateTime,
) : ApiResource {
  override fun toModel(viewer: ApiViewer): ApiModel =
      ApiModel(
          this,
          buildMap {
            put("self", apiLink(UserController::getUser, username))
            put("mods", apiLink(UserController::getUserMods, username, 0, 20))
            put("collections", apiLink(UserController::getUserCollections, username, 0, 20))
            if (viewer.username == username)
                put("update", apiLink(UserController::updateCurrentUser))
          })

  companion object {
    fun fromUser(user: User): UserResponseDto =
        UserResponseDto(
            username = user.username.value,
            name = user.name,
            registerDate = user.registerDate,
        )
  }
}
