package git.walhay.modweave.api.game

import git.walhay.modweave.api.common.ApiModel
import git.walhay.modweave.api.common.ApiResource
import git.walhay.modweave.api.common.ApiViewer
import git.walhay.modweave.api.common.apiLink
import git.walhay.modweave.api.image.ImageController
import git.walhay.modweave.api.mod.ModController
import git.walhay.modweave.domain.game.Game

data class GameResponseDto(
    val id: String,
    val name: String,
    val description: String?,
    val imagePath: String,
) : ApiResource {
  override fun toModel(viewer: ApiViewer): ApiModel =
      ApiModel(
          this,
          buildMap {
            put("self", apiLink(GameController::getGame, id))
            put("image", apiLink(ImageController::getGameImage, id))
            put("mods", apiLink(ModController::getMods, 0, 20))
            if (viewer.admin) put("delete", apiLink(GameController::removeGame, id))
          })

  companion object {
    fun fromGame(game: Game): GameResponseDto =
        GameResponseDto(
            id = game.id.value,
            name = game.name,
            description = game.description,
            imagePath = apiLink(ImageController::getGameImage, game.id.value).href,
        )
  }
}
