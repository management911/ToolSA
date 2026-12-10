package com.example.data

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterOutputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Locale
import java.util.zip.Adler32
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

// ==================== DEX INSPECTOR ====================

data class DexClassSummary(
    val descriptor: String,
    val simpleName: String,
    val superClass: String,
    val accessFlags: Int,
    val sourceFile: String,
    val methodCount: Int,
    val fieldCount: Int
)

data class DexInspectionReport(
    val sourceName: String,
    val magic: String,
    val fileSize: Long,
    val stringCount: Int,
    val typeCount: Int,
    val protoCount: Int,
    val fieldCount: Int,
    val methodCount: Int,
    val classCount: Int,
    val classes: List<DexClassSummary>,
    val sampleStrings: List<String>,
    val sampleMethods: List<String>,
    val error: String? = null
)

object DexParser {

    fun inspectApkOrDex(file: File): List<DexInspectionReport> {
        if (!file.exists() || !file.isFile) return emptyList()
        if (file.name.endsWith(".dex", ignoreCase = true)) {
            return listOf(parseDexBytes(file.readBytes(), file.name))
        }
        val reports = mutableListOf<DexInspectionReport>()
        try {
            ZipFile(file).use { zip ->
                val entries = zip.entries()
                val dexEntries = mutableListOf<ZipEntry>()
                while (entries.hasMoreElements()) {
                    val ze = entries.nextElement()
                    if (!ze.isDirectory && ze.name.endsWith(".dex", ignoreCase = true)) {
                        dexEntries.add(ze)
                    }
                }
                dexEntries.sortBy { it.name }
                for (ze in dexEntries.take(8)) {
                    val bytes = zip.getInputStream(ze).use { it.readBytes() }
                    reports.add(parseDexBytes(bytes, ze.name))
                }
            }
        } catch (e: Exception) {
            reports.add(
                DexInspectionReport(
                    sourceName = file.name,
                    magic = "?",
                    fileSize = file.length(),
                    stringCount = 0, typeCount = 0, protoCount = 0,
                    fieldCount = 0, methodCount = 0, classCount = 0,
                    classes = emptyList(), sampleStrings = emptyList(), sampleMethods = emptyList(),
                    error = e.localizedMessage ?: "Failed to read DEX"
                )
            )
        }
        return reports
    }

    fun parseDexBytes(bytes: ByteArray, sourceName: String = "classes.dex"): DexInspectionReport {
        if (bytes.size < 112) {
            return DexInspectionReport(
                sourceName, "INVALID", bytes.size.toLong(),
                0, 0, 0, 0, 0, 0,
                emptyList(), emptyList(), emptyList(),
                error = "DEX file smaller than 112-byte header"
            )
        }
        val magicBytes = bytes.copyOfRange(0, 8)
        val magicText = String(magicBytes, Charsets.US_ASCII)
            .replace("\n", "\\n")
            .replace("\u0000", "\\0")
        if (!(bytes[0] == 'd'.code.toByte() && bytes[1] == 'e'.code.toByte() && bytes[2] == 'x'.code.toByte())) {
            return DexInspectionReport(
                sourceName, magicText, bytes.size.toLong(),
                0, 0, 0, 0, 0, 0,
                emptyList(), emptyList(), emptyList(),
                error = "Invalid DEX magic: $magicText"
            )
        }

        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val fileSize = buf.getInt(32).toLong() and 0xFFFFFFFFL
        val stringIdsSize = buf.getInt(56).coerceAtLeast(0)
        val stringIdsOff = buf.getInt(60).coerceAtLeast(0)
        val typeIdsSize = buf.getInt(64).coerceAtLeast(0)
        val typeIdsOff = buf.getInt(68).coerceAtLeast(0)
        val protoIdsSize = buf.getInt(72).coerceAtLeast(0)
        val fieldIdsSize = buf.getInt(80).coerceAtLeast(0)
        val methodIdsSize = buf.getInt(88).coerceAtLeast(0)
        val methodIdsOff = buf.getInt(92).coerceAtLeast(0)
        val classDefsSize = buf.getInt(96).coerceAtLeast(0)
        val classDefsOff = buf.getInt(100).coerceAtLeast(0)

        val strings = readStrings(bytes, buf, stringIdsSize.coerceAtMost(8000), stringIdsOff)
        val types = readTypes(bytes, buf, typeIdsSize.coerceAtMost(8000), typeIdsOff, strings)

        val classes = mutableListOf<DexClassSummary>()
        val maxClasses = classDefsSize.coerceAtMost(600)
        for (i in 0 until maxClasses) {
            val base = classDefsOff + i * 32
            if (base + 32 > bytes.size) break
            val classIdx = buf.getInt(base)
            val accessFlags = buf.getInt(base + 4)
            val superIdx = buf.getInt(base + 8)
            val sourceFileIdx = buf.getInt(base + 16)
            val classDataOff = buf.getInt(base + 24)

            val desc = types.getOrElse(classIdx) { "Lunknown/Class$i;" }
            val superDesc = if (superIdx in types.indices) types[superIdx] else "Ljava/lang/Object;"
            val srcName = if (sourceFileIdx in strings.indices) strings[sourceFileIdx] else ""

            var fieldCnt = 0
            var methodCnt = 0
            if (classDataOff in 1 until bytes.size) {
                val counts = readClassDataCounts(bytes, classDataOff)
                fieldCnt = counts.first
                methodCnt = counts.second
            }

            classes.add(
                DexClassSummary(
                    descriptor = desc,
                    simpleName = dexDescriptorToJava(desc),
                    superClass = dexDescriptorToJava(superDesc),
                    accessFlags = accessFlags,
                    sourceFile = srcName,
                    methodCount = methodCnt,
                    fieldCount = fieldCnt
                )
            )
        }

        val methods = mutableListOf<String>()
        val maxMethods = methodIdsSize.coerceAtMost(400)
        for (i in 0 until maxMethods) {
            val base = methodIdsOff + i * 8
            if (base + 8 > bytes.size) break
            val clsIdx = buf.getShort(base).toInt() and 0xFFFF
            val nameIdx = buf.getInt(base + 4)
            val clsName = dexDescriptorToJava(types.getOrElse(clsIdx) { "?" })
            val mName = strings.getOrElse(nameIdx) { "m$i" }
            methods.add("$clsName.$mName()")
        }

        val filteredStrings = strings
            .asSequence()
            .filter { it.length in 3..140 && !it.startsWith("[") && it.any { c -> c.isLetterOrDigit() } }
            .distinct()
            .take(300)
            .toList()

        return DexInspectionReport(
            sourceName = sourceName,
            magic = magicText,
            fileSize = fileSize,
            stringCount = stringIdsSize,
            typeCount = typeIdsSize,
            protoCount = protoIdsSize,
            fieldCount = fieldIdsSize,
            methodCount = methodIdsSize,
            classCount = classDefsSize,
            classes = classes,
            sampleStrings = filteredStrings,
            sampleMethods = methods
        )
    }

    private fun readStrings(bytes: ByteArray, buf: ByteBuffer, count: Int, offset: Int): List<String> {
        val result = ArrayList<String>(count)
        for (i in 0 until count) {
            val ptrOff = offset + i * 4
            if (ptrOff + 4 > bytes.size) break
            val dataOff = buf.getInt(ptrOff)
            if (dataOff < 0 || dataOff >= bytes.size) {
                result.add("")
                continue
            }
            var pos = dataOff
            // Skip ULEB128 utf16_size
            while (pos < bytes.size) {
                val b = bytes[pos++].toInt() and 0xFF
                if ((b and 0x80) == 0) break
            }
            val start = pos
            while (pos < bytes.size && bytes[pos] != 0.toByte()) {
                pos++
            }
            result.add(String(bytes, start, (pos - start).coerceAtLeast(0), Charsets.UTF_8))
        }
        return result
    }

    private fun readTypes(
        bytes: ByteArray,
        buf: ByteBuffer,
        count: Int,
        offset: Int,
        strings: List<String>
    ): List<String> {
        val result = ArrayList<String>(count)
        for (i in 0 until count) {
            val ptrOff = offset + i * 4
            if (ptrOff + 4 > bytes.size) break
            val strIdx = buf.getInt(ptrOff)
            result.add(strings.getOrElse(strIdx) { "" })
        }
        return result
    }

    private fun readClassDataCounts(bytes: ByteArray, startOffset: Int): Pair<Int, Int> {
        var pos = startOffset
        fun nextUleb(): Int {
            var res = 0
            var shift = 0
            while (pos < bytes.size && shift <= 28) {
                val b = bytes[pos++].toInt() and 0xFF
                res = res or ((b and 0x7F) shl shift)
                if ((b and 0x80) == 0) break
                shift += 7
            }
            return res
        }
        val staticFields = nextUleb()
        val instanceFields = nextUleb()
        val directMethods = nextUleb()
        val virtualMethods = nextUleb()
        return (staticFields + instanceFields) to (directMethods + virtualMethods)
    }

    fun dexDescriptorToJava(desc: String): String {
        return if (desc.startsWith("L") && desc.endsWith(";") && desc.length >= 3) {
            desc.substring(1, desc.length - 1).replace('/', '.')
        } else {
            desc
        }
    }

    /**
     * Recalculates DEX SHA-1 signature (bytes 12..31) and Adler32 checksum (bytes 8..11)
     * after hex or binary edits so the modified classes*.dex remains valid on Android.
     */
    fun repairDexHeader(dexBytes: ByteArray): ByteArray? {
        if (dexBytes.size < 112) return null
        if (dexBytes[0] != 'd'.code.toByte() ||
            dexBytes[1] != 'e'.code.toByte() ||
            dexBytes[2] != 'x'.code.toByte() ||
            dexBytes[3] != '\n'.code.toByte()
        ) {
            return null
        }
        val repaired = dexBytes.copyOf()
        // Update file_size at offset 32..35
        ByteBuffer.wrap(repaired).order(ByteOrder.LITTLE_ENDIAN).putInt(32, repaired.size)
        // SHA-1 over bytes [32 .. size)
        val sha1 = MessageDigest.getInstance("SHA-1")
        sha1.update(repaired, 32, repaired.size - 32)
        val digest = sha1.digest()
        System.arraycopy(digest, 0, repaired, 12, 20)
        // Adler32 over bytes [12 .. size)
        val adler = Adler32()
        adler.update(repaired, 12, repaired.size - 12)
        val checksum = adler.value.toInt()
        ByteBuffer.wrap(repaired).order(ByteOrder.LITTLE_ENDIAN).putInt(8, checksum)
        return repaired
    }
}

// ==================== RESOURCES.ARSC INSPECTOR ====================

data class ArscInspectionReport(
    val packageCount: Int,
    val primaryPackageName: String,
    val globalStringCount: Int,
    val sampleStrings: List<String>,
    val error: String? = null
)

object ArscParser {
    fun parseArscFromApkOrFile(file: File): ArscInspectionReport {
        return try {
            val bytes = if (file.name.endsWith(".arsc", ignoreCase = true)) {
                file.readBytes()
            } else {
                ZipFile(file).use { zip ->
                    val entry = zip.getEntry("resources.arsc")
                        ?: return ArscInspectionReport(0, "", 0, emptyList(), "resources.arsc not found in APK")
                    zip.getInputStream(entry).use { it.readBytes() }
                }
            }
            parseArscBytes(bytes)
        } catch (e: Exception) {
            ArscInspectionReport(0, "", 0, emptyList(), e.localizedMessage)
        }
    }

    fun parseArscBytes(bytes: ByteArray): ArscInspectionReport {
        if (bytes.size < 12) {
            return ArscInspectionReport(0, "", 0, emptyList(), "Invalid resources.arsc size")
        }
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val tableType = buf.getShort(0).toInt() and 0xFFFF
        if (tableType != 0x0002) {
            return ArscInspectionReport(0, "", 0, emptyList(), "Not a RES_TABLE_TYPE header")
        }
        val headerSize = buf.getShort(2).toInt() and 0xFFFF
        val packageCount = buf.getInt(8).coerceAtLeast(0)

        var pos = headerSize
        var globalStringCount = 0
        val strings = mutableListOf<String>()
        var primaryPkg = ""

        while (pos + 8 <= bytes.size) {
            val chunkType = buf.getShort(pos).toInt() and 0xFFFF
            val chunkHeaderSize = buf.getShort(pos + 2).toInt() and 0xFFFF
            val chunkSize = buf.getInt(pos + 4)
            if (chunkSize < 8 || pos + chunkSize > bytes.size) break

            if (chunkType == 0x0001 && chunkHeaderSize >= 28 && globalStringCount == 0) {
                // Global String Pool
                globalStringCount = buf.getInt(pos + 8).coerceAtLeast(0)
                val flags = buf.getInt(pos + 16)
                val isUtf8 = (flags and (1 shl 8)) != 0
                val stringsStart = buf.getInt(pos + 20)
                val offsetTableBase = pos + chunkHeaderSize
                val dataBase = pos + stringsStart
                val limit = globalStringCount.coerceAtMost(200)
                for (i in 0 until limit) {
                    if (offsetTableBase + i * 4 + 4 > pos + chunkSize) break
                    val strOff = buf.getInt(offsetTableBase + i * 4)
                    val abs = dataBase + strOff
                    if (abs in 0 until bytes.size - 2) {
                        val decoded = decodeStringPoolEntry(bytes, abs, isUtf8)
                        if (decoded.isNotBlank()) strings.add(decoded)
                    }
                }
            } else if (chunkType == 0x0200 && chunkHeaderSize >= 268 && primaryPkg.isEmpty()) {
                // RES_TABLE_PACKAGE_TYPE (UTF-16LE 128 chars at offset +12)
                val nameBytes = bytes.copyOfRange(pos + 12, (pos + 12 + 256).coerceAtMost(bytes.size))
                val raw = String(nameBytes, Charsets.UTF_16LE)
                primaryPkg = raw.substringBefore('\u0000')
            }

            pos += chunkSize
        }

        return ArscInspectionReport(
            packageCount = packageCount,
            primaryPackageName = primaryPkg,
            globalStringCount = globalStringCount,
            sampleStrings = strings
        )
    }

    private fun decodeStringPoolEntry(bytes: ByteArray, offset: Int, isUtf8: Boolean): String {
        return try {
            if (isUtf8) {
                var p = offset
                // UTF-16 length (1 or 2 bytes)
                if ((bytes[p].toInt() and 0x80) != 0) p += 2 else p += 1
                // UTF-8 byte length
                var len = bytes[p++].toInt() and 0xFF
                if ((len and 0x80) != 0 && p < bytes.size) {
                    len = ((len and 0x7F) shl 8) or (bytes[p++].toInt() and 0xFF)
                }
                val safeLen = len.coerceIn(0, (bytes.size - p).coerceAtLeast(0))
                String(bytes, p, safeLen, Charsets.UTF_8)
            } else {
                val len = ((bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8))
                    .coerceIn(0, ((bytes.size - offset - 2) / 2).coerceAtLeast(0))
                String(bytes, offset + 2, len * 2, Charsets.UTF_16LE)
            }
        } catch (_: Exception) {
            ""
        }
    }
}

// ==================== TEXT DIFF ENGINE ====================

enum class DiffLineType { EQUAL, ADDED, REMOVED }

data class DiffLine(
    val type: DiffLineType,
    val leftLineNum: Int?,
    val rightLineNum: Int?,
    val text: String
)

data class TextDiffReport(
    val leftTitle: String,
    val rightTitle: String,
    val addedCount: Int,
    val removedCount: Int,
    val equalCount: Int,
    val lines: List<DiffLine>
)

object TextDiffEngine {
    fun computeDiff(
        leftText: String,
        rightText: String,
        leftTitle: String = "Left",
        rightTitle: String = "Right",
        maxLines: Int = 600
    ): TextDiffReport {
        val a = leftText.lines().take(maxLines)
        val b = rightText.lines().take(maxLines)
        val m = a.size
        val n = b.size
        val dp = Array(m + 1) { IntArray(n + 1) }

        for (i in m - 1 downTo 0) {
            for (j in n - 1 downTo 0) {
                dp[i][j] = if (a[i] == b[j]) {
                    dp[i + 1][j + 1] + 1
                } else {
                    maxOf(dp[i + 1][j], dp[i][j + 1])
                }
            }
        }

        val diffLines = mutableListOf<DiffLine>()
        var i = 0
        var j = 0
        var added = 0
        var removed = 0
        var equal = 0

        while (i < m && j < n) {
            if (a[i] == b[j]) {
                diffLines.add(DiffLine(DiffLineType.EQUAL, i + 1, j + 1, a[i]))
                equal++
                i++
                j++
            } else if (dp[i + 1][j] >= dp[i][j + 1]) {
                diffLines.add(DiffLine(DiffLineType.REMOVED, i + 1, null, a[i]))
                removed++
                i++
            } else {
                diffLines.add(DiffLine(DiffLineType.ADDED, null, j + 1, b[j]))
                added++
                j++
            }
        }
        while (i < m) {
            diffLines.add(DiffLine(DiffLineType.REMOVED, i + 1, null, a[i]))
            removed++
            i++
        }
        while (j < n) {
            diffLines.add(DiffLine(DiffLineType.ADDED, null, j + 1, b[j]))
            added++
            j++
        }

        return TextDiffReport(leftTitle, rightTitle, added, removed, equal, diffLines)
    }
}

// ==================== APK SIGNER ENGINE (JAR v1 SIGNATURE) ====================

data class ApkSignResult(
    val success: Boolean,
    val signedFilePath: String = "",
    val entriesSigned: Int = 0,
    val message: String = ""
)

object ApkSignerEngine {
    fun signArchive(
        keystoreRootDir: File,
        inputArchive: File,
        outputArchive: File,
        zipAlignStored: Boolean = true,
        onProgress: (done: Int, total: Int, entryName: String) -> Unit = { _, _, _ -> }
    ): ApkSignResult {
        return ApkCertificateManager.signApkWithActiveCertificate(
            keystoreRootDir = keystoreRootDir,
            inputApk = inputArchive,
            outputApk = outputArchive,
            zipAlignStored = zipAlignStored,
            onProgress = onProgress
        )
    }

    fun base64Encode(input: ByteArray): String {
        val table = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        val sb = StringBuilder(((input.size + 2) / 3) * 4)
        var i = 0
        while (i < input.size) {
            val b0 = input[i++].toInt() and 0xFF
            val hasB1 = i < input.size
            val b1 = if (hasB1) input[i++].toInt() and 0xFF else 0
            val hasB2 = i < input.size
            val b2 = if (hasB2) input[i++].toInt() and 0xFF else 0
            sb.append(table[b0 shr 2])
            sb.append(table[((b0 and 0x03) shl 4) or (b1 shr 4)])
            sb.append(if (hasB1) table[((b1 and 0x0F) shl 2) or (b2 shr 6)] else '=')
            sb.append(if (hasB2) table[b2 and 0x3F] else '=')
        }
        return sb.toString()
    }
}

// ==================== APK BUILDER / REBUILDER / ZIPALIGN / SIGNATURE VERIFIER ====================

class CountingOutputStream(out: OutputStream) : FilterOutputStream(out) {
    var bytesWritten: Long = 0L
        private set

    override fun write(b: Int) {
        out.write(b)
        bytesWritten++
    }

    override fun write(b: ByteArray) {
        out.write(b)
        bytesWritten += b.size
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        out.write(b, off, len)
        bytesWritten += len
    }
}

data class ApkUnpackResult(
    val success: Boolean,
    val workspaceDir: String = "",
    val extractedFiles: Int = 0,
    val storedEntries: Set<String> = emptySet(),
    val message: String = ""
)

data class ApkRebuildResult(
    val success: Boolean,
    val outputApkPath: String = "",
    val entriesWritten: Int = 0,
    val alignedEntries: Int = 0,
    val signed: Boolean = false,
    val message: String = ""
)

data class ApkSignatureVerification(
    val apkName: String,
    val isSignedV1: Boolean,
    val hasV2V3Block: Boolean,
    val manifestEntriesCount: Int,
    val verifiedCount: Int,
    val tamperedOrMissing: List<String>,
    val summary: String
)

object ApkBuilderEngine {
    private const val STORED_MANIFEST_META = ".mt_stored_entries.txt"

    fun prepareAlignedEntry(
        name: String,
        bytes: ByteArray,
        stored: Boolean,
        zipAlign: Boolean,
        zout: ZipOutputStream,
        countingOut: CountingOutputStream
    ): ZipEntry {
        val entry = ZipEntry(name)
        if (stored) {
            entry.method = ZipEntry.STORED
            entry.size = bytes.size.toLong()
            entry.compressedSize = bytes.size.toLong()
            val crc = CRC32().apply { update(bytes) }
            entry.crc = crc.value
            if (zipAlign) {
                zout.flush()
                val align = if (name.endsWith(".so", ignoreCase = true)) 4096 else 4
                val nameLen = name.toByteArray(Charsets.UTF_8).size
                val headerPlusName = 30L + nameLen
                val dataOffset = countingOut.bytesWritten + headerPlusName
                val mod = (dataOffset % align).toInt()
                val pad = if (mod == 0) 0 else (align - mod)
                if (pad > 0) {
                    entry.extra = ByteArray(pad)
                }
            }
        }
        return entry
    }

    fun unpackApkToWorkspace(
        apkFile: File,
        workspaceDir: File,
        onProgress: (done: Int, total: Int, entryName: String) -> Unit = { _, _, _ -> }
    ): ApkUnpackResult {
        if (!apkFile.exists() || !apkFile.isFile) {
            return ApkUnpackResult(false, message = "ملف APK غير موجود.")
        }
        return try {
            if (workspaceDir.exists()) workspaceDir.deleteRecursively()
            workspaceDir.mkdirs()
            val storedNames = linkedSetOf<String>()
            var extracted = 0
            val canonicalRoot = workspaceDir.canonicalFile

            ZipFile(apkFile).use { zip ->
                val entries = mutableListOf<ZipEntry>()
                val en = zip.entries()
                while (en.hasMoreElements()) entries.add(en.nextElement())
                val total = entries.size.coerceAtLeast(1)

                for ((idx, ze) in entries.withIndex()) {
                    val outFile = File(workspaceDir, ze.name).canonicalFile
                    if (!outFile.path.startsWith(canonicalRoot.path)) continue
                    if (ze.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        outFile.parentFile?.mkdirs()
                        zip.getInputStream(ze).use { inp ->
                            FileOutputStream(outFile).use { out -> inp.copyTo(out) }
                        }
                        if (ze.method == ZipEntry.STORED) {
                            storedNames.add(ze.name)
                        }
                        extracted++
                    }
                    onProgress(idx + 1, total, ze.name)
                }
            }
            if (storedNames.isNotEmpty()) {
                File(workspaceDir, STORED_MANIFEST_META).writeText(storedNames.joinToString("\n"))
            }
            ApkUnpackResult(
                success = true,
                workspaceDir = workspaceDir.absolutePath,
                extractedFiles = extracted,
                storedEntries = storedNames,
                message = "تم تفريغ APK ($extracted ملف) في: ${workspaceDir.name}"
            )
        } catch (e: Exception) {
            ApkUnpackResult(false, message = "فشل تفريغ APK: ${e.localizedMessage}")
        }
    }

    fun rebuildApkFromWorkspace(
        workspaceDir: File,
        outputApk: File,
        keystoreRootDir: File,
        zipAlign: Boolean = true,
        signAfterBuild: Boolean = true,
        autoRepairDex: Boolean = true,
        onProgress: (done: Int, total: Int, entryName: String) -> Unit = { _, _, _ -> }
    ): ApkRebuildResult {
        if (!workspaceDir.exists() || !workspaceDir.isDirectory) {
            return ApkRebuildResult(false, message = "مجلد مشروع APK غير موجود.")
        }
        return try {
            val storedMetaFile = File(workspaceDir, STORED_MANIFEST_META)
            val storedSet = if (storedMetaFile.exists()) {
                storedMetaFile.readLines().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
            } else emptySet()

            val allFiles = workspaceDir.walkTopDown()
                .filter { it.isFile }
                .map { file ->
                    val rel = file.relativeTo(workspaceDir).path.replace('\\', '/')
                    file to rel
                }
                .filter { (_, rel) ->
                    rel != STORED_MANIFEST_META &&
                        !isSignatureMetaInfEntry(rel)
                }
                .sortedBy { it.second }
                .toList()

            if (allFiles.isEmpty()) {
                return ApkRebuildResult(false, message = "مجلد المشروع فارغ ولا يحتوي على ملفات APK.")
            }

            val unsignedTemp = if (signAfterBuild) {
                File(outputApk.parentFile ?: workspaceDir.parentFile, "${outputApk.name}.unsigned_${System.currentTimeMillis()}.apk")
            } else outputApk

            unsignedTemp.parentFile?.mkdirs()
            var alignedCount = 0
            val total = allFiles.size
            val countingOut = CountingOutputStream(FileOutputStream(unsignedTemp))
            ZipOutputStream(countingOut).use { zout ->
                for ((idx, pair) in allFiles.withIndex()) {
                    val (file, rel) = pair
                    var bytes = file.readBytes()
                    if (autoRepairDex && rel.endsWith(".dex", ignoreCase = true)) {
                        DexParser.repairDexHeader(bytes)?.let { bytes = it }
                    }
                    val shouldStore = rel in storedSet ||
                        rel.equals("resources.arsc", ignoreCase = true)
                    if (shouldStore && zipAlign) alignedCount++
                    val ze = prepareAlignedEntry(
                        name = rel,
                        bytes = bytes,
                        stored = shouldStore,
                        zipAlign = zipAlign,
                        zout = zout,
                        countingOut = countingOut
                    )
                    zout.putNextEntry(ze)
                    zout.write(bytes)
                    zout.closeEntry()
                    onProgress(idx + 1, total, rel)
                }
            }

            if (signAfterBuild) {
                val signRes = ApkSignerEngine.signArchive(
                    keystoreRootDir = keystoreRootDir,
                    inputArchive = unsignedTemp,
                    outputArchive = outputApk,
                    zipAlignStored = zipAlign,
                    onProgress = onProgress
                )
                unsignedTemp.delete()
                if (!signRes.success) {
                    return ApkRebuildResult(false, message = signRes.message)
                }
            }

            ApkRebuildResult(
                success = true,
                outputApkPath = outputApk.absolutePath,
                entriesWritten = allFiles.size,
                alignedEntries = alignedCount,
                signed = signAfterBuild,
                message = "تم إعادة تجميع ${outputApk.name} (${allFiles.size} ملف)" +
                    (if (zipAlign) " + محاذاة Zipalign" else "") +
                    (if (signAfterBuild) " + توقيع رقمي" else "")
            )
        } catch (e: Exception) {
            ApkRebuildResult(false, message = "فشل إعادة التجميع: ${e.localizedMessage}")
        }
    }

    fun zipAlignApk(
        inputApk: File,
        outputApk: File,
        onProgress: (done: Int, total: Int, entryName: String) -> Unit = { _, _, _ -> }
    ): ApkRebuildResult {
        if (!inputApk.exists() || !inputApk.isFile) {
            return ApkRebuildResult(false, message = "ملف APK غير موجود.")
        }
        return try {
            var written = 0
            var aligned = 0
            outputApk.parentFile?.mkdirs()
            ZipFile(inputApk).use { zip ->
                val list = mutableListOf<ZipEntry>()
                val en = zip.entries()
                while (en.hasMoreElements()) {
                    val ze = en.nextElement()
                    if (!ze.isDirectory) list.add(ze)
                }
                val total = list.size.coerceAtLeast(1)
                val countingOut = CountingOutputStream(FileOutputStream(outputApk))
                ZipOutputStream(countingOut).use { zout ->
                    for ((idx, ze) in list.withIndex()) {
                        val bytes = zip.getInputStream(ze).use { it.readBytes() }
                        val store = ze.method == ZipEntry.STORED ||
                            ze.name.equals("resources.arsc", ignoreCase = true)
                        if (store) aligned++
                        val outEntry = prepareAlignedEntry(ze.name, bytes, store, true, zout, countingOut)
                        zout.putNextEntry(outEntry)
                        zout.write(bytes)
                        zout.closeEntry()
                        written++
                        onProgress(idx + 1, total, ze.name)
                    }
                }
            }
            ApkRebuildResult(
                success = true,
                outputApkPath = outputApk.absolutePath,
                entriesWritten = written,
                alignedEntries = aligned,
                signed = false,
                message = "تمت محاذاة $aligned مدخل Stored (4-byte/4KB Zipalign) في ${outputApk.name}"
            )
        } catch (e: Exception) {
            if (outputApk.exists()) outputApk.delete()
            ApkRebuildResult(false, message = "فشل محاذاة APK: ${e.localizedMessage}")
        }
    }

    fun stripSignatures(inputApk: File, outputApk: File): ApkSignResult {
        if (!inputApk.exists() || !inputApk.isFile) {
            return ApkSignResult(false, message = "ملف الحزمة غير موجود.")
        }
        return try {
            var kept = 0
            outputApk.parentFile?.mkdirs()
            val countingOut = CountingOutputStream(FileOutputStream(outputApk))
            ZipFile(inputApk).use { zip ->
                ZipOutputStream(countingOut).use { zout ->
                    val en = zip.entries()
                    while (en.hasMoreElements()) {
                        val ze = en.nextElement()
                        if (ze.isDirectory || isSignatureMetaInfEntry(ze.name)) continue
                        val bytes = zip.getInputStream(ze).use { it.readBytes() }
                        val outEntry = prepareAlignedEntry(
                            name = ze.name,
                            bytes = bytes,
                            stored = ze.method == ZipEntry.STORED,
                            zipAlign = true,
                            zout = zout,
                            countingOut = countingOut
                        )
                        zout.putNextEntry(outEntry)
                        zout.write(bytes)
                        zout.closeEntry()
                        kept++
                    }
                }
            }
            ApkSignResult(true, outputApk.absolutePath, kept, "تمت إزالة التوقيع القديم وحفظ ${outputApk.name}")
        } catch (e: Exception) {
            if (outputApk.exists()) outputApk.delete()
            ApkSignResult(false, message = "فشل إزالة التوقيع: ${e.localizedMessage}")
        }
    }

    fun updateOrReplaceZipEntry(
        archiveFile: File,
        entryPath: String,
        newBytes: ByteArray,
        autoFixDex: Boolean = true
    ): Boolean {
        if (!archiveFile.exists() || !archiveFile.isFile) return false
        val cleanEntry = entryPath.trimStart('/')
        val payload = if (autoFixDex && cleanEntry.endsWith(".dex", ignoreCase = true)) {
            DexParser.repairDexHeader(newBytes) ?: newBytes
        } else newBytes

        val tempOut = File(archiveFile.parentFile, "${archiveFile.name}.upd_${System.currentTimeMillis()}")
        var replaced = false
        return try {
            val countingOut = CountingOutputStream(FileOutputStream(tempOut))
            ZipFile(archiveFile).use { zip ->
                ZipOutputStream(countingOut).use { zout ->
                    val en = zip.entries()
                    while (en.hasMoreElements()) {
                        val ze = en.nextElement()
                        if (ze.isDirectory) continue
                        val isTarget = ze.name == cleanEntry
                        val bytes = if (isTarget) {
                            replaced = true
                            payload
                        } else {
                            zip.getInputStream(ze).use { it.readBytes() }
                        }
                        val store = ze.method == ZipEntry.STORED ||
                            ze.name.equals("resources.arsc", ignoreCase = true)
                        val outEntry = prepareAlignedEntry(ze.name, bytes, store, true, zout, countingOut)
                        zout.putNextEntry(outEntry)
                        zout.write(bytes)
                        zout.closeEntry()
                    }
                    if (!replaced) {
                        val store = cleanEntry.equals("resources.arsc", ignoreCase = true)
                        val outEntry = prepareAlignedEntry(cleanEntry, payload, store, true, zout, countingOut)
                        zout.putNextEntry(outEntry)
                        zout.write(payload)
                        zout.closeEntry()
                    }
                }
            }
            if (!archiveFile.delete() || !tempOut.renameTo(archiveFile)) {
                tempOut.delete()
                return false
            }
            true
        } catch (_: Exception) {
            if (tempOut.exists()) tempOut.delete()
            false
        }
    }

    fun deleteZipEntry(archiveFile: File, entryPath: String): Boolean {
        if (!archiveFile.exists() || !archiveFile.isFile) return false
        val cleanEntry = entryPath.trimStart('/')
        val tempOut = File(archiveFile.parentFile, "${archiveFile.name}.del_${System.currentTimeMillis()}")
        var removed = false
        return try {
            val countingOut = CountingOutputStream(FileOutputStream(tempOut))
            ZipFile(archiveFile).use { zip ->
                ZipOutputStream(countingOut).use { zout ->
                    val en = zip.entries()
                    while (en.hasMoreElements()) {
                        val ze = en.nextElement()
                        if (ze.isDirectory) continue
                        if (ze.name == cleanEntry || ze.name.startsWith("$cleanEntry/")) {
                            removed = true
                            continue
                        }
                        val bytes = zip.getInputStream(ze).use { it.readBytes() }
                        val store = ze.method == ZipEntry.STORED ||
                            ze.name.equals("resources.arsc", ignoreCase = true)
                        val outEntry = prepareAlignedEntry(ze.name, bytes, store, true, zout, countingOut)
                        zout.putNextEntry(outEntry)
                        zout.write(bytes)
                        zout.closeEntry()
                    }
                }
            }
            if (!removed) {
                tempOut.delete()
                return false
            }
            if (!archiveFile.delete() || !tempOut.renameTo(archiveFile)) {
                tempOut.delete()
                return false
            }
            true
        } catch (_: Exception) {
            if (tempOut.exists()) tempOut.delete()
            false
        }
    }

    fun verifyApkSignatures(apkFile: File): ApkSignatureVerification {
        if (!apkFile.exists() || !apkFile.isFile) {
            return ApkSignatureVerification(apkFile.name, false, false, 0, 0, emptyList(), "الملف غير موجود.")
        }
        val v2Result = ApkSignatureSchemeV2.verifyV2Signature(apkFile)
        val hasV2V3 = (v2Result.hasV2Block && v2Result.isValid) || v2Result.hasV3Block
        var isV1 = false
        var manifestCount = 0
        var verifiedCount = 0
        val mismatches = mutableListOf<String>()

        if (v2Result.hasV2Block && !v2Result.isValid && !v2Result.error.isNullOrBlank()) {
            mismatches.add("توقيع V2: ${v2Result.error}")
        }

        try {
            ZipFile(apkFile).use { zip ->
                val mfEntry = zip.getEntry("META-INF/MANIFEST.MF")
                val hasCertBlock = zip.entries().asSequence().any {
                    val u = it.name.uppercase(Locale.US)
                    u.startsWith("META-INF/") && '/' !in u.removePrefix("META-INF/") &&
                        (u.endsWith(".RSA") || u.endsWith(".DSA") || u.endsWith(".EC"))
                }
                val hasSf = zip.entries().asSequence().any {
                    val u = it.name.uppercase(Locale.US)
                    u.startsWith("META-INF/") && '/' !in u.removePrefix("META-INF/") && u.endsWith(".SF")
                }
                isV1 = mfEntry != null && hasSf && hasCertBlock

                if (mfEntry != null) {
                    val rawMf = zip.getInputStream(mfEntry).use { String(it.readBytes(), Charsets.UTF_8) }
                    val sections = rawMf.split("\r\n\r\n", "\n\n")
                    val sha256 = MessageDigest.getInstance("SHA-256")
                    val sha1 = MessageDigest.getInstance("SHA-1")

                    for (sec in sections) {
                        val unfolded = sec.replace("\r\n ", "").replace("\n ", "")
                        val lines = unfolded.lines()
                        val nameLine = lines.firstOrNull { it.startsWith("Name:") } ?: continue
                        val entryName = nameLine.removePrefix("Name:").trim()
                        val sha256Line = lines.firstOrNull { it.startsWith("SHA-256-Digest:") }
                        val sha1Line = lines.firstOrNull { it.startsWith("SHA1-Digest:") || it.startsWith("SHA-1-Digest:") }
                        if (sha256Line == null && sha1Line == null) continue

                        manifestCount++
                        val ze = zip.getEntry(entryName)
                        if (ze == null) {
                            mismatches.add("مفقود: $entryName")
                            continue
                        }
                        val bytes = zip.getInputStream(ze).use { it.readBytes() }
                        val ok = when {
                            sha256Line != null -> {
                                val expected = sha256Line.substringAfter(":").trim()
                                val actual = ApkSignerEngine.base64Encode(sha256.digest(bytes))
                                expected == actual
                            }
                            sha1Line != null -> {
                                val expected = sha1Line.substringAfter(":").trim()
                                val actual = ApkSignerEngine.base64Encode(sha1.digest(bytes))
                                expected == actual
                            }
                            else -> false
                        }
                        if (ok) verifiedCount++ else mismatches.add("تطابق مكسور: $entryName")
                    }
                }
            }
        } catch (e: Exception) {
            return ApkSignatureVerification(
                apkFile.name, isV1, hasV2V3, manifestCount, verifiedCount, mismatches,
                "خطأ أثناء فحص التوقيع: ${e.localizedMessage}"
            )
        }

        val schemeLabel = buildList {
            if (isV1) add("V1 (JAR)")
            if (v2Result.hasV2Block && v2Result.isValid) add("V2 (APK Sig Block)")
            else if (v2Result.hasV3Block) add("V3 (APK Sig Block)")
        }.ifEmpty { listOf("غير موقّع (Unsigned)") }.joinToString(" + ")

        val summary = "التوقيع: $schemeLabel • مفحوص: $verifiedCount/$manifestCount" +
            if (mismatches.isNotEmpty()) " • أخطاء: ${mismatches.size}" else " • سليم"

        return ApkSignatureVerification(
            apkName = apkFile.name,
            isSignedV1 = isV1,
            hasV2V3Block = hasV2V3,
            manifestEntriesCount = manifestCount,
            verifiedCount = verifiedCount,
            tamperedOrMissing = mismatches,
            summary = summary
        )
    }

    private fun isSignatureMetaInfEntry(name: String): Boolean {
        val upper = name.uppercase(Locale.US)
        if (!upper.startsWith("META-INF/")) return false
        val rel = upper.removePrefix("META-INF/")
        if ('/' in rel) return false
        return rel == "MANIFEST.MF" ||
            rel.endsWith(".SF") ||
            rel.endsWith(".RSA") ||
            rel.endsWith(".DSA") ||
            rel.endsWith(".EC") ||
            rel.endsWith(".SIG") ||
            rel.endsWith(".IDSIG")
    }
}

// ==================== DUAL-PANE FILE OPERATIONS, HASHES, REGEX SEARCH & HEX PATCH ====================

data class FileHashesReport(
    val fileName: String,
    val filePath: String,
    val sizeBytes: Long,
    val crc32: String,
    val md5: String,
    val sha1: String,
    val sha256: String
)

data class ContentSearchHit(
    val filePath: String,
    val fileName: String,
    val lineNumber: Int,
    val linePreview: String
)

object MtFileOperations {

    fun computeHashes(file: File): FileHashesReport? {
        if (!file.exists() || !file.isFile || !file.canRead()) return null
        return try {
            val crc = CRC32()
            val md5 = MessageDigest.getInstance("MD5")
            val sha1 = MessageDigest.getInstance("SHA-1")
            val sha256 = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(16 * 1024)
            FileInputStream(file).use { inp ->
                var n = inp.read(buf)
                while (n > 0) {
                    crc.update(buf, 0, n)
                    md5.update(buf, 0, n)
                    sha1.update(buf, 0, n)
                    sha256.update(buf, 0, n)
                    n = inp.read(buf)
                }
            }
            fun ByteArray.toHex(): String = joinToString("") { "%02x".format(Locale.US, it) }
            FileHashesReport(
                fileName = file.name,
                filePath = file.absolutePath,
                sizeBytes = file.length(),
                crc32 = crc.value.toString(16).uppercase(Locale.US).padStart(8, '0'),
                md5 = md5.digest().toHex(),
                sha1 = sha1.digest().toHex(),
                sha256 = sha256.digest().toHex()
            )
        } catch (_: Exception) {
            null
        }
    }

    fun copyOrMovePaths(
        sources: List<String>,
        destinationDir: String,
        move: Boolean,
        fsApi: ShizukuFileSystemApi,
        onProgress: (done: Int, total: Int, currentName: String) -> Unit = { _, _, _ -> }
    ): Pair<Int, Int> {
        var okCount = 0
        var failCount = 0
        val total = sources.size.coerceAtLeast(1)

        // Destination inside ZIP/APK: archive.apk!/sub/
        if (destinationDir.contains("!/")) {
            val zipPath = destinationDir.substringBefore("!/")
            val subPrefix = destinationDir.substringAfter("!/").trim('/').let { if (it.isEmpty()) "" else "$it/" }
            val archiveFile = File(zipPath)
            for ((idx, srcPath) in sources.withIndex()) {
                val srcFile = File(srcPath)
                var ok = false
                if (!srcPath.contains("!/") && srcFile.exists() && srcFile.canRead()) {
                    if (srcFile.isFile) {
                        val bytes = try { srcFile.readBytes() } catch (_: Exception) { null }
                        if (bytes != null) {
                            ok = ApkBuilderEngine.updateOrReplaceZipEntry(
                                archiveFile = archiveFile,
                                entryPath = "$subPrefix${srcFile.name}",
                                newBytes = bytes,
                                autoFixDex = true
                            )
                            if (ok && move) srcFile.delete()
                        }
                    } else if (srcFile.isDirectory) {
                        var subOk = true
                        val parent = srcFile.parentFile ?: srcFile
                        srcFile.walkTopDown().filter { it.isFile && it.canRead() }.forEach { child ->
                            val rel = child.relativeTo(parent).path.replace('\\', '/')
                            if (!ApkBuilderEngine.updateOrReplaceZipEntry(archiveFile, "$subPrefix$rel", child.readBytes(), true)) {
                                subOk = false
                            }
                        }
                        ok = subOk
                        if (ok && move) srcFile.deleteRecursively()
                    }
                }
                if (ok) okCount++ else failCount++
                onProgress(idx + 1, total, srcFile.name)
            }
            return okCount to failCount
        }

        val cleanDestDir = DefaultShizukuFileSystemApi.normalizePath(destinationDir)

        for ((idx, srcPath) in sources.withIndex()) {
            // Source inside ZIP/APK -> extract to cleanDestDir
            if (srcPath.contains("!/")) {
                val zipPath = srcPath.substringBefore("!/")
                val entryPath = srcPath.substringAfter("!/").trimStart('/')
                val entryName = entryPath.substringAfterLast('/')
                var ok = false
                try {
                    ZipFile(File(zipPath)).use { zip ->
                        val ze = zip.getEntry(entryPath)
                        if (ze != null && !ze.isDirectory) {
                            val outDir = File(cleanDestDir).apply { mkdirs() }
                            val destFile = File(outDir, entryName)
                            zip.getInputStream(ze).use { inp ->
                                FileOutputStream(destFile).use { out -> inp.copyTo(out) }
                            }
                            ok = true
                            if (move) ApkBuilderEngine.deleteZipEntry(File(zipPath), entryPath)
                        }
                    }
                } catch (_: Exception) {
                }
                if (ok) okCount++ else failCount++
                onProgress(idx + 1, total, entryName)
                continue
            }

            val srcFile = File(srcPath)
            val targetPath = if (cleanDestDir == "/") "/${srcFile.name}" else "$cleanDestDir/${srcFile.name}"
            val destFile = File(targetPath)

            val doneDirect = try {
                if (srcFile.exists() && srcFile.canRead()) {
                    destFile.parentFile?.mkdirs()
                    if (srcFile.isDirectory) {
                        srcFile.copyRecursively(destFile, overwrite = true)
                        if (move) srcFile.deleteRecursively()
                        true
                    } else {
                        srcFile.copyTo(destFile, overwrite = true)
                        if (move) srcFile.delete()
                        true
                    }
                } else false
            } catch (_: Exception) {
                false
            }

            val succeeded = if (doneDirect) {
                true
            } else {
                val qSrc = DefaultShizukuFileSystemApi.posixQuote(srcPath)
                val qDst = DefaultShizukuFileSystemApi.posixQuote(targetPath)
                val qDir = DefaultShizukuFileSystemApi.posixQuote(cleanDestDir)
                val op = if (move) "mv -f $qSrc $qDst" else "cp -rf $qSrc $qDst"
                fsApi.runShellCommand("mkdir -p $qDir && $op").success
            }

            if (succeeded) okCount++ else failCount++
            onProgress(idx + 1, total, srcFile.name)
        }
        return okCount to failCount
    }

    fun compressPathsToZip(
        sources: List<String>,
        outputZipFile: File,
        onProgress: (done: Int, total: Int, entryName: String) -> Unit = { _, _, _ -> }
    ): Int {
        val allFiles = mutableListOf<Pair<File, String>>()
        for (src in sources) {
            val root = File(src)
            if (!root.exists()) continue
            if (root.isFile) {
                allFiles.add(root to root.name)
            } else if (root.isDirectory) {
                val baseParent = root.parentFile ?: root
                root.walkTopDown().filter { it.isFile && it.canRead() }.forEach { child ->
                    val rel = child.relativeTo(baseParent).path.replace('\\', '/')
                    allFiles.add(child to rel)
                }
            }
        }
        if (allFiles.isEmpty()) return 0

        outputZipFile.parentFile?.mkdirs()
        var written = 0
        val total = allFiles.size
        ZipOutputStream(FileOutputStream(outputZipFile)).use { zos ->
            for ((idx, pair) in allFiles.withIndex()) {
                val (file, relPath) = pair
                try {
                    zos.putNextEntry(ZipEntry(relPath))
                    FileInputStream(file).use { it.copyTo(zos) }
                    zos.closeEntry()
                    written++
                } catch (_: Exception) {
                }
                onProgress(idx + 1, total, relPath)
            }
        }
        return written
    }

    fun extractZipToDirectory(
        zipFile: File,
        destDir: File,
        onProgress: (done: Int, total: Int, entryName: String) -> Unit = { _, _, _ -> }
    ): Int {
        if (!zipFile.exists()) return 0
        destDir.mkdirs()
        var extracted = 0
        val destCanonical = destDir.canonicalFile
        ZipFile(zipFile).use { zip ->
            val entries = mutableListOf<ZipEntry>()
            val en = zip.entries()
            while (en.hasMoreElements()) entries.add(en.nextElement())
            val total = entries.size.coerceAtLeast(1)

            for ((idx, ze) in entries.withIndex()) {
                val target = File(destDir, ze.name).canonicalFile
                if (!target.path.startsWith(destCanonical.path)) continue
                if (ze.isDirectory) {
                    target.mkdirs()
                } else {
                    target.parentFile?.mkdirs()
                    zip.getInputStream(ze).use { inp ->
                        FileOutputStream(target).use { out -> inp.copyTo(out) }
                    }
                    extracted++
                }
                onProgress(idx + 1, total, ze.name)
            }
        }
        return extracted
    }

    fun listZipAsRomFiles(zipFile: File, internalSubPath: String = ""): List<RomFile> {
        if (!zipFile.exists()) return emptyList()
        val prefix = internalSubPath.trim('/').let { if (it.isEmpty()) "" else "$it/" }
        val dirs = LinkedHashSet<String>()
        val files = mutableListOf<RomFile>()

        try {
            ZipFile(zipFile).use { zip ->
                val en = zip.entries()
                while (en.hasMoreElements()) {
                    val ze = en.nextElement()
                    val name = ze.name.trimStart('/')
                    if (!name.startsWith(prefix)) continue
                    val rest = name.removePrefix(prefix).trimEnd('/')
                    if (rest.isEmpty()) continue
                    if ('/' in rest) {
                        val firstDir = rest.substringBefore('/')
                        dirs.add(firstDir)
                    } else if (ze.isDirectory) {
                        dirs.add(rest)
                    } else {
                        files.add(
                            RomFile(
                                name = rest,
                                path = "${zipFile.absolutePath}!/$name",
                                size = ze.size.coerceAtLeast(0L),
                                isDirectory = false,
                                permissions = 644,
                                owner = "zip",
                                group = "entry"
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {
        }

        val dirItems = dirs.map { dirName ->
            val sub = if (prefix.isEmpty()) dirName else "$prefix$dirName"
            RomFile(
                name = dirName,
                path = "${zipFile.absolutePath}!/$sub",
                size = 0L,
                isDirectory = true,
                permissions = 755,
                owner = "zip",
                group = "dir"
            )
        }
        return (dirItems + files).sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
    }

    fun batchRename(
        paths: List<String>,
        findRegex: String,
        replaceWith: String,
        prefix: String,
        suffix: String,
        addIndexNumber: Boolean,
        fsApi: ShizukuFileSystemApi,
        onProgress: (done: Int, total: Int, name: String) -> Unit = { _, _, _ -> }
    ): Int {
        var renamed = 0
        val total = paths.size.coerceAtLeast(1)
        val regex = if (findRegex.isNotBlank()) {
            try { Regex(findRegex) } catch (_: Exception) { null }
        } else null

        for ((idx, srcPath) in paths.withIndex()) {
            val file = File(srcPath)
            val oldName = file.name
            val ext = if (!file.isDirectory && oldName.contains('.')) ".${oldName.substringAfterLast('.')}" else ""
            val base = if (ext.isNotEmpty()) oldName.removeSuffix(ext) else oldName

            var newBase = if (regex != null) regex.replace(base, replaceWith) else base
            if (prefix.isNotEmpty()) newBase = "$prefix$newBase"
            if (suffix.isNotEmpty()) newBase = "$newBase$suffix"
            if (addIndexNumber) newBase = "${newBase}_${idx + 1}"

            val newName = "$newBase$ext"
            if (newName.isNotBlank() && newName != oldName) {
                val dest = File(file.parentFile, newName)
                val ok = try {
                    file.renameTo(dest)
                } catch (_: Exception) {
                    false
                } || fsApi.runShellCommand(
                    "mv ${DefaultShizukuFileSystemApi.posixQuote(srcPath)} ${DefaultShizukuFileSystemApi.posixQuote(dest.absolutePath)}"
                ).success
                if (ok) renamed++
            }
            onProgress(idx + 1, total, newName)
        }
        return renamed
    }

    fun regexSearchContent(
        directoryPath: String,
        pattern: String,
        useRegex: Boolean,
        maxHits: Int = 150
    ): List<ContentSearchHit> {
        val dir = File(directoryPath)
        if (!dir.exists() || !dir.isDirectory) return emptyList()
        val matcher = if (useRegex) {
            try { Regex(pattern, RegexOption.IGNORE_CASE) } catch (_: Exception) { return emptyList() }
        } else null

        val hits = mutableListOf<ContentSearchHit>()
        dir.walkTopDown()
            .maxDepth(4)
            .filter { it.isFile && it.canRead() && it.length() in 1..(1024 * 1024) }
            .forEach { file ->
                if (hits.size >= maxHits) return hits
                try {
                    file.bufferedReader().useLines { lines ->
                        var lineNum = 0
                        for (line in lines) {
                            lineNum++
                            val matched = if (matcher != null) matcher.containsMatchIn(line)
                            else line.contains(pattern, ignoreCase = true)
                            if (matched) {
                                hits.add(
                                    ContentSearchHit(
                                        filePath = file.absolutePath,
                                        fileName = file.name,
                                        lineNumber = lineNum,
                                        linePreview = line.trim().take(160)
                                    )
                                )
                                if (hits.size >= maxHits) break
                            }
                        }
                    }
                } catch (_: Exception) {
                }
            }
        return hits
    }

    fun patchHexBytesAtOffset(
        file: File,
        offset: Long,
        hexBytesInput: String,
        autoRepairDex: Boolean = true
    ): Boolean {
        val parsed = BinaryFileReader.parseSearchQuery(hexBytesInput, isHexQuery = true) ?: return false
        if (parsed.isEmpty() || offset < 0L || !file.exists() || !file.isFile) return false
        return try {
            RandomAccessFile(file, "rw").use { raf ->
                if (offset + parsed.size > raf.length()) return false
                raf.seek(offset)
                raf.write(parsed)
            }
            if (autoRepairDex && file.name.endsWith(".dex", ignoreCase = true)) {
                val repaired = DexParser.repairDexHeader(file.readBytes())
                if (repaired != null) file.writeBytes(repaired)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun patchHexBytesSmart(
        pathOrZipEntry: String,
        offset: Long,
        hexBytesInput: String,
        autoRepairDex: Boolean = true
    ): Boolean {
        if (!pathOrZipEntry.contains("!/")) {
            return patchHexBytesAtOffset(File(pathOrZipEntry), offset, hexBytesInput, autoRepairDex)
        }
        val zipPath = pathOrZipEntry.substringBefore("!/")
        val entryPath = pathOrZipEntry.substringAfter("!/").trimStart('/')
        val parsed = BinaryFileReader.parseSearchQuery(hexBytesInput, isHexQuery = true) ?: return false
        if (parsed.isEmpty() || offset < 0L) return false
        val zipFile = File(zipPath)
        if (!zipFile.exists()) return false
        return try {
            val origBytes = ZipFile(zipFile).use { zip ->
                val ze = zip.getEntry(entryPath) ?: return false
                zip.getInputStream(ze).use { it.readBytes() }
            }
            if (offset + parsed.size > origBytes.size) return false
            val patched = origBytes.copyOf()
            System.arraycopy(parsed, 0, patched, offset.toInt(), parsed.size)
            ApkBuilderEngine.updateOrReplaceZipEntry(zipFile, entryPath, patched, autoFixDex = autoRepairDex)
        } catch (_: Exception) {
            false
        }
    }

    fun replaceAllBytesInArray(
        source: ByteArray,
        findPattern: ByteArray,
        replacement: ByteArray
    ): Pair<ByteArray, Int> {
        if (findPattern.isEmpty() || source.size < findPattern.size) return source to 0
        val out = ByteArrayOutputStream(source.size)
        var i = 0
        var count = 0
        while (i <= source.size - findPattern.size) {
            var matched = true
            for (j in findPattern.indices) {
                if (source[i + j] != findPattern[j]) {
                    matched = false
                    break
                }
            }
            if (matched) {
                out.write(replacement)
                i += findPattern.size
                count++
            } else {
                out.write(source[i].toInt())
                i++
            }
        }
        while (i < source.size) {
            out.write(source[i].toInt())
            i++
        }
        return out.toByteArray() to count
    }
}

enum class MtSortMode(val labelAr: String) {
    NAME("الاسم"),
    SIZE("الحجم"),
    TYPE("الامتداد")
}

data class MtPaneState(
    val id: Int,
    val currentPath: String = "/",
    val entries: List<RomFile> = emptyList(),
    val selectedPaths: Set<String> = emptySet(),
    val filterQuery: String = "",
    val sortMode: MtSortMode = MtSortMode.NAME,
    val backend: FsExecutionBackend = FsExecutionBackend.STANDARD_IO,
    val errorMessage: String? = null
)

data class OperationProgressState(
    val isActive: Boolean = false,
    val title: String = "",
    val currentItem: String = "",
    val completed: Int = 0,
    val total: Int = 0,
    val isIndeterminate: Boolean = false
) {
    val fraction: Float
        get() = if (total > 0) (completed.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
    val percent: Int
        get() = (fraction * 100f).toInt().coerceIn(0, 100)
}
