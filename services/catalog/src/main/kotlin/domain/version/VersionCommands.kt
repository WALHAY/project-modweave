package git.walhay.modweave.domain.version

import git.walhay.modweave.domain.common.ResourceConflictException
import git.walhay.modweave.domain.common.ResourceNotFoundException
import org.springframework.web.multipart.MultipartFile

data class VersionCreateCommand(
    val name: String,
    val changes: String?,
    val files: List<MultipartFile>,
)

class VersionExistsException(
    version: String,
) : ResourceConflictException("Version with name '$version' already exists")

class VersionNotFoundException(
    versionId: VersionId,
) : ResourceNotFoundException("Version with id=\"$versionId\" not found")
