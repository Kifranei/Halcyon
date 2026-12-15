package com.ella.music.data.metadata

import com.ella.music.data.lyrics.ttml.TtmlReader
import java.io.StringReader
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.ext.DefaultHandler2

// Match TTML roots (including prefixed ones) without treating ELRC timestamps as XML.
private val ttmlRoot = Regex("""<(?:[^<>/\s:]+:)?tt(?=[\s/>]|$)""", RegexOption.IGNORE_CASE)

internal fun String.isTtmlCandidate(): Boolean =
    startsWith('<') && ttmlRoot.containsMatchIn(this)

/**
 * Validates TTML structure and requires at least one playable lyric line.
 *
 * Uses SAX to validate the complete document before invoking the playback parser:
 * - Rejects DTD declarations and external entities.
 * - Requires the root element's local name to be `tt` (namespace-optional).
 * - Requires at least one `p` element inside `body` with non-blank text content.
 * - Parses to end-of-document so truncated or malformed trailing XML is rejected.
 */
object TtmlContentValidator {

    fun isValidTtmlLyrics(content: String?): Boolean {
        if (content.isNullOrBlank() || !hasValidTtmlStructure(content)) return false
        return TtmlReader.read(content)?.document?.isPlayable() == true
    }

    private fun hasValidTtmlStructure(content: String): Boolean {
        val trimmed = content.trim('\uFEFF', '\u0000', ' ', '\t', '\r', '\n')
        if (!trimmed.isTtmlCandidate()) return false
        // Reject DTD / entity declarations upfront as defense-in-depth alongside parser features.
        if (trimmed.contains("<!DOCTYPE", ignoreCase = true) ||
            trimmed.contains("<!ENTITY", ignoreCase = true)
        ) {
            return false
        }

        return runCatching {
            val factory = SAXParserFactory.newInstance().apply {
                // Match EllaTtmlParser: tolerate undeclared prefixes (e.g., itunes:, ttm:) while
                // resolving element local names via substringAfter(':').
                isNamespaceAware = false
                isValidating = false
                trySetFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                trySetFeature("http://xml.org/sax/features/external-general-entities", false)
                trySetFeature("http://xml.org/sax/features/external-parameter-entities", false)
                trySetFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
            }
            val parser = factory.newSAXParser()
            val reader = parser.xmlReader
            val handler = TtmlStructureHandler()
            reader.contentHandler = handler
            reader.dtdHandler = handler
            reader.entityResolver = handler
            reader.errorHandler = handler
            try {
                reader.setProperty("http://xml.org/sax/properties/lexical-handler", handler)
            } catch (_: Exception) {
                // Best-effort lexical handler registration; DOCTYPE is already rejected upfront.
            }
            reader.parse(InputSource(StringReader(trimmed)))
            handler.isValid
        }.getOrDefault(false)
    }

    private fun SAXParserFactory.trySetFeature(name: String, value: Boolean) {
        try {
            setFeature(name, value)
        } catch (_: Exception) {
            // Parser implementation may not recognize all Xerces/SAX features.
        }
    }

    private class AbortValidationException : SAXException("Invalid TTML structure")

    private class TtmlStructureHandler : DefaultHandler2() {
        private var depth = 0
        private var sawRootTt = false
        private var bodyDepth = 0
        private var pInBodyDepth = 0
        private var hasLyricParagraphText = false

        val isValid: Boolean
            get() = sawRootTt && hasLyricParagraphText

        override fun startDTD(name: String?, publicId: String?, systemId: String?) {
            throw AbortValidationException()
        }

        override fun resolveEntity(publicId: String?, systemId: String?): InputSource {
            throw AbortValidationException()
        }

        override fun resolveEntity(
            name: String?,
            publicId: String?,
            baseURI: String?,
            systemId: String?
        ): InputSource {
            throw AbortValidationException()
        }

        override fun notationDecl(name: String?, publicId: String?, systemId: String?) {
            throw AbortValidationException()
        }

        override fun unparsedEntityDecl(
            name: String?,
            publicId: String?,
            systemId: String?,
            notationName: String?
        ) {
            throw AbortValidationException()
        }

        override fun startElement(
            uri: String?,
            localName: String?,
            qName: String?,
            attributes: Attributes?
        ) {
            val rawName = if (!qName.isNullOrEmpty()) qName else localName.orEmpty()
            val local = rawName.substringAfter(':')
            if (depth == 0) {
                if (local != "tt") throw AbortValidationException()
                sawRootTt = true
            } else if (local == "body") {
                bodyDepth++
            } else if (local == "p" && bodyDepth > 0) {
                pInBodyDepth++
            }
            depth++
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            if (pInBodyDepth > 0 && !hasLyricParagraphText) {
                for (i in start until start + length) {
                    if (!ch[i].isWhitespace()) {
                        hasLyricParagraphText = true
                        break
                    }
                }
            }
        }

        override fun endElement(uri: String?, localName: String?, qName: String?) {
            depth--
            val rawName = if (!qName.isNullOrEmpty()) qName else localName.orEmpty()
            val local = rawName.substringAfter(':')
            if (local == "p" && pInBodyDepth > 0) {
                pInBodyDepth--
            } else if (local == "body" && bodyDepth > 0) {
                bodyDepth--
            }
        }
    }
}
