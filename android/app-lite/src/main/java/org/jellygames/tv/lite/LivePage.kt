package org.jellygames.tv.lite

import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.launch
import org.jellygames.tv.lite.Ui.dp

/** « En direct » : les parties des autres, pour les rejoindre comme joueur ou les regarder. */
class LivePage(a: MainActivity) : Page(a) {
    override val showTabs = true
    private val adapter = PosterAdapter(250f)
    private val empty = Ui.vertical(a, 8).apply {
        setPadding(dp(25f), dp(20f), dp(25f), dp(20f))
        background = Ui.pill(Ui.FILL, dp(16f).toFloat())
        addView(Ui.text(a, "Personne ne joue en ce moment.", Ui.Style.TITLE3))
        addView(Ui.text(a, "Les parties de tes amis apparaissent ici : tu pourras les rejoindre avec ta manette ou les regarder.",
            Ui.Style.BODY, Ui.SECONDARY))
    }
    private val grid = RecyclerView(a).apply {
        layoutManager = GridLayoutManager(a, 3)
        this.adapter = this@LivePage.adapter
        clipChildren = false; clipToPadding = false
        setPadding(0, dp(10f), 0, dp(30f))
        itemAnimator = null
        addItemDecoration(object : RecyclerView.ItemDecoration() {
            override fun getItemOffsets(o: android.graphics.Rect, v: View, p: RecyclerView, s: RecyclerView.State) {
                o.bottom = dp(18f)
            }
        })
    }

    override val view: View = FrameLayout(a).apply {
        val col = Ui.vertical(a, 14)
        col.setPadding(dp(40f), dp(10f), dp(40f), 0)
        col.addView(Ui.text(a, "En direct", Ui.Style.PAGE))
        col.addView(empty)
        col.addView(grid, LinearLayout.LayoutParams(Ui.MATCH, 0, 1f))
        addView(col)
    }

    override fun onAttach() {
        scope.launch { model.refreshLive() }
        scope.launch {
            model.live.collect { list ->
                empty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
                adapter.items = list.map { l -> livePoster(model, l, l.subtitle) { openLive(activity, l) } }
            }
        }
    }

    override fun focusDefault() {
        grid.post { grid.getChildAt(0)?.requestFocus() ?: activity.focusTabs() }
    }
}
