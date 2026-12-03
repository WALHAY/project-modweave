package git.walhay.modweave.domain.security

import git.walhay.modweave.domain.mod.ModId
import git.walhay.modweave.domain.mod.ModRepository
import git.walhay.modweave.domain.user.UserId
import git.walhay.modweave.domain.version.VersionId
import git.walhay.modweave.domain.version.VersionRepository
import git.walhay.modweave.domain.version.VersionStatus
import java.util.UUID
import org.springframework.stereotype.Component

@Component("catalogAccessSecurity")
class CatalogAccessSecurity(
    private val access: AccessSecurity,
    private val mods: ModRepository,
    private val versions: VersionRepository,
) {
  fun canManageMod(modId: String): Boolean =
      access.currentUsername()?.let { isModOwnerOrAdmin(it, modId) } == true

  fun canReadVersion(versionId: UUID): Boolean {
    val version = versions.findVersionById(VersionId(versionId)) ?: return true
    return version.status == VersionStatus.APPROVED || canManageMod(version.modId.value)
  }

  fun isModOwnerOrAdmin(userId: String, modId: String): Boolean =
      access.isAdmin() ||
          (access.isSelf(userId) && mods.findById(ModId(modId))?.publisherId == UserId(userId))
}
