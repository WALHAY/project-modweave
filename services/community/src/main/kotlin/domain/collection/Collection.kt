package git.walhay.modweave.domain.collection

import git.walhay.modweave.domain.mod.ModId
import git.walhay.modweave.domain.user.UserId
import java.io.Serializable

data class Collection(
    val id: CollectionId,
    val name: String,
    val description: String?,
    val owner: UserId,
    val modIds: MutableList<ModId> = mutableListOf(),
) : Serializable {
  constructor(
      name: String,
      description: String?,
      owner: UserId,
      modIds: MutableList<ModId> = mutableListOf(),
  ) : this(CollectionId(), name, description, owner, modIds)
}
