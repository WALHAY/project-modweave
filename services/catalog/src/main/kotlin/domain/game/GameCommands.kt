package git.walhay.modweave.domain.game

import git.walhay.modweave.domain.common.ResourceConflictException
import git.walhay.modweave.domain.common.ResourceNotFoundException
import org.springframework.web.multipart.MultipartFile

data class GameCreateCommand(
    val id: GameId,
    val name: String,
    val description: String?,
    val image: MultipartFile,
)

class GameExistsException(
    gameId: GameId,
) : ResourceConflictException("Game with id=\"$gameId\" already exists")

class GameNotFoundException(
    gameId: GameId,
) : ResourceNotFoundException("Game with id=\"$gameId\" not found")
