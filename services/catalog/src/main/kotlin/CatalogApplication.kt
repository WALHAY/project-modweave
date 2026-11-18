package git.walhay.services.catalog

import git.walhay.modweave.api.category.CategoryController
import git.walhay.modweave.api.common.toSortOrders
import git.walhay.modweave.api.file.FileController
import git.walhay.modweave.api.game.GameController
import git.walhay.modweave.api.image.ImageController
import git.walhay.modweave.api.mod.ModController
import git.walhay.modweave.api.version.VersionController
import git.walhay.modweave.domain.category.CategoryService
import git.walhay.modweave.domain.file.*
import git.walhay.modweave.domain.game.GameService
import git.walhay.modweave.domain.mod.*
import git.walhay.modweave.domain.user.*
import git.walhay.modweave.domain.version.VersionService
import git.walhay.modweave.persistence.category.*
import git.walhay.modweave.persistence.config.DataConfiguration
import git.walhay.modweave.persistence.file.*
import git.walhay.modweave.persistence.game.*
import git.walhay.modweave.persistence.mod.*
import git.walhay.modweave.persistence.storage.*
import git.walhay.modweave.persistence.version.*
import git.walhay.services.common.*
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.data.domain.Sort
import org.springframework.data.jpa.repository.config.EnableJpaRepositories
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.*

@SpringBootApplication
@EnableJpaRepositories(
    basePackageClasses =
        [
            SpringDataCategoryRepository::class,
            SpringDataGameRepository::class,
            SpringDataModRepository::class,
            SpringDataVersionRepository::class,
            SpringDataFileRepository::class])
@Import(
    ServiceConfiguration::class,
    CategoryController::class,
    GameController::class,
    ModController::class,
    VersionController::class,
    FileController::class,
    ImageController::class,
    CategoryService::class,
    GameService::class,
    ModService::class,
    VersionService::class,
    FileService::class,
    FileDownloadService::class,
    JpaCategoryRepository::class,
    JpaGameRepository::class,
    JpaModRepository::class,
    JpaVersionRepository::class,
    JpaFileRepository::class,
    DataConfiguration::class,
    S3ObjectStorage::class,
    TransactionalStorageService::class,
    StorageOperationRepository::class,
    StorageCleanupProcessor::class)
class CatalogApplication {
  @Bean fun userDirectory(client: ServiceHttpClient): UserDirectory = RemoteUserDirectory(client)
}

@Controller
class CatalogueContractController(private val mods: ModService) {
  @GetMapping("/internal/v2/catalog/mods/{id}")
  @ResponseBody
  fun mod(@PathVariable id: String) = ModView.from(mods.findModById(ModId(id)))

  @GetMapping("/internal/v2/catalog/mods")
  @ResponseBody
  fun published(@RequestParam ids: List<String>) =
      ModListView(mods.findPublishedMods(ids.map(::ModId)).map(ModView::from))

  @GetMapping("/internal/v2/catalog/users/{username}/mods")
  @ResponseBody
  fun userMods(
      @PathVariable username: String,
      @RequestParam page: Int,
      @RequestParam size: Int,
      sort: Sort
  ): ModPageView =
      ModPageView.from(
          mods.findModsOfUser(UserId(username), page, size, sort.toSortOrders("name", "id")))
}

fun main(args: Array<String>) {
  runApplication<CatalogApplication>(*args)
}
