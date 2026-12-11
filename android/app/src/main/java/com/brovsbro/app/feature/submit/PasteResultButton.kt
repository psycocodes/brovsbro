package com.brovsbro.app.feature.submit

import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.brovsbro.app.game.ResultText

/**
 * "Paste result" entry point. Reads the clipboard when tapped (a foreground, user-initiated read,
 * which Android 10+ allows) and hands non-empty text to [onClipboardText]; an empty clipboard
 * shows a short message instead. iPhone-style primary capture path: copy the game's share text,
 * come back here, tap Paste.
 */
@Composable
fun PasteResultButton(onClipboardText: (String) -> Unit) {
    val context = LocalContext.current
    TextButton(onClick = {
        val text = readClipboardText(context)
        if (text == null) {
            Toast.makeText(context, "Clipboard is empty. Copy your game result first.", Toast.LENGTH_SHORT).show()
        } else {
            onClipboardText(text)
        }
    }) { Text("Paste result") }
}

private fun readClipboardText(context: Context): String? {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return null
    val clip = clipboard.primaryClip ?: return null
    if (clip.itemCount == 0) return null
    return ResultText.clean(clip.getItemAt(0).coerceToText(context))
}
