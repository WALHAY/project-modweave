package git.walhay.modweave.domain.comment

import git.walhay.modweave.domain.common.ResourceNotFoundException
import git.walhay.modweave.domain.mod.ModId

data class CommentCreateCommand(
    val content: String,
    val modId: ModId,
)

class CommentNotFoundException(
    id: CommentId,
) : ResourceNotFoundException("Comment with id '$id' not found")
