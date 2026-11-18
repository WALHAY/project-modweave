package git.walhay.services.community

import git.walhay.modweave.api.collection.CollectionController
import git.walhay.modweave.api.comment.CommentController
import git.walhay.modweave.api.common.toSortOrders
import git.walhay.modweave.domain.collection.*
import git.walhay.modweave.domain.comment.CommentService
import git.walhay.modweave.domain.common.paging.PageSizePolicy
import git.walhay.modweave.domain.mod.ModQueries
import git.walhay.modweave.domain.user.*
import git.walhay.modweave.persistence.comment.*
import git.walhay.services.common.*
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.data.domain.Sort
import org.springframework.data.jpa.repository.config.EnableJpaRepositories
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.*

@SpringBootApplication
@EnableJpaRepositories(basePackageClasses = [SpringDataCommentRepository::class])
@Import(
    ServiceConfiguration::class,
    CollectionController::class,
    CommentController::class,
    CollectionService::class,
    CommentService::class,
    JpaCommentRepository::class,
    IdempotencyExecutor::class,
    IdempotencyFilter::class)
class CommunityApplication {
  @Bean fun userDirectory(client: ServiceHttpClient): UserDirectory = RemoteUserDirectory(client)

  @Bean
  fun collectionRepository(jdbc: JdbcTemplate): CollectionRepository =
      CommunityCollectionRepository(jdbc)

  @Bean
  fun modQueries(
      client: ServiceHttpClient,
      policy: PageSizePolicy,
      collections: CollectionRepository
  ): ModQueries = RemoteModQueries(client, policy, collections)
}

@Controller
class CommunityContractController(private val collections: CollectionService) {
  @GetMapping("/internal/v2/community/users/{username}/collections")
  @ResponseBody
  fun collections(
      @PathVariable username: String,
      @RequestParam page: Int,
      @RequestParam size: Int,
      sort: Sort
  ): CollectionPageView =
      CollectionPageView.from(
          collections.findCollectionsOfUser(
              UserId(username), page, size, sort.toSortOrders("name", "id")))
}

fun main(args: Array<String>) {
  runApplication<CommunityApplication>(*args)
}
