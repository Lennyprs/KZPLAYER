package com.kzplayer.app

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// UI-only watchdog: never changes or retries the provider request.
internal object CategoryMonitor {
    const val MESSAGE = "Le serveur ne répond pas. Réessaie plus tard."
    private const val DELAY_MS = 15_000L

    suspend fun <T> track(
        scope: CoroutineScope,
        ctx: Context,
        playlist: Playlist,
        onTimeout: () -> Unit,
        operation: suspend () -> T
    ): T {
        val watcher = scope.launch {
            delay(DELAY_MS)
            CategorySync.reportStatus(ctx, playlist, PlaylistHealth.DOWN, "Délai de réponse dépassé")
            onTimeout()
        }
        return try { operation() } finally { watcher.cancel() }
    }
}
