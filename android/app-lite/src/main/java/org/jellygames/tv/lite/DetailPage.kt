package org.jellygames.tv.lite

import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import org.jellygames.core.api.Game
import org.jellygames.tv.lite.Ui.dp
import org.jellygames.core.domain.R as DR

/** Page d'un jeu : fond, logo, infos, description, Jouer / Reprendre / Indisponible / Arrêter. */
class DetailPage(a: MainActivity, private val initial: Game) : Page(a) {
    private val bg = ImageView(a).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val logo = ImageView(a).apply { adjustViewBounds = true; scaleType = ImageView.ScaleType.FIT_START }
    private val title = Ui.text(a, initial.name, Ui.Style.PAGE, lines = 2).apply { visibility = View.GONE }
    private val info = Ui.text(a, "", Ui.Style.HEADLINE, Ui.SECONDARY)
    private val desc = Ui.text(a, "", Ui.Style.BODY, Color.argb(230, 255, 255, 255), 5)
    private val origin = Ui.text(a, "", Ui.Style.BODY, Color.argb(140, 255, 255, 255))
    private val buttons = Ui.horizontal(a, 15)
    private val reason = Ui.text(a, "", Ui.Style.BODY, Color.argb(179, 255, 255, 255))
    private var stopping = false

    override val view: View = FrameLayout(a).apply {
        addView(bg, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        addView(View(a).apply {
            background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.BL_TR,
                intArrayOf(Color.argb(242, 0, 0, 0), Color.argb(140, 0, 0, 0), Color.TRANSPARENT))
        }, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        val col = Ui.vertical(a, 12)
        col.addView(logo, LinearLayout.LayoutParams(dp(350f), dp(130f)))
        col.addView(title)
        col.addView(info)
        col.addView(desc, LinearLayout.LayoutParams(dp(550f), Ui.WRAP))
        col.addView(origin)
        col.addView(buttons, LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP).apply { topMargin = dp(6f) })
        col.addView(reason)
        addView(col, FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.BOTTOM or Gravity.START).apply { setMargins(dp(40f), 0, dp(40f), dp(40f)) })
    }

    private val g: Game get() = model.game(initial.id) ?: initial

    override fun onAttach() {
        Ui.load(bg, model.client.backdropUrl(g), 854, 480)
        Ui.loadFit(logo, model.client.artUrl(g, "logo"), 700, 260) { logo.visibility = View.GONE; title.visibility = View.VISIBLE }
        scope.launch { model.client.prepare(g) }      // le serveur prépare à l'avance (VM, cache)
        scope.launch { combine(model.games, model.currentSession) { _, _ -> }.collect { bind() } }
    }

    private fun bind() {
        val a = activity
        val g = g
        val running = model.isRunning(g)
        info.text = g.infoLine
        desc.text = g.description ?: ""
        desc.visibility = if (g.description.isNullOrEmpty()) View.GONE else View.VISIBLE
        origin.text = g.origin ?: ""
        origin.visibility = if (g.origin == null) View.GONE else View.VISIBLE
        val hadFocus = buttons.findFocus() != null
        buttons.removeAllViews()
        val i = g.install
        val primary = when {
            running -> Ui.button(a, "Reprendre", DR.drawable.ic_play_arrow) { model.resumeCurrent(a) }
            i != null -> Ui.button(a, i.text, DR.drawable.ic_download) {}
            !g.isReady -> Ui.button(a, "Pas encore prêt", DR.drawable.ic_hourglass_top) {}
            g.unavailable != null -> Ui.button(a, "Indisponible", DR.drawable.ic_block) {}
            else -> Ui.button(a, "Jouer", DR.drawable.ic_play_arrow) { model.play(a, g) }
        }
        buttons.addView(primary)
        if (running) buttons.addView(Ui.button(a, if (stopping) "Arrêt…" else "Arrêter la partie", DR.drawable.ic_stop, danger = true) {
            if (stopping) return@button
            stopping = true
            scope.launch { model.stopSession(); stopping = false; bind() }
        })
        reason.text = when {
            running -> ""
            g.unavailable != null -> g.unavailable
            !g.isReady && i == null -> "Un administrateur doit encore le configurer."
            else -> ""
        }
        reason.visibility = if (reason.text.isNullOrEmpty()) View.GONE else View.VISIBLE
        if (hadFocus || buttons.rootView.findFocus() == null) primary.requestFocus()
    }

    override fun focusDefault() { buttons.getChildAt(0)?.requestFocus() }
}
