package git.walhay.services.community.http

import jakarta.servlet.FilterChain
import jakarta.servlet.ReadListener
import jakarta.servlet.ServletInputStream
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletRequestWrapper
import jakarta.servlet.http.HttpServletResponse
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.InputStreamReader
import java.net.URLDecoder
import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest
import java.util.Collections
import org.springframework.core.annotation.Order
import org.springframework.http.InvalidMediaTypeException
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.stereotype.Component
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.interceptor.TransactionAspectSupport
import org.springframework.web.filter.OncePerRequestFilter
import org.springframework.web.util.ContentCachingResponseWrapper
import tools.jackson.databind.json.JsonMapper

data class StoredResponse(val status: Int, val headers: Map<String, String>, val body: ByteArray)

data class IdempotencyOutcome(val response: StoredResponse?, val replayed: Boolean)

class IdempotencyConflict : RuntimeException()

/** The business mutation and its replay record commit in the same primary DB transaction. */
@Service
@Transactional(timeout = 30)
class IdempotencyExecutor(private val jdbc: JdbcTemplate, private val mapper: JsonMapper) {
  fun execute(
      scope: String,
      key: String,
      hash: String,
      action: () -> StoredResponse
  ): IdempotencyOutcome {
    val inserted =
        jdbc.update(
            """INSERT INTO modweave.idempotency_requests(scope,request_key,request_hash)
        VALUES(?,?,?) ON CONFLICT(scope,request_key) DO NOTHING""",
            scope,
            key,
            hash)
    if (inserted == 0) {
      val row =
          jdbc.queryForMap(
              "SELECT request_hash,response_json FROM modweave.idempotency_requests WHERE scope=? AND request_key=? FOR UPDATE",
              scope,
              key)
      if (row["request_hash"] != hash) throw IdempotencyConflict()
      return IdempotencyOutcome(
          mapper.readValue(row["response_json"] as String, StoredResponse::class.java), true)
    }
    val response = action()
    if (response.status !in 200..299) {
      TransactionAspectSupport.currentTransactionStatus().setRollbackOnly()
      return IdempotencyOutcome(null, false)
    }
    jdbc.update(
        "UPDATE modweave.idempotency_requests SET response_json=? WHERE scope=? AND request_key=?",
        mapper.writeValueAsString(response),
        scope,
        key)
    return IdempotencyOutcome(null, false)
  }
}

@Component
@Order(0)
class IdempotencyFilter(private val executor: IdempotencyExecutor) : OncePerRequestFilter() {
  override fun doFilterInternal(
      request: HttpServletRequest,
      response: HttpServletResponse,
      chain: FilterChain
  ) {
    val path = request.requestURI.removePrefix(request.contextPath)
    val key = request.getHeader("Idempotency-Key")
    if (key == null ||
        request.method != "POST" ||
        path !in setOf("/api/v2/comments", "/api/v2/collections") ||
        !isFormRequest(request)) {
      chain.doFilter(request, response)
      return
    }
    if (!key.matches(Regex("[A-Za-z0-9_-]{1,128}"))) {
      problem(response, 400, "Invalid Idempotency-Key")
      return
    }
    val body = request.inputStream.readNBytes(65537)
    if (body.size > 65536) {
      problem(response, 413, "Idempotent requests are limited to 64 KiB")
      return
    }
    val wrapped =
        try {
          BufferedBodyRequest(request, body)
        } catch (_: IllegalArgumentException) {
          problem(response, 400, "Invalid form encoding")
          return
        }
    val output = ContentCachingResponseWrapper(response)
    val username = SecurityContextHolder.getContext().authentication?.name
    if (username == null) {
      problem(response, 401, "Authentication required")
      return
    }
    val scope = "$username:${request.contextPath}:$path"
    val digest = MessageDigest.getInstance("SHA-256")
    digest.update(body)
    // Keep the original fingerprint for requests with no query string.
    request.queryString
        ?.takeIf { it.isNotEmpty() }
        ?.let { query ->
          digest.update(0)
          digest.update(query.toByteArray(UTF_8))
        }
    val hash = digest.digest().joinToString("") { "%02x".format(it) }
    try {
      val result =
          executor.execute(scope, key, hash) {
            chain.doFilter(wrapped, output)
            val allowed = setOf("content-type", "location", "cache-control", "etag", "vary", "link")
            StoredResponse(
                output.status,
                output.headerNames
                    .filter { it.lowercase() in allowed }
                    .associateWith { output.getHeaders(it).joinToString(", ") },
                output.contentAsByteArray)
          }
      if (result.replayed) {
        val saved = result.response!!
        output.status = saved.status
        saved.headers.forEach { (name, value) -> output.setHeader(name, value) }
        output.outputStream.write(saved.body)
      }
      output.setHeader("Idempotency-Replayed", result.replayed.toString())
      output.copyBodyToResponse()
    } catch (_: IdempotencyConflict) {
      problem(response, 409, "Idempotency-Key was already used for a different request")
    }
  }

  private fun isFormRequest(request: HttpServletRequest): Boolean {
    val contentType = request.contentType ?: return false
    return try {
      MediaType.APPLICATION_FORM_URLENCODED.equalsTypeAndSubtype(
          MediaType.parseMediaType(contentType))
    } catch (_: InvalidMediaTypeException) {
      false
    }
  }

  private fun problem(response: HttpServletResponse, status: Int, detail: String) {
    response.status = status
    response.contentType = "application/problem+json"
    response.setHeader("Cache-Control", "no-store")
    response.writer.write(
        """{"status":$status,"title":"Idempotency request rejected","detail":"$detail"}""")
  }
}

private class BufferedBodyRequest(request: HttpServletRequest, private val body: ByteArray) :
    HttpServletRequestWrapper(request) {
  private val parameters: Map<String, Array<String>> =
      buildMap<String, MutableList<String>> {
            fun parse(value: String?) {
              value
                  ?.split('&')
                  ?.filter { it.isNotEmpty() }
                  ?.forEach {
                    val parts = it.split('=', limit = 2)
                    val key = URLDecoder.decode(parts[0], UTF_8)
                    val value = URLDecoder.decode(parts.getOrElse(1) { "" }, UTF_8)
                    getOrPut(key) { mutableListOf() }.add(value)
                  }
            }
            parse(request.queryString)
            parse(body.toString(UTF_8))
          }
          .mapValues { it.value.toTypedArray() }

  override fun getParameter(name: String): String? = parameters[name]?.firstOrNull()

  override fun getParameterValues(name: String): Array<String>? = parameters[name]

  override fun getParameterMap(): Map<String, Array<String>> = parameters

  override fun getParameterNames() = Collections.enumeration(parameters.keys)

  override fun getReader() = BufferedReader(InputStreamReader(inputStream, UTF_8))

  override fun getInputStream(): ServletInputStream {
    val input = ByteArrayInputStream(body)
    return object : ServletInputStream() {
      override fun read() = input.read()

      override fun isFinished() = input.available() == 0

      override fun isReady() = true

      override fun setReadListener(listener: ReadListener) {
        throw UnsupportedOperationException("Synchronous requests only")
      }
    }
  }
}
