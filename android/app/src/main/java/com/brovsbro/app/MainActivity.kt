package com.brovsbro.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.brovsbro.app.data.model.CaptureSource
import com.brovsbro.app.feature.groups.inviteCodeFromLink
import com.brovsbro.app.feature.submit.IncomingResult
import com.brovsbro.app.game.ResultText
import com.brovsbro.app.ui.navigation.BroVsBroNavHost
import com.brovsbro.app.ui.theme.BroVsBroTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // Must run before super.onCreate. Keeps the splash up until the persisted session is read,
        // so a signed-in user never sees an empty frame or Sign-in flash by.
        val auth = (application as BroVsBroApp).container.authRepository
        installSplashScreen().setKeepOnScreenCondition { !auth.sessionRestored.value }
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // On recreation (rotation, process restore) the launch intent is replayed; the share was already handled.
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            BroVsBroTheme {
                BroVsBroNavHost()
            }
        }
    }

    // launchMode="singleTop": a share arriving while the app is open lands here instead of a new activity.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    /** A share (`ACTION_SEND`) or an invite link (`brovsbro://join/CODE`); anything else is the plain launcher. */
    private fun handleIntent(intent: Intent?) {
        handleInviteLink(intent)
        handleShare(intent)
    }

    private fun handleInviteLink(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        val uri = intent.data ?: return
        val code = inviteCodeFromLink(uri.scheme, uri.host, uri.pathSegments) ?: return
        (application as BroVsBroApp).container.incomingInvites.post(code)
    }

    private fun handleShare(intent: Intent?) {
        val text = ResultText.fromSendIntent(
            action = intent?.action,
            mimeType = intent?.type,
            extraText = intent?.getCharSequenceExtra(Intent.EXTRA_TEXT),
        ) ?: return
        (application as BroVsBroApp).container.incomingResults
            .post(IncomingResult(text, CaptureSource.SHARE_INTENT))
    }
}
