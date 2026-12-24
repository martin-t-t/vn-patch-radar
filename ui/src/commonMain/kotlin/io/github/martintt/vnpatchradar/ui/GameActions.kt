package io.github.martintt.vnpatchradar.ui

import io.github.martintt.vnpatchradar.core.InstalledGame

/** Why this app cannot get to the files of the [game], on a device where it could. */
internal fun outOfReach(
    model: AppModel,
    gameNative: GameNativeSetup?,
    game: LibraryGame,
): FileAccess? = gameNative?.fileAccess?.takeIf { model.patching != null && game.game.folder == null }

/**
 * What can be done with the patches of the [game]. Every screen offers the same.
 *
 * @param back null where there is nothing to go back to.
 * @param onDismissDownload called before the offer of a downloaded file disappears.
 */
internal fun detailsActions(
    model: AppModel,
    links: Links,
    gameNative: GameNativeSetup?,
    game: LibraryGame,
    back: (() -> Unit)? = null,
    removeMatch: (InstalledGame) -> Unit = model::forget,
    onDismissDownload: () -> Unit = {},
): DetailsActions {
    val access = outOfReach(model, gameNative, game)
    val isReachable = game.game.folder != null
    val canPrepare = access == FileAccess.ALLOWED && model.patching?.canPrepare == true
    val forGameNative = access != null && access != FileAccess.UNSUPPORTED
    return DetailsActions(
        links::open,
        links::showQr,
        back = back,
        changeMatch = model::startMatching,
        removeMatch = removeMatch,
        install =
            model.patching
                ?.takeIf { isReachable || canPrepare }
                ?.let { patching -> { patch -> patching.chooseFile(game, patch) } },
        get =
            model.patching
                ?.takeIf { isReachable || forGameNative }
                ?.let { patching -> { patch -> patching.get(game, patch) } },
        undo = { model.patching?.askUndo(game, it) },
        mark = { patch, isInstalled -> model.markInstalled(game.game.key, patch.id, isInstalled) },
        openPatchLink = { patch, url ->
            model.patching?.expectDownload(game, patch)
            links.open(url)
        },
        checkDownload = { model.patching?.checkDownload() },
        dismissDownload = {
            onDismissDownload()
            model.patching?.dismissDownload()
        },
        allowFileAccess = { gameNative?.allowFileAccess?.invoke() },
    )
}
