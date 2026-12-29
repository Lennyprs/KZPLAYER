package com.kzplayer.app

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// v416 : synchronise les categories avec le panel quel que soit le theme, le mode
// simple/multiliste et le type de serveur. L appel reste best-effort et ne bloque jamais l UI.
object CategorySync {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val uploadMutex = Mutex()
    private val recent = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val lastSignature = java.util.concurrent.ConcurrentHashMap<String, String>()

    // Local status is immediate; panel update remains best-effort and does not block the UI.
    fun reportStatus(ctx: Context, pl: Playlist, status: String, message: String) {
        if (pl.id.isBlank()) return
        val app = ctx.applicationContext
        PlaylistHealth.set(app, pl.id, status, message)
        // A later successful catalog load must be able to clear a timeout in the panel.
        lastSignature.keys.filter { it.startsWith(pl.id + "|") }.forEach { lastSignature.remove(it) }
        scope.launch {
            uploadMutex.withLock {
                try {
                    Api.reportPlaylistStatus(DeviceIdentity.licenseCode(app), pl.id, status, message)
                } catch (_: Exception) { }
            }
        }
    }

    fun report(ctx: Context, pl: Playlist, kind: String, categories: List<Category>) {
        val names = categories.asSequence()
            .filter { !it.id.startsWith("__") }
            .map { it.name.trim() }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
            .take(400)
            .toList()
        if (pl.id.isBlank()) return
        val realKind = if (kind == "replay") "live" else kind
        val section = when (realKind) { "live" -> "TV"; "movie" -> "Films"; "series" -> "Séries"; else -> "cette section" }
        val status = if (names.isEmpty()) PlaylistHealth.UNKNOWN else PlaylistHealth.OK
        val message = if (names.isEmpty()) "Aucune catégorie reçue pour $section : liste ou serveur à vérifier" else ""
        PlaylistHealth.set(ctx, pl.id, status, message)
        val key = pl.id + "|" + realKind
        val signature = key + "|" + names.joinToString("\u0001").hashCode()
        val now = System.currentTimeMillis()
        val previous = recent[signature] ?: 0L
        if (lastSignature[key] == signature && now - previous < 5L * 60L * 1000L) return
        lastSignature[key] = signature
        recent[signature] = now
        val app = ctx.applicationContext
        scope.launch {
            // Serialize panel uploads, never touch the provider session or Session.current.
            uploadMutex.withLock {
                try {
                    val lic = DeviceIdentity.licenseCode(app)
                    if (names.isNotEmpty()) Api.reportCategories(lic, pl.id, realKind, names)
                    Api.reportPlaylistStatus(lic, pl.id, status,
                        if (message.isNotBlank()) message else "Catalogue accessible au dernier chargement")
                } catch (_: Exception) { recent.remove(signature) }
            }
        }
    }
}
