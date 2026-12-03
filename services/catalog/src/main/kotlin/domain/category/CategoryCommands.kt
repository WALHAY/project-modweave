package git.walhay.modweave.domain.category

import git.walhay.modweave.domain.common.ResourceConflictException
import git.walhay.modweave.domain.common.ResourceNotFoundException

data class CategoryCommand(
    val name: CategoryId,
    val description: String?,
)

class CategoryExistsException(
    categoryId: CategoryId,
) : ResourceConflictException("Category with id=\"$categoryId\" already exists")

class CategoryNotFoundException(
    categoryId: CategoryId,
) : ResourceNotFoundException("Category with id=\"$categoryId\" not found")
