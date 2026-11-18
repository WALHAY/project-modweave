package git.walhay.services.common

import jakarta.servlet.http.HttpServletResponse
import javax.sql.DataSource
import org.springframework.beans.factory.annotation.Value
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.*
import org.springframework.web.server.ResponseStatusException

data class ReadyView(val status: String)

@Controller
class SelfReadinessController(
    private val dataSource: DataSource,
    private val redis: StringRedisTemplate,
    @param:Value("\${deployment.service}") private val service: String,
) {
  fun available(): Boolean =
      try {
        dataSource.connection.use { it.isValid(2) } &&
            redis.connectionFactory!!.connection.use { it.ping() == "PONG" }
      } catch (_: Exception) {
        false
      }

  @GetMapping("/internal/v2/{owner}/ready")
  @ResponseBody
  fun ready(@PathVariable owner: String, response: HttpServletResponse): ReadyView {
    if (owner != service) throw ResponseStatusException(HttpStatus.NOT_FOUND)
    val up = available()
    if (!up) response.status = 503
    return ReadyView(if (up) "UP" else "DOWN")
  }
}
