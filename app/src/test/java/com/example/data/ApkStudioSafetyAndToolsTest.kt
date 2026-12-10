package com.example.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class ApkStudioSafetyAndToolsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun snapshotManager_createsListsRestoresAndEnforcesCap() {
        val snapRoot = tempFolder.newFolder("snapshots")
        val targetApk = tempFolder.newFile("app_target.apk")
        targetApk.writeBytes("v1_original".toByteArray())

        val firstSnap = ApkSnapshotManager.createSnapshot(targetApk, snapRoot, "before_edit_1")
        assertNotNull(firstSnap)

        // Mutate APK and verify restore brings back exact original content
        targetApk.writeBytes("v2_corrupted".toByteArray())
        assertTrue(ApkSnapshotManager.restoreSnapshot(firstSnap!!, targetApk))
        assertEquals("v1_original", String(targetApk.readBytes()))

        // Create 15 more snapshots -> cap should retain max 12
        repeat(15) { idx ->
            File(File(snapRoot, "app_target"), "${100000L + idx}_step_$idx.apk.bak").apply {
                parentFile?.mkdirs()
                writeBytes("snap_$idx".toByteArray())
                setLastModified(100000L + idx)
            }
        }
        ApkSnapshotManager.createSnapshot(targetApk, snapRoot, "latest_edit")
        val list = ApkSnapshotManager.listSnapshots(targetApk, snapRoot)
        assertEquals(12, list.size)
        assertTrue(list.first().reason.contains("latest"))
    }

    @Test
    fun alignmentAnalyzer_detectsUnalignedArscAndConfirmsAlignedApk() {
        val rawApk = tempFolder.newFile("unaligned.apk")
        ZipOutputStream(FileOutputStream(rawApk)).use { zos ->
            zos.putNextEntry(ZipEntry("resources.arsc"))
            zos.write(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8))
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("lib/arm64-v8a/libnative.so"))
            zos.write(byteArrayOf(0x7F, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte()))
            zos.closeEntry()
        }

        val unalignedReport = ApkAlignmentAnalyzer.verifyZipAlignment(rawApk)
        assertFalse(unalignedReport.isFullyAligned)
        assertFalse(unalignedReport.arscIsStoredAndAligned)

        val alignedApk = File(tempFolder.root, "aligned.apk")
        val res = ApkBuilderEngine.zipAlignApk(rawApk, alignedApk)
        assertTrue(res.message, res.success)

        val alignedReport = ApkAlignmentAnalyzer.verifyZipAlignment(alignedApk)
        assertTrue(alignedReport.summary, alignedReport.isFullyAligned)
        assertTrue(alignedReport.arscIsStoredAndAligned)
        assertTrue(alignedReport.nativeLibs4KbAligned)
    }

    @Test
    fun structureAnalyzer_breaksDownAbisTrimsSelectedAbiAndExtractsEndpoints() {
        val sampleApk = tempFolder.newFile("multiabi.apk")
        ZipOutputStream(FileOutputStream(sampleApk)).use { zos ->
            zos.putNextEntry(ZipEntry("classes.dex"))
            zos.write(ByteArray(128))
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("lib/arm64-v8a/libcore.so"))
            zos.write(ByteArray(256))
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("lib/x86/libcore.so"))
            zos.write(ByteArray(256))
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("assets/config.json"))
            zos.write("{\"api\":\"https://api.example.org/v1\"}".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("resources.arsc"))
            zos.write(ByteArray(64))
            zos.closeEntry()
        }

        val breakdown = ApkStructureAnalyzer.analyzeApk(sampleApk)
        assertEquals(5, breakdown.totalFiles)
        assertEquals(2, breakdown.abis.size)
        assertEquals(listOf("arm64-v8a", "x86"), breakdown.abis.map { it.abiName })

        val trimmedApk = File(tempFolder.root, "trimmed.apk")
        val removed = ApkStructureAnalyzer.removeAbisFromApk(sampleApk, setOf("x86"), trimmedApk).getOrThrow()
        assertEquals(1, removed)

        ZipFile(trimmedApk).use { zip ->
            assertNotNull(zip.getEntry("lib/arm64-v8a/libcore.so"))
            assertEquals(null, zip.getEntry("lib/x86/libcore.so"))
        }

        val endpoints = ApkStructureAnalyzer.extractEndpointsAndSchemes(
            manifestXml = "<data android:scheme=\"myapp\"/><meta value=\"https://auth.example.com/cb\"/>",
            arscStrings = listOf(StringPoolEntry(0, "content://com.test.demo.provider/items")),
            dexStrings = listOf(DexStringItem(0, 0, "wss://stream.example.com/ws"))
        )
        assertTrue(endpoints.any { it.category == "DeepLink Scheme" && it.value == "myapp://" })
        assertTrue(endpoints.any { it.category == "URL" && it.value == "https://auth.example.com/cb" })
        assertTrue(endpoints.any { it.category == "Content URI" && it.value == "content://com.test.demo.provider/items" })
        assertTrue(endpoints.any { it.category == "URL" && it.value == "wss://stream.example.com/ws" })
    }

    @Test
    fun apkClonerEngine_renamesPackageAuthoritiesVersionAndReSignsCleanly() {
        val ksDir = tempFolder.newFolder("ks_clone")
        val strings = listOf(
            "manifest",                 // 0
            "package",                  // 1
            "versionName",              // 2
            "versionCode",              // 3
            "com.old.demo",             // 4
            "1.0.0",                    // 5
            "com.old.demo.fileprovider" // 6
        )
        val axml = buildClonerTestAxml(strings, verCode = 10)

        val srcApk = tempFolder.newFile("orig.apk")
        ZipOutputStream(FileOutputStream(srcApk)).use { zos ->
            zos.putNextEntry(ZipEntry("AndroidManifest.xml"))
            zos.write(axml)
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("assets/hello.txt"))
            zos.write("hello".toByteArray())
            zos.closeEntry()
        }

        val clonedApk = File(tempFolder.root, "cloned_signed.apk")
        val res = ApkClonerEngine.cloneAndSignApk(
            inputApk = srcApk,
            outputApk = clonedApk,
            keystoreRootDir = ksDir,
            newPackageName = "com.new.cloned",
            newVersionName = "2.5.0-mod",
            newVersionCode = 99
        )
        assertTrue(res.message, res.success)

        val clonedAxml = ZipFile(clonedApk).use { zip ->
            zip.getInputStream(zip.getEntry("AndroidManifest.xml")).use { it.readBytes() }
        }
        val meta = BinaryStringPoolEditor.inspectAxmlMetadata(clonedAxml)
        assertEquals("com.new.cloned", meta.packageName)
        assertEquals("2.5.0-mod", meta.versionName)
        assertEquals(99, meta.versionCode)

        val pool = BinaryStringPoolEditor.readAxmlStringPool(clonedAxml).map { it.value }
        assertTrue(pool.contains("com.new.cloned.fileprovider"))

        val sigCheck = ApkBuilderEngine.verifyApkSignatures(clonedApk)
        assertTrue(sigCheck.isSignedV1)
        assertTrue(sigCheck.hasV2V3Block)
        assertTrue(sigCheck.tamperedOrMissing.isEmpty())
    }

    @Test
    fun securityAuditEngine_detectsSensitivePermissionsFlagsAndBuildsReport() {
        val manifest = """
            <manifest package="com.audit.demo">
                <uses-permission android:name="android.permission.INTERNET"/>
                <uses-permission android:name="android.permission.CAMERA"/>
                <uses-permission android:name="android.permission.READ_CONTACTS"/>
                <application android:debuggable="true" android:allowBackup="true">
                    <activity android:name=".MainActivity" android:exported="true"/>
                </application>
            </manifest>
        """.trimIndent()
        val meta = AxmlMetadataSummary(packageName = "com.audit.demo", versionName = "1.2", versionCode = 12, debuggable = true, allowBackup = true, targetSdkVersion = 34)
        val brokenSig = ApkSignatureVerification(
            apkName = "audit.apk",
            isSignedV1 = false,
            hasV2V3Block = false,
            manifestEntriesCount = 1,
            verifiedCount = 0,
            tamperedOrMissing = listOf("classes.dex"),
            summary = "broken"
        )
        val audit = ApkSecurityAuditEngine.analyzeManifestSecurity(manifest, meta, brokenSig, null)

        assertEquals(3, audit.permissions.size)
        assertEquals(2, audit.sensitivePermissions.size)
        assertEquals(1, audit.exportedComponentsCount)
        assertTrue(audit.isDebuggable)
        assertFalse(audit.isSignatureHealthy)
        assertTrue(audit.recommendationsAr.isNotEmpty())

        val fakeApk = tempFolder.newFile("audit.apk").apply { writeBytes(ByteArray(32)) }
        val txt = ApkSecurityAuditEngine.buildPlainTextAnalysisReport(
            apkFile = fakeApk,
            axmlMeta = meta,
            audit = audit,
            structure = null,
            certificates = emptyList(),
            endpoints = emptyList(),
            dexReports = emptyList()
        )
        assertTrue(txt.contains("com.audit.demo"))
        assertTrue(txt.contains("android.permission.CAMERA"))
    }

    @Test
    fun vaultManager_listsSavedApksNewestFirst() {
        val root = tempFolder.newFolder("files_dir")
        val d1 = File(root, "apk_studio_projects").apply { mkdirs() }
        val d2 = File(root, "apk_projects").apply { mkdirs() }

        val fOld = File(d1, "older.apk").apply { writeBytes("a".toByteArray()); setLastModified(1000L) }
        val fNew = File(d2, "newer_signed.apk").apply { writeBytes("ab".toByteArray()); setLastModified(9000L) }
        File(d1, "ignored.txt").writeText("skip")

        val list = ApkStudioVaultManager.listSavedApks(root)
        assertEquals(2, list.size)
        assertEquals(fNew.name, list[0].fileName)
        assertTrue(list[0].isSignedNameHint)
        assertEquals(fOld.name, list[1].fileName)
        assertFalse(list[1].isSignedNameHint)
    }

    private fun buildClonerTestAxml(strings: List<String>, verCode: Int): ByteArray {
        val data = ByteArrayOutputStream()
        val offsets = IntArray(strings.size)
        for (i in strings.indices) {
            offsets[i] = data.size()
            val u = strings[i].toByteArray(Charsets.UTF_8)
            data.write(strings[i].length)
            data.write(u.size)
            data.write(u)
            data.write(0)
        }
        while (data.size() % 4 != 0) data.write(0)
        val stringsStart = 28 + strings.size * 4
        val chunkSize = stringsStart + data.size()
        val spBuf = ByteBuffer.allocate(chunkSize).order(ByteOrder.LITTLE_ENDIAN)
        spBuf.putInt(0x001C0001)
        spBuf.putInt(chunkSize)
        spBuf.putInt(strings.size)
        spBuf.putInt(0)
        spBuf.putInt(1 shl 8) // UTF-8
        spBuf.putInt(stringsStart)
        spBuf.putInt(0)
        for (off in offsets) spBuf.putInt(off)
        val sp = spBuf.array()
        System.arraycopy(data.toByteArray(), 0, sp, stringsStart, data.size())

        // StartTag <manifest package="com.old.demo" versionName="1.0.0" versionCode=verCode>
        val startTagSize = 36 + 3 * 20
        val startTag = ByteBuffer.allocate(startTagSize).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(0x00100102)
            putInt(startTagSize)
            putInt(1)
            putInt(-1)
            putInt(-1)
            putInt(0) // "manifest"
            putShort(0x0014)
            putShort(0x0014)
            putShort(3) // 3 attributes
            putShort(0)
            putShort(0)
            putShort(0)
            // Attr 0: package = strings[4] (TYPE_STRING = 0x03)
            putInt(-1); putInt(1); putInt(4); putShort(8); put(0); put(0x03); putInt(4)
            // Attr 1: versionName = strings[5] (TYPE_STRING = 0x03)
            putInt(-1); putInt(2); putInt(5); putShort(8); put(0); put(0x03); putInt(5)
            // Attr 2: versionCode = verCode (TYPE_INT_DEC = 0x10)
            putInt(-1); putInt(3); putInt(-1); putShort(8); put(0); put(0x10); putInt(verCode)
        }.array()

        val endTag = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(0x00100103)
            putInt(24)
            putInt(1)
            putInt(-1)
            putInt(-1)
            putInt(0)
        }.array()

        val total = 8 + sp.size + startTag.size + endTag.size
        return ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(0x00080003)
            putInt(total)
            put(sp)
            put(startTag)
            put(endTag)
        }.array()
    }
}
