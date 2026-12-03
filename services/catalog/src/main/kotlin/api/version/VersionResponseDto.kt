package git.walhay.modweave.api.version

import git.walhay.modweave.api.common.ApiModel
import git.walhay.modweave.api.common.ApiResource
import git.walhay.modweave.api.common.ApiViewer
import git.walhay.modweave.api.common.apiLink
import git.walhay.modweave.api.file.FileController
import git.walhay.modweave.api.mod.ModController
import git.walhay.modweave.domain.version.Version
import java.time.LocalDateTime
import java.util.UUID

data class VersionResponseDto<T>(
    val id: UUID,
    val files: List<T>,
    val name: String,
    val changes: String?,
    val uploadDate: LocalDateTime,
    val status: String,
    val modId: String,
) : ApiResource {
  override fun toModel(viewer: ApiViewer): ApiModel {
    val self = apiLink(VersionController::getVersion, modId, id)
    val links = buildMap {
      put("self", self)
      put("mod", apiLink(ModController::getMod, modId))
      put("files", self)
      if (viewer.admin) {
        put("moderate", apiLink(VersionController::moderateVersion, modId, id))
        put("delete", apiLink(VersionController::removeVersion, modId, id))
      }
    }
    val payload =
        VersionResponseDto(
            id,
            files.map { (it as ApiResource).toModel(viewer) },
            name,
            changes,
            uploadDate,
            status,
            modId)
    return ApiModel(payload, links)
  }

  companion object {
    fun fromVersion(version: Version): VersionResponseDto<FileResponseDto> =
        VersionResponseDto(
            id = version.id.value,
            files = version.files.map { FileResponseDto(it.id.value, it.filename, it.downloads) },
            name = version.name,
            changes = version.changes,
            uploadDate = version.uploadDate,
            status = version.status.toString(),
            modId = version.modId.value)
  }
}

data class FileResponseDto(
    val id: UUID,
    val filename: String,
    val downloads: Int,
) : ApiResource {
  override fun toModel(viewer: ApiViewer): ApiModel {
    val self = apiLink(FileController::getFile, id)
    return ApiModel(this, mapOf("self" to self, "download" to self))
  }
}
