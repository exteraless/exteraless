/*
 * Created by Vinta Chen on 2014/11/05.
 * Modified by qwq233 on 2023/07/17
 */
package ws.vinta.pangu

import java.util.regex.Pattern

/**
 * Paranoid text spacing for good readability, to automatically insert whitespace between
 * CJK (Chinese, Japanese, Korean), half-width English, digit and symbol characters.
 *
 *
 * These whitespaces between English and Chinese characters are called "Pangu Spacing" by sinologist, since it
 * separate the confusion between full-width and half-width characters. Studies showed that who dislike to
 * add whitespace between English and Chinese characters also have relationship problem. Almost 70 percent of them
 * will get married to the one they don't love, the rest only can left the heritage to their cat. Indeed,
 * love and writing need some space in good time.
 *
 * @author Vinta Chen
 * @author qwq233
 * @since 1.0.0
 */
class Pangu {
    companion object {

        /**
         * The space character.
         */
        private const val SPACE = " "

        /*
         * Some capturing group patterns for convenience.
         *
         * CJK: Chinese, Japanese, Korean
         * ANS: Alphabet, Number, Symbol
         */
        private val CJK_ANS = Pattern.compile(
            "([\\p{InHiragana}\\p{InKatakana}\\p{InBopomofo}\\p{InCJKCompatibilityIdeographs}\\p{InCJKUnifiedIdeographs}])" +
                    "([a-z0-9`~@$%^&*\\-_+=|\\\\/])",
            Pattern.CASE_INSENSITIVE
        )
        private val ANS_CJK = Pattern.compile(
            "([a-z0-9`~!$%^&*\\-_+=|\\\\;:,./?])" +
                    "([\\p{InHiragana}\\p{InKatakana}\\p{InBopomofo}\\p{InCJKCompatibilityIdeographs}\\p{InCJKUnifiedIdeographs}])",
            Pattern.CASE_INSENSITIVE
        )
        private val CJK_QUOTE = Pattern.compile(
            "([\\p{InHiragana}\\p{InKatakana}\\p{InBopomofo}\\p{InCJKCompatibilityIdeographs}\\p{InCJKUnifiedIdeographs}])" +
                    "([\"'])"
        )
        private val QUOTE_CJK = Pattern.compile(
            "([\"'])" +
                    "([\\p{InHiragana}\\p{InKatakana}\\p{InBopomofo}\\p{InCJKCompatibilityIdeographs}\\p{InCJKUnifiedIdeographs}])"
        )
        private const val LINE_TERMINATORS = "\\n\\u000b\\f\\r\\u0085\\u2028\\u2029"
        private val FIX_QUOTE = Pattern.compile(
            "([\"'])\\s*+([^\"'\\s](?:[^\"'$LINE_TERMINATORS]*[^\"'\\s])?)\\s*+([\"'])"
        )
        private val CJK_BRACKET = Pattern.compile(
            "([\\p{InHiragana}\\p{InKatakana}\\p{InBopomofo}\\p{InCJKCompatibilityIdeographs}\\p{InCJKUnifiedIdeographs}])" +
                    "([(){}\\[\\]<>])"
        )
        private val BRACKET_CJK = Pattern.compile(
            "([(){}\\[\\]<>])" +
                    "([\\p{InHiragana}\\p{InKatakana}\\p{InBopomofo}\\p{InCJKCompatibilityIdeographs}\\p{InCJKUnifiedIdeographs}])"
        )
        private val FIX_BRACKET = Pattern.compile(
            "(?:(?<![({\\[)])|\\G)([({\\[)]++)\\s*+" +
                    "([^(){}\\[\\]\\s](?:[^(){}\\[\\]$LINE_TERMINATORS]*[^(){}\\[\\]\\s])?)" +
                    "\\s*+([)}\\]]++)"
        )
        private val CJK_HASH = Pattern.compile(
            "([\\p{InHiragana}\\p{InKatakana}\\p{InBopomofo}\\p{InCJKCompatibilityIdeographs}\\p{InCJKUnifiedIdeographs}])" +
                    "(#(\\S+))"
        )
        private val HASH_CJK = Pattern.compile(
            "(?<=\\S)(#)" +
                    "(?=[\\p{InHiragana}\\p{InKatakana}\\p{InBopomofo}\\p{InCJKCompatibilityIdeographs}\\p{InCJKUnifiedIdeographs}])" +
                    "(?!\\S*?#[\\p{InHiragana}\\p{InKatakana}\\p{InBopomofo}\\p{InCJKCompatibilityIdeographs}\\p{InCJKUnifiedIdeographs}])"
        )

        private fun isCjk(c: Char): Boolean =
            c in '\u3040'..'\u312f' || c in '\u4e00'..'\u9fff' || c in '\uf900'..'\ufaff'

        private fun isLineTerminator(c: Char): Boolean =
            c == '\n' || c == '\u000b' || c == '\u000c' || c == '\r' || c == '\u0085' || c == '\u2028' || c == '\u2029'

        private fun isOpenBracket(c: Char): Boolean = c == '(' || c == '{' || c == '['

        private fun isCloseBracket(c: Char): Boolean = c == ')' || c == '}' || c == ']'

        private fun spaceCjkBracketCjk(text: String): String {
            val n = text.length
            var out: StringBuilder? = null
            var pos = 0
            var i = 0
            while (i < n - 1) {
                if (!isCjk(text[i]) || !isOpenBracket(text[i + 1])) {
                    i++
                    continue
                }
                var k = i + 1
                while (k < n && isOpenBracket(text[k])) k++
                var end = -1
                while (k < n && !isLineTerminator(text[k])) {
                    if (isCloseBracket(text[k])) {
                        var e = k
                        while (e < n && isCloseBracket(text[e])) e++
                        if (e < n && isCjk(text[e])) {
                            end = e
                            break
                        }
                        k = e
                    } else {
                        k++
                    }
                }
                if (end < 0) {
                    i = k
                    continue
                }
                val sb = out ?: StringBuilder(n + 8)
                out = sb
                sb.append(text, pos, i + 1).append(SPACE).append(text, i + 1, end).append(SPACE).append(text[end])
                pos = end + 1
                i = pos
            }
            val sb = out ?: return text
            sb.append(text, pos, n)
            return sb.toString()
        }
    }

    private fun processUrl(text: String) = Pattern.compile("://").matcher(text).let { matcher ->
        if (!matcher.find()) {
            throw NullPointerException("No URL found in text")
        }
        var prefixOffset = 0
        val prefix: String = StringBuilder().apply {
            arrayListOf<Char>().apply {
                for (i in matcher.start() - 1 downTo 0) {
                    val c = text[i]
                    if (c.isWhitespace()) {
                        prefixOffset = i + 1
                        break
                    }
                    add(c)
                }
            }.reversed().forEach { append(it) }
        }.toString()

        var suffixOffset = text.lastIndex
        val suffix: String = StringBuilder().apply {
            arrayListOf<Char>().apply {
                for (i in matcher.end() until text.length) {
                    val c = text[i]
                    if (c.isWhitespace()) {
                        suffixOffset = i
                        break
                    }
                    add(c)
                }
            }.forEach { append(it) }
        }.toString()

        val url = "$prefix://$suffix"
        val first: String? = if (0 != prefixOffset) text.substring(0, prefixOffset) else null
        val last: String? = if (text.lastIndex != suffixOffset) text.substring(suffixOffset) else null

        Triple(first, url, last)
    }


    /**
     * Performs a paranoid text spacing on `text`.
     *
     * @param text  the string you want to process, must not be `null`.
     * @return a comfortable and readable version of `text` for paranoiac.
     */
    fun spacingText(text: String): String {
        var text: String = text

        if (text.none { isCjk(it) }) {
            return text
        }

        // URL
        if (text.contains("://")) {
            val (first, url, last) = processUrl(text)
            var result = String()
            if (first != null) {
                result += spacingText(first)
            }
            result += url
            if (last != null) {
                result += spacingText(last)
            }
            return result
        }

        // CJK and quotes
        val cqMatcher = CJK_QUOTE.matcher(text)
        text = cqMatcher.replaceAll("$1$SPACE$2")
        val qcMatcher = QUOTE_CJK.matcher(text)
        text = qcMatcher.replaceAll("$1$SPACE$2")
        val fixQuoteMatcher = FIX_QUOTE.matcher(text)
        text = fixQuoteMatcher.replaceAll("$1$2$3")

        // CJK and brackets
        val oldText = text
        val newText = spaceCjkBracketCjk(text)
        text = newText
        if (oldText == newText) {
            val cbMatcher = CJK_BRACKET.matcher(text)
            text = cbMatcher.replaceAll("$1$SPACE$2")
            val bcMatcher = BRACKET_CJK.matcher(text)
            text = bcMatcher.replaceAll("$1$SPACE$2")
        }
        val fixBracketMatcher = FIX_BRACKET.matcher(text)
        text = fixBracketMatcher.replaceAll("$1$2$3")

        // CJK and hash
        val chMatcher = CJK_HASH.matcher(text)
        text = chMatcher.replaceAll("$1$SPACE$2")
        val hcMatcher = HASH_CJK.matcher(text)
        text = hcMatcher.replaceAll("$1$SPACE")

        // CJK and ANS
        val caMatcher = CJK_ANS.matcher(text)
        text = caMatcher.replaceAll("$1$SPACE$2")
        val acMatcher = ANS_CJK.matcher(text)
        text = acMatcher.replaceAll("$1$SPACE$2")

        return text
    }

}
