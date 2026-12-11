package com.brovsbro.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.brovsbro.app.data.model.CaptureSource
import com.brovsbro.app.feature.submit.IncomingResult
import com.brovsbro.app.game.ResultText
import com.brovsbro.app.ui.navigation.BroVsBroNavHost
import com.brovsbro.app.ui.theme.BroVsBroTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // On recreation (rotation, process restore) the launch intent is replayed; the share was already handled.
        if (savedInstanceState == null) handleShare(intent)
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
        handleShare(intent)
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
