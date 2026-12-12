package org.jellygames.tv.lite

import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlinx.coroutines.launch
import org.jellygames.core.api.Log
import org.jellygames.core.domain.PlayerController
import org.jellygames.core.stream.StreamSettings
import org.jellygames.tv.lite.Ui.dp

/** Réglages : stream de départ, manette, compte, journal. */
class SettingsPage(a: MainActivity) : Page(a) {
    override val showTabs = true
    private val col = Ui.vertical(a, 8).apply { setPadding(dp(40f), dp(10f), dp(40f), dp(40f)) }
    private var first: View? = null

    override val view: View = ScrollView(a).apply { addView(col) }

    override fun onAttach() = build()

    private fun build() {
        val a = activity
        val p = model.prefs
        val d = StreamSettings.LITE
        col.removeAllViews(); first = null
        col.addView(Ui.text(a, "Réglages", Ui.Style.PAGE))

        section("Stream")
        cycle("Résolution", p.resolution(d.resolution), listOf("1280x720", "1920x1080"), { it }) { p.setResolution(it) }
        cycle("Images par seconde", p.fps(d.fps), listOf(30, 60), { "$it" }) { p.setFps(it) }
        cycle("Débit", p.bitrate(d.bitrateKbps), listOf(0, 4000, 6000, 8000, 12000, 20000),
            { if (it == 0) "Automatique" else "${it / 1000} Mbit/s" }) { p.setBitrate(it) }
        note("Appuie pour changer. Réglages de départ : pendant une partie, le menu (Home, Select + Start maintenus, ou Retour sur la télécommande) propose les choix du serveur.")

        val who = model.profile.value
        section("Manettes de ${who?.userName ?: "cette personne"}")
        note("La manette se choisit avant chaque partie (Xbox, PlayStation ou Nintendo) : le serveur donne au jeu les lettres de ta manette. Le choix est retenu pour toi, par modèle de manette.")
        val known = who?.pads.orEmpty()
        val names = org.jellygames.core.domain.Pads.connected().associate { org.jellygames.core.domain.Pads.model(it) to (it.name ?: "Manette") }
        if (known.isEmpty()) note("Aucune manette retenue pour l'instant.")
        known.forEach { (m, t) -> line(names[m] ?: m.substringAfterLast(':').ifEmpty { "Manette" }, org.jellygames.core.stream.SessionControl.padLabel(t)) }
        if (known.isNotEmpty()) col.addView(Ui.button(a, "Oublier mes manettes") {
            model.profile.value?.let { pr -> val upd = pr.copy(pads = emptyMap()); model.prefs.upsertProfile(upd); model.profile.value = upd; model.profiles.value = model.prefs.profiles() }
            build()
        }, LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP))
        val pads = PlayerController.padNames
        note(if (pads.isEmpty()) "Aucune manette branchée." else "Branchées : " + pads.joinToString(", "))

        section("Compte")
        line("Personne", who?.userName ?: (model.userName.value ?: "—"))
        line("Serveur", who?.server ?: p.server)
        val row = Ui.horizontal(a, 12)
        row.addView(Ui.button(a, "Changer de personne") { model.switchProfile() })
        row.addView(Ui.button(a, "Ajouter une personne") { model.addPerson() })
        row.addView(Ui.button(a, "Oublier ${who?.userName ?: "cette personne"}", danger = true) { model.logout() })
        col.addView(row)
        val row2 = Ui.horizontal(a, 12)
        row2.addView(Ui.button(a, "Actualiser") { scope.launch { model.refresh() } })
        row2.addView(Ui.button(a, "Journal de l'app") { showLog() })
        col.addView(row2)
        line("Version", "JellyGames Lite ${BuildConfig.VERSION_NAME}")
    }

    private fun section(t: String) = col.addView(Ui.text(activity, t, Ui.Style.TITLE3).apply { setPadding(0, dp(14f), 0, dp(2f)) })
    private fun note(t: String) = col.addView(Ui.text(activity, t, Ui.Style.CAPTION, Ui.TERTIARY), LinearLayout.LayoutParams(dp(600f), Ui.WRAP))
    private fun line(k: String, v: String) = col.addView(Ui.text(activity, "$k : $v", Ui.Style.BODY, Ui.SECONDARY))

    /** Une ligne « titre : valeur » ; chaque appui passe à la valeur suivante. */
    private fun <T> cycle(title: String, value: T, values: List<T>, label: (T) -> String, set: (T) -> Unit) {
        var cur = value
        lateinit var b: TextView
        b = Ui.button(activity, "$title : ${label(cur)}") {
            val i = values.indexOf(cur)
            cur = values[(i + 1) % values.size]
            set(cur)
            b.text = "$title : ${label(cur)}"
        }
        col.addView(b, LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP))
        if (first == null) first = b
    }

    private fun showLog() {
        val tv = TextView(activity).apply {
            text = Log.recent(); typeface = Typeface.MONOSPACE; textSize = 10f; setTextColor(Color.WHITE)
            setPadding(dp(16f), dp(16f), dp(16f), dp(16f)); isFocusable = true
        }
        AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Journal de l'app")
            .setView(ScrollView(activity).apply { addView(tv); post { fullScroll(View.FOCUS_DOWN) } })
            .setPositiveButton("Fermer", null)
            .show()
    }

    override fun focusDefault() { first?.requestFocus() }
}
