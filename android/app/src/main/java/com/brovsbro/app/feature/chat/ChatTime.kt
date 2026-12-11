package com.brovsbro.app.feature.chat

/** "just now", "5m ago", "3h ago", "yesterday", "4d ago". Clock skew (future times) reads as "just now". */
fun relativeTime(thenMillis: Long, nowMillis: Long): String {
    val seconds = (nowMillis - thenMillis) / 1000
    return when {
        seconds < 45 -> "just now"
        seconds < 60 * 60 -> "${maxOf(1, seconds / 60)}m ago"
        seconds < 24 * 60 * 60 -> "${seconds / 3600}h ago"
        seconds < 48 * 60 * 60 -> "yesterday"
        else -> "${seconds / 86_400}d ago"
    }
}
