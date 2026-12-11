package com.brovsbro.app.game

/**
 * One Share tap can reach us through several hooks (e.g. clipboard write + copy event),
 * so identical text inside [windowMillis] is treated as a single result.
 * Also drops blank text and truncates oversized payloads.
 */
class ResultDeduper(
    private val windowMillis: Long = 3_000,
    private val maxLength: Int = ResultText.MAX_LENGTH,
) {
    private var lastText: String? = null
    private var lastAt: Long = Long.MIN_VALUE

    /** Returns the cleaned text if it should be accepted, or null if it's a duplicate/blank. */
    @Synchronized
    fun accept(rawText: String, nowMillis: Long): String? {
        val text = rawText.trim().take(maxLength)
        if (text.isEmpty()) return null
        val isDuplicate = text == lastText && nowMillis - lastAt < windowMillis
        if (isDuplicate) return null
        lastText = text
        lastAt = nowMillis
        return text
    }
}
