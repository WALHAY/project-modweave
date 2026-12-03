package git.walhay.modweave.domain.common

open class ResourceNotFoundException(message: String) : RuntimeException(message)

open class ResourceConflictException(message: String) : RuntimeException(message)
