package git.walhay.modweave.api.mod

import git.walhay.modweave.domain.mod.Mod
import git.walhay.services.common.ModView

fun Mod.toModView(): ModView =
    ModView(
        id.value,
        name,
        description,
        imagePath,
        creationDate,
        publisherId.value,
        gameId.value,
        categories.map { it.value })

fun Mod.toModResponseDto(): ModResponseDto = ModResponseDto.fromView(toModView())
