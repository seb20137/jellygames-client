package org.jellygames.tv.lite

import android.app.AlertDialog
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import com.bumptech.glide.Glide
import kotlinx.coroutines.launch
import org.jellygames.core.api.Profile
import org.jellygames.tv.lite.Ui.dp

/**
 * « Qui joue ? » : les personnes qui se sont connectées sur cette TV (chacune garde son compte,
 * son serveur et ses manettes), et un bouton pour connecter une autre personne.
 * Appui long (ou Menu) sur une personne : la retirer de cette TV.
 */
class ProfilesPage(a: MainActivity) : Page(a) {
    private val row = Ui.horizontal(a, 26).apply { gravity = Gravity.CENTER; setPadding(dp(40f), dp(20f), dp(40f), dp(20f)); clipChildren = false; clipToPadding = false }
    private var first: View? = null

    override val view: View = FrameLayout(a).apply {
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.rgb(46, 51, 60), Color.rgb(30, 31, 34), Color.rgb(40, 34, 30)))
        val col = Ui.vertical(a, 18).apply { gravity = Gravity.CENTER_HORIZONTAL; clipChildren = false }
        col.addView(Ui.text(a, "Qui joue ?", Ui.Style.PAGE).apply { setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 38f) })
        col.addView(HorizontalScrollView(a).apply { isHorizontalScrollBarEnabled = false; clipChildren = false; addView(row) })
        col.addView(Ui.text(a, "Appui long sur une personne pour la retirer de cette TV.", Ui.Style.CAPTION, Ui.TERTIARY))
        addView(col, FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP, Gravity.CENTER))
    }

    override fun onAttach() {
        scope.launch { model.profiles.collect { build(it) } }
    }

    private fun build(list: List<Profile>) {
        row.removeAllViews(); first = null
        for (p in list) row.addView(tile(p))
        row.addView(addTile())
        row.post { focusDefault() }
    }

    private fun tile(p: Profile): View {
        val a = activity
        val box = Ui.vertical(a, 10).apply { gravity = Gravity.CENTER_HORIZONTAL; isFocusable = true; isClickable = true; isLongClickable = true }
        val face = FrameLayout(a).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(colorFor(p.userName)) }
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        }
        val initial = Ui.text(a, p.userName.take(1).uppercase(), Ui.Style.PAGE).apply { gravity = Gravity.CENTER; setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 44f) }
        val img = ImageView(a).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        face.addView(initial, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        face.addView(img, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        model.avatarUrl(p)?.let { Glide.with(img).load(it).override(240, 240).centerCrop().into(img) }
        box.addView(face, LinearLayout.LayoutParams(dp(110f), dp(110f)))
        box.addView(Ui.text(a, p.userName, Ui.Style.HEADLINE, lines = 1).apply { gravity = Gravity.CENTER; maxWidth = dp(150f) })
        box.addView(Ui.text(a, p.host, Ui.Style.CAPTION, Ui.TERTIARY, 1).apply { gravity = Gravity.CENTER; maxWidth = dp(150f) })
        val ring = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.TRANSPARENT); setStroke(dp(3f), Color.WHITE) }
        box.setOnFocusChangeListener { _, has ->
            val sc = if (has) 1.1f else 1f
            face.animate().scaleX(sc).scaleY(sc).setDuration(120).start()
            face.foreground = if (has) ring else null
        }
        box.setOnClickListener { model.selectProfile(p) }
        box.setOnLongClickListener { confirmRemove(p); true }
        box.setOnKeyListener { _, code, ev -> if (code == KeyEvent.KEYCODE_MENU && ev.action == KeyEvent.ACTION_UP) { confirmRemove(p); true } else false }
        if (first == null) first = box
        return box
    }

    private fun addTile(): View {
        val a = activity
        val box = Ui.vertical(a, 10).apply { gravity = Gravity.CENTER_HORIZONTAL; isFocusable = true; isClickable = true }
        val face = FrameLayout(a).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Ui.FILL); setStroke(dp(2f), Color.argb(90, 255, 255, 255)) }
        }
        face.addView(Ui.text(a, "+", Ui.Style.PAGE).apply { gravity = Gravity.CENTER; setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 48f) },
            FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        box.addView(face, LinearLayout.LayoutParams(dp(110f), dp(110f)))
        box.addView(Ui.text(a, "Ajouter une personne", Ui.Style.HEADLINE).apply { gravity = Gravity.CENTER; maxWidth = dp(150f) })
        box.addView(Ui.text(a, "Connexion rapide ou mot de passe", Ui.Style.CAPTION, Ui.TERTIARY).apply { gravity = Gravity.CENTER; maxWidth = dp(150f) })
        val ring = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.TRANSPARENT); setStroke(dp(3f), Color.WHITE) }
        box.setOnFocusChangeListener { _, has ->
            val sc = if (has) 1.1f else 1f
            face.animate().scaleX(sc).scaleY(sc).setDuration(120).start()
            face.foreground = if (has) ring else null
        }
        box.setOnClickListener { model.addPerson() }
        if (first == null) first = box
        return box
    }

    private fun confirmRemove(p: Profile) {
        AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Retirer ${p.userName} de cette TV ?")
            .setMessage("Son compte n'est pas supprimé : il faudra seulement se reconnecter. Ses réglages de manette sur cette TV sont oubliés.")
            .setPositiveButton("Retirer") { _, _ -> model.removeProfile(p) }
            .setNegativeButton("Annuler", null)
            .show()
    }

    override fun focusDefault() { first?.requestFocus() }

    override fun onBack() = model.backToLibrary()

    companion object {
        private val COLORS = intArrayOf(0xFF5E5CE6.toInt(), 0xFF0A84FF.toInt(), 0xFF30B0C7.toInt(), 0xFF34C759.toInt(),
            0xFFFF9F0A.toInt(), 0xFFFF375F.toInt(), 0xFFBF5AF2.toInt())
        fun colorFor(name: String) = COLORS[(name.hashCode() and 0x7fffffff) % COLORS.size]
    }
}
