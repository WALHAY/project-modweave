package git.walhay.services.common

import git.walhay.modweave.api.common.UpstreamUnavailableException
import git.walhay.modweave.domain.common.paging.SortOrder
import io.opentelemetry.api.trace.Span
import java.net.http.HttpClient
import java.time.Duration
import mu.KotlinLogging
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientResponseException
import org.springframework.web.context.request.RequestContextHolder
import org.springframework.web.context.request.ServletRequestAttributes
import org.springframework.web.server.ResponseStatusException
import tools.jackson.databind.json.JsonMapper

class RemoteResourceNotFound : RuntimeException()

/** Only side-effect-free GET requests may be retried; all mutations use the public gateway. */
class ServiceHttpClient(
    private val mapper: JsonMapper,
    @param:Value("\${services.router-url:http://web:8085}") routerUrl: String,
    @param:Value("\${services.auth-token}") private val secret: String,
) {
  private val log = KotlinLogging.logger {}
  private val client =
      RestClient.builder()
          .baseUrl(routerUrl)
          .requestFactory(
              JdkClientHttpRequestFactory(
                      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build())
                  .apply { setReadTimeout(Duration.ofSeconds(2)) })
          .build()

  fun <T : Any> get(
      service: String,
      path: String,
      type: Class<T>,
      query: Map<String, List<String>> = emptyMap(),
      pathVariables: Map<String, String> = emptyMap(),
      maxAttempts: Int = 3,
  ): T {
    val request =
        (RequestContextHolder.getRequestAttributes() as? ServletRequestAttributes)?.request
    var failure: Throwable? = null
    require(maxAttempts in 1..3)
    for (attempt in 1..maxAttempts) {
      try {
        val body =
            client
                .get()
                .uri { builder ->
                  builder.path(path)
                  query.forEach { (name, values) ->
                    values.forEach { builder.queryParam(name, it) }
                  }
                  builder.build(pathVariables)
                }
                .headers { headers ->
                  headers.set("X-Service-Key", secret)
                  request?.getHeader("Authorization")?.let { headers.set("Authorization", it) }
                  request?.getAttribute("modweave.requestId")?.let {
                    headers.set("X-Request-Id", it.toString())
                  }
                  headers.set(
                      "X-Read-Replica",
                      (service != "identity" && request?.contextPath == "/mirror").toString())
                }
                .retrieve()
                .body(String::class.java) ?: throw UpstreamUnavailableException(service)
        return mapper.readValue(body, type)
      } catch (error: RestClientResponseException) {
        if (error.statusCode.value() == 404) throw RemoteResourceNotFound()
        if (!error.statusCode.is5xxServerError)
            throw ResponseStatusException(error.statusCode, "Upstream rejected request")
        failure = error
      } catch (error: ResourceAccessException) {
        failure = error
      }
      log.warn {
        "serviceRetry service=$service attempt=$attempt maxAttempts=$maxAttempts requestId=${request?.getAttribute("modweave.requestId")} traceId=${Span.current().spanContext.traceId}"
      }
      if (attempt < maxAttempts) Thread.sleep(attempt * 100L)
    }
    throw UpstreamUnavailableException(service, failure)
  }
}

fun pageQuery(page: Int, size: Int, sort: List<SortOrder>): Map<String, List<String>> =
    mapOf(
        "page" to listOf(page.toString()),
        "size" to listOf(size.toString()),
        "sort" to
            sort.map {
              "${it.property},${it.direction.name.lowercase()}${if (it.ignoreCase) ",ignorecase" else ""}"
            })
