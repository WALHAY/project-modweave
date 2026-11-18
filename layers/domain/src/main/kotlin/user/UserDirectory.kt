package git.walhay.modweave.domain.user

/** Account queries used by other business capabilities; implementations may be remote. */
interface UserDirectory {
  fun findUserByUsername(userId: UserId): User

  fun findUserForAuthentication(userId: UserId): User
}
