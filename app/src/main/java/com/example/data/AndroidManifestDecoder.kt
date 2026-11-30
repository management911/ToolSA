package com.example.data

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipFile

/**
 * Pure-Kotlin reader for Android Binary XML (AXML) stored inside APK files as AndroidManifest.xml.
 * Supports UTF-16LE and UTF-8 string pools, namespace prefix mapping, start/end elements, and attributes.
 */
object AndroidManifestDecoder {

    private const val CHUNK_AXML_FILE = 0x00080003
    private const val CHUNK_STRING_POOL = 0x001C0001
    private const val CHUNK_RESOURCE_IDS = 0x00080180
    private const val CHUNK_START_NAMESPACE = 0x00100100
    private const val CHUNK_END_NAMESPACE = 0x00100101
    private const val CHUNK_START_TAG = 0x00100102
    private const val CHUNK_END_TAG = 0x00100103
    private const val CHUNK_TEXT_TAG = 0x00100104

    private const val TYPE_NULL = 0x00
    private const val TYPE_REFERENCE = 0x01
    private const val TYPE_ATTRIBUTE = 0x02
    private const val TYPE_STRING = 0x03
    private const val TYPE_FLOAT = 0x04
    private const val TYPE_DIMENSION = 0x05
    private const val TYPE_FRACTION = 0x06
    private const val TYPE_INT_DEC = 0x10
    private const val TYPE_INT_HEX = 0x11
    private const val TYPE_INT_BOOLEAN = 0x12

    fun decodeFromApk(apkPath: String): String {
        val file = File(apkPath)
        if (!file.exists() || !file.canRead()) {
            return "<!-- APK file not readable: $apkPath -->"
        }
        return try {
            ZipFile(file).use { zip ->
                val entry = zip.getEntry("AndroidManifest.xml")
                    ?: return "<!-- AndroidManifest.xml entry not found in APK -->"
                val bytes = zip.getInputStream(entry).use { input ->
                    val out = ByteArrayOutputStream()
                    input.copyTo(out)
                    out.toByteArray()
                }
                decodeAxmlBytes(bytes)
            }
        } catch (e: Exception) {
            "<!-- Failed to extract AndroidManifest.xml: ${e.localizedMessage} -->"
        }
    }

    fun decodeAxmlBytes(data: ByteArray): String {
        if (data.size < 8) return "<!-- Invalid AXML data (${data.size} bytes) -->"

        // If it's already plain-text XML, return it directly
        val trimmedPreview = String(data, 0, minOf(data.size, 64), Charsets.UTF_8).trimStart()
        if (trimmedPreview.startsWith("<?xml") || trimmedPreview.startsWith("<manifest")) {
            return String(data, Charsets.UTF_8)
        }

        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val fileMagic = buf.int
        if (fileMagic != CHUNK_AXML_FILE) {
            return "<!-- Unexpected manifest header: 0x${fileMagic.toString(16)} -->"
        }
        buf.int // total file size

        var strings = emptyList<String>()
        val nsPrefixMap = LinkedHashMap<String, String>()
        val declaredNamespaces = LinkedHashSet<String>()
        val xmlOut = StringBuilder()
        xmlOut.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n")
        var indent = 0

        while (buf.remaining() >= 8) {
            val chunkStart = buf.position()
            val chunkType = buf.int
            val chunkSize = buf.int
            if (chunkSize < 8 || chunkStart + chunkSize > data.size) break

            when (chunkType) {
                CHUNK_STRING_POOL -> {
                    strings = parseStringPool(data, chunkStart, chunkSize)
                }
                CHUNK_RESOURCE_IDS -> {
                    // Skip resource ID table
                }
                CHUNK_START_NAMESPACE -> {
                    if (buf.remaining() >= 16) {
                        buf.int // line number
                        buf.int // comment
                        val prefixIdx = buf.int
                        val uriIdx = buf.int
                        val prefix = strings.getOrNull(prefixIdx).orEmpty()
                        val uri = strings.getOrNull(uriIdx).orEmpty()
                        if (prefix.isNotEmpty() && uri.isNotEmpty()) {
                            nsPrefixMap[uri] = prefix
                        }
                    }
                }
                CHUNK_END_NAMESPACE -> {
                    // Handled cleanly
                }
                CHUNK_START_TAG -> {
                    if (buf.remaining() >= 28) {
                        buf.int // lineNumber
                        buf.int // comment
                        val nsIdx = buf.int
                        val nameIdx = buf.int
                        buf.short // attrStart
                        buf.short // attrSize
                        val attrCount = buf.short.toInt() and 0xFFFF
                        buf.short // idIndex
                        buf.short // classIndex
                        buf.short // styleIndex

                        val tagName = strings.getOrNull(nameIdx).orEmpty().ifEmpty { "unknown" }
                        val tagNs = if (nsIdx >= 0) strings.getOrNull(nsIdx) else null
                        val qualifiedTag = formatQName(tagNs, tagName, nsPrefixMap)

                        appendIndent(xmlOut, indent)
                        xmlOut.append('<').append(qualifiedTag)

                        if (indent == 0 && nsPrefixMap.isNotEmpty()) {
                            for ((uri, prefix) in nsPrefixMap) {
                                if (declaredNamespaces.add(prefix)) {
                                    xmlOut.append("\n    xmlns:$prefix=\"${escapeXml(uri)}\"")
                                }
                            }
                        }

                        for (i in 0 until attrCount) {
                            if (buf.remaining() < 20) break
                            val attrNsIdx = buf.int
                            val attrNameIdx = buf.int
                            val attrRawValIdx = buf.int
                            val valueSize = buf.short.toInt() and 0xFFFF
                            buf.get() // res0
                            val valueType = buf.get().toInt() and 0xFF
                            val valueData = buf.int

                            val attrNs = if (attrNsIdx >= 0) strings.getOrNull(attrNsIdx) else null
                            val attrName = strings.getOrNull(attrNameIdx).orEmpty().ifEmpty { "attr_$i" }
                            val attrQName = formatQName(attrNs, attrName, nsPrefixMap)
                            val attrVal = formatAttributeValue(
                                rawValueIdx = attrRawValIdx,
                                valueType = valueType,
                                valueData = valueData,
                                strings = strings
                            )
                            xmlOut.append('\n')
                            appendIndent(xmlOut, indent + 1)
                            xmlOut.append(attrQName).append("=\"").append(escapeXml(attrVal)).append('"')
                        }

                        xmlOut.append(">\n")
                        indent++
                    }
                }
                CHUNK_END_TAG -> {
                    if (buf.remaining() >= 16) {
                        buf.int // lineNumber
                        buf.int // comment
                        val nsIdx = buf.int
                        val nameIdx = buf.int
                        indent = (indent - 1).coerceAtLeast(0)
                        val tagName = strings.getOrNull(nameIdx).orEmpty().ifEmpty { "unknown" }
                        val tagNs = if (nsIdx >= 0) strings.getOrNull(nsIdx) else null
                        appendIndent(xmlOut, indent)
                        xmlOut.append("</").append(formatQName(tagNs, tagName, nsPrefixMap)).append(">\n")
                    }
                }
                CHUNK_TEXT_TAG -> {
                    if (buf.remaining() >= 20) {
                        buf.int // lineNumber
                        buf.int // comment
                        val nameIdx = buf.int
                        buf.int // unknown1
                        buf.int // unknown2
                        val text = strings.getOrNull(nameIdx).orEmpty()
                        if (text.isNotBlank()) {
                            appendIndent(xmlOut, indent)
                            xmlOut.append(escapeXml(text)).append('\n')
                        }
                    }
                }
            }

            buf.position(chunkStart + chunkSize)
        }

        return xmlOut.toString().trimEnd()
    }

    private fun parseStringPool(data: ByteArray, chunkStart: Int, chunkSize: Int): List<String> {
        val headerSize = 28
        if (chunkSize < headerSize) return emptyList()
        val buf = ByteBuffer.wrap(data, chunkStart, chunkSize).order(ByteOrder.LITTLE_ENDIAN)
        buf.int // type
        buf.int // size
        val stringCount = buf.int
        buf.int // styleCount
        val flags = buf.int
        val stringsStart = buf.int
        buf.int // stylesStart

        val isUtf8 = (flags and (1 shl 8)) != 0
        if (stringCount <= 0 || stringCount > 100_000) return emptyList()

        val offsets = IntArray(stringCount)
        for (i in 0 until stringCount) {
            if (buf.remaining() < 4) break
            offsets[i] = buf.int
        }

        val poolBase = chunkStart + stringsStart
        val result = ArrayList<String>(stringCount)
        for (i in 0 until stringCount) {
            val pos = poolBase + offsets[i]
            if (pos < poolBase || pos >= chunkStart + chunkSize) {
                result.add("")
                continue
            }
            result.add(readPoolString(data, pos, chunkStart + chunkSize, isUtf8))
        }
        return result
    }

    private fun readPoolString(data: ByteArray, start: Int, limit: Int, isUtf8: Boolean): String {
        return try {
            if (isUtf8) {
                var idx = start
                // UTF-16 char length (1 or 2 bytes)
                val (_, adv1) = readLength8(data, idx, limit)
                idx += adv1
                // UTF-8 byte length (1 or 2 bytes)
                val (byteLen, adv2) = readLength8(data, idx, limit)
                idx += adv2
                val safeLen = minOf(byteLen, (limit - idx).coerceAtLeast(0))
                String(data, idx, safeLen, Charsets.UTF_8)
            } else {
                if (start + 2 > limit) return ""
                var idx = start
                val first = ((data[idx + 1].toInt() and 0xFF) shl 8) or (data[idx].toInt() and 0xFF)
                val charLen: Int
                if ((first and 0x8000) != 0 && idx + 4 <= limit) {
                    val second = ((data[idx + 3].toInt() and 0xFF) shl 8) or (data[idx + 2].toInt() and 0xFF)
                    charLen = ((first and 0x7FFF) shl 16) or second
                    idx += 4
                } else {
                    charLen = first
                    idx += 2
                }
                val byteLen = minOf(charLen * 2, (limit - idx).coerceAtLeast(0))
                String(data, idx, byteLen, Charsets.UTF_16LE)
            }
        } catch (_: Exception) {
            ""
        }
    }

    private fun readLength8(data: ByteArray, pos: Int, limit: Int): Pair<Int, Int> {
        if (pos >= limit) return 0 to 0
        val b = data[pos].toInt() and 0xFF
        return if ((b and 0x80) != 0 && pos + 1 < limit) {
            val next = data[pos + 1].toInt() and 0xFF
            (((b and 0x7F) shl 8) or next) to 2
        } else {
            b to 1
        }
    }

    private fun formatQName(nsUri: String?, name: String, nsPrefixMap: Map<String, String>): String {
        if (nsUri.isNullOrEmpty()) return name
        val prefix = nsPrefixMap[nsUri] ?: if (nsUri.contains("android")) "android" else "ns"
        return "$prefix:$name"
    }

    private fun formatAttributeValue(
        rawValueIdx: Int,
        valueType: Int,
        valueData: Int,
        strings: List<String>
    ): String {
        if (rawValueIdx >= 0) {
            strings.getOrNull(rawValueIdx)?.let { return it }
        }
        return when (valueType) {
            TYPE_STRING -> strings.getOrNull(valueData).orEmpty()
            TYPE_REFERENCE -> "@0x${valueData.toUInt().toString(16).padStart(8, '0')}"
            TYPE_ATTRIBUTE -> "?0x${valueData.toUInt().toString(16).padStart(8, '0')}"
            TYPE_INT_DEC -> valueData.toString()
            TYPE_INT_HEX -> "0x${valueData.toUInt().toString(16)}"
            TYPE_INT_BOOLEAN -> if (valueData != 0) "true" else "false"
            TYPE_FLOAT -> java.lang.Float.intBitsToFloat(valueData).toString()
            TYPE_DIMENSION -> "${valueData}px"
            TYPE_FRACTION -> "${valueData}%"
            TYPE_NULL -> ""
            else -> "0x${valueData.toUInt().toString(16)}"
        }
    }

    private fun appendIndent(sb: StringBuilder, indent: Int) {
        repeat(indent) { sb.append("    ") }
    }

    private fun escapeXml(input: String): String {
        return input
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
    }
}
