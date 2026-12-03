package git.walhay.services.identity.health

import git.walhay.services.common.ReadyView
import git.walhay.services.common.SelfReadinessController
import git.walhay.services.common.ServiceHttpClient
import jakarta.servlet.http.HttpServletResponse
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.ResponseBody

@Controller
class GatewayReadinessController(
    private val self: SelfReadinessController,
    private val client: ServiceHttpClient
) {
  @GetMapping("/internal/v2/gateway/ready")
  @ResponseBody
  fun ready(response: HttpServletResponse): ReadyView {
    val available =
        self.available() &&
            try {
              listOf("catalog", "community").all {
                client
                    .get(it, "/internal/v2/$it/ready", ReadyView::class.java, maxAttempts = 1)
                    .status == "UP"
              }
            } catch (_: Exception) {
              false
            }
    if (!available) response.status = 503
    return ReadyView(if (available) "UP" else "DOWN")
  }
}
