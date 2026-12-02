package app.rei.smartreply

import java.text.BreakIterator
import java.util.Locale

/** v1.2: a message is a "reaction" if it is a short emoji-only body or a "reacted"/"リアクションしました" system text. */
object ReactionClassifier {
    private const val MAX_GRAPHEMES = 4
    private val PATTERNS = listOf(
        Regex(".*\\breacted\\b.*", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)),
        Regex(".*リアクション(しました|した).*", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)),
    )

    fun isReaction(body: String?): Boolean {
        val t = body?.trim() ?: return false
        if (t.isEmpty()) return false
        if (isEmojiOnly(t)) return true
        return PATTERNS.any { it.matches(t) }
    }

    private fun isEmojiCodePoint(cp: Int): Boolean =
        Character.getType(cp) == Character.OTHER_SYMBOL.toInt() ||
            cp in 0x1F000..0x1FAFF || cp in 0x2600..0x27BF ||
            cp == 0xFE0F || cp == 0x200D || cp == 0x20E3 ||
            cp in 0x1F3FB..0x1F3FF || cp in 0x1F1E6..0x1F1FF

    /** Only emoji graphemes + whitespace, and at most [MAX_GRAPHEMES] emoji graphemes. */
    private fun isEmojiOnly(t: String): Boolean {
        val it = BreakIterator.getCharacterInstance(Locale.ROOT)
        it.setText(t)
        var count = 0
        var start = it.first()
        var end = it.next()
        while (end != BreakIterator.DONE) {
            val g = t.substring(start, end)
            if (g.isNotBlank()) {
                val cps = g.codePoints().toArray()
                // A grapheme like "1️⃣" (keycap) contains a digit base; allow it only with keycap mark.
                val ok = cps.all { cp -> isEmojiCodePoint(cp) || Character.isWhitespace(cp) } ||
                    (cps.contains(0x20E3) && cps.all { cp -> isEmojiCodePoint(cp) || cp in '0'.code..'9'.code || cp == '#'.code || cp == '*'.code })
                if (!ok) return false
                if (++count > MAX_GRAPHEMES) return false
            }
            start = end
            end = it.next()
        }
        return count > 0
    }

    fun trunc(s: String?, n: Int = 50): String {
        val one = (s ?: "").replace('\n', ' ')
        return if (one.length <= n) one else one.take(n) + "…"
    }
}
