package git.walhay.modweave.api.category

import git.walhay.modweave.api.common.ApiModel
import git.walhay.modweave.api.common.ApiResource
import git.walhay.modweave.api.common.ApiViewer
import git.walhay.modweave.api.common.apiLink
import git.walhay.modweave.domain.category.Category

data class CategoryResponseDto(
    val name: String,
    val description: String? = null,
) : ApiResource {
  override fun toModel(viewer: ApiViewer): ApiModel =
      ApiModel(
          this,
          buildMap {
            put("self", apiLink(CategoryController::getCategory, name))
            put("collection", apiLink(CategoryController::listCategories))
            if (viewer.admin) {
              put("update", apiLink(CategoryController::patchCategory, name))
              put("delete", apiLink(CategoryController::removeCategory, name))
            }
          })

  companion object {
    fun fromCategory(category: Category): CategoryResponseDto =
        CategoryResponseDto(
            name = category.name.value,
            description = category.description,
        )
  }
}

data class CategoryCollectionDto<T>(val items: List<T>) : ApiResource {
  override fun toModel(viewer: ApiViewer): ApiModel =
      ApiModel(
          CategoryCollectionDto(items.map { (it as ApiResource).toModel(viewer) }),
          buildMap {
            put("self", apiLink(CategoryController::listCategories))
            if (viewer.admin) put("create", apiLink(CategoryController::createCategory))
          })
}
