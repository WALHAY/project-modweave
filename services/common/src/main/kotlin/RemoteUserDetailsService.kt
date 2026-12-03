package git.walhay.services.common

import git.walhay.modweave.api.common.UpstreamUnavailableException
import org.springframework.security.authentication.AuthenticationServiceException
import org.springframework.security.core.userdetails.User
import org.springframework.security.core.userdetails.UserDetails
import org.springframework.security.core.userdetails.UserDetailsService
import org.springframework.security.core.userdetails.UsernameNotFoundException

class RemoteUserDetailsService(private val client: ServiceHttpClient) : UserDetailsService {
  override fun loadUserByUsername(username: String): UserDetails {
    val account =
        try {
          client.get(
              "identity",
              InternalRoutes.ACCOUNT,
              AccountView::class.java,
              pathVariables = mapOf("username" to username.trim().lowercase()))
        } catch (e: RemoteResourceNotFound) {
          throw UsernameNotFoundException("User not found", e)
        } catch (e: UpstreamUnavailableException) {
          throw AuthenticationServiceException("Account service unavailable", e)
        }
    return User.withUsername(account.username)
        .password("")
        .roles(if (account.isAdmin) "ADMIN" else "USER")
        .build()
  }
}
