package com.brovsbro.app.game

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.net.toUri

/** Opens web pages in the user's browser via a Chrome Custom Tab (falls back to a plain VIEW intent). */
object ExternalBrowser {
    /** Returns false if no browser could handle the URL. */
    fun open(context: Context, url: String): Boolean {
        val uri = url.toUri()
        val customTab = CustomTabsIntent.Builder().build()
        if (context !is Activity) customTab.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            customTab.launchUrl(context, uri)
            true
        } catch (_: ActivityNotFoundException) {
            try {
                val view = Intent(Intent.ACTION_VIEW, uri)
                if (context !is Activity) view.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(view)
                true
            } catch (_: ActivityNotFoundException) {
                false
            }
        }
    }
}
