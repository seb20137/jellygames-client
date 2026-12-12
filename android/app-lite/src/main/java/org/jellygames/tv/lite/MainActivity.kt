package org.jellygames.tv.lite

import android.app.Activity
import android.content.ComponentCallbacks2
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.Glide
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import org.jellygames.core.domain.AppModel
import org.jellygames.tv.lite.Ui.dp
import org.jellygames.core.domain.R as DR

/** Une page de la Lite. Ses coroutines vivent le temps de son affichage. */
abstract class Page(val activity: MainActivity) {
    abstract val view: View
    open val showTabs = false
    protected lateinit var scope: CoroutineScope
    private var job: Job? = null
    val model get() = AppModel.instance
    fun dp(v: Float): Int = with(Ui) { activity.dp(v) }

    fun attach() {
        job = Job(activity.lifecycleScope.coroutineContext[Job])
        scope = CoroutineScope(activity.lifecycleScope.coroutineContext + job!!)
        onAttach()
    }

    fun detach() { onDetach(); job?.cancel() }
    open fun onAttach() {}
    open fun onDetach() {}
    /** Retour : true si la page l'a géré. */
    open fun onBack() = false
    open fun focusDefault() { view.requestFocus() }
}

class MainActivity : ComponentActivity() {
    val model get() = AppModel.instance
    private lateinit var root: FrameLayout
    private lateinit var tabBar: LinearLayout
    private lateinit var content: FrameLayout
    private val stack = ArrayDeque<Page>()
    private var tab = "jeux"
    private val tabViews = mutableMapOf<String, TextView>()
    private var shown: Page? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.fonts(this)
        root = FrameLayout(this)
        val column = Ui.vertical(this)
        tabBar = Ui.horizontal(this, 6).apply {
            gravity = Gravity.CENTER
            setPadding(dp(6f), dp(5f), dp(6f), dp(5f))
            background = Ui.pill(Ui.FILL, dp(30f).toFloat())
        }
        val tabWrap = FrameLayout(this).apply {
            setPadding(0, dp(14f), 0, dp(4f))
            addView(tabBar, FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.CENTER_HORIZONTAL))
        }
        content = FrameLayout(this)
        column.addView(tabWrap, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP))
        column.addView(content, LinearLayout.LayoutParams(Ui.MATCH, 0, 1f))
        root.addView(column)
        setContentView(root)
        if (BuildConfig.DEBUG) root.viewTreeObserver.addOnGlobalFocusChangeListener { old, new ->
            org.jellygames.core.api.Log.info("focus : ${old?.javaClass?.simpleName}/${old?.tag} → ${new?.javaClass?.simpleName}/${new?.tag}")
        }

        lifecycleScope.launch {
            combine(model.screen, model.steamAccounts, model.canUseCatalog, model.live) { s, _, _, l -> s to l.size }
                .collect { (s, _) ->
                    when (s) {
                        AppModel.Screen.LOGIN -> if (shown !is LoginPage) showLogin()
                        AppModel.Screen.PROFILES -> if (shown !is ProfilesPage) showProfiles()
                        AppModel.Screen.LIBRARY -> { buildTabs(); if (shown == null || shown is LoginPage || shown is ProfilesPage) showTab("jeux") }
                    }
                }
        }
        lifecycleScope.launch {
            model.openGameRequest.collect { id ->
                val g = model.game(id) ?: return@collect
                model.openGameRequest.value = null
                push(DetailPage(this@MainActivity, g))
            }
        }
        model.handleLink(this, intent?.data)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        model.handleLink(this, intent.data)
    }

    override fun onResume() {
        super.onResume()
        model.watchLive(true)
        if (model.screen.value == AppModel.Screen.LIBRARY) lifecycleScope.launch { model.refresh() }
    }

    override fun onPause() {
        super.onPause()
        model.watchLive(false)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) Glide.get(this).clearMemory()
    }

    // ---------------------------------------------------------------- navigation

    private fun show(p: Page) {
        shown?.let { it.detach(); content.removeView(it.view) }
        shown = p
        content.addView(p.view, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        p.attach()
        tabBar.visibility = if (p.showTabs) View.VISIBLE else View.GONE
        (tabBar.parent as View).visibility = tabBar.visibility
        p.view.post { p.focusDefault() }
    }

    private fun showLogin() {
        stack.clear()
        tab = "jeux"
        show(LoginPage(this))
    }

    private fun showProfiles() {
        stack.clear()
        tab = "jeux"
        show(ProfilesPage(this))
    }

    fun showTab(name: String) {
        stack.clear()
        tab = name
        tabViews.forEach { (k, v) -> v.isSelected = k == name; v.alpha = if (k == name) 1f else 0.75f }
        if (tabViews.isNotEmpty()) buildTabs()
        show(when (name) {
            "live" -> LivePage(this)
            "ajouter" -> AddPage(this)
            "reglages" -> SettingsPage(this)
            else -> HomePage(this)
        })
    }

    fun push(p: Page) {
        shown?.let { if (it.showTabs || stack.isEmpty()) stack.addLast(it) else stack.addLast(it) }
        shown?.let { it.detach(); content.removeView(it.view) }
        shown = null
        show(p)
    }

    fun pop() {
        val prev = stack.removeLastOrNull() ?: return showTab(tab)
        shown?.let { it.detach(); content.removeView(it.view) }
        shown = null
        show(prev)
    }

    private fun buildTabs() {
        val wanted = buildList {
            add(Triple("jeux", "Jeux", DR.drawable.ic_sports_esports))
            add(Triple("live", if (model.live.value.isEmpty()) "En direct" else "En direct · ${model.live.value.size}", DR.drawable.ic_sensors))
            if (model.canAdd) add(Triple("ajouter", "Ajouter", DR.drawable.ic_add_circle))
            add(Triple("reglages", "Réglages", DR.drawable.ic_settings))
        }
        val keys = wanted.map { it.first } + "__who"
        if (keys == tabViews.keys.toList() && tabViews["__who"]?.text == (model.userName.value ?: "Moi")) {
            wanted.forEach { (k, label, _) -> tabViews[k]?.text = label }
            return
        }
        tabBar.removeAllViews(); tabViews.clear()
        for ((k, label, icon) in wanted) {
            val b = Ui.button(this, label, icon) { if (tab != k || stack.isNotEmpty()) showTab(k) }
            b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15f)
            b.setPadding(dp(14f), dp(6f), dp(16f), dp(6f))
            // changer d'onglet en se déplaçant dessus, comme sur tvOS
            b.setOnFocusChangeListener { v, has ->
                v.animate().scaleX(if (has) 1.04f else 1f).scaleY(if (has) 1.04f else 1f).setDuration(120).start()
                if (has && tab != k && shown?.showTabs == true) v.postDelayed({ if (v.isFocused && tab != k) { showTab(k); v.requestFocus() } }, 250)
            }
            tabBar.addView(b)
            tabViews[k] = b
        }
        // la personne connectée : un appui ouvre « Qui joue ? »
        val who = Ui.button(this, model.userName.value ?: "Moi", DR.drawable.ic_group) { model.switchProfile() }
        who.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15f)
        who.setPadding(dp(14f), dp(6f), dp(16f), dp(6f))
        who.alpha = 0.75f
        tabBar.addView(who)
        tabViews["__who"] = who
        tabViews[tab]?.alpha = 1f
    }

    fun focusTabs() { tabViews[tab]?.requestFocus() }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val p = shown
        if (p != null && p.onBack()) return
        if (stack.isNotEmpty()) return pop()
        if (p != null && p.showTabs && tab != "jeux") return showTab("jeux")
        @Suppress("DEPRECATION") super.onBackPressed()
    }

    override fun dispatchKeyEvent(e0: KeyEvent): Boolean {
        // manette Nintendo par position : A (à droite) valide, B (en bas) revient
        val event = org.jellygames.core.domain.Pads.translate(e0, model.lastPadType)
        // Échap d'un clavier = Retour
        if (event.keyCode == KeyEvent.KEYCODE_ESCAPE) {
            if (event.action == KeyEvent.ACTION_UP) @Suppress("DEPRECATION") onBackPressed()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    companion object {
        fun icon(a: Activity, res: Int, sizeDp: Float = 22f): ImageView = ImageView(a).apply {
            setImageResource(res)
            layoutParams = LinearLayout.LayoutParams(a.dp(sizeDp), a.dp(sizeDp))
        }
    }
}
