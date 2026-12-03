package git.walhay.modweave.api.security

import java.time.Duration
import java.time.Instant
import java.util.Base64
import javax.crypto.spec.SecretKeySpec
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Primary
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator
import org.springframework.security.oauth2.jose.jws.MacAlgorithm
import org.springframework.security.oauth2.jwt.*

@Configuration
class JwtConfiguration(private val properties: JwtProperties) {
  @Bean @Primary fun jwtDecoder(): JwtDecoder = properties.decoder("access")
}

fun JwtProperties.hmacKey(): SecretKeySpec =
    Base64.getDecoder().decode(secret).let {
      require(it.size >= 32) { "JWT secret must contain at least 32 decoded bytes" }
      SecretKeySpec(it, "HmacSHA256")
    }

fun JwtProperties.decoder(type: String): JwtDecoder =
    NimbusJwtDecoder.withSecretKey(hmacKey()).macAlgorithm(MacAlgorithm.HS256).build().apply {
      setJwtValidator(
          DelegatingOAuth2TokenValidator(
              JwtTimestampValidator(Duration.ZERO),
              JwtIssuerValidator(issuer),
              JwtClaimValidator<String>("type") { it == type },
              JwtClaimValidator<String>(JwtClaimNames.SUB) { !it.isNullOrBlank() },
              JwtClaimValidator<Instant>(JwtClaimNames.EXP) { it != null },
              JwtClaimValidator<Instant>(JwtClaimNames.IAT) {
                it != null && !it.isAfter(Instant.now())
              },
          ))
    }
