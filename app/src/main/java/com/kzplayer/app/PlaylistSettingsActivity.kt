package com.kzplayer.app

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Sous-menu Parametres : choix de la liste de lecture (serveur actif). Marche sur les 2 themes.
class PlaylistSettingsActivity : BaseActivity() {

    // v393 : signature de la liste actuellement affichee (ids + id de la liste active).
    // Sert a eviter les renderPlaylists() inutiles dans onResume() qui remontent le focus.
    private var renderedSignature: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_playlist_settings)
        findViewById<View>(R.id.backBtn).setOnClickListener { finish() }
        findViewById<TextView>(R.id.licenseTv).text = DeviceIdentity.licenseCode(this)

        renderPlaylists()
        if (Session.playlists.isEmpty()) {
            lifecycleScope.launch {
                try {
                    val res = Api.checkLicense(
                        DeviceIdentity.stableId(this@PlaylistSettingsActivity),
                        DeviceIdentity.licenseCode(this@PlaylistSettingsActivity),
                        Build.MODEL ?: "Android TV", BuildConfig.VERSION_NAME
                    )
                    if (res.ok && res.active) {
                        Session.playlists = LocalPlaylists.merge(res.playlists)
                        Session.expiration = res.expiration
                        if (Session.current == null) Session.current = res.playlists.firstOrNull()
                    }
                } catch (e: Exception) {}
                renderPlaylists()
                refreshAllHealth()
            }
        } else {
            refreshAllHealth()
        }
    }

    // Reverifie chaque liste sequentiellement (evite de perturber les portails avec des appels concurrents)
    // et met a jour le statut en place sans faire sauter le focus.
    private fun refreshAllHealth() {
        val list = Session.playlists.toList()
        if (list.isEmpty()) return
        lifecycleScope.launch {
            for (pl in list) {
                val (status, msg) = withContext(Dispatchers.IO) {
                    try {
                        Api.playlistHealth(pl)
                    } catch (_: Exception) {
                        Pair(PlaylistHealth.DOWN, "Erreur réseau / portail inaccessible")
                    }
                }
                PlaylistHealth.set(this@PlaylistSettingsActivity, pl.id, status, msg)
                updateHealthLabelInPlace(pl.id)
            }
        }
    }

    // v393 : effet de focus DOUX pour les lignes pleine largeur.
    private fun applySoftFocus(v: View) {
        v.isFocusable = true
        v.isClickable = true
        v.setOnFocusChangeListener { view, hasFocus ->
            view.animate()
                .scaleX(if (hasFocus) 1.02f else 1f)
                .scaleY(if (hasFocus) 1.02f else 1f)
                .setDuration(90).start()
            view.translationZ = if (hasFocus) 12f else 0f
        }
    }

    // v393 : signature stable de l etat visible pour eviter les rebuild inutiles.
    private fun computeSignature(): String {
        val cur = Session.current?.id ?: ""
        val ids = Session.playlists.joinToString("|") {
            it.id + ":" + PlaylistHealth.label(this, it.id)
        }
        return "cur=$cur;" + ids
    }

    // Construit la liste cliquable des serveurs. La liste active est marquee d'un point.
    private fun renderPlaylists() {
        val container = findViewById<LinearLayout>(R.id.playlistContainer) ?: return

        val prevFocusTag = (currentFocus?.tag as? String)

        container.removeAllViews()
        container.clipChildren = false
        container.clipToPadding = false
        val d = resources.displayMetrics.density
        val pad = (16 * d).toInt()
        val mb = (10 * d).toInt()

        // v391 : ajout manuel d une liste de lecture depuis l application.
        val addBtn = TextView(this)
        addBtn.text = "+   Ajouter une liste de lecture"
        addBtn.setTextColor(ContextCompat.getColor(this, R.color.text))
        addBtn.textSize = 16f
        addBtn.setPadding(pad, pad, pad, pad)
        addBtn.background = ContextCompat.getDrawable(this, R.drawable.bg_ghost_btn)
        val alp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        alp.bottomMargin = mb
        addBtn.layoutParams = alp
        addBtn.tag = "__add__"
        addBtn.setOnClickListener { startActivity(Intent(this, AddPlaylistActivity::class.java)) }
        container.addView(addBtn)
        applySoftFocus(addBtn)

        if (Session.playlists.isEmpty()) {
            val tv = TextView(this)
            tv.text = "Aucune liste de lecture disponible."
            tv.setTextColor(ContextCompat.getColor(this, R.color.muted))
            tv.textSize = 14f
            container.addView(tv)
            renderedSignature = computeSignature()
            return
        }
        for (pl in Session.playlists) {
            val row = LinearLayout(this)
            row.orientation = LinearLayout.VERTICAL
            row.setPadding(pad, pad, pad, pad)
            row.background = ContextCompat.getDrawable(this, R.drawable.bg_tile)
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            lp.bottomMargin = mb
            row.layoutParams = lp
            row.tag = "pl:" + pl.id

            val name = TextView(this)
            name.text = pl.nom + if (pl.id == Session.current?.id) "   \u25CF" else ""
            name.setTextColor(ContextCompat.getColor(this, R.color.text))
            name.textSize = 17f
            row.addView(name)

            val sub = TextView(this)
            sub.text = pl.type.uppercase()
            sub.setTextColor(ContextCompat.getColor(this, R.color.muted))
            sub.textSize = 12f
            row.addView(sub)

            // v418 : etat de la liste (active / expiree / hors ligne).
            val healthTxt = PlaylistHealth.label(this, pl.id)
            val stTv = TextView(this)
            stTv.tag = "__health__"
            stTv.text = if (healthTxt.isNotBlank()) healthTxt else "Vérification en cours…"
            stTv.setTextColor(colorForStatus(pl.id, healthTxt.isBlank()))
            stTv.textSize = 12f
            row.addView(stTv)

            if (LocalPlaylists.isLocal(pl.id)) {
                val locTv = TextView(this)
                locTv.text = "Ajout\u00e9e depuis l application \u2022 appui long pour supprimer"
                locTv.setTextColor(ContextCompat.getColor(this, R.color.muted))
                locTv.textSize = 11f
                row.addView(locTv)
                row.setOnLongClickListener {
                    LocalPlaylists.remove(this, pl.id)
                    Session.playlists = Session.playlists.filter { it.id != pl.id }
                    if (Session.current?.id == pl.id) Session.current = Session.playlists.firstOrNull()
                    Toast.makeText(this, "Liste supprim\u00e9e", Toast.LENGTH_SHORT).show()
                    renderedSignature = ""
                    renderPlaylists()
                    true
                }
            }
            applySoftFocus(row)

            row.setOnClickListener { selectPlaylist(pl) }
            container.addView(row)
        }

        renderedSignature = computeSignature()

        if (!prevFocusTag.isNullOrBlank()) {
            container.post {
                for (i in 0 until container.childCount) {
                    val v = container.getChildAt(i)
                    if (v.tag == prevFocusTag) { v.requestFocus(); break }
                }
            }
        }
    }

    private fun colorForStatus(playlistId: String, pending: Boolean = false): Int {
        if (pending) return ContextCompat.getColor(this, R.color.muted)
        return when {
            PlaylistHealth.isProblem(this, playlistId) -> 0xFFFF6B6B.toInt()
            PlaylistHealth.status(this, playlistId) == PlaylistHealth.OK -> 0xFF4CD07D.toInt()
            else -> 0xFFFFC107.toInt()
        }
    }

    private fun selectPlaylist(pl: Playlist) {
        if (pl.id == Session.current?.id) {
            Toast.makeText(this, "Liste d\u00e9j\u00e0 active : ${pl.nom}", Toast.LENGTH_SHORT).show()
            return
        }
        Session.current = pl
        SessionCache.save(this)
        Toast.makeText(this, "Liste active : ${pl.nom}", Toast.LENGTH_SHORT).show()
        val cls = ThemePref.homeClass(this)
        startActivity(Intent(this, cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        finish()
    }

    override fun onResume() {
        super.onResume()
        if (renderedSignature != computeSignature()) renderPlaylists()
    }

    private fun updateHealthLabelInPlace(playlistId: String) {
        val container = findViewById<LinearLayout>(R.id.playlistContainer) ?: return
        val tag = "pl:$playlistId"
        for (i in 0 until container.childCount) {
            val v = container.getChildAt(i)
            if (v.tag != tag || v !is LinearLayout) continue
            val healthTxt = PlaylistHealth.label(this, playlistId)
            var healthTv: TextView? = null
            for (j in 0 until v.childCount) {
                val c = v.getChildAt(j)
                if (c is TextView && c.tag == "__health__") { healthTv = c; break }
            }
            if (healthTxt.isBlank()) {
                if (healthTv != null) v.removeView(healthTv)
            } else {
                if (healthTv == null) {
                    healthTv = TextView(this)
                    healthTv.tag = "__health__"
                    healthTv.textSize = 12f
                    val insertAt = if (v.childCount >= 2) 2 else v.childCount
                    v.addView(healthTv, insertAt)
                }
                healthTv.text = healthTxt
                healthTv.setTextColor(colorForStatus(playlistId))
            }
            renderedSignature = computeSignature()
            break
        }
    }
}
