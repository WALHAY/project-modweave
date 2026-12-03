package git.walhay.modweave.regression

import git.walhay.modweave.api.mod.toModView
import git.walhay.modweave.domain.catalog.CommunityCatalog
import git.walhay.modweave.domain.collection.Collection
import git.walhay.modweave.domain.collection.CollectionRepository
import git.walhay.modweave.domain.collection.CollectionService
import git.walhay.modweave.domain.common.paging.PageSizePolicy
import git.walhay.modweave.domain.common.paging.SortDirection
import git.walhay.modweave.domain.common.paging.SortOrder
import git.walhay.modweave.domain.config.properties.ModweaveProperties
import git.walhay.modweave.domain.file.FileRepository
import git.walhay.modweave.domain.file.FileService
import git.walhay.modweave.domain.game.GameId
import git.walhay.modweave.domain.mod.*
import git.walhay.modweave.domain.storage.ISimpleStorageService
import git.walhay.modweave.domain.user.UserId
import git.walhay.modweave.domain.version.Version
import git.walhay.services.common.InternalRoutes
import git.walhay.services.common.ModListView
import git.walhay.services.common.ServiceHttpClient
import git.walhay.services.community.http.RemoteCommunityCatalog
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.mockito.Mockito.*
import org.springframework.mock.web.MockMultipartFile

class CollectionAndUploadTest {
  private val owner = UserId("owner")

  private fun mod(id: String) =
      Mod(ModId(id), id, imagePath = "img", publisherId = owner, gameId = GameId("game"))

  @Test
  fun `insert at index and delete persist the expected collection order`() {
    val repository = mock(CollectionRepository::class.java)
    val catalog = mock(CommunityCatalog::class.java)
    val first = ModId("first")
    val second = ModId("second")
    val collection = Collection("favorites", null, owner, mutableListOf(first))
    `when`(repository.findByIdForUpdate(collection.id)).thenReturn(collection)
    `when`(repository.save(collection)).thenAnswer { it.arguments[0] }
    val service = CollectionService(repository, PageSizePolicy(ModweaveProperties()), catalog)
    service.addModToCollection(owner, collection.id, second, 0)
    assertEquals(listOf(second, first), collection.modIds)
    assertThrows(IllegalArgumentException::class.java) {
      service.addModToCollection(owner, collection.id, second, null)
    }
    service.deleteModFromCollection(owner, collection.id, first)
    assertEquals(listOf(second), collection.modIds)
    verify(repository, times(2)).save(collection)
  }

  @Test
  fun `large collections query bounded batches and paginate only visible mods in membership order`() {
    val all = (1..105).map { mod(it.toString().padStart(50, 'x')) }
    val collection = Collection("favorites", null, owner, all.map { it.id }.toMutableList())
    val repository = mock(CollectionRepository::class.java)
    `when`(repository.findById(collection.id)).thenReturn(collection)
    val client = mock(ServiceHttpClient::class.java)
    val hidden = setOf(all[104].id, all[54].id)
    val ordered = all.asReversed()
    for (batch in ordered.chunked(50)) {
      `when`(
              client.get(
                  "catalog",
                  InternalRoutes.MODS,
                  ModListView::class.java,
                  query = mapOf("ids" to batch.map { it.id.value })))
          .thenReturn(ModListView(batch.filterNot { it.id in hidden }.map { it.toModView() }))
    }
    val service =
        CollectionService(
            repository, PageSizePolicy(ModweaveProperties()), RemoteCommunityCatalog(client))

    val page =
        service.findModsInCollection(
            collection.id, 1, 50, listOf(SortOrder("index", SortDirection.DESC)))

    assertEquals(103L, page.totalElements)
    assertEquals(3, page.totalPages)
    assertEquals(
        ordered.filterNot { it.id in hidden }.drop(50).take(50).map { it.id.value },
        page.content.map { it.id })
  }

  @Test
  fun `invalid upload names and empty files are rejected before writing to storage`() {
    val storage = mock(ISimpleStorageService::class.java)
    val repository = mock(FileRepository::class.java)
    val service = FileService(storage, repository)
    val version = Version("1.0", null, ModId("mod"))
    for (file in
        listOf(
            MockMultipartFile("files", "../escape.zip", null, byteArrayOf(1)),
            MockMultipartFile("files", "empty.zip", null, byteArrayOf()))) {
      assertThrows(IllegalArgumentException::class.java) {
        service.uploadVersionFiles(version, listOf(file))
      }
    }
    verifyNoInteractions(storage, repository)
  }
}
