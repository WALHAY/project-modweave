package git.walhay.modweave.domain.user

import git.walhay.modweave.domain.common.ResourceConflictException
import git.walhay.modweave.domain.common.ResourceNotFoundException

data class UserCreateCommand(
    val username: UserId,
    val name: String,
    val password: String,
    val email: String,
)

data class UserUpdateCommand(
    val name: String? = null,
    val password: String? = null,
    val email: String? = null,
)

class UserEmailExistsException(
    email: String,
) : ResourceConflictException("User with email=\"$email\" already exists")

class UserLoginExistsException(
    userId: UserId,
) : ResourceConflictException("User with login=\"$userId\" already exists")

class UserNotFoundException(
    userId: UserId,
) : ResourceNotFoundException("User with id=\"$userId\" not found")
