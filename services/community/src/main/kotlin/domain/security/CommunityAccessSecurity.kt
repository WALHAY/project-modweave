package git.walhay.modweave.domain.security

import git.walhay.modweave.domain.collection.CollectionId
import git.walhay.modweave.domain.collection.CollectionRepository
import git.walhay.modweave.domain.comment.CommentId
import git.walhay.modweave.domain.comment.CommentRepository
import git.walhay.modweave.domain.user.UserId
import java.util.UUID
import org.springframework.stereotype.Component

@Component("communityAccessSecurity")
class CommunityAccessSecurity(
    private val access: AccessSecurity,
    private val collections: CollectionRepository,
    private val comments: CommentRepository,
) {
  fun isCollectionOwnerOrAdmin(userId: String, collectionId: UUID): Boolean =
      access.isAdmin() ||
          (access.isSelf(userId) &&
              collections.findById(CollectionId(collectionId))?.owner == UserId(userId))

  fun isCommentOwnerOrAdmin(userId: String, commentId: UUID): Boolean =
      access.isAdmin() ||
          (access.isSelf(userId) &&
              comments.findById(CommentId(commentId))?.authorId == UserId(userId))
}
