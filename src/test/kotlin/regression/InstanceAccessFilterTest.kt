package git.walhay.modweave.regression

import git.walhay.modweave.api.config.ApiDocumentationController
import git.walhay.modweave.api.config.InstanceAccessFilter
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse

class InstanceAccessFilterTest {
  @Test
  fun `readers reject all mutations and file downloads before invoking application code`() {
    val filter = InstanceAccessFilter(true, "reader1")
    for ((method, uri) in
        listOf(
            "POST" to "/api/v2/users",
            "PUT" to "/api/v1/users/example",
            "PATCH" to "/api/v2/categories/test",
            "DELETE" to "/api/v2/mods/test",
            "GET" to "/api/v2/files/test",
            "HEAD" to "/api/v1/files/mods/test/download")) {
      val request = MockHttpServletRequest(method, uri)
      val response = MockHttpServletResponse()
      filter.doFilter(request, response) { _, _ -> fail<Unit>("Read-only guard was bypassed") }
      assertEquals(405, response.status)
      assertEquals("reader1", response.getHeader("X-ModWeave-Instance"))
      assertEquals("no-store", response.getHeader("Cache-Control"))
      assertTrue(response.contentAsString.contains("urn:modweave:read-only-instance"))
    }
  }

  @Test
  fun `mirror context preserves role checks and safe reads reach the controller`() {
    val filter = InstanceAccessFilter(true, "mirror-app")
    for (method in listOf("GET", "HEAD", "OPTIONS")) {
      val request = MockHttpServletRequest(method, "/mirror/api/v2/categories")
      request.contextPath = "/mirror"
      var invoked = false
      filter.doFilter(request, MockHttpServletResponse()) { _, _ -> invoked = true }
      assertTrue(invoked)
    }
    var optionsInvoked = false
    filter.doFilter(
        MockHttpServletRequest("OPTIONS", "/api/v2/files/test"),
        MockHttpServletResponse(),
    ) { _, _ ->
      optionsInvoked = true
    }
    assertTrue(optionsInvoked)
    val request = MockHttpServletRequest("POST", "/mirror/api/v2/users")
    request.contextPath = "/mirror"
    val response = MockHttpServletResponse()
    filter.doFilter(request, response) { _, _ -> fail<Unit>("Mirror mutation was accepted") }
    assertEquals(405, response.status)
  }

  @Test
  fun `writer accepts state changing requests`() {
    var invoked = false
    InstanceAccessFilter(false, "app").doFilter(
        MockHttpServletRequest("POST", "/api/v2/users"), MockHttpServletResponse()) { _, _ ->
          invoked = true
        }
    assertTrue(invoked)
  }

  @Test
  fun `Swagger assets and try it out retain the mirror prefix`() {
    val request = MockHttpServletRequest("GET", "/mirror/api/v2/docs")
    request.contextPath = "/mirror"
    val html = ApiDocumentationController().documentation(request)
    assertTrue(html.contains("href=\"/mirror/api/v2/swagger-ui/swagger-ui.css\""))
    assertTrue(html.contains("url: '/mirror/api/v2/openapi.yaml'"))
    assertTrue(html.contains("url.pathname = '/mirror' + url.pathname"))
  }
}
