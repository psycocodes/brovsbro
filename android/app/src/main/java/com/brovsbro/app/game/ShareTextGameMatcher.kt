package com.brovsbro.app.game

import com.brovsbro.app.data.model.Game

enum class MatchConfidence {
    /** Only a URL or a game-name mention; could be a chat message about the game. */
    MEDIUM,

    /** The text has the game's own share-format signature. */
    HIGH,
}

data class GameMatch(val gameId: String, val confidence: MatchConfidence)

/**
 * Guesses which game a piece of share text belongs to. Pure Kotlin so it is unit tested.
 *
 * Signals, strongest first:
 * 1. Share-format signatures (`Wordle 1,234 3/6`, `Connections\nPuzzle #N`, `#Worldle #N`, ...)
 * 2. URLs in the text, matched against the catalog URLs (host, longest path prefix wins)
 * 3. Mentions of distinctive game names (Krillion, Poople, ...) for games with no known format
 *
 * Unknown text returns an empty list; the UI then shows a manual picker. The backend still
 * does the real parsing and validation; this only pre-selects a game for the player.
 *
 * Only games present in [catalog] can match. Results are sorted by confidence, then catalog order.
 */
class ShareTextGameMatcher(private val catalog: List<Game>) {

    private val catalogIds = catalog.map { it.id }.toSet()
    private val catalogUrls = catalog.mapNotNull { game ->
        parseUrl(game.url)?.let { game.id to it.copy(path = it.path.replace(INDEX_FILE, "")) }
    }

    fun match(text: String): List<GameMatch> {
        if (text.isBlank()) return emptyList()
        val found = LinkedHashMap<String, MatchConfidence>()
        fun add(id: String, confidence: MatchConfidence) {
            if (id !in catalogIds) return
            val current = found[id]
            if (current == null || confidence > current) found[id] = confidence
        }

        formatMatches(text).forEach { add(it, MatchConfidence.HIGH) }
        urlMatches(text).forEach { add(it, MatchConfidence.MEDIUM) }
        nameMatches(text).forEach { add(it, MatchConfidence.MEDIUM) }

        val order = catalog.withIndex().associate { (index, game) -> game.id to index }
        return found.entries
            .sortedWith(
                compareByDescending<Map.Entry<String, MatchConfidence>> { it.value }
                    .thenBy { order[it.key] },
            )
            .map { GameMatch(it.key, it.value) }
    }

    private fun formatMatches(text: String): List<String> = buildList {
        if (WORDLE.containsMatchIn(text)) add("wordle")
        if (CONNECTIONS.containsMatchIn(text)) add("connections")
        if (WORLDLE.containsMatchIn(text)) add("worldle")
        if (KRILLION.containsMatchIn(text)) add("krillion")
        if (GLOBLE_STATS.containsMatchIn(text) && GLOBE_EMOJI.containsMatchIn(text)) add("globle")
        // NYT crossword family: "I solved the ... Mini Crossword in 0:32" vs "... Daily Crossword in 12:34".
        text.lineSequence()
            .filter { SOLVED.containsMatchIn(it) && CROSSWORD_WORD.containsMatchIn(it) }
            .forEach { line -> add(if (MINI_WORD.containsMatchIn(line)) "nyt-mini" else "nyt-crossword") }
    }

    private fun urlMatches(text: String): List<String> = buildList {
        URL_IN_TEXT.findAll(text).forEach { m ->
            val url = parseUrl(m.value) ?: return@forEach
            val candidates = catalogUrls.filter { (_, game) ->
                hostMatches(url.host, game.host) && pathCovers(game.path, url.path)
            }
            val longest = candidates.maxOfOrNull { it.second.path.length } ?: return@forEach
            candidates.filter { it.second.path.length == longest }.forEach { add(it.first) }
        }
    }

    private fun nameMatches(text: String): List<String> =
        NAME_MENTIONS.filter { (_, regex) -> regex.containsMatchIn(text) }.map { it.first }

    private data class ParsedUrl(val host: String, val path: String)

    private fun parseUrl(raw: String): ParsedUrl? {
        val cleaned = raw.trim().trimEnd('.', ',', ')', ']', '!', '?', ';', ':')
        val m = URL_PARTS.matchEntire(cleaned) ?: return null
        val host = m.groupValues[1].lowercase().removePrefix("www.")
        val path = m.groupValues[2].substringBefore('?').substringBefore('#').trimEnd('/').lowercase()
        return ParsedUrl(host, path)
    }

    /** Subdomains of the catalog host count (`app.krillion.io` for `krillion.io`). */
    private fun hostMatches(textHost: String, gameHost: String) =
        textHost == gameHost || textHost.endsWith(".$gameHost")

    /** A catalog path of `/games/wordle` covers `/games/wordle/play`, not `/games/wordles`. */
    private fun pathCovers(gamePath: String, textPath: String) =
        gamePath.isEmpty() || textPath == gamePath || textPath.startsWith("$gamePath/")

    private companion object {
        val OPTS = setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE)

        // "Wordle 1,234 3/6", "Wordle 1234 X/6*" (hard mode). Does not match "Worldle".
        val WORDLE = Regex("""^\s*Wordle\s+[\d,.]+\s+[1-6X]/6\*?""", OPTS)

        // "Connections\nPuzzle #123"
        val CONNECTIONS = Regex("""^\s*Connections\s*\R\s*Puzzle\s*#\s*[\d,]+""", OPTS)

        // "#Worldle #1234 (11/12/2026) 3/6 (100%)"
        val WORLDLE = Regex("""#Worldle\b""", RegexOption.IGNORE_CASE)

        // "Krillion #154 🦐\n355\n\n🦑🦑🐟🐟🏮🐟🦑" (real share, 2026-12-16)
        val KRILLION = Regex("""^\s*Krillion\s*#\s*[\d,]+""", OPTS)

        // Globle: "🌎 Dec 11, 2026 🌎\n🔥 2 | Avg. Guesses: 4.64"
        val GLOBLE_STATS = Regex("""Avg\.?\s*Guesses\s*:""", RegexOption.IGNORE_CASE)
        val GLOBE_EMOJI = Regex("[🌍🌎🌏]")

        val SOLVED = Regex("""\bsolved\b""", RegexOption.IGNORE_CASE)
        val CROSSWORD_WORD = Regex("""\bcrossword\b""", RegexOption.IGNORE_CASE)
        val MINI_WORD = Regex("""\bmini\b""", RegexOption.IGNORE_CASE)

        val INDEX_FILE = Regex("""/index\.html?$""")
        val URL_IN_TEXT = Regex("""(?:https?://)?(?:[a-z0-9-]+\.)+[a-z]{2,}(?:/\S*)?""", RegexOption.IGNORE_CASE)
        val URL_PARTS = Regex("""(?:https?://)?((?:[a-z0-9-]+\.)+[a-z]{2,})(/\S*)?""", RegexOption.IGNORE_CASE)

        // Distinctive names only; "Connections" or "Mini" alone are too common in ordinary text.
        val NAME_MENTIONS = listOf(
            "krillion" to Regex("""\bKrillion\b""", RegexOption.IGNORE_CASE),
            "noillirk" to Regex("""\bNoillirk\b""", RegexOption.IGNORE_CASE),
            "minellion" to Regex("""\bMinellion\b""", RegexOption.IGNORE_CASE),
            "poople" to Regex("""\bPoople\b""", RegexOption.IGNORE_CASE),
            "minute-cryptic" to Regex("""\bMinute\s+Cryptic\b""", RegexOption.IGNORE_CASE),
            "cut-the-shape" to Regex("""\bCut\s+the\s+Shape\b""", RegexOption.IGNORE_CASE),
            "globle" to Regex("""\bGloble\b""", RegexOption.IGNORE_CASE),
            "worldle" to Regex("""\bWorldle\b""", RegexOption.IGNORE_CASE),
        )
    }
}
