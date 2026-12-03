package git.walhay.modweave.api.collection

import git.walhay.modweave.api.common.PublicRoutes
import git.walhay.modweave.api.common.apiLink
import git.walhay.modweave.api.common.toSortOrders
import git.walhay.modweave.api.mod.ModResponseDto
import git.walhay.modweave.api.security.requireUser
import git.walhay.modweave.domain.collection.CollectionId
import git.walhay.modweave.domain.collection.CollectionService
import git.walhay.modweave.domain.common.paging.Page
import git.walhay.modweave.domain.mod.ModId
import git.walhay.modweave.domain.user.UserId
import jakarta.validation.Valid
import jakarta.validation.constraints.Min
import java.util.UUID
import mu.KLogger
import mu.KotlinLogging
import org.springframework.data.domain.Sort
import org.springframework.data.web.SortDefault
import org.springframework.http.HttpStatus.NO_CONTENT
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.core.userdetails.UserDetails
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping(PublicRoutes.COLLECTIONS)
class CollectionController(
    private val collectionService: CollectionService,
) {
  private val logger: KLogger = KotlinLogging.logger {}

  @GetMapping(PublicRoutes.COLLECTION_ID)
  fun getCollection(
      @PathVariable collectionId: UUID,
  ): CollectionResponseDto {
    logger.info { "GET /collections/$collectionId" }
    return collectionService.getCollectionById(CollectionId(collectionId)).let {
      it.toCollectionResponseDto()
    }
  }

  @GetMapping(PublicRoutes.COLLECTION_MODS)
  fun getModsInCollection(
      @PathVariable collectionId: UUID,
      @RequestParam @Min(0) page: Int,
      @RequestParam @Min(1) size: Int,
      @SortDefault(sort = ["index"]) sort: Sort,
  ): Page<ModResponseDto> {
    logger.info { "GET /collections/$collectionId/mods - page: $page, size: $size" }
    return collectionService
        .findModsInCollection(
            CollectionId(collectionId), page, size, sort.toSortOrders("index", identity = "index"))
        .map(ModResponseDto::fromView)
  }

  @PostMapping(
      version = "1", consumes = ["application/x-www-form-urlencoded", "multipart/form-data"])
  fun createCollection(
      @Valid @ModelAttribute dto: CollectionCreateDto,
      @AuthenticationPrincipal user: UserDetails?,
  ): CollectionResponseDto {
    val username = requireUser(user).username
    logger.info { "POST /collections - creating collection: ${dto.name} for user: $username" }
    return collectionService
        .createCollection(UserId(username), dto.toCollectionCreateCommand())
        .let { it.toCollectionResponseDto() }
  }

  @PostMapping(version = "2", consumes = ["application/x-www-form-urlencoded"])
  fun createCollectionV2(
      @Valid @ModelAttribute dto: CollectionCreateDto,
      @AuthenticationPrincipal user: UserDetails?,
  ): ResponseEntity<CollectionResponseDto> {
    val result = createCollection(dto, user)
    return ResponseEntity.created(
            apiLink(CollectionController::getCollection, result.id).link.toUri())
        .body(result)
  }

  @PutMapping(PublicRoutes.COLLECTION_ID, version = "1")
  fun addModToCollection(
      @PathVariable collectionId: UUID,
      @RequestParam modId: String,
      @RequestParam(required = false) @Min(0) index: Int?,
      @AuthenticationPrincipal user: UserDetails?,
  ): CollectionResponseDto {
    val username = requireUser(user).username
    logger.info { "PUT /collections/$collectionId - adding mod: $modId for user: $username" }
    return collectionService
        .addModToCollection(UserId(username), CollectionId(collectionId), ModId(modId), index)
        .let { it.toCollectionResponseDto() }
  }

  @PostMapping(PublicRoutes.COLLECTION_MODS, version = "2", consumes = ["application/json"])
  fun insertMod(
      @PathVariable collectionId: UUID,
      @Valid @RequestBody dto: CollectionModDto,
      @AuthenticationPrincipal user: UserDetails?,
  ): CollectionResponseDto = addModToCollection(collectionId, dto.modId, dto.index, user)

  @DeleteMapping(PublicRoutes.COLLECTION_ID, version = "1")
  fun deleteCollection(
      @PathVariable collectionId: UUID,
      @AuthenticationPrincipal user: UserDetails?,
  ) {
    val username = requireUser(user).username
    logger.info { "DELETE /collections/$collectionId for user: $username" }
    collectionService.deleteCollection(UserId(username), CollectionId(collectionId))
  }

  @DeleteMapping(PublicRoutes.COLLECTION_ID, version = "2")
  @ResponseStatus(NO_CONTENT)
  fun removeCollection(
      @PathVariable collectionId: UUID,
      @AuthenticationPrincipal user: UserDetails?,
  ) = deleteCollection(collectionId, user)

  @DeleteMapping("/{collectionId}/mods/{modId}", version = "1")
  fun deleteModFromCollection(
      @PathVariable collectionId: UUID,
      @PathVariable modId: String,
      @AuthenticationPrincipal user: UserDetails?,
  ) {
    val username = requireUser(user).username
    logger.info { "DELETE /collections/$collectionId/mods/$modId for user: $username" }
    return collectionService.deleteModFromCollection(
        UserId(username), CollectionId(collectionId), ModId(modId))
  }

  @DeleteMapping("/{collectionId}/mods/{modId}", version = "2")
  @ResponseStatus(NO_CONTENT)
  fun removeCollectionMod(
      @PathVariable collectionId: UUID,
      @PathVariable modId: String,
      @AuthenticationPrincipal user: UserDetails?,
  ) = deleteModFromCollection(collectionId, modId, user)
}
