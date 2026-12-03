package git.walhay.modweave.api.security

import com.nimbusds.jose.jwk.source.ImmutableSecret
import com.nimbusds.jose.proc.SecurityContext
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.security.oauth2.jwt.JwtEncoder
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder

@Configuration(proxyBeanMethods = false)
class JwtIssuerConfiguration(private val properties: JwtProperties) {
  @Bean
  fun jwtEncoder(): JwtEncoder =
      NimbusJwtEncoder(ImmutableSecret<SecurityContext>(properties.hmacKey()))

  @Bean fun refreshJwtDecoder(): JwtDecoder = properties.decoder("refresh")
}
