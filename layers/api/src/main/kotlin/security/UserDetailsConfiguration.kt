package git.walhay.modweave.api.security

import git.walhay.modweave.api.common.UpstreamUnavailableException
import git.walhay.modweave.domain.user.UserDirectory
import git.walhay.modweave.domain.user.UserId
import git.walhay.modweave.domain.user.UserNotFoundException
import mu.KLogger
import mu.KotlinLogging
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Lazy
import org.springframework.security.authentication.AuthenticationServiceException
import org.springframework.security.core.userdetails.User
import org.springframework.security.core.userdetails.UserDetailsService
import org.springframework.security.core.userdetails.UsernameNotFoundException

@Configuration
class UserDetailsConfiguration(
    @Lazy private val userService: UserDirectory,
) {
  private val logger: KLogger = KotlinLogging.logger {}

  @Bean
  fun userDetailsService(): UserDetailsService {
    logger.info { "Initializing UserDetailsService bean" }
    return UserDetailsService { username ->
      logger.debug { "Loading user details for username: $username" }
      val user =
          try {
            userService.findUserForAuthentication(UserId(username.trim().lowercase()))
          } catch (e: UserNotFoundException) {
            throw UsernameNotFoundException("User not found", e)
          } catch (e: UpstreamUnavailableException) {
            throw AuthenticationServiceException("Account service unavailable", e)
          }

      User.withUsername(user.username.value)
          .password(user.password)
          .roles(if (user.isAdmin) "ADMIN" else "USER")
          .build()
    }
  }
}
