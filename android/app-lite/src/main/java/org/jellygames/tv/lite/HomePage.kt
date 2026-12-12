package org.jellygames.tv.lite

import android.app.AlertDialog
import android.graphics.Color
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import org.jellygames.core.api.Game
import org.jellygames.core.api.LiveGame
import org.jellygames.core.domain.AppModel
import org.jellygames.tv.lite.Ui.dp
import org.jellygames.core.domain.R as DR

/** Une affiche des rayons : image 16:9, badge, titre et sous-titre dessous. */
data class PosterItem(
    val key: String,
    val title: String,
    val image: String?,
    val subtitle: String? = null,
    val badge: String? = null,
    val badgeColor: Int = Ui.GRAY,
    val off: Boolean = false,
    val onClick: () -> Unit,
)

fun gamePoster(model: AppModel, g: Game, onClick: () -> Unit): PosterItem {
    val running = model.isRunning(g)
    val i = g.install
    val (badge, color) = when {
        running -> "En cours" to Ui.GREEN
        i != null -> (if (i.error == true) "Erreur" else "Installation") to (if (i.error == true) Ui.RED else Ui.BLUE)
        !g.isReady -> "Bientôt" to Ui.GRAY
        g.unavailable != null -> "Indisponible" to Ui.GRAY
        else -> null to Ui.GRAY
    }
    return PosterItem("g:" + g.id, g.name, model.client.posterUrl(g), i?.text, badge, color,
        off = !running && !g.playable, onClick = onClick)
}

fun livePoster(model: AppModel, l: LiveGame, subtitle: String? = null, onClick: () -> Unit): PosterItem {
    val g = model.game(l.recompId)
    return PosterItem("live:" + l.id, "${l.userName ?: "?"} joue à ${l.recompName ?: g?.name ?: "un jeu"}",
        g?.let { model.client.posterUrl(it) }, subtitle,
        if (l.isFull) "Complet" else "● EN DIRECT", if (l.isFull) Ui.GRAY else Ui.RED, l.isFull, onClick)
}

/** Choix « Rejoindre comme joueur N » / « Regarder seulement » pour une partie en direct. */
fun openLive(a: MainActivity, l: LiveGame) {
    if (l.isFull) return
    val model = AppModel.instance
    val pad = l.freePad ?: return model.join(a, l, "watch")
    AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
        .setTitle("${l.userName ?: "?"} joue à ${l.recompName ?: "un jeu"}")
        .setItems(arrayOf("🎮 Rejoindre comme joueur ${pad + 1}", "👀 Regarder seulement")) { _, which ->
            model.join(a, l, if (which == 0) "play" else "watch")
        }
        .setNegativeButton("Annuler", null)
        .show()
}

class PosterAdapter(private val widthDp: Float = 220f) : RecyclerView.Adapter<PosterAdapter.VH>() {
    var items: List<PosterItem> = emptyList()
        set(v) { field = v; notifyDataSetChanged() }

    class VH(val root: LinearLayout, val frame: FrameLayout, val image: ImageView, val fallback: android.widget.TextView,
             val dim: View, val badge: android.widget.TextView, val title: android.widget.TextView,
             val sub: android.widget.TextView) : RecyclerView.ViewHolder(root)

    override fun getItemCount() = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val c = parent.context
        val w = c.run { with(Ui) { dp(widthDp) } }
        val h = w * 9 / 16
        val root = Ui.vertical(c).apply { isFocusable = true; isClickable = true; clipChildren = false }
        val frame = FrameLayout(c).apply {
            background = Ui.pill(Ui.FILL, dp(9f).toFloat())
            clipToOutline = true
        }
        val image = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        val fallback = Ui.text(c, "", Ui.Style.HEADLINE).apply { gravity = Gravity.CENTER; setPadding(dp(8f), 0, dp(8f), 0) }
        val dim = View(c).apply { setBackgroundColor(Color.argb(115, 0, 0, 0)) }
        val badge = Ui.badge(c, "", Ui.GRAY)
        frame.addView(fallback, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        frame.addView(image, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        frame.addView(dim, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        frame.addView(badge, FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP).apply { setMargins(c.dp(6f), c.dp(6f), 0, 0) })
        root.addView(frame, LinearLayout.LayoutParams(w, h))
        val title = Ui.text(c, "", Ui.Style.BODY, Color.argb(217, 255, 255, 255), 1)
        val sub = Ui.text(c, "", Ui.Style.CAPTION, Ui.TERTIARY, 1)
        root.addView(title, LinearLayout.LayoutParams(w, Ui.WRAP).apply { topMargin = c.dp(7f) })
        root.addView(sub, LinearLayout.LayoutParams(w, Ui.WRAP).apply { topMargin = c.dp(1f) })
        frame.outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        val outline = Ui.outline(c, 9f)
        root.setOnFocusChangeListener { _, has ->
            val s = if (has) 1.06f else 1f
            frame.animate().scaleX(s).scaleY(s).setDuration(120).start()
            frame.foreground = if (has) outline else null
        }
        return VH(root, frame, image, fallback, dim, badge, title, sub)
    }

    override fun onBindViewHolder(h: VH, pos: Int) {
        val it = items[pos]
        val w = h.frame.layoutParams.width
        // affiches à 320 px de large au plus
        val pw = minOf(320, w)
        Ui.load(h.image, it.image, pw, pw * 9 / 16)
        h.fallback.text = if (it.image == null) it.title else ""
        h.dim.visibility = if (it.off) View.VISIBLE else View.GONE
        h.badge.visibility = if (it.badge != null) View.VISIBLE else View.GONE
        h.badge.text = it.badge
        (h.badge.background as? android.graphics.drawable.GradientDrawable)?.setColor(it.badgeColor)
        h.title.text = it.title
        h.sub.text = it.subtitle ?: ""
        h.sub.visibility = if (it.subtitle.isNullOrEmpty()) View.GONE else View.VISIBLE
        h.root.tag = it.key
        h.root.setOnClickListener { _ -> it.onClick() }
    }
}

/** Onglet « Jeux » : une grande carte à la une, puis Reprendre, En direct et un rayon par console. */
class HomePage(a: MainActivity) : Page(a) {
    override val showTabs = true
    private val bg = ImageView(a).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val list = Ui.vertical(a, 14).apply { setPadding(dp(40f), dp(8f), dp(40f), dp(40f)); clipChildren = false; clipToPadding = false }
    private val scroll = ScrollView(a).apply { isFillViewport = true; clipChildren = false; isFocusable = false; addView(list) }
    private var featuredCard: View? = null
    private var initialFocusDone = false
    private var bgUrl: String? = null

    override val view: View = FrameLayout(a).apply {
        addView(bg, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        addView(Ui.scrim(a), FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        addView(scroll, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
    }

    override fun onAttach() {
        scope.launch {
            combine(model.games, model.currentSession, model.live, model.featured, model.error) { _, _, _, _, _ -> }
                .collect { rebuild() }
        }
    }

    override fun focusDefault() { if (featuredCard?.requestFocus() == true) initialFocusDone = true }

    private fun rebuild() {
        // à l'ouverture : la sélection sur la carte à la une (une fois), pas sur la barre d'onglets
        val hadFocus = list.findFocus() != null || !initialFocusDone
        val focusedKey = (list.findFocus()?.tag as? String)
        list.removeAllViews()
        val a = activity
        val feat = model.featured.value.firstOrNull()
        featuredCard = feat?.let { featuredCard(it) }?.also {
            list.addView(it, LinearLayout.LayoutParams(Ui.MATCH, dp(250f)).apply { bottomMargin = dp(6f) })
        }
        // fond fixe : l'image du jeu à la une, réduite (480p)
        val url = feat?.let { model.client.backdropUrl(it) }
        if (url != bgUrl) { bgUrl = url; Ui.load(bg, url, 854, 480) }

        if (model.games.value.isEmpty() && !model.loading.value) {
            list.addView(Ui.text(a, model.error.value ?: if (model.loadedOnce.value) "Aucun jeu disponible." else "Chargement…",
                Ui.Style.TITLE3, Ui.SECONDARY))
        }
        model.currentSession.value?.let { s ->
            val g = model.game(s.recompId)
            row("Reprendre", listOf(PosterItem("resume", s.recompName ?: g?.name ?: "Partie en cours",
                g?.let { model.client.posterUrl(it) }, "Reprendre la partie", "En cours", Ui.GREEN) { model.resumeCurrent(a) }))
        }
        if (model.live.value.isNotEmpty()) row("En direct", model.live.value.map { l -> livePoster(model, l) { openLive(a, l) } })
        for ((group, games) in model.groupedGames) {
            row(group, games.map { g -> gamePoster(model, g) { a.push(DetailPage(a, g)) } })
        }
        if (hadFocus) list.post {
            val target = focusedKey?.let { list.findViewWithTag<View>(it) } ?: featuredCard
            if (target?.requestFocus() == true && target === featuredCard) initialFocusDone = true
        }
    }

    private fun featuredCard(g: Game): View {
        val a = activity
        val running = model.isRunning(g)
        val card = FrameLayout(a).apply {
            isFocusable = true; isClickable = true
            background = Ui.pill(Color.BLACK, dp(18f).toFloat())
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            tag = "featured"
        }
        val img = ImageView(a).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        card.addView(img, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        Ui.load(img, model.client.backdropUrl(g), 854, 290)
        card.addView(View(a).apply {
            background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.BL_TR,
                intArrayOf(Color.argb(191, 0, 0, 0), Color.argb(38, 0, 0, 0), Color.TRANSPARENT))
        }, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        val col = Ui.vertical(a, 12)
        val logo = ImageView(a).apply { adjustViewBounds = true; scaleType = ImageView.ScaleType.FIT_START }
        val title = Ui.text(a, g.name, Ui.Style.PAGE, lines = 2).apply { visibility = View.GONE }
        col.addView(logo, LinearLayout.LayoutParams(dp(280f), dp(100f)))
        col.addView(title)
        Ui.loadFit(logo, model.client.artUrl(g, "logo"), 560, 200) { logo.visibility = View.GONE; title.visibility = View.VISIBLE }
        val play = Ui.text(a, if (running) "Reprendre" else "Jouer", Ui.Style.HEADLINE).apply {
            setPadding(dp(13f), dp(6f), dp(15f), dp(6f))
            background = Ui.pill(Color.argb(56, 255, 255, 255), dp(30f).toFloat())
            compoundDrawablePadding = dp(6f)
            setCompoundDrawablesRelativeWithIntrinsicBounds(a.getDrawable(DR.drawable.ic_play_arrow)!!.mutate().apply {
                setBounds(0, 0, dp(20f), dp(20f)); setTint(Color.WHITE)
            }, null, null, null)
        }
        col.addView(play, LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP))
        card.addView(col, FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.BOTTOM or Gravity.START).apply { setMargins(dp(25f), 0, 0, dp(22f)) })
        if (running) card.addView(Ui.badge(a, "En cours", Ui.GREEN), FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP).apply { setMargins(dp(15f), dp(15f), 0, 0) })
        val outline = Ui.outline(a, 18f)
        card.setOnFocusChangeListener { v, has ->
            val s = if (has) 1.03f else 1f
            v.animate().scaleX(s).scaleY(s).setDuration(120).start()
            v.foreground = if (has) outline else null
            play.background = Ui.pill(if (has) Color.WHITE else Color.argb(56, 255, 255, 255), dp(30f).toFloat())
            play.setTextColor(if (has) Color.BLACK else Color.WHITE)
            play.compoundDrawablesRelative[0]?.setTint(if (has) Color.BLACK else Color.WHITE)
        }
        card.setOnClickListener { if (running) model.resumeCurrent(a) else a.push(DetailPage(a, g)) }
        // flèche haut depuis la carte : la barre d'onglets
        card.setOnKeyListener { _, code, ev ->
            if (code == KeyEvent.KEYCODE_DPAD_UP && ev.action == KeyEvent.ACTION_DOWN) { a.focusTabs(); true } else false
        }
        return card
    }

    private fun row(title: String, items: List<PosterItem>) {
        val a = activity
        val box = Ui.vertical(a, 3).apply { clipChildren = false }
        box.addView(Ui.text(a, title, Ui.Style.TITLE3, Color.argb(230, 255, 255, 255)))
        val rv = RecyclerView(a).apply {
            layoutManager = LinearLayoutManager(a, LinearLayoutManager.HORIZONTAL, false)
            adapter = PosterAdapter().also { it.items = items }
            clipChildren = false; clipToPadding = false
            setPadding(0, dp(10f), 0, dp(6f))
            itemAnimator = null
            addItemDecoration(object : RecyclerView.ItemDecoration() {
                override fun getItemOffsets(o: android.graphics.Rect, v: View, p: RecyclerView, s: RecyclerView.State) {
                    if (p.getChildAdapterPosition(v) > 0) o.left = dp(22f)
                }
            })
        }
        box.addView(rv, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP))
        list.addView(box, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP))
    }
}
