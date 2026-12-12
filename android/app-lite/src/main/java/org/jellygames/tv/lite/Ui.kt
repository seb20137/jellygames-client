package org.jellygames.tv.lite

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import com.bumptech.glide.Glide
import org.jellygames.core.domain.R as DR

/** Petits outils d'interface pour la Lite : Views construites en code, thème sombre plat. */
object Ui {
    const val WHITE = Color.WHITE
    val SECONDARY = Color.argb(191, 255, 255, 255)
    val TERTIARY = Color.argb(128, 255, 255, 255)
    val FILL = Color.argb(36, 255, 255, 255)
    val GREEN = Color.rgb(48, 209, 88)
    val RED = Color.rgb(255, 69, 58)
    val BLUE = Color.rgb(10, 132, 255)
    val GRAY = Color.rgb(99, 99, 102)

    private var regular: Typeface? = null
    private var semibold: Typeface? = null
    private var bold: Typeface? = null

    fun fonts(ctx: Context) {
        if (regular != null) return
        regular = ResourcesCompat.getFont(ctx, DR.font.inter_400)
        semibold = ResourcesCompat.getFont(ctx, DR.font.inter_600)
        bold = ResourcesCompat.getFont(ctx, DR.font.inter_700)
    }

    fun Context.dp(v: Float) = (v * resources.displayMetrics.density + 0.5f).toInt()
    fun View.dp(v: Float) = context.dp(v)
    fun View.dp(v: Int) = context.dp(v.toFloat())

    enum class Style(val sp: Float, val weight: Int) { PAGE(32f, 2), TITLE3(22f, 2), HEADLINE(18f, 1), BODY(15f, 0), CAPTION(12f, 1) }

    fun text(ctx: Context, s: CharSequence = "", style: Style = Style.BODY, color: Int = WHITE, lines: Int = 0): TextView =
        TextView(ctx).apply {
            text = s
            setTextColor(color)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, style.sp)
            typeface = when (style.weight) { 2 -> bold; 1 -> semibold; else -> regular }
            if (lines > 0) { maxLines = lines; ellipsize = TextUtils.TruncateAt.END }
            includeFontPadding = false
        }

    fun pill(color: Int, radius: Float) = GradientDrawable().apply { setColor(color); cornerRadius = radius }

    /** Bouton capsule : translucide, blanc avec texte noir quand il est sélectionné. */
    fun button(ctx: Context, label: String, icon: Int? = null, danger: Boolean = false, onClick: () -> Unit): TextView {
        val t = text(ctx, label, Style.HEADLINE)
        t.gravity = Gravity.CENTER_VERTICAL
        t.isFocusable = true
        t.isClickable = true
        t.setPadding(ctx.dp(16f), ctx.dp(9f), ctx.dp(18f), ctx.dp(9f))
        t.compoundDrawablePadding = ctx.dp(8f)
        val normal = if (danger) RED else WHITE
        val colors = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()), intArrayOf(Color.BLACK, normal))
        t.setTextColor(colors)
        icon?.let {
            val d = ctx.getDrawable(it)!!.mutate()
            d.setBounds(0, 0, ctx.dp(20f), ctx.dp(20f))
            d.setTintList(colors)
            t.setCompoundDrawables(d, null, null, null)
        }
        t.background = android.graphics.drawable.StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), pill(WHITE, ctx.dp(40f).toFloat()))
            addState(intArrayOf(), pill(FILL, ctx.dp(40f).toFloat()))
        }
        t.setOnClickListener { onClick() }
        focusScale(t, 1.04f)
        return t
    }

    /** Sélection : agrandissement + (option) contour blanc, sans ombre ni reflet. */
    fun focusScale(v: View, scale: Float = 1.06f, outline: Drawable? = null) {
        v.setOnFocusChangeListener { view, has ->
            val s = if (has) scale else 1f
            view.animate().scaleX(s).scaleY(s).setDuration(120).start()
            if (outline != null && android.os.Build.VERSION.SDK_INT >= 23) view.foreground = if (has) outline else null
            view.translationZ = if (has) 1f else 0f
        }
    }

    fun outline(ctx: Context, radius: Float) = GradientDrawable().apply {
        setColor(Color.TRANSPARENT); cornerRadius = ctx.dp(radius).toFloat(); setStroke(ctx.dp(2.5f), WHITE)
    }

    fun badge(ctx: Context, label: String, color: Int): TextView = text(ctx, label, Style.CAPTION).apply {
        setPadding(ctx.dp(7f), ctx.dp(2.5f), ctx.dp(7f), ctx.dp(2.5f))
        background = pill(color, ctx.dp(20f).toFloat())
    }

    fun vertical(ctx: Context, spacing: Int = 0) = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        if (spacing > 0) { dividerDrawable = spacer(ctx, spacing); showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE }
    }

    fun horizontal(ctx: Context, spacing: Int = 0) = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        if (spacing > 0) { dividerDrawable = spacer(ctx, spacing); showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE }
    }

    private fun spacer(ctx: Context, dp: Int) = GradientDrawable().apply {
        setColor(Color.TRANSPARENT); setSize(ctx.dp(dp.toFloat()), ctx.dp(dp.toFloat()))
    }

    fun lp(w: Int = ViewGroup.LayoutParams.WRAP_CONTENT, h: Int = ViewGroup.LayoutParams.WRAP_CONTENT) = ViewGroup.MarginLayoutParams(w, h)
    const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    fun frame(ctx: Context) = FrameLayout(ctx)

    /** Image réduite à la taille d'affichage (RGB_565 par défaut, voir LiteApp). */
    fun load(iv: ImageView, url: String?, widthPx: Int, heightPx: Int) {
        if (url == null) { Glide.with(iv).clear(iv); iv.setImageDrawable(null); return }
        Glide.with(iv).load(url).override(widthPx, heightPx).centerCrop().into(iv)
    }

    fun loadFit(iv: ImageView, url: String?, widthPx: Int, heightPx: Int, onFail: () -> Unit = {}) {
        if (url == null) { onFail(); return }
        Glide.with(iv).load(url).override(widthPx, heightPx).fitCenter()
            .listener(object : com.bumptech.glide.request.RequestListener<Drawable> {
                override fun onLoadFailed(e: com.bumptech.glide.load.engine.GlideException?, model: Any?,
                    target: com.bumptech.glide.request.target.Target<Drawable>, isFirstResource: Boolean): Boolean {
                    iv.post(onFail); return false
                }
                override fun onResourceReady(resource: Drawable, model: Any, target: com.bumptech.glide.request.target.Target<Drawable>?,
                    dataSource: com.bumptech.glide.load.DataSource, isFirstResource: Boolean) = false
            })
            .into(iv)
    }

    /** Dégradés fixes du fond : vertical 15 % → 70 % → 95 %, horizontal 65 % → transparent. */
    fun scrim(ctx: Context): View = View(ctx).apply {
        background = android.graphics.drawable.LayerDrawable(arrayOf(
            GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.argb(38, 0, 0, 0), Color.argb(179, 0, 0, 0), Color.argb(242, 0, 0, 0))),
            GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.argb(166, 0, 0, 0), Color.TRANSPARENT, Color.TRANSPARENT)),
        ))
    }
}
