package com.kzplayer.app

import android.os.Bundle
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

class PlaylistActivity : BaseActivity() {
    private fun deviceCode(): String = DeviceIdentity.licenseCode(this)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_playlist)
        findViewById<TextView>(R.id.backBtn).setOnClickListener { finish() }
        findViewById<TextView>(R.id.licenseCodeTv).text = "Licence : ${deviceCode()}"
        val container = findViewById<LinearLayout>(R.id.listContainer)
        val d = resources.displayMetrics.density
        val pad = (16 * d).toInt()
        val mb = (12 * d).toInt()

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
        addBtn.isClickable = true
        addBtn.isFocusable = true
        addBtn.setOnClickListener {
            startActivity(android.content.Intent(this, AddPlaylistActivity::class.java))
        }
        container.addView(addBtn)
        FocusFx.apply(addBtn)

        val statusViews = HashMap<String, TextView>()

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
            row.isClickable = true
            row.isFocusable = true

            val name = TextView(this)
            name.text = pl.nom + if (pl === Session.current) "   ●" else ""
            name.setTextColor(ContextCompat.getColor(this, R.color.text))
            name.textSize = 17f
            row.addView(name)

            val sub = TextView(this)
            sub.text = pl.type.uppercase()
            sub.setTextColor(ContextCompat.getColor(this, R.color.muted))
            sub.textSize = 12f
            row.addView(sub)

            val stTv = TextView(this)
            val healthTxt = PlaylistHealth.label(this, pl.id)
            stTv.text = if (healthTxt.isNotBlank()) healthTxt else "Vérification en cours…"
            stTv.setTextColor(
                when {
                    healthTxt.isBlank() -> ContextCompat.getColor(this, R.color.muted)
                    PlaylistHealth.isProblem(this, pl.id) -> 0xFFFF6B6B.toInt()
                    PlaylistHealth.status(this, pl.id) == PlaylistHealth.OK -> 0xFF4CD07D.toInt()
                    else -> 0xFFFFC107.toInt()
                }
            )
            stTv.textSize = 12f
            row.addView(stTv)
            statusViews[pl.id] = stTv

            FocusFx.apply(row)

            row.setOnClickListener {
                Session.current = pl
                SessionCache.save(this)
                finish()
            }
            container.addView(row)
        }

        for (pl in Session.playlists.toList()) {
            lifecycleScope.launch {
                fun updateLabel() {
                    val tv = statusViews[pl.id] ?: return
                    tv.text = PlaylistHealth.label(this@PlaylistActivity, pl.id)
                    tv.setTextColor(
                        when {
                            PlaylistHealth.isProblem(this@PlaylistActivity, pl.id) -> 0xFFFF6B6B.toInt()
                            PlaylistHealth.status(this@PlaylistActivity, pl.id) == PlaylistHealth.OK -> 0xFF4CD07D.toInt()
                            else -> 0xFFFFC107.toInt()
                        }
                    )
                }
                val (status, msg) = CategoryMonitor.track(lifecycleScope, this@PlaylistActivity, pl, {
                    updateLabel()
                }) {
                    withContext(Dispatchers.IO) {
                        try {
                            withTimeoutOrNull(10000L) { Api.playlistHealth(pl) }
                                ?: Pair(PlaylistHealth.DOWN, "Portail injoignable (délai dépassé)")
                        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                        catch (_: Exception) { Pair(PlaylistHealth.DOWN, "Erreur réseau / portail inaccessible") }
                    }
                }
                CategorySync.reportStatus(this@PlaylistActivity, pl, status, msg)
                updateLabel()
            }
        }
    }
}
