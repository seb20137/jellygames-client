package org.jellygames.tv.lite

import android.graphics.Color
import android.graphics.Typeface
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jellygames.core.api.ApiException
import org.jellygames.core.api.readable
import org.jellygames.core.domain.discoverServers
import org.jellygames.tv.lite.Ui.dp

/** Connexion : adresse du serveur, Connexion rapide (code à valider sur le téléphone) ou mot de passe. */
class LoginPage(a: MainActivity) : Page(a) {
    private val server: EditText = field("Serveur (ex. http://192.168.1.10:8096 ou https://jellyfin.exemple.fr)", InputType.TYPE_TEXT_VARIATION_URI)
    private val user: EditText = field("Nom d'utilisateur", InputType.TYPE_TEXT_VARIATION_PERSON_NAME)
    private val pass: EditText = field("Mot de passe", InputType.TYPE_TEXT_VARIATION_PASSWORD)
    private val message = Ui.text(a, "", Ui.Style.HEADLINE, Ui.RED)
    private val found = Ui.horizontal(a, 10)
    private val quickCode = Ui.text(a, "", Ui.Style.PAGE).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 52f); typeface = Typeface.MONOSPACE; letterSpacing = 0.2f
    }
    private val quickPanel = Ui.vertical(a, 12).apply {
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(25f), dp(25f), dp(25f), dp(25f))
        background = Ui.pill(Color.argb(46, 255, 255, 255), dp(16f).toFloat())
        visibility = View.GONE
    }
    private lateinit var loginBtn: View
    private var quickJob: Job? = null
    private var busy = false

    override val view: View = FrameLayout(a).apply {
        background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.rgb(46, 51, 60), Color.rgb(30, 31, 34), Color.rgb(40, 34, 30)))
        val row = Ui.horizontal(a, 40)
        val form = Ui.vertical(a, 14)
        form.addView(Ui.text(a, "JellyGames", Ui.Style.PAGE).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 38f) })
        form.addView(Ui.text(a, "Connecte-toi à ton serveur Jellyfin.", Ui.Style.TITLE3, Ui.SECONDARY).apply { typeface = Ui.text(a).typeface })
        form.addView(found)
        for (f in listOf(server, user, pass)) form.addView(f, LinearLayout.LayoutParams(dp(470f), Ui.WRAP))
        val buttons = Ui.horizontal(a, 14)
        loginBtn = Ui.button(a, "Se connecter") { login() }
        buttons.addView(loginBtn)
        buttons.addView(Ui.button(a, "Connexion rapide") { startQuickConnect() })
        form.addView(buttons)
        form.addView(message)
        row.addView(form)
        quickPanel.addView(Ui.text(a, "Connexion rapide", Ui.Style.TITLE3))
        quickPanel.addView(quickCode)
        quickPanel.addView(Ui.text(a, "Dans Jellyfin sur ton téléphone : Profil › Connexion rapide, puis saisis ce code.",
            Ui.Style.BODY, Ui.SECONDARY).apply { gravity = Gravity.CENTER; maxWidth = dp(300f) })
        quickPanel.addView(Ui.button(a, "Annuler") { cancelQuick() }, LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP))
        row.addView(quickPanel, LinearLayout.LayoutParams(dp(320f), Ui.WRAP))
        addView(row, FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.CENTER))
    }

    private fun imm() = activity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager

    private fun hasPhysicalKeyboard(): Boolean {
        val c = activity.resources.configuration
        return c.keyboard == android.content.res.Configuration.KEYBOARD_QWERTY &&
            c.hardKeyboardHidden != android.content.res.Configuration.HARDKEYBOARDHIDDEN_YES
    }

    /** Entrée dans un champ : le suivant, puis « Se connecter ». */
    private fun next(f: EditText) {
        when (f) {
            server -> user.requestFocus()
            user -> pass.requestFocus()
            else -> { imm().hideSoftInputFromWindow(f.windowToken, 0); loginBtn.requestFocus(); login() }
        }
    }

    private fun field(hint: String, variation: Int): EditText = EditText(activity).apply {
        this.hint = hint
        setHintTextColor(android.content.res.ColorStateList(arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()),
            intArrayOf(Color.argb(115, 0, 0, 0), Ui.TERTIARY)))
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or variation
        typeface = Ui.text(context).typeface
        // sur TV, le clavier s'ouvre au clic (OK), pas en passant sur le champ
        if (android.os.Build.VERSION.SDK_INT >= 21) showSoftInputOnFocus = false
        // OK ouvre le clavier de la TV, sauf si un vrai clavier est branché
        setOnClickListener { if (!hasPhysicalKeyboard()) imm().showSoftInput(this, 0) }
        // Entrée (clavier de la TV ou vrai clavier) : champ suivant, ou connexion depuis le mot de passe
        setOnEditorActionListener { _, _, _ -> next(this); true }
        setOnKeyListener { v, code, ev ->
            // frappe sur un vrai clavier : le clavier de la TV ne sert à rien, on le ferme
            if (ev.action == android.view.KeyEvent.ACTION_DOWN && ev.device?.isVirtual == false &&
                ev.device?.keyboardType == android.view.InputDevice.KEYBOARD_TYPE_ALPHABETIC) imm().hideSoftInputFromWindow(v.windowToken, 0)
            if ((code == android.view.KeyEvent.KEYCODE_ENTER || code == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER) &&
                ev.action == android.view.KeyEvent.ACTION_UP) { next(this); true }
            else code == android.view.KeyEvent.KEYCODE_ENTER || code == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER
        }
        imeOptions = EditorInfo.IME_ACTION_NEXT or EditorInfo.IME_FLAG_NO_FULLSCREEN
        setPadding(dp(16f), dp(10f), dp(16f), dp(10f))
        background = android.graphics.drawable.StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), Ui.pill(Color.argb(235, 255, 255, 255), dp(30f).toFloat()))
            addState(intArrayOf(), Ui.pill(Color.argb(90, 0, 0, 0), dp(30f).toFloat()))
        }
        setOnFocusChangeListener { v, has ->
            setTextColor(if (has) Color.BLACK else Color.WHITE)
            if (has && hasPhysicalKeyboard()) imm().hideSoftInputFromWindow(v.windowToken, 0)
            // sortie des champs : le clavier de la TV se ferme
            if (!has) v.post { if (listOf(server, user, pass).none { it.hasFocus() }) imm().hideSoftInputFromWindow(v.windowToken, 0) }
        }
    }

    override fun onAttach() {
        server.setText(model.prefs.server)
        model.error.value?.let { message.text = it }
        // serveurs du réseau local
        scope.launch {
            val list = discoverServers(activity)
            for (s in list.take(3)) found.addView(Ui.button(activity, "📡 ${s.name ?: s.address}") { server.setText(s.address) })
        }
    }

    override fun onDetach() { quickJob?.cancel() }

    override fun focusDefault() {
        if (model.prefs.server.isEmpty()) server.requestFocus() else loginBtn.requestFocus()
    }

    override fun onBack(): Boolean {
        if (quickJob != null) { cancelQuick(); return true }
        // « Ajouter une personne » : Retour revient à « Qui joue ? »
        if (model.profiles.value.isNotEmpty()) { model.switchProfile(); return true }
        return false
    }

    private fun applyServer(): Boolean {
        val err = model.setServer(server.text.toString())
        if (err != null) { message.text = err; return false }
        return true
    }

    private fun login() {
        if (busy || user.text.isEmpty()) { if (user.text.isEmpty()) user.requestFocus(); return }
        if (!applyServer()) return
        busy = true; message.text = "Connexion…"
        scope.launch {
            try {
                model.finishLogin(model.client.login(user.text.toString(), pass.text.toString()))
            } catch (e: Exception) {
                message.text = if ((e as? ApiException)?.status == 401) "Identifiants incorrects." else e.readable()
            } finally { busy = false }
        }
    }

    private fun startQuickConnect() {
        if (!applyServer()) return
        message.text = ""
        quickJob?.cancel()
        quickJob = scope.launch {
            try {
                val st = model.client.quickConnectInitiate()
                quickCode.text = st.code
                quickPanel.visibility = View.VISIBLE
                quickPanel.getChildAt(3).requestFocus()
                while (true) {
                    delay(3000)
                    if (model.client.quickConnectState(st.secret).authenticated == true) {
                        val r = model.client.quickConnectAuthenticate(st.secret)
                        quickJob = null
                        model.finishLogin(r)
                        return@launch
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                quickPanel.visibility = View.GONE
                quickJob = null
                message.text = if ((e as? ApiException)?.status == 401) "La connexion rapide est désactivée sur ce serveur." else e.readable()
            }
        }
    }

    private fun cancelQuick() {
        quickJob?.cancel(); quickJob = null
        quickPanel.visibility = View.GONE
        loginBtn.requestFocus()
    }
}
