package com.example.data

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

/**
 * Detailed read-only verification report for a binary file (ELF32/ELF64 + MD5 & SHA-256).
 */
data class BinaryVerificationReport(
    val filePath: String,
    val exists: Boolean,
    val isReadable: Boolean,
    val sizeBytes: Long,
    val sha256: String?,
    val md5: String? = null,
    val isValidElf: Boolean,
    val elfClass: String,
    val endianness: String,
    val elfType: String,
    val architecture: String,
    val headersWithinBounds: Boolean,
    val summaryMessage: String,
    val timestampMillis: Long = System.currentTimeMillis()
)

/**
 * Comparison report comparing pre-operation and post-operation binary snapshots.
 */
data class BinaryComparisonReport(
    val beforeReport: BinaryVerificationReport,
    val afterReport: BinaryVerificationReport,
    val beforeSha256: String?,
    val afterSha256: String?,
    val beforeMd5: String? = beforeReport.md5,
    val afterMd5: String? = afterReport.md5,
    val expectedOriginalSha256Matched: Boolean,
    val hashChanged: Boolean,
    val bothValidElf: Boolean,
    val architectureConsistent: Boolean,
    val isSuccess: Boolean,
    val details: String
)

data class BinaryHashPair(
    val md5: String,
    val sha256: String
)

/**
 * Strictly read-only utility for computing MD5/SHA-256 hashes and validating ELF binary headers.
 * Does not modify files, execute shell commands, or perform any binary patching.
 */
object BinaryIntegrityVerifier {

    private const val ELF_MAGIC_0: Byte = 0x7F
    private const val ELF_MAGIC_1: Byte = 'E'.code.toByte()
    private const val ELF_MAGIC_2: Byte = 'L'.code.toByte()
    private const val ELF_MAGIC_3: Byte = 'F'.code.toByte()

    private const val ELF_CLASS_32 = 1
    private const val ELF_CLASS_64 = 2

    private const val ELF_DATA_LSB = 1
    private const val ELF_DATA_MSB = 2

    private const val HEADER_READ_LIMIT = 64
    private const val STREAM_BUFFER_SIZE = 8192

    fun computeHashes(file: File): BinaryHashPair? {
        if (!file.exists() || !file.isFile || !file.canRead()) return null
        return try {
            val md5Digest = MessageDigest.getInstance("MD5")
            val sha256Digest = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { input ->
                val buffer = ByteArray(STREAM_BUFFER_SIZE)
                var bytesRead: Int
                while (input.read(buffer).also { bytesRead = it } != -1) {
                    md5Digest.update(buffer, 0, bytesRead)
                    sha256Digest.update(buffer, 0, bytesRead)
                }
            }
            BinaryHashPair(
                md5 = md5Digest.digest().toHexString(),
                sha256 = sha256Digest.digest().toHexString()
            )
        } catch (_: Exception) {
            null
        }
    }

    fun computeHashes(bytes: ByteArray): BinaryHashPair {
        val md5Digest = MessageDigest.getInstance("MD5")
        val sha256Digest = MessageDigest.getInstance("SHA-256")
        return BinaryHashPair(
            md5 = md5Digest.digest(bytes).toHexString(),
            sha256 = sha256Digest.digest(bytes).toHexString()
        )
    }

    fun computeSha256(file: File): String? = computeHashes(file)?.sha256

    fun computeSha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).toHexString()

    fun computeMd5(file: File): String? = computeHashes(file)?.md5

    fun computeMd5(bytes: ByteArray): String =
        MessageDigest.getInstance("MD5").digest(bytes).toHexString()

    fun verifyElfBinary(file: File): BinaryVerificationReport {
        val path = file.absolutePath
        if (!file.exists() || !file.isFile) {
            return BinaryVerificationReport(
                filePath = path,
                exists = false,
                isReadable = false,
                sizeBytes = 0L,
                sha256 = null,
                md5 = null,
                isValidElf = false,
                elfClass = "Unknown",
                endianness = "Unknown",
                elfType = "Unknown",
                architecture = "Unknown",
                headersWithinBounds = false,
                summaryMessage = "File does not exist or is not a regular file."
            )
        }

        if (!file.canRead()) {
            return BinaryVerificationReport(
                filePath = path,
                exists = true,
                isReadable = false,
                sizeBytes = file.length(),
                sha256 = null,
                md5 = null,
                isValidElf = false,
                elfClass = "Unknown",
                endianness = "Unknown",
                elfType = "Unknown",
                architecture = "Unknown",
                headersWithinBounds = false,
                summaryMessage = "File is not readable with current permissions."
            )
        }

        val sizeBytes = file.length()
        val hashes = computeHashes(file)
        val headerBytes = ByteArray(HEADER_READ_LIMIT)
        val headerRead = try {
            FileInputStream(file).use { it.read(headerBytes) }
        } catch (_: Exception) {
            -1
        }

        val trimmedHeader = if (headerRead > 0) headerBytes.copyOf(headerRead) else ByteArray(0)
        return parseElfHeaderReport(
            filePath = path,
            sizeBytes = sizeBytes,
            sha256 = hashes?.sha256,
            md5 = hashes?.md5,
            header = trimmedHeader
        )
    }

    fun verifyElfBinary(inputStream: InputStream, filePath: String): BinaryVerificationReport {
        return try {
            val md5Digest = MessageDigest.getInstance("MD5")
            val sha256Digest = MessageDigest.getInstance("SHA-256")
            val headerCollector = ByteArrayOutputStream(HEADER_READ_LIMIT)
            var totalBytes = 0L
            val buffer = ByteArray(STREAM_BUFFER_SIZE)
            var bytesRead: Int
            while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                if (headerCollector.size() < HEADER_READ_LIMIT) {
                    val toCopy = minOf(bytesRead, HEADER_READ_LIMIT - headerCollector.size())
                    headerCollector.write(buffer, 0, toCopy)
                }
                md5Digest.update(buffer, 0, bytesRead)
                sha256Digest.update(buffer, 0, bytesRead)
                totalBytes += bytesRead
            }
            parseElfHeaderReport(
                filePath = filePath,
                sizeBytes = totalBytes,
                sha256 = sha256Digest.digest().toHexString(),
                md5 = md5Digest.digest().toHexString(),
                header = headerCollector.toByteArray()
            )
        } catch (e: Exception) {
            BinaryVerificationReport(
                filePath = filePath,
                exists = false,
                isReadable = false,
                sizeBytes = 0L,
                sha256 = null,
                md5 = null,
                isValidElf = false,
                elfClass = "Unknown",
                endianness = "Unknown",
                elfType = "Unknown",
                architecture = "Unknown",
                headersWithinBounds = false,
                summaryMessage = "Unable to read stream: ${e.localizedMessage ?: "unknown error"}"
            )
        }
    }

    fun verifyElfBinary(bytes: ByteArray, filePath: String = "<memory>"): BinaryVerificationReport {
        val hashes = computeHashes(bytes)
        val header = bytes.copyOf(minOf(bytes.size, HEADER_READ_LIMIT))
        return parseElfHeaderReport(
            filePath = filePath,
            sizeBytes = bytes.size.toLong(),
            sha256 = hashes.sha256,
            md5 = hashes.md5,
            header = header
        )
    }

    fun verifyBeforeAndAfter(
        beforeSnapshot: BinaryVerificationReport,
        afterFile: File,
        expectedOriginalSha256: String? = null
    ): BinaryComparisonReport {
        val afterReport = verifyElfBinary(afterFile)
        return compareReports(beforeSnapshot, afterReport, expectedOriginalSha256)
    }

    fun verifyBeforeAndAfter(
        beforeSnapshot: BinaryVerificationReport,
        afterSnapshot: BinaryVerificationReport,
        expectedOriginalSha256: String? = null
    ): BinaryComparisonReport = compareReports(beforeSnapshot, afterSnapshot, expectedOriginalSha256)

    fun verifyBeforeAndAfter(
        beforeFile: File,
        afterFile: File,
        expectedOriginalSha256: String? = null
    ): BinaryComparisonReport {
        val beforeReport = verifyElfBinary(beforeFile)
        val afterReport = verifyElfBinary(afterFile)
        return compareReports(beforeReport, afterReport, expectedOriginalSha256)
    }

    fun verifyBeforeAndAfter(
        beforeBytes: ByteArray,
        afterBytes: ByteArray,
        filePath: String = "<memory>",
        expectedOriginalSha256: String? = null
    ): BinaryComparisonReport {
        val beforeReport = verifyElfBinary(beforeBytes, filePath)
        val afterReport = verifyElfBinary(afterBytes, filePath)
        return compareReports(beforeReport, afterReport, expectedOriginalSha256)
    }

    private fun compareReports(
        beforeReport: BinaryVerificationReport,
        afterReport: BinaryVerificationReport,
        expectedOriginalSha256: String?
    ): BinaryComparisonReport {
        val beforeHash = beforeReport.sha256
        val afterHash = afterReport.sha256

        val expectedMatched = if (expectedOriginalSha256.isNullOrBlank()) {
            true
        } else {
            beforeHash != null && beforeHash.equals(expectedOriginalSha256.trim(), ignoreCase = true)
        }

        val hashChanged = beforeHash != null && afterHash != null && !beforeHash.equals(afterHash, ignoreCase = true)
        val bothValidElf = beforeReport.isValidElf && afterReport.isValidElf
        val archConsistent = bothValidElf &&
            beforeReport.elfClass == afterReport.elfClass &&
            beforeReport.architecture == afterReport.architecture &&
            beforeReport.endianness == afterReport.endianness

        val isSuccess = expectedMatched &&
            bothValidElf &&
            archConsistent &&
            afterReport.headersWithinBounds &&
            hashChanged

        val details = buildString {
            when {
                !beforeReport.exists || !beforeReport.isReadable ->
                    append("Pre-operation binary is unavailable or unreadable. ")
                !expectedMatched ->
                    append("Pre-operation SHA-256 does not match the expected baseline hash. ")
                !afterReport.exists || !afterReport.isReadable ->
                    append("Post-operation binary is unavailable or unreadable. ")
                !afterReport.isValidElf ->
                    append("Post-operation binary failed ELF header validation. ")
                !afterReport.headersWithinBounds ->
                    append("Post-operation ELF program/section header tables exceed file bounds. ")
                !archConsistent ->
                    append("ELF class/architecture changed unexpectedly (${beforeReport.architecture} -> ${afterReport.architecture}). ")
                !hashChanged ->
                    append("MD5 & SHA-256 digests are unchanged between Before and After snapshots.")
                else ->
                    append("Integrity verified: valid ${afterReport.elfClass} ${afterReport.architecture} ELF with updated MD5 & SHA-256.")
            }
        }.trim()

        return BinaryComparisonReport(
            beforeReport = beforeReport,
            afterReport = afterReport,
            beforeSha256 = beforeHash,
            afterSha256 = afterHash,
            beforeMd5 = beforeReport.md5,
            afterMd5 = afterReport.md5,
            expectedOriginalSha256Matched = expectedMatched,
            hashChanged = hashChanged,
            bothValidElf = bothValidElf,
            architectureConsistent = archConsistent,
            isSuccess = isSuccess,
            details = details
        )
    }

    private fun parseElfHeaderReport(
        filePath: String,
        sizeBytes: Long,
        sha256: String?,
        md5: String?,
        header: ByteArray
    ): BinaryVerificationReport {
        if (header.size < 16 ||
            header[0] != ELF_MAGIC_0 ||
            header[1] != ELF_MAGIC_1 ||
            header[2] != ELF_MAGIC_2 ||
            header[3] != ELF_MAGIC_3
        ) {
            return BinaryVerificationReport(
                filePath = filePath,
                exists = true,
                isReadable = true,
                sizeBytes = sizeBytes,
                sha256 = sha256,
                md5 = md5,
                isValidElf = false,
                elfClass = "Invalid",
                endianness = "Invalid",
                elfType = "Not ELF",
                architecture = "Unknown",
                headersWithinBounds = false,
                summaryMessage = "Invalid ELF magic bytes."
            )
        }

        val eiClass = header[4].toInt() and 0xFF
        val eiData = header[5].toInt() and 0xFF

        val elfClassLabel = when (eiClass) {
            ELF_CLASS_32 -> "ELF32"
            ELF_CLASS_64 -> "ELF64"
            else -> "Unknown"
        }

        val byteOrder = when (eiData) {
            ELF_DATA_LSB -> ByteOrder.LITTLE_ENDIAN
            ELF_DATA_MSB -> ByteOrder.BIG_ENDIAN
            else -> null
        }

        val endiannessLabel = when (eiData) {
            ELF_DATA_LSB -> "Little-Endian"
            ELF_DATA_MSB -> "Big-Endian"
            else -> "Unknown"
        }

        val minHeaderSize = when (eiClass) {
            ELF_CLASS_32 -> 52
            ELF_CLASS_64 -> 64
            else -> Int.MAX_VALUE
        }

        if (byteOrder == null || header.size < minHeaderSize || sizeBytes < minHeaderSize) {
            return BinaryVerificationReport(
                filePath = filePath,
                exists = true,
                isReadable = true,
                sizeBytes = sizeBytes,
                sha256 = sha256,
                md5 = md5,
                isValidElf = false,
                elfClass = elfClassLabel,
                endianness = endiannessLabel,
                elfType = "Truncated",
                architecture = "Unknown",
                headersWithinBounds = false,
                summaryMessage = "Truncated or unsupported ELF header."
            )
        }

        val buf = ByteBuffer.wrap(header).order(byteOrder)
        val eType = buf.getShort(16).toInt() and 0xFFFF
        val eMachine = buf.getShort(18).toInt() and 0xFFFF

        val elfTypeLabel = when (eType) {
            1 -> "Relocatable (.o)"
            2 -> "Executable"
            3 -> "Shared Object (.so)"
            4 -> "Core"
            else -> "Type($eType)"
        }

        val archLabel = when (eMachine) {
            3 -> "x86 (EM_386)"
            40 -> "ARM (EM_ARM)"
            62 -> "x86_64 (EM_X86_64)"
            183 -> "ARM64 (EM_AARCH64)"
            243 -> "RISC-V (EM_RISCV)"
            else -> "Machine($eMachine)"
        }

        val headersInBounds = if (eiClass == ELF_CLASS_64) {
            val ePhoff = buf.getLong(32)
            val eShoff = buf.getLong(40)
            val eEhsize = buf.getShort(52).toInt() and 0xFFFF
            val ePhentsize = buf.getShort(54).toInt() and 0xFFFF
            val ePhnum = buf.getShort(56).toInt() and 0xFFFF
            val eShentsize = buf.getShort(58).toInt() and 0xFFFF
            val eShnum = buf.getShort(60).toInt() and 0xFFFF
            validateTableBounds(
                fileSize = sizeBytes,
                ehSize = eEhsize,
                minEhSize = 64,
                phOff = ePhoff,
                phEntSize = ePhentsize,
                phNum = ePhnum,
                shOff = eShoff,
                shEntSize = eShentsize,
                shNum = eShnum
            )
        } else {
            val ePhoff = (buf.getInt(28).toLong()) and 0xFFFFFFFFL
            val eShoff = (buf.getInt(32).toLong()) and 0xFFFFFFFFL
            val eEhsize = buf.getShort(40).toInt() and 0xFFFF
            val ePhentsize = buf.getShort(42).toInt() and 0xFFFF
            val ePhnum = buf.getShort(44).toInt() and 0xFFFF
            val eShentsize = buf.getShort(46).toInt() and 0xFFFF
            val eShnum = buf.getShort(48).toInt() and 0xFFFF
            validateTableBounds(
                fileSize = sizeBytes,
                ehSize = eEhsize,
                minEhSize = 52,
                phOff = ePhoff,
                phEntSize = ePhentsize,
                phNum = ePhnum,
                shOff = eShoff,
                shEntSize = eShentsize,
                shNum = eShnum
            )
        }

        val isValidElf = headersInBounds
        val summary = if (isValidElf) {
            "Valid $elfClassLabel $elfTypeLabel ($archLabel, $endiannessLabel), $sizeBytes bytes."
        } else {
            "ELF header parsed ($elfClassLabel $archLabel), but header tables are out of bounds."
        }

        return BinaryVerificationReport(
            filePath = filePath,
            exists = true,
            isReadable = true,
            sizeBytes = sizeBytes,
            sha256 = sha256,
            md5 = md5,
            isValidElf = isValidElf,
            elfClass = elfClassLabel,
            endianness = endiannessLabel,
            elfType = elfTypeLabel,
            architecture = archLabel,
            headersWithinBounds = headersInBounds,
            summaryMessage = summary
        )
    }

    private fun validateTableBounds(
        fileSize: Long,
        ehSize: Int,
        minEhSize: Int,
        phOff: Long,
        phEntSize: Int,
        phNum: Int,
        shOff: Long,
        shEntSize: Int,
        shNum: Int
    ): Boolean {
        if (ehSize < minEhSize || ehSize.toLong() > fileSize) return false
        if (phOff < 0L || shOff < 0L) return false

        if (phNum > 0) {
            if (phEntSize <= 0) return false
            val phTotal = phEntSize.toLong() * phNum.toLong()
            if (phOff > fileSize - phTotal) return false
        }

        if (shNum > 0) {
            if (shEntSize <= 0) return false
            val shTotal = shEntSize.toLong() * shNum.toLong()
            if (shOff > fileSize - shTotal) return false
        }

        return true
    }

    private fun ByteArray.toHexString(): String {
        val hexChars = CharArray(size * 2)
        val digits = "0123456789abcdef"
        for (i in indices) {
            val v = this[i].toInt() and 0xFF
            hexChars[i * 2] = digits[v ushr 4]
            hexChars[i * 2 + 1] = digits[v and 0x0F]
        }
        return String(hexChars)
    }
}
