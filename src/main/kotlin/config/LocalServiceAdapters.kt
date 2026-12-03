package git.walhay.modweave.config

import git.walhay.modweave.api.collection.toCollectionView
import git.walhay.modweave.api.mod.toModView
import git.walhay.modweave.domain.catalog.CatalogModNotFound
import git.walhay.modweave.domain.catalog.CommunityCatalog
import git.walhay.modweave.domain.collection.CollectionService
import git.walhay.modweave.domain.mod.ModId
import git.walhay.modweave.domain.mod.ModNotFoundException
import git.walhay.modweave.domain.mod.ModService
import git.walhay.modweave.domain.user.UserCollectionQueries
import git.walhay.modweave.domain.user.UserModQueries
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration(proxyBeanMethods = false)
class LocalServiceAdapters {
  @Bean
  fun userMods(mods: ModService): UserModQueries = UserModQueries { id, page, size, sort ->
    mods.findModsOfUser(id, page, size, sort).map { it.toModView() }
  }

  @Bean
  fun userCollections(collections: CollectionService): UserCollectionQueries =
      UserCollectionQueries { id, page, size, sort ->
        collections.findCollectionsOfUser(id, page, size, sort).map { it.toCollectionView() }
      }

  @Bean
  fun communityCatalog(mods: ModService): CommunityCatalog =
      object : CommunityCatalog {
        override fun requireVisibleMod(id: ModId) {
          try {
            mods.findModById(id)
          } catch (_: ModNotFoundException) {
            throw CatalogModNotFound(id)
          }
        }

        override fun findPublishedMods(ids: List<ModId>) =
            mods.findPublishedMods(ids).map { it.toModView() }
      }
}
