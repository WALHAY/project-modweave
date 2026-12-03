package git.walhay.modweave.api.security

import git.walhay.modweave.domain.user.UserId
import git.walhay.modweave.domain.user.UserNotFoundException
import git.walhay.modweave.domain.user.UserService
import mu.KLogger
import mu.KotlinLogging
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Lazy
import org.springframework.security.authentication.AuthenticationManager
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration
import org.springframework.security.core.userdetails.User
import org.springframework.security.core.userdetails.UserDetailsService
import org.springframework.security.core.userdetails.UsernameNotFoundException
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.security.crypto.password.PasswordEncoder

@Configuration
class UserDetailsConfiguration(
    @Lazy private val userService: UserService,
) {
  private val logger: KLogger = KotlinLogging.logger {}

  @Bean fun passwordEncoder(): PasswordEncoder = BCryptPasswordEncoder()

  @Bean
  fun authenticationManager(auth: AuthenticationConfiguration): AuthenticationManager =
      auth.authenticationManager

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
          }

      User.withUsername(user.username.value)
          .password(user.password)
          .roles(if (user.isAdmin) "ADMIN" else "USER")
          .build()
    }
  }
}
