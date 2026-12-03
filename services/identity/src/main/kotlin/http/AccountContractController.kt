package git.walhay.services.identity.http

import git.walhay.modweave.domain.user.UserId
import git.walhay.modweave.domain.user.UserService
import git.walhay.services.common.AccountView
import git.walhay.services.common.InternalRoutes
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.ResponseBody

@Controller
class AccountContractController(private val users: UserService) {
  @GetMapping(InternalRoutes.ACCOUNT)
  @ResponseBody
  fun account(@PathVariable username: String): AccountView {
    val user = users.findUserForAuthentication(UserId(username))
    return AccountView(user.username.value, user.name, user.email, user.isAdmin, user.registerDate)
  }
}
