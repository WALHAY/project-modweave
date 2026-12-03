package git.walhay.services.common

import org.springframework.boot.autoconfigure.AutoConfigurationPackage
import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.context.annotation.ComponentScan
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import

@Configuration(proxyBeanMethods = false)
@AutoConfigurationPackage(basePackages = ["git.walhay.modweave"])
@ConfigurationPropertiesScan("git.walhay.modweave")
@ComponentScan("git.walhay.modweave", "git.walhay.services.common")
@Import(ServiceHttpClient::class, RequestCorrelationFilter::class, InternalServiceAuthFilter::class)
class ServiceConfiguration
