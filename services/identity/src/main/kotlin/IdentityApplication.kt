package git.walhay.services.identity

import git.walhay.services.common.ServiceConfiguration
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Import

@SpringBootApplication @Import(ServiceConfiguration::class) class IdentityApplication

fun main(args: Array<String>) {
  runApplication<IdentityApplication>(*args)
}
