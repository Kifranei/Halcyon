package com.ella.music.data.metadata

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * Repairs text frames that declare the wrong character encoding.
 *
 * ID3v2.3 text frames carry an encoding byte; `0` means ISO-8859-1 (Latin-1) and `1` means UTF-16.
 * The tag library follows that byte, so a frame written with GBK bytes but labelled Latin-1 —
 * common in files from Chinese download sites — is read as mojibake such as `ÀÏÇØËù³¤³¤`.
 *
 * The repair maps such a string back to its raw bytes and decodes them again, as UTF-8 or as
 * GB18030. A string is only replaced when one of those readings is clearly better, so genuine
 * Latin-1 text such as `Beyoncé` or `Sigur Rós` is left as it is.
 */
internal object MislabelledTagText {

    private val UTF_8: Charset = Charset.forName("UTF-8")
    private val GB18030: Charset = Charset.forName("GB18030")

    /** Chinese, Japanese and Korean characters: the sign that a decoding produced readable text. */
    private fun Char.isCjk(): Boolean {
        val block = Character.UnicodeBlock.of(this) ?: return false
        return block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS ||
            block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A ||
            block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_B ||
            block == Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS ||
            block == Character.UnicodeBlock.HIRAGANA ||
            block == Character.UnicodeBlock.KATAKANA ||
            block == Character.UnicodeBlock.HANGUL_SYLLABLES ||
            block == Character.UnicodeBlock.HANGUL_JAMO
    }

    /** True when [value] is a title, artist or album that [fix] would change. */
    fun isMislabelled(value: String?): Boolean = fix(value) != value

    /** Returns the corrected text, or [value] unchanged when it is not mislabelled. */
    fun fix(value: String?): String? {
        if (value.isNullOrEmpty()) return value
        // Only characters that came from a single byte can be mapped back to that byte.
        if (value.any { it.code > 0xFF }) return value
        // Pure ASCII reads the same in every encoding considered here.
        if (value.all { it.code < 0x80 }) return value

        val bytes = ByteArray(value.length) { value[it].code.toByte() }
        val asUtf8 = decodeStrict(bytes, UTF_8)?.takeIf { text -> text.any { it.isCjk() } }
        val asGbk = decodeStrict(bytes, GB18030)
            ?.takeIf { text -> text.any { it.isCjk() } }
            ?.takeIf { consistsOfDoubleByteGbkPairs(bytes) }

        // Validity alone cannot decide: GBK bytes can occasionally also form a valid UTF-8
        // sequence, and Latin-1 accented letters can pair up into a GBK character. Each reading
        // is therefore accepted only under the stricter checks applied above.
        return asGbk ?: asUtf8 ?: value
    }

    /**
     * True when every high byte in [bytes] starts a GBK double-byte character whose second byte is
     * also a high byte, and there is at least one such pair.
     *
     * Real Chinese text is made of such pairs. In Latin-1 text an accented letter is normally
     * surrounded by ASCII letters, and its byte would have to borrow the following ASCII character
     * to form a GBK pair — as in `Rós`, where `ó` and `s` would otherwise become one character.
     */
    private fun consistsOfDoubleByteGbkPairs(bytes: ByteArray): Boolean {
        var index = 0
        var pairs = 0
        while (index < bytes.size) {
            val first = bytes[index].toInt() and 0xFF
            if (first < 0x80) {
                index++
                continue
            }
            val second = bytes.getOrNull(index + 1)?.toInt()?.and(0xFF) ?: return false
            if (second < 0x80) return false
            index += 2
            pairs++
        }
        return pairs > 0
    }

    /** Decodes with malformed input rejected instead of silently replaced. */
    private fun decodeStrict(bytes: ByteArray, charset: Charset): String? = try {
        charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    } catch (error: CharacterCodingException) {
        null
    }
}
