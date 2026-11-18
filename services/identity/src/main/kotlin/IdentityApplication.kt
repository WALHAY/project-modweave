package git.walhay.services.identity

import git.walhay.modweave.api.auth.AuthController
import git.walhay.modweave.api.user.UserController
import git.walhay.modweave.domain.collection.CollectionQueries
import git.walhay.modweave.domain.common.paging.PageSizePolicy
import git.walhay.modweave.domain.mod.ModQueries
import git.walhay.modweave.domain.user.*
import git.walhay.services.common.*
import jakarta.servlet.http.HttpServletResponse
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.ResponseBody

@SpringBootApplication
@Import(
    ServiceConfiguration::class, UserService::class, UserController::class, AuthController::class)
class IdentityApplication {
  @Bean fun userRepository(jdbc: JdbcTemplate): UserRepository = IdentityUserRepository(jdbc)

  @Bean
  fun modQueries(client: ServiceHttpClient, policy: PageSizePolicy): ModQueries =
      RemoteModQueries(client, policy)

  @Bean
  fun collectionQueries(client: ServiceHttpClient): CollectionQueries =
      RemoteCollectionQueries(client)
}

@Controller
class AccountContractController(private val users: UserService) {
  @GetMapping("/internal/v2/identity/users/{username}")
  @ResponseBody
  fun account(@PathVariable username: String): AccountView =
      AccountView.from(users.findUserForAuthentication(UserId(username)))
}

@Controller
class GatewayReadinessController(
    private val self: SelfReadinessController,
    private val client: ServiceHttpClient
) {
  @GetMapping("/internal/v2/gateway/ready")
  @ResponseBody
  fun ready(response: HttpServletResponse): ReadyView {
    val available =
        self.available() &&
            try {
              listOf("catalog", "community").all {
                client
                    .get(it, "/internal/v2/$it/ready", ReadyView::class.java, maxAttempts = 1)
                    .status == "UP"
              }
            } catch (_: Exception) {
              false
            }
    if (!available) response.status = 503
    return ReadyView(if (available) "UP" else "DOWN")
  }
}

fun main(args: Array<String>) {
  runApplication<IdentityApplication>(*args)
}
