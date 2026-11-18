package git.walhay.modweave.api.config

import git.walhay.modweave.api.config.interceptor.UserActionLoggingInterceptor
import jakarta.servlet.http.HttpServletRequest
import mu.KLogger
import mu.KotlinLogging
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.ResponseBody
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.method.HandlerTypePredicate
import org.springframework.web.servlet.config.annotation.ApiVersionConfigurer
import org.springframework.web.servlet.config.annotation.InterceptorRegistry
import org.springframework.web.servlet.config.annotation.PathMatchConfigurer
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer
import tools.jackson.databind.cfg.CoercionAction
import tools.jackson.databind.cfg.CoercionInputShape
import tools.jackson.databind.type.LogicalType

@Configuration
class WebConfiguration : WebMvcConfigurer {
  override fun addInterceptors(registry: InterceptorRegistry) {
    registry.addInterceptor(UserActionLoggingInterceptor()).addPathPatterns("/api/**")
  }

  private val logger: KLogger = KotlinLogging.logger {}

  @Bean
  fun strictJsonStrings(): JsonMapperBuilderCustomizer = JsonMapperBuilderCustomizer { builder ->
    // ALLOW_COERCION_OF_SCALARS does not cover numbers/booleans converted into strings.
    builder.withCoercionConfig(LogicalType.Textual) { coercion ->
      coercion.setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
      coercion.setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
      coercion.setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail)
    }
  }

  override fun configureApiVersioning(configurer: ApiVersionConfigurer) {
    logger.info { "Configuring API versions 1 and 2" }
    configurer.addSupportedVersions("1", "2").setDefaultVersion("1").usePathSegment(1)
  }

  override fun configurePathMatch(config: PathMatchConfigurer) {
    logger.info { "Configuring path prefix for REST controllers" }
    config.addPathPrefix(
        "/api/{version}", HandlerTypePredicate.forAnnotation(RestController::class.java))
    logger.info { "Path configuration completed" }
  }

  override fun addResourceHandlers(registry: ResourceHandlerRegistry) {
    registry
        .addResourceHandler("/api/v2/swagger-ui/**")
        .addResourceLocations("classpath:/META-INF/resources/webjars/swagger-ui/5.33.1/")
  }
}

// A regular Controller keeps documentation outside the versioned business-controller prefix.
@Controller
class ApiDocumentationController {
  @GetMapping("/api/v2/docs", produces = ["text/html"])
  @ResponseBody
  fun documentation(request: HttpServletRequest): String {
    val prefix = request.contextPath
    return """
      <!doctype html>
      <html lang="en"><head><meta charset="utf-8"><title>ModWeave API v2</title>
      <meta name="viewport" content="width=device-width, initial-scale=1">
      <link rel="stylesheet" href="$prefix/api/v2/swagger-ui/swagger-ui.css"></head>
      <body><div id="swagger-ui"></div>
      <script src="$prefix/api/v2/swagger-ui/swagger-ui-bundle.js"></script>
      <script>
      SwaggerUIBundle({url: '$prefix/api/v2/openapi.yaml', dom_id: '#swagger-ui',
        deepLinking: true, validatorUrl: null,
        requestInterceptor: request => {
          const url = new URL(request.url, window.location.origin);
          if (url.origin === window.location.origin && url.pathname.startsWith('/api/')) {
            url.pathname = '$prefix' + url.pathname;
            request.url = url.href;
          }
          return request;
        }});
      </script></body></html>
      """
        .trimIndent()
  }
}
