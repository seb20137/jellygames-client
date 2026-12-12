package org.jellygames.tv.lite

import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import kotlinx.coroutines.launch
import org.jellygames.core.domain.RomImport
import org.jellygames.tv.lite.Ui.dp

/** Lite : « Ajouter » = ROM envoyées depuis le téléphone par QR code. */
class AddPage(a: MainActivity) : Page(a) {
    override val showTabs = true
    private val rom = RomImport(model)
    private val address = Ui.text(a, "", Ui.Style.BODY, Ui.SECONDARY).apply { typeface = android.graphics.Typeface.MONOSPACE }
    private val error = Ui.text(a, "", Ui.Style.BODY, Ui.RED)
    private val lock = Ui.text(a, "", Ui.Style.CAPTION, Ui.SECONDARY)
    private val items = Ui.vertical(a, 8)
    private val qr = ImageView(a).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
    private val done = Ui.button(a, "Actualiser la bibliothèque") { scope.launch { model.refresh() } }
    /** Steam en mode Big Picture, sans lancer de jeu (bibliothèque, installations, paramètres). */
    private val steam = Ui.button(a, "🎮 Steam") { openSteam() }.apply { visibility = View.GONE }

    private fun openSteam() {
        val accs = model.steamAccounts.value?.accounts.orEmpty().filter { it.loggedIn == true }
        if (accs.size == 1) return model.openSetup(activity, "/Games/Steam/Accounts/${accs[0].id}/Open", "Steam")
        android.app.AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Quel Steam ouvrir ?")
            .setItems(accs.map { (if (it.server == true) "🖥 " else "👤 ") + (if (it.mine == true) "Mon Steam" else (it.name ?: "Steam")) }.toTypedArray()) { _, i ->
                model.openSetup(activity, "/Games/Steam/Accounts/${accs[i].id}/Open", "Steam")
            }
            .setNegativeButton("Annuler", null).show()
    }

    override val view: View = FrameLayout(a).apply {
        val row = Ui.horizontal(a, 40)
        val col = Ui.vertical(a, 12)
        col.addView(Ui.text(a, "Importer des jeux rétro", Ui.Style.PAGE))
        col.addView(Ui.text(a, "Scanne le code avec ton téléphone, puis choisis tes ROM : elles partent directement à ton serveur. " +
            "JellyGames reconnaît la console, l'installe si besoin et ajoute le jeu à la bibliothèque.", Ui.Style.BODY, Ui.SECONDARY))
        col.addView(lock)
        col.addView(address)
        col.addView(error)
        col.addView(items)
        col.addView(Ui.text(a, RomImport.CONSOLES, Ui.Style.CAPTION, Ui.TERTIARY))
        val btns = Ui.horizontal(a, 12)
        btns.addView(done)
        btns.addView(steam)
        col.addView(btns)
        row.addView(col, LinearLayout.LayoutParams(dp(470f), Ui.WRAP))
        val qrBox = FrameLayout(a).apply {
            background = Ui.pill(Color.WHITE, dp(15f).toFloat())
            setPadding(dp(13f), dp(13f), dp(13f), dp(13f))
            addView(qr, FrameLayout.LayoutParams(dp(210f), dp(210f)))
        }
        val right = Ui.vertical(a, 10).apply { gravity = Gravity.CENTER_HORIZONTAL }
        right.addView(qrBox)
        right.addView(Ui.text(a, "Garde cet écran ouvert pendant l'envoi.", Ui.Style.CAPTION, Ui.SECONDARY))
        row.addView(right)
        addView(row, FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP).apply { setMargins(dp(40f), dp(20f), dp(40f), 0) })
    }

    override fun onAttach() {
        rom.start()
        scope.launch { model.steamAccounts.collect { sa -> steam.visibility = if (sa?.accounts.orEmpty().any { it.loggedIn == true }) View.VISIBLE else View.GONE } }
        scope.launch {
            rom.address.collect { a ->
                address.text = a?.let { it.substringBefore("/Games/Drop/") + "/…" } ?: ""
                lock.visibility = if (a == null) View.GONE else View.VISIBLE
                qr.setImageDrawable(a?.let { BitmapDrawable(activity.resources, RomImport.qr(it)).apply { paint.isFilterBitmap = false } })
            }
        }
        scope.launch {
            rom.secure.collect { sec ->
                lock.text = if (sec) "🔒 Lien chiffré, valable 15 min, réservé à ton compte. Il s'arrête quand tu quittes cet écran."
                else "⚠ Ton serveur est en http : le lien n'est pas chiffré. Utilise son adresse https si tu en as une."
                lock.setTextColor(if (sec) Ui.SECONDARY else Ui.RED)
            }
        }
        scope.launch { rom.error.collect { error.text = it ?: ""; error.visibility = if (it == null) View.GONE else View.VISIBLE } }
        scope.launch {
            rom.items.collect { list ->
                items.removeAllViews()
                for (it in list.take(4)) {
                    val box = Ui.vertical(activity, 3).apply {
                        setPadding(dp(12f), dp(9f), dp(12f), dp(9f))
                        background = Ui.pill(Ui.FILL, dp(12f).toFloat())
                    }
                    box.addView(Ui.text(activity, it.name, Ui.Style.HEADLINE, lines = 1))
                    box.addView(Ui.text(activity, it.state + (it.progress?.let { p -> " ${(p * 100).toInt()} %" } ?: ""), Ui.Style.BODY,
                        if (it.failed) Ui.RED else if (it.done) Ui.GREEN else Ui.SECONDARY))
                    items.addView(box)
                }
            }
        }
    }

    override fun onDetach() = rom.dispose()

    override fun focusDefault() { done.requestFocus() }
}
