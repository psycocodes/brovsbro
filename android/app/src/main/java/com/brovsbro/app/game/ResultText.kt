package com.brovsbro.app.game

/** Cleaning rules for result text arriving from outside the WebView (share sheet, clipboard). */
object ResultText {
    /** Same cap as the WebView capture path; the backend handout promises at most this much. */
    const val MAX_LENGTH = 4_000

    /** Trims and caps [raw]; returns null when nothing usable is left. */
    fun clean(raw: CharSequence?): String? =
        raw?.toString()?.trim()?.take(MAX_LENGTH)?.takeIf { it.isNotEmpty() }

    /**
     * Text from an `ACTION_SEND` / `text/plain` share intent, or null if the intent is not a
     * plain-text share. Plain strings (not `Intent` constants) so this stays JVM-testable.
     */
    fun fromSendIntent(action: String?, mimeType: String?, extraText: CharSequence?): String? {
        if (action != "android.intent.action.SEND") return null
        if (mimeType == null || !mimeType.startsWith("text/")) return null
        return clean(extraText)
    }
}
