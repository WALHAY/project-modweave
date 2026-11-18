package git.walhay.services.common

import git.walhay.modweave.api.common.*
import git.walhay.modweave.api.config.*
import git.walhay.modweave.api.security.*
import git.walhay.modweave.domain.common.paging.PageSizePolicy
import git.walhay.modweave.domain.config.properties.ModweaveProperties
import git.walhay.modweave.domain.security.AccessSecurity
import git.walhay.modweave.persistence.storage.StorageCleanupProperties
import org.springframework.boot.cache.autoconfigure.RedisCacheManagerBuilderCustomizer
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.persistence.autoconfigure.EntityScan
import org.springframework.cache.annotation.EnableCaching
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import org.springframework.scheduling.annotation.EnableScheduling

@Configuration(proxyBeanMethods = false)
@EnableCaching
@EnableScheduling
@EntityScan("git.walhay.modweave.persistence")
@EnableConfigurationProperties(
    ModweaveProperties::class, JwtProperties::class, StorageCleanupProperties::class)
@Import(
    WebConfiguration::class,
    ApiDocumentationController::class,
    ApiResourceAssembler::class,
    ApiRepresentationAdvice::class,
    GlobalExceptionHandler::class,
    InstanceAccessFilter::class,
    SecurityConfiguration::class,
    JwtConfiguration::class,
    JwtService::class,
    CurrentUserJwtConverter::class,
    BearerProblemHandler::class,
    UserDetailsConfiguration::class,
    AccessSecurity::class,
    PageSizePolicy::class,
    RequestCorrelationFilter::class,
    InternalServiceAuthFilter::class,
    ServiceHttpClient::class,
    SelfReadinessController::class,
)
class ServiceConfiguration {
  @Bean
  fun transactionalCache(): RedisCacheManagerBuilderCustomizer =
      RedisCacheManagerBuilderCustomizer {
        it.transactionAware()
      }
}
