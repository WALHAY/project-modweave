package git.walhay.modweave.api.config

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import mu.KotlinLogging
import org.springframework.beans.factory.annotation.Value
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter

/** Enforces the deployment role before security, multipart parsing, and controller side effects. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
class InstanceAccessFilter(
    @param:Value("\${deployment.read-only:false}") private val readOnly: Boolean,
    @param:Value("\${deployment.instance:app}") private val instance: String,
) : OncePerRequestFilter() {
  private val logger = KotlinLogging.logger {}

  override fun doFilterInternal(
      request: HttpServletRequest,
      response: HttpServletResponse,
      filterChain: FilterChain,
  ) {
    val path = request.requestURI.removePrefix(request.contextPath)
    val api = path.startsWith("/api/")
    response.setHeader("X-ModWeave-Instance", instance)
    if (!api) {
      filterChain.doFilter(request, response)
      return
    }
    val started = System.nanoTime()
    try {
      // File GET/HEAD routes count downloads and are therefore writer-only.
      val download =
          request.method in setOf("GET", "HEAD") && Regex("/api/v[12]/files(?:/.*)?").matches(path)
      if (readOnly && (request.method !in setOf("GET", "HEAD", "OPTIONS") || download)) {
        response.status = 405
        response.contentType = "application/problem+json"
        response.setHeader("Allow", if (download) "OPTIONS" else "GET, HEAD, OPTIONS")
        response.setHeader("Cache-Control", "no-store")
        response.writer.write(
            """{"type":"urn:modweave:read-only-instance","title":"Read-only instance","status":405,"detail":"Send mutations and file downloads through the public gateway."}""")
      } else {
        filterChain.doFilter(request, response)
      }
    } finally {
      logger.info {
        "httpRequest instance=$instance method=${request.method} uri=$path status=${response.status} durationMs=${(System.nanoTime() - started) / 1_000_000}"
      }
    }
  }
}
