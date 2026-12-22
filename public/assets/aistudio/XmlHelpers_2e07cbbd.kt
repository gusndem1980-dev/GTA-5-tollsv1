package com.gusndem.gta5tools.rpfeditor

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.StringReader
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Locale

internal data class XmlDecoded(
    val text: String,
    val charsetName: String,
    val hasBom: Boolean
)

internal fun isProbablyXmlText(text: String): Boolean {
    val trimmed = text.trimStart('\uFEFF', ' ', '\t', '\r', '\n')
    if (!trimmed.startsWith("<")) return false
    if (text.contains('\u0000')) return false
    if (text.isEmpty()) return false
    var bad = 0
    for (ch in text) {
        if ((ch < ' ' && ch != '\t' && ch != '\n' && ch != '\r') || ch == '\uFFFD') bad++
    }
    return bad.toDouble() / text.length <= 0.01
}

internal fun decodeXmlBytes(bytes: ByteArray): XmlDecoded {
    var offset = 0
    var charsetName: String? = null
    var hasBom = false
    when {
        bytes.size >= 3 && bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte() -> {
            charsetName = "UTF-8"; offset = 3; hasBom = true
        }
        bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() -> {
            charsetName = "UTF-16LE"; offset = 2; hasBom = true
        }
        bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() -> {
            charsetName = "UTF-16BE"; offset = 2; hasBom = true
        }
        bytes.size >= 4 && bytes[0] == '<'.code.toByte() && bytes[1] == 0.toByte() -> {
            charsetName = "UTF-16LE"
        }
        bytes.size >= 4 && bytes[0] == 0.toByte() && bytes[1] == '<'.code.toByte() -> {
            charsetName = "UTF-16BE"
        }
    }
    var declared: String? = null
    if (charsetName == null) {
        val head = String(bytes, 0, minOf(bytes.size, 256), Charsets.ISO_8859_1)
        declared = Regex("""encoding\s*=\s*["']([^"']+)["']""")
            .find(head)?.groupValues?.get(1)?.trim()
        charsetName = declared ?: "UTF-8"
    }
    val charset = try {
        Charset.forName(charsetName)
    } catch (_: Exception) {
        throw IllegalStateException("Encoding XML tidak didukung: $charsetName")
    }
    val slice = bytes.copyOfRange(offset, bytes.size)
    val text = try {
        charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(slice)).toString()
    } catch (_: Exception) {
        if (declared == null && charsetName == "UTF-8") {
            String(slice, Charsets.UTF_8)
        } else {
            throw IllegalStateException(
                "Isi file tidak valid sebagai $charsetName. Kemungkinan bukan XML teks."
            )
        }
    }
    return XmlDecoded(text.removePrefix("\uFEFF"), charsetName, hasBom)
}

internal fun encodeXmlText(decoded: XmlDecoded, text: String): ByteArray {
    val charset = Charset.forName(decoded.charsetName)
    val body = text.toByteArray(charset)
    if (!decoded.hasBom) return body
    val bom = when (decoded.charsetName.uppercase(Locale.US)) {
        "UTF-16BE" -> byteArrayOf(0xFE.toByte(), 0xFF.toByte())
        "UTF-16LE", "UTF-16" -> byteArrayOf(0xFF.toByte(), 0xFE.toByte())
        else -> byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
    }
    return bom + body
}

internal sealed interface XmlNode
internal data class XmlRaw(val raw: String) : XmlNode
internal data class XmlText(val raw: String) : XmlNode
internal data class XmlElement(
    val name: String,
    val openRaw: String,
    val closeRaw: String?,
    val children: List<XmlNode>
) : XmlNode

internal class XmlParseException(message: String, val position: Int) : Exception(message)

internal fun parseXmlNodes(text: String): List<XmlNode> {
    var pos = 0
    fun fail(message: String, at: Int = pos): Nothing = throw XmlParseException(message, at)
    fun parseUntil(endTag: String?): List<XmlNode> {
        val nodes = mutableListOf<XmlNode>()
        while (pos < text.length) {
            if (text.startsWith("</", pos)) {
                val closeStart = pos
                val gt = text.indexOf('>', pos)
                if (gt < 0) fail("Tag penutup tidak lengkap", closeStart)
                val name = text.substring(pos + 2, gt).trim()
                if (endTag == null) fail("Tag penutup </$name> tanpa tag pembuka", closeStart)
                if (name != endTag) {
                    fail("Tag penutup </$name> tidak cocok dengan <$endTag>", closeStart)
                }
                pos = gt + 1
                return nodes
            }
            if (text[pos] != '<') {
                val next = text.indexOf('<', pos).let { if (it < 0) text.length else it }
                nodes.add(XmlText(text.substring(pos, next)))
                pos = next
                continue
            }
            val start = pos
            when {
                text.startsWith("<!--", pos) -> {
                    val end = text.indexOf("-->", pos + 4)
                    if (end < 0) fail("Komentar XML tidak ditutup", start)
                    pos = end + 3
                    nodes.add(XmlRaw(text.substring(start, pos)))
                }
                text.startsWith("<![CDATA[", pos) -> {
                    val end = text.indexOf("]]>", pos + 9)
                    if (end < 0) fail("CDATA tidak ditutup", start)
                    pos = end + 3
                    nodes.add(XmlRaw(text.substring(start, pos)))
                }
                text.startsWith("<?", pos) -> {
                    val end = text.indexOf("?>", pos + 2)
                    if (end < 0) fail("Deklarasi/processing instruction tidak ditutup", start)
                    pos = end + 2
                    nodes.add(XmlRaw(text.substring(start, pos)))
                }
                text.startsWith("<!", pos) -> {
                    var i = pos + 2
                    var bracketDepth = 0
                    var quote: Char? = null
                    while (i < text.length) {
                        val c = text[i]
                        if (quote != null) {
                            if (c == quote) quote = null
                        } else when (c) {
                            '"', '\'' -> quote = c
                            '[' -> bracketDepth++
                            ']' -> bracketDepth--
                            '>' -> if (bracketDepth <= 0) break
                        }
                        i++
                    }
                    if (i >= text.length) fail("Deklarasi <!...> tidak ditutup", start)
                    pos = i + 1
                    nodes.add(XmlRaw(text.substring(start, pos)))
                }
                else -> {
                    var i = pos + 1
                    var quote: Char? = null
                    while (i < text.length) {
                        val c = text[i]
                        if (quote != null) {
                            if (c == quote) quote = null
                        } else if (c == '"' || c == '\'') quote = c
                        else if (c == '>') break
                        i++
                    }
                    if (i >= text.length) fail("Tag tidak ditutup dengan >", start)
                    val openRaw = text.substring(start, i + 1)
                    val inner = openRaw.substring(1, openRaw.length - 1).trim()
                    val selfClosing = inner.endsWith("/")
                    val name = inner.removeSuffix("/").trim()
                        .split(Regex("\\s+")).firstOrNull().orEmpty()
                    if (name.isEmpty()) fail("Nama tag kosong", start)
                    pos = i + 1
                    if (selfClosing) {
                        nodes.add(XmlElement(name, openRaw, null, emptyList()))
                    } else {
                        val children = parseUntil(name)
                        nodes.add(XmlElement(name, openRaw, "</$name>", children))
                    }
                }
            }
        }
        if (endTag != null) fail("Tag <$endTag> tidak ditutup", text.length)
        return nodes
    }
    return parseUntil(null)
}

internal fun xmlLineColumn(text: String, position: Int): Pair<Int, Int> {
    val upto = text.substring(0, position.coerceIn(0, text.length))
    val line = upto.count { it == '\n' } + 1
    val column = upto.length - upto.lastIndexOf('\n')
    return line to column
}

internal fun validateXmlStructure(text: String): String? {
    if (text.isBlank()) return "Dokumen XML kosong."
    val nodes = try {
        parseXmlNodes(text)
    } catch (e: XmlParseException) {
        val (line, column) = xmlLineColumn(text, e.position)
        return "Baris $line, kolom $column: ${e.message}"
    }
    var roots = 0
    for (node in nodes) {
        when (node) {
            is XmlElement -> roots++
            is XmlText -> if (node.raw.isNotBlank()) return "Ada teks di luar elemen akar XML."
            is XmlRaw -> Unit
        }
    }
    if (roots == 0) return "Tidak ada elemen akar XML."
    if (roots > 1) return "Ada lebih dari satu elemen akar XML."
    return null
}

internal fun validateXmlWithPullParser(text: String): String? {
    if (text.isBlank()) return "Dokumen XML kosong."
    val basic = validateXmlStructure(text)
    if (basic != null) return basic
    return try {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(StringReader(text))
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            event = parser.next()
        }
        null
    } catch (e: XmlPullParserException) {
        "Baris ${e.lineNumber}, kolom ${e.columnNumber}: ${e.message ?: "XML tidak valid"}"
    } catch (e: Exception) {
        e.message ?: "XML tidak valid"
    }
}

internal fun renderXmlInline(node: XmlNode): String = when (node) {
    is XmlRaw -> node.raw
    is XmlText -> node.raw
    is XmlElement -> node.openRaw +
        node.children.joinToString("") { renderXmlInline(it) } +
        (node.closeRaw ?: "")
}

internal fun renderXmlBlock(node: XmlNode, depth: Int): String {
    val indent = "  ".repeat(depth)
    return when (node) {
        is XmlRaw -> indent + node.raw
        is XmlText -> indent + node.raw.trim()
        is XmlElement -> {
            if (node.closeRaw == null) return indent + node.openRaw
            val meaningful = node.children.filter { !(it is XmlText && it.raw.isBlank()) }
            when {
                meaningful.isEmpty() -> indent + node.openRaw + node.closeRaw
                meaningful.size == 1 && meaningful[0] is XmlText &&
                    !(meaningful[0] as XmlText).raw.contains('\n') ->
                    indent + node.openRaw + (meaningful[0] as XmlText).raw + node.closeRaw
                meaningful.any { it is XmlText && it.raw.isNotBlank() } ->
                    indent + renderXmlInline(node)
                else -> buildString {
                    append(indent).append(node.openRaw)
                    for (child in meaningful) {
                        append('\n').append(renderXmlBlock(child, depth + 1))
                    }
                    append('\n').append(indent).append(node.closeRaw)
                }
            }
        }
    }
}

internal fun formatXmlText(text: String): String {
    val error = validateXmlStructure(text)
    if (error != null) throw XmlParseException(error, 0)
    val nodes = parseXmlNodes(text).filter { !(it is XmlText && it.raw.isBlank()) }
    val formatted = nodes.joinToString("\n") { renderXmlBlock(it, 0) }
    return if (text.endsWith("\n")) formatted + "\n" else formatted
}
