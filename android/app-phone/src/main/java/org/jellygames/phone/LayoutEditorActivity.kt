package org.jellygames.phone

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import org.jellygames.core.domain.AppModel
import org.jellygames.phone.touch.Consoles
import androidx.compose.runtime.CompositionLocalProvider
import org.jellygames.phone.ui.Artwork
import org.jellygames.phone.ui.LocalGlass
import org.jellygames.phone.ui.rememberGlass
import org.jellygames.phone.ui.PhoneTheme
import org.jellygames.phone.ui.TouchEditor

/** L'éditeur de disposition ouvert depuis les Réglages ou la page d'un jeu (paysage, image du jeu derrière). */
class LayoutEditorActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val model = AppModel.instance
        val console = intent.getStringExtra("console") ?: "full"
        val gameId = intent.getStringExtra("gameId")
        val game = model.game(gameId)
        // image d'arrière-plan : le jeu, sinon un jeu de cette console
        val bgGame = game ?: model.games.value.firstOrNull { Consoles.keyOf(it.group) == console && model.client.backdropUrl(it) != null }
        val store = Phone.store
        setContent {
            PhoneTheme { CompositionLocalProvider(LocalGlass provides rememberGlass()) {
                val profile by store.current.collectAsState()
                BackHandler { finish() }
                TouchEditor(
                    initial = store.layoutFor(console, gameId),
                    padType = profile.padType,
                    haptics = profile.haptics,
                    gameId = gameId,
                    gameName = game?.name,
                    startForGame = store.hasGameLayout(gameId),
                    onHaptics = { v -> store.update { it.copy(haptics = v) } },
                    onSave = { l, forGame -> store.saveLayout(l, if (forGame) gameId else null); finish() },
                    onResetSaved = { forGame -> store.resetLayout(console, if (forGame) gameId else null) },
                    onClose = { finish() },
                ) {
                    Artwork(bgGame?.let { model.client.backdropUrl(it) }, Modifier.fillMaxSize())
                }
            } }
        }
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
    }

    companion object {
        fun open(ctx: Context, console: String, gameId: String? = null) =
            ctx.startActivity(Intent(ctx, LayoutEditorActivity::class.java).putExtra("console", console).putExtra("gameId", gameId))
    }
}
