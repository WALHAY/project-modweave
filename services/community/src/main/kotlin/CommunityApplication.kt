package git.walhay.services.community

import git.walhay.services.common.RemoteUserDetailsService
import git.walhay.services.common.ServiceConfiguration
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Import

@SpringBootApplication
@Import(ServiceConfiguration::class, RemoteUserDetailsService::class)
class CommunityApplication

fun main(args: Array<String>) {
  runApplication<CommunityApplication>(*args)
}
