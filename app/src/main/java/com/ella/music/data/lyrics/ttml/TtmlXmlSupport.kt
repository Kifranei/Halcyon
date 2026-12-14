package com.ella.music.data.lyrics.ttml

import com.ella.music.data.metadata.isTtmlCandidate
import java.io.StringReader
import java.math.BigDecimal
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.w3c.dom.NodeList
import org.xml.sax.InputSource
import kotlin.math.roundToLong

/** TTML offset-time: `12.5s`, `500ms`, `1.5m`, `1h`, `15f`, `100t`. */
private val ttmlOffsetTimePattern = Regex("""^(\d+(?:\.\d*)?|\.\d+)\s*(h|ms|m|s|f|t)$""", RegexOption.IGNORE_CASE)

/** TTML SMPTE clock-time with frames: `hh:mm:ss:ff(.sub)`. */
private val ttmlSmpteTimePattern = Regex("""^(\d+):(\d+):(\d+):(\d+)(?:\.(\d+))?$""")

/** Clock-time `hh:mm:ss(.fff)` plus the lenient `mm:ss(.fff)` / `ss(.fff)` forms Apple Music uses. */
private val ttmlClockTimePattern = Regex("""^(?:(?:(\d+):)?(\d+):)?(\d*)(?:\.(\d*))?$""")

private val ttmlUnitlessNumberPattern = Regex("""^[+-]?\d+(?:\.\d+)?$""")

/** Tolerance used when deciding whether a container's children are timed relative to it. */
private const val TTML_CONTAINER_TIME_TOLERANCE_MS = 50L

/**
 * Parses a TTML time expression into milliseconds, or null when [raw] is blank or not a valid
 * time expression.
 *
 * Supports clock time (`hh:mm:ss(.fff)`, plus lenient `mm:ss(.fff)` and `ss(.fff)`), SMPTE
 * `hh:mm:ss:ff(.sub)` using [frameRate], and offset time with the metrics `h`, `m`, `s`, `ms`,
 * `f` (frames at [frameRate]) and `t` (ticks at [tickRate]).
 */
internal fun parseTtmlTimeExpressionMs(
    raw: String,
    frameRate: Double = 30.0,
    tickRate: Double = 1.0,
    subFrameRate: Double = 1.0
): Long? {
    val value = raw.trim().replace(',', '.')
    if (value.isEmpty()) return null

    ttmlOffsetTimePattern.matchEntire(value)?.let { match ->
        val count = match.groupValues[1].toBigDecimalOrNull() ?: return null
        return when (match.groupValues[2].lowercase()) {
            "h" -> count.multiply(BigDecimal(3_600_000L)).toLong()
            "m" -> count.multiply(BigDecimal(60_000L)).toLong()
            "s" -> count.multiply(BigDecimal(1_000L)).toLong()
            "ms" -> count.toLong()
            "f" -> if (frameRate > 0.0) (count.toDouble() * 1000.0 / frameRate).roundToLong() else null
            "t" -> if (tickRate > 0.0) (count.toDouble() * 1000.0 / tickRate).roundToLong() else null
            else -> null
        }
    }

    ttmlSmpteTimePattern.matchEntire(value)?.let { match ->
        if (frameRate <= 0.0) return null
        val hours = match.groupValues[1].toLongOrNull() ?: return null
        val minutes = match.groupValues[2].toLongOrNull() ?: return null
        val seconds = match.groupValues[3].toLongOrNull() ?: return null
        val frames = match.groupValues[4].toLongOrNull() ?: return null
        val subFrames = match.groupValues[5].takeIf { it.isNotEmpty() }?.toLongOrNull() ?: 0L
        val frameValue = frames.toDouble() + if (subFrameRate > 0.0) subFrames / subFrameRate else 0.0
        return hours * 3_600_000L + minutes * 60_000L + seconds * 1_000L +
            (frameValue * 1000.0 / frameRate).roundToLong()
    }

    ttmlClockTimePattern.matchEntire(value)?.let { match ->
        val secondsText = match.groupValues[3]
        val fractionText = match.groupValues[4]
        if (secondsText.isEmpty() && fractionText.isEmpty()) return null
        val hours = match.groupValues[1].takeIf { it.isNotEmpty() }?.toLongOrNull() ?: 0L
        val minutes = match.groupValues[2].takeIf { it.isNotEmpty() }?.toLongOrNull() ?: 0L
        val seconds = secondsText.takeIf { it.isNotEmpty() }?.toLongOrNull() ?: 0L
        val fractionMs = fractionText.takeIf { it.isNotEmpty() }
            ?.padEnd(3, '0')
            ?.take(3)
            ?.toLongOrNull()
            ?: 0L
        return hours * 3_600_000L + minutes * 60_000L + seconds * 1_000L + fractionMs
    }

    return null
}

/** Document-wide timing parameters (`ttp:*`) plus the time base of the element being parsed. */
internal data class TtmlClock(
    val frameRate: Double = 30.0,
    val subFrameRate: Double = 1.0,
    val tickRate: Double = 1.0,
    /** Absolute begin of the enclosing time container(s), added to every parsed time. */
    val baseMs: Long = 0L
) {
    /** Parses [value] without applying [baseMs]. */
    fun raw(value: String): Long? = parseTtmlTimeExpressionMs(value, frameRate, tickRate, subFrameRate)

    /** Parses [value] and converts it to an absolute media time using [baseMs]. */
    fun at(value: String): Long? = raw(value)?.plus(baseMs)
}

/**
 * Safely opens a TTML XML document, rejecting DTD/external entities and verifying that the root
 * element's local name is `tt`. Returns null if [content] is not a valid TTML XML document.
 */
internal fun openTtmlDocument(content: String, preformat: Boolean = false): Document? {
    val xml = content.trim('\uFEFF', '\u0000', ' ', '\t', '\r', '\n')
    if (!xml.isTtmlCandidate()) return null
    if (xml.contains("<!DOCTYPE", ignoreCase = true) || xml.contains("<!ENTITY", ignoreCase = true)) {
        return null
    }
    return runCatching {
        val source = if (preformat) xml.preformatTtml() else xml
        val document = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            isIgnoringComments = true
            isCoalescing = true
            trySetFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            trySetFeature("http://xml.org/sax/features/external-general-entities", false)
            trySetFeature("http://xml.org/sax/features/external-parameter-entities", false)
            trySetFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
        }.newDocumentBuilder().parse(InputSource(StringReader(source)))
        val root = document.documentElement ?: return@runCatching null
        if (root.localTagName() != "tt") null else document
    }.getOrNull()
}

internal fun String.preformatTtml(): String =
    // Move trailing whitespace (spaces) from inside spans to between spans,
    // but leave XML indentation alone so it cannot become visible lyric whitespace.
    replace(Regex("""[ \t]+</span>\s*<span"""), "</span> <span")
        .replace(",</span><span", ",</span> <span")

internal fun Element.ttmlClock(): TtmlClock {
    val baseFrameRate = attr("ttp:frameRate").trim().toDoubleOrNull()?.takeIf { it > 0.0 } ?: 30.0
    val multiplier = attr("ttp:frameRateMultiplier").trim()
        .split(Regex("""\s+"""))
        .mapNotNull { it.toDoubleOrNull() }
        .takeIf { it.size == 2 && it[0] > 0.0 && it[1] > 0.0 }
        ?.let { it[0] / it[1] }
        ?: 1.0
    return TtmlClock(
        frameRate = baseFrameRate * multiplier,
        subFrameRate = attr("ttp:subFrameRate").trim().toDoubleOrNull()?.takeIf { it > 0.0 } ?: 1.0,
        tickRate = attr("ttp:tickRate").trim().toDoubleOrNull()?.takeIf { it > 0.0 } ?: 1.0
    )
}

internal fun Element.timeAttr(name: String, clock: TtmlClock): Long? = clock.at(attr(name))

/**
 * Parses a file-level lyric offset. Unitless numbers are milliseconds (like LRC `[offset:]`);
 * anything else must be an (optionally signed) TTML time expression.
 */
internal fun String.parseTtmlFileOffsetMs(clock: TtmlClock): Long? {
    val value = trim()
    if (value.isEmpty()) return null
    if (ttmlUnitlessNumberPattern.matches(value)) {
        return value.toBigDecimalOrNull()?.toDouble()?.roundToLong()
    }
    val negative = value.startsWith('-')
    val magnitude = clock.raw(value.removePrefix("-").removePrefix("+")) ?: return null
    return if (negative) -magnitude else magnitude
}

/**
 * Sum of the `begin` of every `body` / `div` ancestor whose children are timed relative to it
 * (TTML `par` time container semantics). Containers whose children already carry absolute
 * times (Apple Music / AMLL exports put the first line's absolute begin on each `div`) are
 * ignored, so the common case keeps its historic timing.
 */
internal fun Element.ttmlContainerBaseMs(clock: TtmlClock, cache: MutableMap<Element, Long>): Long {
    var total = 0L
    var node: Node? = parentNode
    while (node is Element) {
        val container: Element = node
        val tag = container.localTagName()
        if (tag == "body" || tag == "div") {
            total += cache.getOrPut(container) { container.relativeContainerBeginMs(clock) }
        }
        node = container.parentNode
    }
    return total
}

private fun Element.relativeContainerBeginMs(clock: TtmlClock): Long {
    val begin = clock.raw(attr("begin")) ?: return 0L
    if (begin <= 0L) return 0L
    val timedDescendants = allElements()
        .drop(1)
        .filter { it.localTagName() == "p" || it.localTagName() == "span" }
    val childBegins = timedDescendants.mapNotNull { clock.raw(it.attr("begin")) }
    val minChildBegin = childBegins.minOrNull() ?: return begin
    // A child starting before its container is impossible with absolute times: must be relative.
    if (minChildBegin < begin - TTML_CONTAINER_TIME_TOLERANCE_MS) return begin
    // A child ending after (container end - container begin) is impossible with relative times.
    val containerEnd = clock.raw(attr("end"))
    val maxChildEnd = timedDescendants.mapNotNull { clock.raw(it.attr("end")) }.maxOrNull()
        ?: childBegins.maxOrNull()
        ?: minChildBegin
    if (containerEnd != null && maxChildEnd > containerEnd - begin + TTML_CONTAINER_TIME_TOLERANCE_MS) return 0L
    // Apple Music / AMLL pattern: the container begins exactly with its first line (absolute).
    if (minChildBegin <= begin + TTML_CONTAINER_TIME_TOLERANCE_MS) return 0L
    return begin
}

private fun DocumentBuilderFactory.trySetFeature(name: String, value: Boolean) {
    runCatching { setFeature(name, value) }
}

internal fun Element.attr(name: String): String {
    getAttribute(name).takeIf { it.isNotBlank() }?.let { return it }
    attributes ?: return ""
    val localTarget = name.substringAfter(':')
    for (index in 0 until attributes.length) {
        val item = attributes.item(index)
        if (item.nodeName == name || item.nodeName.substringAfter(':') == localTarget) {
            return item.nodeValue.orEmpty()
        }
    }
    return ""
}

internal fun Element.hasRole(role: String): Boolean =
    attr("role") == role || attr("ttm:role") == role

internal fun Element.hasAnyRole(vararg roles: String): Boolean =
    roles.any { hasRole(it) }

internal fun Element.rubyMode(): String =
    attr("tts:ruby").ifBlank { attr("ruby") }

internal fun Element.localTagName(): String = tagName.substringAfter(':')

internal fun Element.childrenElements(): List<Element> =
    childNodes.toNodeList().mapNotNull { it as? Element }

internal fun Element.allElements(): List<Element> {
    val result = mutableListOf<Element>()
    fun visit(element: Element) {
        result += element
        element.childrenElements().forEach(::visit)
    }
    visit(this)
    return result
}

internal fun NodeList.toNodeList(): List<Node> =
    List(length) { item(it) }
