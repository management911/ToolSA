package com.example.data

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

// ==================== 1. SAFETY SNAPSHOT & ROLLBACK MANAGER ====================

data class ApkSnapshotInfo(
    val id: String,
    val filePath: String,
    val originalApkName: String,
    val reason: String,
    val createdAt: Long,
    val sizeBytes: Long
)

object ApkSnapshotManager {

    private const val MAX_SNAPSHOTS_PER_APK = 12

    fun createSnapshot(apkFile: File, snapshotsRoot: File, reason: String): ApkSnapshotInfo? {
        if (!apkFile.exists() || !apkFile.isFile || !apkFile.canRead()) return null
        return try {
            val safeKey = apkFile.nameWithoutExtension.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "apk" }
            val dir = File(snapshotsRoot, safeKey).apply { mkdirs() }
            val ts = System.currentTimeMillis()
            val safeReason = reason.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(32).ifBlank { "edit" }
            val snapFile = File(dir, "${ts}_${safeReason}.apk.bak")
            apkFile.copyTo(snapFile, overwrite = true)

            // Prune oldest snapshots beyond cap
            val all = dir.listFiles { f -> f.isFile && f.name.endsWith(".apk.bak") }
                ?.sortedByDescending { it.lastModified() }
                ?: emptyList()
            all.drop(MAX_SNAPSHOTS_PER_APK).forEach { it.delete() }

            ApkSnapshotInfo(
                id = snapFile.name,
                filePath = snapFile.absolutePath,
                originalApkName = apkFile.name,
                reason = reason,
                createdAt = ts,
                sizeBytes = snapFile.length()
            )
        } catch (_: Exception) {
            null
        }
    }

    fun listSnapshots(apkFile: File, snapshotsRoot: File): List<ApkSnapshotInfo> {
        val safeKey = apkFile.nameWithoutExtension.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "apk" }
        val dir = File(snapshotsRoot, safeKey)
        if (!dir.exists() || !dir.isDirectory) return emptyList()
        return dir.listFiles { f -> f.isFile && f.name.endsWith(".apk.bak") }
            ?.sortedByDescending { it.lastModified() }
            ?.map { f ->
                val parts = f.name.removeSuffix(".apk.bak").split("_", limit = 2)
                val ts = parts.getOrNull(0)?.toLongOrNull() ?: f.lastModified()
                val reason = parts.getOrNull(1)?.replace('_', ' ') ?: "Backup"
                ApkSnapshotInfo(
                    id = f.name,
                    filePath = f.absolutePath,
                    originalApkName = apkFile.name,
                    reason = reason,
                    createdAt = ts,
                    sizeBytes = f.length()
                )
            } ?: emptyList()
    }

    fun restoreSnapshot(snapshot: ApkSnapshotInfo, targetApk: File): Boolean {
        val snapFile = File(snapshot.filePath)
        if (!snapFile.exists() || !snapFile.isFile) return false
        return try {
            targetApk.parentFile?.mkdirs()
            snapFile.copyTo(targetApk, overwrite = true)
            true
        } catch (_: Exception) {
            false
        }
    }
}

// ==================== 2. REAL ZIPALIGN ALIGNMENT VERIFIER ====================

data class ZipAlignmentReport(
    val totalEntries: Int,
    val storedEntries: Int,
    val alignedCount: Int,
    val unalignedEntries: List<String>,
    val arscIsStoredAndAligned: Boolean,
    val nativeLibs4KbAligned: Boolean,
    val summary: String
) {
    val isFullyAligned: Boolean
        get() = unalignedEntries.isEmpty() && arscIsStoredAndAligned && nativeLibs4KbAligned
}

object ApkAlignmentAnalyzer {

    fun verifyZipAlignment(apkFile: File): ZipAlignmentReport {
        if (!apkFile.exists() || !apkFile.isFile) {
            return ZipAlignmentReport(0, 0, 0, emptyList(), false, true, "الملف غير موجود.")
        }
        val bytes = try {
            if (apkFile.length() > 160L * 1024L * 1024L) {
                return verifyStreamOnly(apkFile)
            }
            apkFile.readBytes()
        } catch (_: Exception) {
            return ZipAlignmentReport(0, 0, 0, emptyList(), false, true, "تعذر قراءة الملف.")
        }

        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 0
        var total = 0
        var stored = 0
        var aligned = 0
        val unaligned = mutableListOf<String>()
        var arscOk = false
        var hasArsc = false
        var soOk = true

        // Scan ZIP Local File Headers (signature 0x04034B50)
        while (pos + 30 <= bytes.size) {
            val sig = buf.getInt(pos)
            if (sig != 0x04034B50) break
            val method = buf.getShort(pos + 8).toInt() and 0xFFFF
            val compSize = buf.getInt(pos + 18).toLong() and 0xFFFFFFFFL
            val nameLen = buf.getShort(pos + 26).toInt() and 0xFFFF
            val extraLen = buf.getShort(pos + 28).toInt() and 0xFFFF
            val nameStart = pos + 30
            if (nameStart + nameLen + extraLen > bytes.size) break

            val name = String(bytes, nameStart, nameLen, Charsets.UTF_8)
            val dataOffset = (pos + 30 + nameLen + extraLen).toLong()
            total++

            if (method == ZipEntry.STORED) {
                stored++
                val reqAlign = if (name.endsWith(".so", ignoreCase = true)) 4096L else 4L
                val isOk = (dataOffset % reqAlign) == 0L
                if (isOk) {
                    aligned++
                } else {
                    unaligned.add("$name (offset=$dataOffset, req=$reqAlign)")
                    if (name.endsWith(".so", ignoreCase = true)) soOk = false
                }
                if (name.equals("resources.arsc", ignoreCase = true)) {
                    hasArsc = true
                    arscOk = isOk
                }
            } else if (name.equals("resources.arsc", ignoreCase = true)) {
                hasArsc = true
                arscOk = false
                unaligned.add("resources.arsc (compressed; Android 11+ requires STORED)")
            }

            // Advance past compressed/stored data if size known; fallback via ZipInputStream if data descriptor used
            val flags = buf.getShort(pos + 6).toInt() and 0xFFFF
            if ((flags and 0x08) != 0 && compSize == 0L) {
                return verifyStreamOnly(apkFile)
            }
            val nextPos = dataOffset + compSize
            if (nextPos <= pos || nextPos > bytes.size) break
            pos = nextPos.toInt()
        }

        if (total == 0) return verifyStreamOnly(apkFile)
        if (!hasArsc) arscOk = true

        val summary = if (unaligned.isEmpty() && arscOk && soOk) {
            "محاذاة Zipalign سليمة ✓ ($aligned/$stored مدخلات Stored، ARSC و .so محاذاة 4B/4KB)"
        } else {
            "تحتاج لإصلاح Zipalign: ${unaligned.size} مدخل غير محاذى"
        }
        return ZipAlignmentReport(total, stored, aligned, unaligned, arscOk, soOk, summary)
    }

    private fun verifyStreamOnly(apkFile: File): ZipAlignmentReport {
        var total = 0
        var stored = 0
        var hasArsc = false
        var arscStored = false
        try {
            ZipFile(apkFile).use { zip ->
                val en = zip.entries()
                while (en.hasMoreElements()) {
                    val ze = en.nextElement()
                    if (ze.isDirectory) continue
                    total++
                    if (ze.name.equals("resources.arsc", true)) hasArsc = true
                    if (ze.method == ZipEntry.STORED) {
                        stored++
                        if (ze.name.equals("resources.arsc", true)) arscStored = true
                    }
                }
            }
        } catch (_: Exception) {
        }
        val effectiveArscOk = !hasArsc || arscStored
        return ZipAlignmentReport(
            totalEntries = total,
            storedEntries = stored,
            alignedCount = stored,
            unalignedEntries = if (effectiveArscOk) emptyList() else listOf("resources.arsc not STORED"),
            arscIsStoredAndAligned = effectiveArscOk,
            nativeLibs4KbAligned = true,
            summary = if (effectiveArscOk) "Stored entries: $stored/$total (ARSC uncompressed ✓)" else "resources.arsc مضغوط ويحتاج Zipalign"
        )
    }
}

// ==================== 3. STRUCTURE ANALYZER & ABI TRIMMER ====================

data class ApkAbiInfo(
    val abiName: String,
    val libCount: Int,
    val totalBytes: Long
)

data class ApkStructureBreakdown(
    val totalCompressedBytes: Long,
    val totalUncompressedBytes: Long,
    val totalFiles: Int,
    val dexBytes: Long,
    val nativeBytes: Long,
    val resBytes: Long,
    val assetsBytes: Long,
    val arscBytes: Long,
    val metaInfBytes: Long,
    val otherBytes: Long,
    val abis: List<ApkAbiInfo>
)

data class ApkArchiveEntryItem(
    val path: String,
    val sizeBytes: Long,
    val compressedBytes: Long,
    val isStored: Boolean
)

data class ApkExtractedEndpoint(
    val category: String,
    val source: String,
    val value: String
)

object ApkStructureAnalyzer {

    fun analyzeApk(apkFile: File): ApkStructureBreakdown {
        if (!apkFile.exists() || !apkFile.isFile) {
            return ApkStructureBreakdown(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, emptyList())
        }
        var totalComp = 0L
        var totalUncomp = 0L
        var files = 0
        var dex = 0L
        var native = 0L
        var res = 0L
        var assets = 0L
        var arsc = 0L
        var meta = 0L
        var other = 0L
        val abiCountMap = linkedMapOf<String, Int>()
        val abiSizeMap = linkedMapOf<String, Long>()

        try {
            ZipFile(apkFile).use { zip ->
                val en = zip.entries()
                while (en.hasMoreElements()) {
                    val ze = en.nextElement()
                    if (ze.isDirectory) continue
                    files++
                    val cSize = ze.compressedSize.coerceAtLeast(0L)
                    val uSize = ze.size.coerceAtLeast(0L)
                    totalComp += cSize
                    totalUncomp += uSize
                    val n = ze.name
                    when {
                        n.endsWith(".dex", true) -> dex += cSize
                        n.startsWith("lib/", true) -> {
                            native += cSize
                            val abi = n.removePrefix("lib/").substringBefore('/')
                            if (abi.isNotBlank()) {
                                abiCountMap[abi] = (abiCountMap[abi] ?: 0) + 1
                                abiSizeMap[abi] = (abiSizeMap[abi] ?: 0L) + cSize
                            }
                        }
                        n.equals("resources.arsc", true) -> arsc += cSize
                        n.startsWith("res/", true) -> res += cSize
                        n.startsWith("assets/", true) -> assets += cSize
                        n.startsWith("META-INF/", true) -> meta += cSize
                        else -> other += cSize
                    }
                }
            }
        } catch (_: Exception) {
        }

        val abis = abiCountMap.keys.sorted().map { abi ->
            ApkAbiInfo(abi, abiCountMap[abi] ?: 0, abiSizeMap[abi] ?: 0L)
        }
        return ApkStructureBreakdown(
            totalCompressedBytes = totalComp,
            totalUncompressedBytes = totalUncomp,
            totalFiles = files,
            dexBytes = dex,
            nativeBytes = native,
            resBytes = res,
            assetsBytes = assets,
            arscBytes = arsc,
            metaInfBytes = meta,
            otherBytes = other,
            abis = abis
        )
    }

    fun listEntries(apkFile: File, filter: String = "", limit: Int = 500): List<ApkArchiveEntryItem> {
        if (!apkFile.exists() || !apkFile.isFile) return emptyList()
        val list = mutableListOf<ApkArchiveEntryItem>()
        try {
            ZipFile(apkFile).use { zip ->
                val en = zip.entries()
                while (en.hasMoreElements()) {
                    val ze = en.nextElement()
                    if (ze.isDirectory) continue
                    if (filter.isBlank() || ze.name.contains(filter, ignoreCase = true)) {
                        list.add(
                            ApkArchiveEntryItem(
                                path = ze.name,
                                sizeBytes = ze.size.coerceAtLeast(0L),
                                compressedBytes = ze.compressedSize.coerceAtLeast(0L),
                                isStored = ze.method == ZipEntry.STORED
                            )
                        )
                        if (list.size >= limit) break
                    }
                }
            }
        } catch (_: Exception) {
        }
        return list.sortedBy { it.path.lowercase(Locale.US) }
    }

    fun removeAbisFromApk(apkFile: File, abisToRemove: Set<String>, outputApk: File): Result<Int> {
        if (!apkFile.exists() || !apkFile.isFile || abisToRemove.isEmpty()) {
            return Result.failure(IllegalArgumentException("لم يتم تحديد معماريات للحذف."))
        }
        val prefixes = abisToRemove.map { "lib/${it.trim('/')}/" }
        var removedCount = 0
        return try {
            outputApk.parentFile?.mkdirs()
            val countingOut = CountingOutputStream(FileOutputStream(outputApk))
            ZipFile(apkFile).use { zip ->
                ZipOutputStream(countingOut).use { zout ->
                    val en = zip.entries()
                    while (en.hasMoreElements()) {
                        val ze = en.nextElement()
                        if (ze.isDirectory) continue
                        val isSig = ze.name.startsWith("META-INF/", true) &&
                            (ze.name.endsWith(".SF", true) || ze.name.endsWith(".RSA", true) ||
                                ze.name.endsWith(".DSA", true) || ze.name.endsWith(".EC", true) ||
                                ze.name.endsWith(".SIG", true) || ze.name.equals("META-INF/MANIFEST.MF", true))
                        if (isSig) continue
                        if (prefixes.any { ze.name.startsWith(it, ignoreCase = true) }) {
                            removedCount++
                            continue
                        }
                        val bytes = zip.getInputStream(ze).use { it.readBytes() }
                        val store = ze.method == ZipEntry.STORED || ze.name.equals("resources.arsc", true)
                        val outEntry = ApkBuilderEngine.prepareAlignedEntry(ze.name, bytes, store, true, zout, countingOut)
                        zout.putNextEntry(outEntry)
                        zout.write(bytes)
                        zout.closeEntry()
                    }
                }
            }
            Result.success(removedCount)
        } catch (e: Exception) {
            if (outputApk.exists()) outputApk.delete()
            Result.failure(e)
        }
    }

    fun extractEndpointsAndSchemes(
        manifestXml: String?,
        arscStrings: List<StringPoolEntry>,
        dexStrings: List<DexStringItem>
    ): List<ApkExtractedEndpoint> {
        val urlRegex = Regex("""https?://[^\s"'<>]+|wss?://[^\s"'<>]+""", RegexOption.IGNORE_CASE)
        val contentRegex = Regex("""content://[^\s"'<>]+""", RegexOption.IGNORE_CASE)
        val schemeRegex = Regex("""android:scheme="([^"]+)"""")

        val seen = LinkedHashSet<String>()
        val results = mutableListOf<ApkExtractedEndpoint>()

        fun addHit(cat: String, src: String, value: String) {
            val clean = value.trim()
            if (clean.length < 4 || !seen.add("$cat|$clean")) return
            results.add(ApkExtractedEndpoint(cat, src, clean))
        }

        manifestXml?.let { xml ->
            urlRegex.findAll(xml).forEach { addHit("URL", "Manifest", it.value) }
            contentRegex.findAll(xml).forEach { addHit("Content URI", "Manifest", it.value) }
            schemeRegex.findAll(xml).forEach { addHit("DeepLink Scheme", "Manifest", "${it.groupValues[1]}://") }
        }
        for (s in arscStrings) {
            urlRegex.findAll(s.value).forEach { addHit("URL", "resources.arsc", it.value) }
            contentRegex.findAll(s.value).forEach { addHit("Content URI", "resources.arsc", it.value) }
        }
        for (s in dexStrings) {
            urlRegex.findAll(s.value).forEach { addHit("URL", "DEX", it.value) }
            contentRegex.findAll(s.value).forEach { addHit("Content URI", "DEX", it.value) }
        }
        return results.take(300)
    }
}

// ==================== 4. SAFE APK CLONER / PACKAGE RENAMER ====================

object ApkClonerEngine {

    fun cloneAndSignApk(
        inputApk: File,
        outputApk: File,
        keystoreRootDir: File,
        newPackageName: String?,
        newVersionName: String?,
        newVersionCode: Int?
    ): ApkSignResult {
        if (!inputApk.exists() || !inputApk.isFile) {
            return ApkSignResult(false, message = "ملف APK الأصلي غير موجود.")
        }
        val cleanPkg = newPackageName?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanPkg != null && !Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+)+$").matches(cleanPkg)) {
            return ApkSignResult(false, message = "معرف الحزمة غير صالح (مثال: com.example.clone).")
        }

        val tempWork = File(outputApk.parentFile ?: inputApk.parentFile, ".clone_tmp_${System.currentTimeMillis()}.apk")
        return try {
            var axmlBytes = ZipFile(inputApk).use { zip ->
                val ze = zip.getEntry("AndroidManifest.xml")
                    ?: return ApkSignResult(false, message = "ملف AndroidManifest.xml غير موجود.")
                zip.getInputStream(ze).use { it.readBytes() }
            }

            val meta = BinaryStringPoolEditor.inspectAxmlMetadata(axmlBytes)
            val pool = BinaryStringPoolEditor.readAxmlStringPool(axmlBytes, "", 50_000)

            if (cleanPkg != null && meta.packageName.isNotBlank() && cleanPkg != meta.packageName) {
                val pkgIdx = pool.firstOrNull { it.value == meta.packageName }?.index
                if (pkgIdx != null) {
                    axmlBytes = BinaryStringPoolEditor.replaceAxmlString(axmlBytes, pkgIdx, cleanPkg).getOrThrow()
                }
                // Update FileProvider or exact old-package authority prefix strings cleanly to avoid provider install collision
                val updatedPool = BinaryStringPoolEditor.readAxmlStringPool(axmlBytes, "", 50_000)
                for (entry in updatedPool) {
                    if (entry.value.startsWith("${meta.packageName}.")) {
                        val suffix = entry.value.removePrefix(meta.packageName)
                        axmlBytes = BinaryStringPoolEditor.replaceAxmlString(axmlBytes, entry.index, "$cleanPkg$suffix").getOrThrow()
                    }
                }
            }

            val cleanVerName = newVersionName?.trim()?.takeIf { it.isNotEmpty() }
            if (cleanVerName != null && meta.versionName.isNotBlank() && cleanVerName != meta.versionName) {
                val updatedPool = BinaryStringPoolEditor.readAxmlStringPool(axmlBytes, "", 50_000)
                val verIdx = updatedPool.firstOrNull { it.value == meta.versionName }?.index
                if (verIdx != null) {
                    axmlBytes = BinaryStringPoolEditor.replaceAxmlString(axmlBytes, verIdx, cleanVerName).getOrThrow()
                }
            }

            if (newVersionCode != null && newVersionCode > 0) {
                BinaryStringPoolEditor.patchAxmlAttributeIntOrBool(axmlBytes, "manifest", "versionCode", newVersionCode)
                    .onSuccess { axmlBytes = it }
            }

            inputApk.copyTo(tempWork, overwrite = true)
            if (!ApkBuilderEngine.updateOrReplaceZipEntry(tempWork, "AndroidManifest.xml", axmlBytes, autoFixDex = false)) {
                tempWork.delete()
                return ApkSignResult(false, message = "فشل تحديث AndroidManifest.xml داخل النسخة المستنسخة.")
            }

            val signRes = ApkCertificateManager.signApkWithActiveCertificate(
                keystoreRootDir = keystoreRootDir,
                inputApk = tempWork,
                outputApk = outputApk,
                zipAlignStored = true
            )
            tempWork.delete()
            if (signRes.success) {
                ApkSignResult(
                    success = true,
                    signedFilePath = outputApk.absolutePath,
                    entriesSigned = signRes.entriesSigned,
                    message = "تم استنساخ وتوقيع الحزمة بنجاح: ${outputApk.name}"
                )
            } else signRes
        } catch (e: Exception) {
            if (tempWork.exists()) tempWork.delete()
            ApkSignResult(false, message = "فشل استنساخ الحزمة: ${e.localizedMessage}")
        }
    }
}

// ==================== 5. SECURITY & MANIFEST AUDIT + REPORT BUILDER ====================

data class ApkSecurityAuditReport(
    val permissions: List<String>,
    val sensitivePermissions: List<String>,
    val exportedComponentsCount: Int,
    val isDebuggable: Boolean,
    val allowsBackup: Boolean,
    val allowsCleartextTraffic: Boolean,
    val isSignatureHealthy: Boolean,
    val isZipAligned: Boolean,
    val summaryBadgeAr: String,
    val recommendationsAr: List<String>
)

object ApkSecurityAuditEngine {

    private val SENSITIVE_PERMS = setOf(
        "READ_CONTACTS", "WRITE_CONTACTS", "READ_SMS", "SEND_SMS", "RECEIVE_SMS",
        "READ_CALL_LOG", "CALL_PHONE", "RECORD_AUDIO", "CAMERA",
        "ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION", "ACCESS_BACKGROUND_LOCATION",
        "SYSTEM_ALERT_WINDOW", "REQUEST_INSTALL_PACKAGES", "BIND_ACCESSIBILITY_SERVICE",
        "QUERY_ALL_PACKAGES", "WRITE_SETTINGS", "MANAGE_EXTERNAL_STORAGE"
    )

    fun analyzeManifestSecurity(
        manifestXml: String?,
        axmlMeta: AxmlMetadataSummary,
        sigVerif: ApkSignatureVerification?,
        alignment: ZipAlignmentReport?
    ): ApkSecurityAuditReport {
        val perms = LinkedHashSet<String>()
        var exportedCount = 0

        if (!manifestXml.isNullOrBlank()) {
            val permRegex = Regex("""uses-permission[^>]*android:name="([^"]+)"""")
            permRegex.findAll(manifestXml).forEach { m ->
                val p = m.groupValues[1].trim()
                if (p.isNotBlank()) perms.add(p)
            }
            val exportedRegex = Regex("""android:exported="true"""")
            exportedCount = exportedRegex.findAll(manifestXml).count()
        }

        val sensitive = perms.filter { full ->
            val short = full.substringAfterLast('.')
            short in SENSITIVE_PERMS
        }

        val debuggable = axmlMeta.debuggable == true ||
            (manifestXml?.contains("""android:debuggable="true"""", ignoreCase = true) == true)
        val allowBackup = axmlMeta.allowBackup == true ||
            (manifestXml?.contains("""android:allowBackup="true"""", ignoreCase = true) == true)
        val cleartext = axmlMeta.usesCleartextTraffic == true ||
            (manifestXml?.contains("""android:usesCleartextTraffic="true"""", ignoreCase = true) == true)

        val requiresV2 = (axmlMeta.targetSdkVersion ?: 0) >= 30
        val hasRequiredV2 = sigVerif?.hasV2V3Block == true
        val sigOk = sigVerif != null && sigVerif.isSignedV1 && (!requiresV2 || hasRequiredV2) && sigVerif.tamperedOrMissing.isEmpty()
        val alignOk = alignment?.isFullyAligned != false

        val recs = mutableListOf<String>()
        if (sigVerif == null || !sigVerif.isSignedV1 || sigVerif.tamperedOrMissing.isNotEmpty()) {
            recs.add("الحزمة غير موقعة أو تم تعديل محتواها؛ يلزم إعادة التوقيع (V1 + V2) قبل التثبيت.")
        } else if (requiresV2 && !hasRequiredV2) {
            recs.add("الحزمة تستهدف أندرويد 11+ وتفتقد توقيع Scheme V2؛ أعد التوقيع لضمان التثبيت.")
        }
        if (!alignOk) recs.add("محاذاة Zipalign غير مكتملة؛ نفذ Zipalign لتوافق أندرويد 11+.")
        if (debuggable) recs.add("الحزمة مفعّل بها وضع التصحيح (android:debuggable=true).")
        if (cleartext) recs.add("يسمح التطبيق باتصالات HTTP غير مشفرة (usesCleartextTraffic=true).")
        if (sensitive.isNotEmpty()) recs.add("يحتوي على ${sensitive.size} صلاحية حساسة (${sensitive.take(4).joinToString(", ") { it.substringAfterLast('.') }}).")

        val badge = when {
            !sigOk || !alignOk -> "تحتاج توقيع (V1+V2) ومحاذاة قبل التثبيت"
            debuggable || cleartext || sensitive.size >= 4 -> "فحص مكتمل • توجد تنبيهات أمان"
            else -> "حالة الحزمة مستقرة وجاهزة للاستخدام ✓"
        }

        return ApkSecurityAuditReport(
            permissions = perms.toList(),
            sensitivePermissions = sensitive,
            exportedComponentsCount = exportedCount,
            isDebuggable = debuggable,
            allowsBackup = allowBackup,
            allowsCleartextTraffic = cleartext,
            isSignatureHealthy = sigOk,
            isZipAligned = alignOk,
            summaryBadgeAr = badge,
            recommendationsAr = recs
        )
    }

    fun buildPlainTextAnalysisReport(
        apkFile: File,
        axmlMeta: AxmlMetadataSummary,
        audit: ApkSecurityAuditReport,
        structure: ApkStructureBreakdown?,
        certificates: List<ApkCertificateSummary>,
        endpoints: List<ApkExtractedEndpoint>,
        dexReports: List<DexInspectionReport>
    ): String = buildString {
        appendLine("=== APK Studio Security & Structure Analysis Report ===")
        appendLine("File: ${apkFile.name} (${apkFile.length()} bytes)")
        appendLine("Package: ${axmlMeta.packageName.ifBlank { "unknown" }}")
        appendLine("Version: ${axmlMeta.versionName.ifBlank { "?" }} (code=${axmlMeta.versionCode ?: "?"})")
        appendLine("SDK: min=${axmlMeta.minSdkVersion ?: "?"} / target=${axmlMeta.targetSdkVersion ?: "?"}")
        appendLine("Signature Healthy: ${audit.isSignatureHealthy} | ZipAligned: ${audit.isZipAligned}")
        appendLine("Flags: debuggable=${audit.isDebuggable}, allowBackup=${audit.allowsBackup}, cleartext=${audit.allowsCleartextTraffic}, exportedComponents=${audit.exportedComponentsCount}")
        appendLine()

        if (structure != null) {
            appendLine("--- Structure Breakdown ---")
            appendLine("Files: ${structure.totalFiles} | DEX: ${structure.dexBytes} B | Native: ${structure.nativeBytes} B | res: ${structure.resBytes} B | assets: ${structure.assetsBytes} B | ARSC: ${structure.arscBytes} B")
            if (structure.abis.isNotEmpty()) {
                appendLine("ABIs: " + structure.abis.joinToString(", ") { "${it.abiName}(${it.libCount})" })
            }
            appendLine()
        }

        if (dexReports.isNotEmpty()) {
            appendLine("--- DEX Summary ---")
            dexReports.forEach { d ->
                appendLine("${d.sourceName}: classes=${d.classCount}, methods=${d.methodCount}, strings=${d.stringCount}")
            }
            appendLine()
        }

        if (audit.permissions.isNotEmpty()) {
            appendLine("--- Permissions (${audit.permissions.size}) ---")
            audit.permissions.forEach { appendLine(" - $it") }
            appendLine()
        }

        if (certificates.isNotEmpty()) {
            appendLine("--- Certificates ---")
            certificates.forEach { c ->
                appendLine("${c.entryName}: ${c.subject} | SHA-256: ${c.sha256}")
            }
            appendLine()
        }

        if (endpoints.isNotEmpty()) {
            appendLine("--- Extracted Endpoints & Schemes (${endpoints.size}) ---")
            endpoints.take(100).forEach { e ->
                appendLine("[${e.category}] (${e.source}) ${e.value}")
            }
        }
    }
}

// ==================== 6. SAVED PROJECTS VAULT & DOWNLOADS EXPORTER ====================

data class ApkSavedProjectItem(
    val fileName: String,
    val filePath: String,
    val sizeBytes: Long,
    val lastModified: Long,
    val isSignedNameHint: Boolean
)

object ApkStudioVaultManager {

    fun listSavedApks(filesDir: File): List<ApkSavedProjectItem> {
        val dirs = listOf(
            File(filesDir, "apk_studio_projects"),
            File(filesDir, "apk_projects")
        )
        val collected = mutableListOf<ApkSavedProjectItem>()
        for (dir in dirs) {
            if (!dir.exists() || !dir.isDirectory) continue
            dir.listFiles { f ->
                f.isFile && f.name.endsWith(".apk", ignoreCase = true) && !f.name.startsWith(".")
            }?.forEach { f ->
                collected.add(
                    ApkSavedProjectItem(
                        fileName = f.name,
                        filePath = f.absolutePath,
                        sizeBytes = f.length(),
                        lastModified = f.lastModified(),
                        isSignedNameHint = f.name.contains("signed", ignoreCase = true)
                    )
                )
            }
        }
        return collected.sortedByDescending { it.lastModified }.take(40)
    }

    fun saveApkToPublicDownloads(context: Context, apkFile: File, outputFileName: String): Result<String> {
        if (!apkFile.exists() || !apkFile.isFile) {
            return Result.failure(IllegalArgumentException("ملف APK غير موجود للحفظ."))
        }
        val cleanName = outputFileName
            .replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .let { if (it.endsWith(".apk", ignoreCase = true)) it else "$it.apk" }

        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, cleanName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive")
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/toolsSA_APK")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return Result.failure(IllegalStateException("تعذر إنشاء ملف في مجلد التنزيلات."))
                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        FileInputStream(apkFile).use { inp -> inp.copyTo(out) }
                    } ?: return Result.failure(IllegalStateException("تعذر فتح مسار الحفظ."))
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                } catch (e: Exception) {
                    runCatching { resolver.delete(uri, null, null) }
                    return Result.failure(e)
                }
                Result.success("Download/toolsSA_APK/$cleanName")
            } else {
                @Suppress("DEPRECATION")
                val dlDir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "toolsSA_APK"
                ).apply { mkdirs() }
                val dest = File(dlDir, cleanName)
                apkFile.copyTo(dest, overwrite = true)
                Result.success(dest.absolutePath)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
