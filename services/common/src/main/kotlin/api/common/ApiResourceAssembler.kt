package git.walhay.modweave.api.common

import org.springframework.hateoas.server.RepresentationModelAssembler
import org.springframework.security.authentication.AnonymousAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.stereotype.Component

@Component
class ApiResourceAssembler : RepresentationModelAssembler<ApiResource, ApiModel> {
  override fun toModel(entity: ApiResource): ApiModel {
    val auth =
        SecurityContextHolder.getContext().authentication?.takeIf {
          it.isAuthenticated && it !is AnonymousAuthenticationToken
        }
    return entity.toModel(
        ApiViewer(auth?.name, auth?.authorities?.any { it.authority == "ROLE_ADMIN" } == true))
  }
}
