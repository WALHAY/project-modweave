package git.walhay.modweave.api.common

object PublicRoutes {
  const val USERS = "/users"
  const val USER_ID = "/{id}"
  const val USER = "$USERS$USER_ID"

  const val GAMES = "/games"
  const val GAME_ID = "/{gameId}"
  const val GAME = "$GAMES$GAME_ID"

  const val MODS = "/mods"
  const val MOD_ID = "/{modId}"
  const val MOD = "$MODS$MOD_ID"
  const val MOD_IMAGE = "$MOD/image"
  const val MOD_VERSIONS = "$MOD_ID/versions"
  const val VERSIONS = "$MODS$MOD_VERSIONS"

  const val COMMENTS = "/comments"

  const val COLLECTIONS = "/collections"
  const val COLLECTION_ID = "/{collectionId}"
  const val COLLECTION = "$COLLECTIONS$COLLECTION_ID"
  const val COLLECTION_MODS = "$COLLECTION_ID/mods"
  const val MEMBERS = "$COLLECTIONS$COLLECTION_MODS"
}
