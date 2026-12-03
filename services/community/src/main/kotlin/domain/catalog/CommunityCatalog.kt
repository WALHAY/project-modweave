package git.walhay.modweave.domain.catalog

import git.walhay.modweave.domain.common.ResourceNotFoundException
import git.walhay.modweave.domain.mod.ModId
import git.walhay.services.common.ModView

interface CommunityCatalog {
  fun requireVisibleMod(id: ModId)

  /** Returns the published mods in the same order as the requested IDs. */
  fun findPublishedMods(ids: List<ModId>): List<ModView>
}

class CatalogModNotFound(id: ModId) : ResourceNotFoundException("Mod '$id' not found")
