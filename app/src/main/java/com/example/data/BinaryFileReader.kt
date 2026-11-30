package com.example.data

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.util.Locale
import kotlin.math.min

enum class BinaryDisplayMode {
    HEX_ASCII,
    BITS,
    STRINGS
}

data class BinaryRow(
    val offset: Long,
    val bytes: ByteArray,
    val hexColumn: String,
    val bitsColumn: String,
    val asciiColumn: String
)

data class ExtractedString(
    val offset: Long,
    val value: String
)

data class BinaryPageResult(
    val bytes: ByteArray,
    val offset: Long,
    val totalSize: Long,
    val magicSignature: String,
    val errorMessage: String? = null
)

object BinaryFileReader {

    const val DEFAULT_PAGE_SIZE = 512
    const val MAX_STRING_SCAN_BYTES = 256 * 1024

    fun byteToHex(b: Byte): String {
        val v = b.toInt() and 0xFF
        val hi = "0123456789ABCDEF"[v ushr 4]
        val lo = "0123456789ABCDEF"[v and 0x0F]
        return "$hi$lo"
    }

    fun byteToBinaryString(b: Byte): String {
        val v = b.toInt() and 0xFF
        return buildString(8) {
            for (bit in 7 downTo 0) {
                append(if ((v ushr bit) and 1 == 1) '1' else '0')
            }
        }
    }

    fun byteToAsciiChar(b: Byte): Char {
        val v = b.toInt() and 0xFF
        return if (v in 32..126) v.toChar() else '.'
    }

    fun detectMagicSignature(headerBytes: ByteArray): String {
        if (headerBytes.isEmpty()) return "Empty (0 B)"

        val b0 = headerBytes.getOrNull(0)?.toInt()?.and(0xFF) ?: 0
        val b1 = headerBytes.getOrNull(1)?.toInt()?.and(0xFF) ?: 0
        val b2 = headerBytes.getOrNull(2)?.toInt()?.and(0xFF) ?: 0
        val b3 = headerBytes.getOrNull(3)?.toInt()?.and(0xFF) ?: 0

        if (headerBytes.size >= 4 && b0 == 0x7F && b1 == 0x45 && b2 == 0x4C && b3 == 0x46) {
            val elfClass = headerBytes.getOrNull(4)?.toInt()?.and(0xFF)
            return when (elfClass) {
                1 -> "ELF 32-bit Binary"
                2 -> "ELF 64-bit Binary"
                else -> "ELF Executable / Shared Lib"
            }
        }
        if (headerBytes.size >= 4 && b0 == 0x50 && b1 == 0x4B && (b2 == 0x03 || b2 == 0x05 || b2 == 0x07)) {
            return "ZIP / APK / JAR Archive"
        }
        if (headerBytes.size >= 4 && b0 == 0x64 && b1 == 0x65 && b2 == 0x78 && b3 == 0x0A) {
            return "Android DEX Bytecode"
        }
        if (headerBytes.size >= 8) {
            val magic8 = String(headerBytes, 0, 8, Charsets.ISO_8859_1)
            if (magic8 == "ANDROID!") return "Android Boot Image"
        }
        if (headerBytes.size >= 4 && b0 == 0x3A && b1 == 0xFF && b2 == 0x26 && b3 == 0xED) {
            return "Android Sparse Image"
        }
        if (headerBytes.size >= 4 && b0 == 0x03 && b1 == 0x00 && b2 == 0x08 && b3 == 0x00) {
            return "Android Binary XML (AXML)"
        }
        if (headerBytes.size >= 15 && String(headerBytes, 0, 15, Charsets.ISO_8859_1) == "SQLite format 3") {
            return "SQLite 3 Database"
        }
        if (headerBytes.size >= 2 && b0 == 0x1F && b1 == 0x8B) {
            return "GZIP Compressed Stream"
        }
        if (headerBytes.size >= 4 && b0 == 0x89 && b1 == 0x50 && b2 == 0x4E && b3 == 0x47) {
            return "PNG Image"
        }
        if (headerBytes.size >= 3 && b0 == 0xFF && b1 == 0xD8 && b2 == 0xFF) {
            return "JPEG Image"
        }
        if (headerBytes.size >= 4 && b0 == 0x25 && b1 == 0x50 && b2 == 0x44 && b3 == 0x46) {
            return "PDF Document"
        }
        if (headerBytes.size >= 4 && b0 == 0x7F && b1 == 0x42 && b2 == 0x5A && b3 == 0x68) {
            return "BZIP2 Archive"
        }
        if (headerBytes.size >= 6 && b0 == 0xFD && b1 == 0x37 && b2 == 0x7A && b3 == 0x58 &&
            (headerBytes[4].toInt() and 0xFF) == 0x5A && (headerBytes[5].toInt() and 0xFF) == 0x00
        ) {
            return "XZ Compressed Stream"
        }

        val sampleLen = min(headerBytes.size, 64)
        var printable = 0
        for (i in 0 until sampleLen) {
            val v = headerBytes[i].toInt() and 0xFF
            if (v in 32..126 || v == 9 || v == 10 || v == 13) printable++
        }
        if (sampleLen > 0 && printable * 10 >= sampleLen * 9) {
            return "UTF-8 / ASCII Text"
        }

        val headHex = headerBytes.take(4).joinToString(" ") { byteToHex(it) }
        return "Raw Binary ($headHex)"
    }

    fun formatRows(bytes: ByteArray, baseOffset: Long, bytesPerRow: Int = 8): List<BinaryRow> {
        if (bytes.isEmpty() || bytesPerRow <= 0) return emptyList()
        val rows = ArrayList<BinaryRow>((bytes.size + bytesPerRow - 1) / bytesPerRow)
        var idx = 0
        while (idx < bytes.size) {
            val end = min(idx + bytesPerRow, bytes.size)
            val slice = bytes.copyOfRange(idx, end)
            val hexCol = buildString {
                for (i in 0 until bytesPerRow) {
                    if (i > 0) append(' ')
                    if (i < slice.size) append(byteToHex(slice[i])) else append("  ")
                }
            }
            val bitsCol = buildString {
                for (i in slice.indices) {
                    if (i > 0) append(' ')
                    append(byteToBinaryString(slice[i]))
                }
            }
            val asciiCol = buildString(slice.size) {
                for (b in slice) append(byteToAsciiChar(b))
            }
            rows.add(
                BinaryRow(
                    offset = baseOffset + idx,
                    bytes = slice,
                    hexColumn = hexCol,
                    bitsColumn = bitsCol,
                    asciiColumn = asciiCol
                )
            )
            idx += bytesPerRow
        }
        return rows
    }

    fun formatFullDumpText(
        bytes: ByteArray,
        baseOffset: Long,
        mode: BinaryDisplayMode,
        bytesPerRow: Int = if (mode == BinaryDisplayMode.BITS) 4 else 8
    ): String {
        if (bytes.isEmpty()) return ""
        return when (mode) {
            BinaryDisplayMode.HEX_ASCII -> formatRows(bytes, baseOffset, bytesPerRow).joinToString("\n") { row ->
                "${row.offset.toString(16).uppercase(Locale.US).padStart(8, '0')}  ${row.hexColumn}  |${row.asciiColumn}|"
            }
            BinaryDisplayMode.BITS -> formatRows(bytes, baseOffset, bytesPerRow).joinToString("\n") { row ->
                "${row.offset.toString(16).uppercase(Locale.US).padStart(8, '0')}  ${row.bitsColumn}  |${row.asciiColumn}|"
            }
            BinaryDisplayMode.STRINGS -> extractPrintableStrings(bytes, baseOffset).joinToString("\n") { s ->
                "0x${s.offset.toString(16).uppercase(Locale.US).padStart(8, '0')}: ${s.value}"
            }
        }
    }

    fun readFileSlice(file: File, offset: Long, length: Int = DEFAULT_PAGE_SIZE): BinaryPageResult {
        if (!file.exists()) {
            return BinaryPageResult(
                bytes = ByteArray(0),
                offset = 0L,
                totalSize = 0L,
                magicSignature = "Unavailable",
                errorMessage = "File not found: ${file.absolutePath}"
            )
        }
        if (!file.isFile) {
            return BinaryPageResult(
                bytes = ByteArray(0),
                offset = 0L,
                totalSize = 0L,
                magicSignature = "Unavailable",
                errorMessage = "Not a regular file: ${file.absolutePath}"
            )
        }
        if (!file.canRead()) {
            return BinaryPageResult(
                bytes = ByteArray(0),
                offset = 0L,
                totalSize = file.length(),
                magicSignature = "Permission Denied",
                errorMessage = "Read permission denied for ${file.absolutePath}"
            )
        }

        return try {
            RandomAccessFile(file, "r").use { raf ->
                val totalSize = raf.length()
                val headerLen = min(32L, totalSize).toInt()
                val header = ByteArray(headerLen)
                if (headerLen > 0) {
                    raf.seek(0L)
                    raf.readFully(header)
                }
                val safeOffset = offset.coerceIn(0L, totalSize)
                val remaining = (totalSize - safeOffset).coerceAtLeast(0L)
                val readLen = min(length.toLong(), remaining).toInt()
                val buffer = ByteArray(readLen)
                if (readLen > 0) {
                    raf.seek(safeOffset)
                    var totalRead = 0
                    while (totalRead < readLen) {
                        val n = raf.read(buffer, totalRead, readLen - totalRead)
                        if (n <= 0) break
                        totalRead += n
                    }
                    val actual = if (totalRead == readLen) buffer else buffer.copyOf(totalRead)
                    BinaryPageResult(
                        bytes = actual,
                        offset = safeOffset,
                        totalSize = totalSize,
                        magicSignature = detectMagicSignature(header)
                    )
                } else {
                    BinaryPageResult(
                        bytes = ByteArray(0),
                        offset = safeOffset,
                        totalSize = totalSize,
                        magicSignature = detectMagicSignature(header)
                    )
                }
            }
        } catch (e: Exception) {
            BinaryPageResult(
                bytes = ByteArray(0),
                offset = 0L,
                totalSize = 0L,
                magicSignature = "Error",
                errorMessage = e.localizedMessage ?: "Failed to read file"
            )
        }
    }

    fun readByteArraySlice(data: ByteArray, offset: Long, length: Int = DEFAULT_PAGE_SIZE): BinaryPageResult {
        val totalSize = data.size.toLong()
        val safeOffset = offset.coerceIn(0L, totalSize).toInt()
        val end = min(safeOffset + length, data.size)
        val header = data.copyOfRange(0, min(32, data.size))
        return BinaryPageResult(
            bytes = data.copyOfRange(safeOffset, end),
            offset = safeOffset.toLong(),
            totalSize = totalSize,
            magicSignature = detectMagicSignature(header)
        )
    }

    fun readInputStreamSlice(
        openStream: () -> InputStream?,
        offset: Long,
        length: Int = DEFAULT_PAGE_SIZE,
        totalSizeHint: Long = -1L
    ): BinaryPageResult {
        return try {
            val stream = openStream()
                ?: return BinaryPageResult(
                    bytes = ByteArray(0),
                    offset = 0L,
                    totalSize = 0L,
                    magicSignature = "Unavailable",
                    errorMessage = "Unable to open input stream"
                )
            stream.use { input ->
                val header = ByteArray(32)
                var headerRead = 0
                while (headerRead < header.size) {
                    val r = input.read(header, headerRead, header.size - headerRead)
                    if (r <= 0) break
                    headerRead += r
                }
                val validHeader = header.copyOf(headerRead)
                val magic = detectMagicSignature(validHeader)

                val safeOffset = offset.coerceAtLeast(0L)
                val out = ByteArrayOutputStream()

                if (safeOffset < headerRead) {
                    val startInHeader = safeOffset.toInt()
                    val takeFromHeader = min(length, headerRead - startInHeader)
                    out.write(validHeader, startInHeader, takeFromHeader)
                } else {
                    var toSkip = safeOffset - headerRead
                    val skipBuf = ByteArray(8192)
                    while (toSkip > 0) {
                        val skipped = input.skip(toSkip)
                        if (skipped > 0) {
                            toSkip -= skipped
                        } else {
                            val r = input.read(skipBuf, 0, min(skipBuf.size.toLong(), toSkip).toInt())
                            if (r <= 0) break
                            toSkip -= r
                        }
                    }
                }

                val buf = ByteArray(min(4096, length.coerceAtLeast(1)))
                while (out.size() < length) {
                    val want = min(buf.size, length - out.size())
                    val r = input.read(buf, 0, want)
                    if (r <= 0) break
                    out.write(buf, 0, r)
                }

                val slice = out.toByteArray()
                val knownTotal = if (totalSizeHint >= 0L) {
                    totalSizeHint
                } else {
                    safeOffset + slice.size
                }
                BinaryPageResult(
                    bytes = slice,
                    offset = safeOffset,
                    totalSize = knownTotal,
                    magicSignature = magic
                )
            }
        } catch (e: Exception) {
            BinaryPageResult(
                bytes = ByteArray(0),
                offset = 0L,
                totalSize = 0L,
                magicSignature = "Error",
                errorMessage = e.localizedMessage ?: "Failed to read stream"
            )
        }
    }

    fun parseOffsetInput(input: String): Long? {
        val cleaned = input.trim().lowercase(Locale.US)
        if (cleaned.isEmpty()) return null
        return when {
            cleaned.startsWith("0x") -> cleaned.removePrefix("0x").toLongOrNull(16)
            cleaned.endsWith("h") -> cleaned.removeSuffix("h").toLongOrNull(16)
            else -> cleaned.toLongOrNull(10)
        }?.takeIf { it >= 0L }
    }

    fun parseSearchQuery(query: String, isHexQuery: Boolean): ByteArray? {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return null
        if (!isHexQuery) {
            return trimmed.toByteArray(Charsets.UTF_8)
        }
        val hexOnly = trimmed
            .replace("0x", "", ignoreCase = true)
            .replace(" ", "")
            .replace(":", "")
            .replace("-", "")
        if (hexOnly.isEmpty() || hexOnly.length % 2 != 0) return null
        val result = ByteArray(hexOnly.length / 2)
        for (i in result.indices) {
            val byteVal = hexOnly.substring(i * 2, i * 2 + 2).toIntOrNull(16) ?: return null
            result[i] = byteVal.toByte()
        }
        return result
    }

    fun findBytesInArray(data: ByteArray, pattern: ByteArray, startIndex: Int = 0): Int {
        if (pattern.isEmpty() || data.size < pattern.size) return -1
        val start = startIndex.coerceAtLeast(0)
        val limit = data.size - pattern.size
        for (i in start..limit) {
            var matched = true
            for (j in pattern.indices) {
                if (data[i + j] != pattern[j]) {
                    matched = false
                    break
                }
            }
            if (matched) return i
        }
        return -1
    }

    fun findBytesInFile(file: File, pattern: ByteArray, startOffset: Long = 0L): Long {
        if (pattern.isEmpty() || !file.exists() || !file.canRead()) return -1L
        return try {
            file.inputStream().use { stream ->
                findBytesInStream(stream, pattern, startOffset)
            }
        } catch (_: Exception) {
            -1L
        }
    }

    fun findBytesInStream(
        stream: InputStream,
        pattern: ByteArray,
        startOffset: Long = 0L,
        maxScanBytes: Long = 32L * 1024L * 1024L
    ): Long {
        if (pattern.isEmpty()) return -1L
        val safeStart = startOffset.coerceAtLeast(0L)
        var skippedTotal = 0L
        val skipBuf = ByteArray(8192)
        while (skippedTotal < safeStart) {
            val s = stream.skip(safeStart - skippedTotal)
            if (s > 0) {
                skippedTotal += s
            } else {
                val r = stream.read(skipBuf, 0, min(skipBuf.size.toLong(), safeStart - skippedTotal).toInt())
                if (r <= 0) return -1L
                skippedTotal += r
            }
        }

        val overlap = (pattern.size - 1).coerceAtLeast(0)
        val chunkSize = maxOf(8192, pattern.size * 2)
        val window = ByteArray(overlap + chunkSize)
        var carry = 0
        var scanned = 0L

        while (scanned < maxScanBytes) {
            val maxRead = min(chunkSize.toLong(), maxScanBytes - scanned).toInt()
            val read = stream.read(window, carry, maxRead)
            if (read <= 0) break
            val available = carry + read
            val matchIdx = findBytesInWindow(window, available, pattern)
            if (matchIdx >= 0) {
                return safeStart + scanned - carry + matchIdx
            }
            scanned += read
            if (available >= overlap && overlap > 0) {
                System.arraycopy(window, available - overlap, window, 0, overlap)
                carry = overlap
            } else {
                carry = 0
            }
        }
        return -1L
    }

    private fun findBytesInWindow(window: ByteArray, length: Int, pattern: ByteArray): Int {
        if (length < pattern.size) return -1
        val limit = length - pattern.size
        for (i in 0..limit) {
            var ok = true
            for (j in pattern.indices) {
                if (window[i + j] != pattern[j]) {
                    ok = false
                    break
                }
            }
            if (ok) return i
        }
        return -1
    }

    fun extractPrintableStrings(
        bytes: ByteArray,
        baseOffset: Long = 0L,
        minLength: Int = 4,
        maxStrings: Int = 300
    ): List<ExtractedString> {
        if (bytes.isEmpty()) return emptyList()
        val results = mutableListOf<ExtractedString>()
        val current = StringBuilder()
        var currentStartOffset = baseOffset

        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            if (v in 32..126) {
                if (current.isEmpty()) {
                    currentStartOffset = baseOffset + i
                }
                current.append(v.toChar())
            } else {
                if (current.length >= minLength) {
                    results.add(ExtractedString(currentStartOffset, current.toString()))
                    if (results.size >= maxStrings) return results
                }
                current.setLength(0)
            }
        }
        if (current.length >= minLength && results.size < maxStrings) {
            results.add(ExtractedString(currentStartOffset, current.toString()))
        }
        return results
    }
}
