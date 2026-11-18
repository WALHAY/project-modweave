package git.walhay.services.common

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import java.security.MessageDigest
import org.springframework.beans.factory.annotation.Value
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.web.filter.OncePerRequestFilter

@Order(Ordered.HIGHEST_PRECEDENCE + 15)
class InternalServiceAuthFilter(
    @param:Value("\${services.auth-token}") private val secret: String,
) : OncePerRequestFilter() {
  override fun doFilterInternal(
      request: HttpServletRequest,
      response: HttpServletResponse,
      chain: FilterChain
  ) {
    val path = request.requestURI.removePrefix(request.contextPath)
    if (path.startsWith("/internal/v2/") &&
        path != "/internal/v2/gateway/ready" &&
        (secret.isEmpty() ||
            !MessageDigest.isEqual(
                secret.toByteArray(),
                request.getHeader("X-Service-Key")?.toByteArray() ?: byteArrayOf()))) {
      response.status = 401
      response.contentType = "application/problem+json"
      response.writer.write("""{"status":401,"title":"Internal service credentials required"}""")
      return
    }
    chain.doFilter(request, response)
  }
}
