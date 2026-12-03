package git.walhay.modweave.domain.security

import org.springframework.security.authentication.AnonymousAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.stereotype.Component

@Component("accessSecurity")
class AccessSecurity {
  fun isAdmin(): Boolean = currentAuth()?.authorities?.any { it.authority == "ROLE_ADMIN" } == true

  fun isSelf(userId: String): Boolean = currentUsername() == userId

  fun isSelfOrAdmin(userId: String): Boolean = isAdmin() || isSelf(userId)

  fun currentUsername(): String? = currentAuth()?.name

  private fun currentAuth() =
      SecurityContextHolder.getContext().authentication?.takeIf {
        it.isAuthenticated && it !is AnonymousAuthenticationToken
      }
}
