package git.walhay.services.common

import io.opentelemetry.api.trace.Span
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import java.util.UUID
import mu.KotlinLogging
import org.slf4j.MDC
import org.springframework.beans.factory.annotation.Value
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.web.filter.OncePerRequestFilter

@Order(Ordered.HIGHEST_PRECEDENCE + 10)
class RequestCorrelationFilter(
    @param:Value("\${deployment.service:monolith}") private val service: String,
) : OncePerRequestFilter() {
  private val log = KotlinLogging.logger {}

  override fun doFilterInternal(
      request: HttpServletRequest,
      response: HttpServletResponse,
      chain: FilterChain,
  ) {
    val requestId =
        request.getHeader("X-Request-Id")?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,64}")) }
            ?: UUID.randomUUID().toString()
    request.setAttribute("modweave.requestId", requestId)
    val trace = Span.current().spanContext
    Span.current().setAttribute("modweave.request_id", requestId)
    MDC.put("requestId", requestId)
    response.setHeader("X-Request-Id", requestId)
    response.setHeader("X-ModWeave-Service", service)
    if (trace.isValid) response.setHeader("X-Trace-Id", trace.traceId)
    val start = System.nanoTime()
    try {
      chain.doFilter(request, response)
    } finally {
      if (request.requestURI.contains("/api/") || request.requestURI.contains("/internal/v2/")) {
        log.info {
          "serviceRequest service=$service requestId=$requestId traceId=${trace.traceId} method=${request.method} uri=${request.requestURI} status=${response.status} durationMs=${(System.nanoTime()-start)/1_000_000}"
        }
      }
      MDC.remove("requestId")
    }
  }
}
