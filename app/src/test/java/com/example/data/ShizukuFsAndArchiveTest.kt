package com.example.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class ShizukuFsAndArchiveTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeShizukuFsApi(
        private val backend: FsExecutionBackend = FsExecutionBackend.SHIZUKU
    ) : ShizukuFileSystemApi {
        val lastCommands = mutableListOf<String>()
        val virtualDirs = linkedSetOf<String>()
        val virtualFiles = linkedMapOf<String, ByteArray>()
        val writeCalls = mutableListOf<Triple<String, ByteArray, Boolean>>()
        val createdDirs = mutableListOf<String>()

        override fun currentBackend(): FsExecutionBackend = backend
        override fun isShizukuAuthorized(): Boolean = backend == FsExecutionBackend.SHIZUKU

        override fun listDirectory(path: String): ShizukuDirectoryListing {
            val clean = if (path == "/") "/" else path.trimEnd('/')
            val entries = mutableListOf<RomFile>()
            virtualDirs.filter { dir ->
                val parent = dir.substringBeforeLast('/').ifEmpty { "/" }
                parent == clean && dir != clean
            }.forEach { dir ->
                entries.add(RomFile(dir.substringAfterLast('/'), dir, isDirectory = true, size = 0L, permissions = 755, owner = "root", group = "root"))
            }
            virtualFiles.keys.filter { f ->
                val parent = f.substringBeforeLast('/').ifEmpty { "/" }
                parent == clean
            }.forEach { f ->
                val bytes = virtualFiles[f]!!
                entries.add(RomFile(f.substringAfterLast('/'), f, isDirectory = false, size = bytes.size.toLong(), permissions = 644, owner = "root", group = "root"))
            }
            return ShizukuDirectoryListing(path, entries, backend)
        }

        override fun readTextFile(path: String, maxBytes: Int): ShizukuTextReadResult {
            val bytes = virtualFiles[path] ?: return ShizukuTextReadResult(false, "", backend)
            return ShizukuTextReadResult(true, String(bytes.copyOf(minOf(bytes.size, maxBytes)), Charsets.UTF_8), backend)
        }

        override fun writeTextFile(path: String, content: String): ShizukuFsCommandResult =
            writeFileBytes(path, content.toByteArray(Charsets.UTF_8), cleanTargetBeforeWrite = true)

        override fun chmod(path: String, octalPermissions: Int, recursive: Boolean): ShizukuFsCommandResult {
            val mode = DefaultShizukuFileSystemApi.formatValidOctalMode(octalPermissions)
                ?: return ShizukuFsCommandResult(false, backend, error = "Invalid octal mode")
            val flag = if (recursive) "-R " else ""
            lastCommands.add("chmod $flag$mode ${DefaultShizukuFileSystemApi.posixQuote(path)}")
            return ShizukuFsCommandResult(true, backend)
        }

        override fun chmodWithProgress(
            path: String,
            octalPermissions: Int,
            recursive: Boolean,
            onProgress: (completed: Int, total: Int, currentPath: String) -> Unit
        ): ShizukuFsCommandResult {
            onProgress(1, 1, path)
            return chmod(path, octalPermissions, recursive)
        }

        override fun chown(path: String, owner: String, group: String, recursive: Boolean): ShizukuFsCommandResult =
            ShizukuFsCommandResult(true, backend)

        override fun createEntry(path: String, isDirectory: Boolean): ShizukuFsCommandResult {
            if (isDirectory) {
                virtualDirs.add(path)
                createdDirs.add(path)
            } else {
                virtualFiles.putIfAbsent(path, ByteArray(0))
            }
            return ShizukuFsCommandResult(true, backend)
        }

        override fun deleteEntry(path: String): ShizukuFsCommandResult {
            virtualFiles.remove(path)
            virtualDirs.remove(path)
            return ShizukuFsCommandResult(true, backend)
        }

        override fun readFileBytes(path: String, maxBytes: Int): ByteArray? {
            val data = virtualFiles[path] ?: return null
            return if (data.size <= maxBytes) data else data.copyOf(maxBytes)
        }

        override fun writeFileBytes(
            path: String,
            bytes: ByteArray,
            cleanTargetBeforeWrite: Boolean
        ): ShizukuFsCommandResult {
            writeCalls.add(Triple(path, bytes, cleanTargetBeforeWrite))
            if (backend == FsExecutionBackend.STANDARD_IO) {
                val target = File(path)
                target.parentFile?.mkdirs()
                if (cleanTargetBeforeWrite && target.exists()) target.delete()
                target.writeBytes(bytes)
            } else {
                virtualFiles[path] = bytes
            }
            return ShizukuFsCommandResult(true, backend, exitCode = 0)
        }

        override fun runShellCommand(command: String): ShizukuFsCommandResult {
            lastCommands.add(command)
            if (command == "id") {
                return ShizukuFsCommandResult(true, backend, output = "uid=0(root) gid=0(root)", exitCode = 0)
            }
            if (command.contains("find ") && command.contains("-type d")) {
                val out = virtualDirs.joinToString("\n")
                return ShizukuFsCommandResult(true, backend, output = out, exitCode = 0)
            }
            if (command.contains("find ") && command.contains("-type f")) {
                val out = virtualFiles.keys.joinToString("\n")
                return ShizukuFsCommandResult(true, backend, output = out, exitCode = 0)
            }
            return ShizukuFsCommandResult(false, backend)
        }
    }

    @Test
    fun formatValidOctalMode_validatesOctalDigits() {
        assertEquals("644", DefaultShizukuFileSystemApi.formatValidOctalMode(644))
        assertEquals("755", DefaultShizukuFileSystemApi.formatValidOctalMode(755))
        assertEquals("777", DefaultShizukuFileSystemApi.formatValidOctalMode(777))
        assertEquals("4755", DefaultShizukuFileSystemApi.formatValidOctalMode(4755))
        assertNull(DefaultShizukuFileSystemApi.formatValidOctalMode(888))
        assertNull(DefaultShizukuFileSystemApi.formatValidOctalMode(-1))
        assertNull(DefaultShizukuFileSystemApi.formatValidOctalMode(77777))
    }

    @Test
    fun posixQuote_safelyEscapesSpacesAndSingleQuotes() {
        assertEquals("'/system/etc/build prop'", DefaultShizukuFileSystemApi.posixQuote("/system/etc/build prop"))
        assertEquals("'/data/local/it'\\''s.sh'", DefaultShizukuFileSystemApi.posixQuote("/data/local/it's.sh"))
    }

    @Test
    fun symbolicToOctal_convertsPermissionsCorrectly() {
        assertEquals(644, DefaultShizukuFileSystemApi.symbolicToOctal("-rw-r--r--"))
        assertEquals(755, DefaultShizukuFileSystemApi.symbolicToOctal("drwxr-xr-x"))
        assertEquals(777, DefaultShizukuFileSystemApi.symbolicToOctal("-rwxrwxrwx"))
    }

    @Test
    fun parseLsOutput_parsesToyboxAndGnuLinesAndSkipsDots() {
        val sampleOutput = """
            total 48
            drwxr-xr-x 2 root root 4096 2026-06-01 12:00 .
            drwxr-xr-x 18 root root 4096 2026-06-01 12:00 ..
            drwxr-xr-x 10 root shell 4096 2026-06-01 12:05 system
            -rw-r--r-- 1 root root 2048 2026-06-01 12:10 build.prop
            -rwxr-xr-x 1 shell shell 1024 Jan 15 09:30 my script.sh
            lrwxrwxrwx 1 root root 11 2026-06-01 12:00 bin -> /system/bin
        """.trimIndent()

        val parsed = DefaultShizukuFileSystemApi.parseLsOutput(sampleOutput, "/")
        assertEquals(4, parsed.size)

        val dirNames = parsed.filter { it.isDirectory }.map { it.name }.toSet()
        assertTrue(dirNames.contains("system"))
        assertTrue(dirNames.contains("bin"))

        val buildProp = parsed.first { it.name == "build.prop" }
        assertEquals("/build.prop", buildProp.path)
        assertEquals(644, buildProp.permissions)
        assertEquals(2048L, buildProp.size)

        val spaceScript = parsed.first { it.name == "my script.sh" }
        assertEquals(755, spaceScript.permissions)
        assertEquals("shell", spaceScript.owner)
    }

    @Test
    fun parseLsOutput_parsesSelinuxUnknownStatEntriesIncludingProc() {
        val sampleOutput = """
            total 0
            dr-xr-xr-x 590 root root 0 1970-01-01 00:00 proc
            d????????? ? ? ? ? ? sys
            ?????????? ? ? ? ? ? data_mirror
            l????????? ? ? ? ? ? init -> /system/bin/init
            drwxr-xr-x 10 root root 4096 2026-06-01 12:05 system
        """.trimIndent()

        val parsed = DefaultShizukuFileSystemApi.parseLsOutput(sampleOutput, "/")
        val byName = parsed.associateBy { it.name }

        assertTrue(byName.containsKey("proc"))
        assertTrue(byName["proc"]!!.isDirectory)
        assertEquals("/proc", byName["proc"]!!.path)

        assertTrue(byName.containsKey("sys"))
        assertTrue(byName["sys"]!!.isDirectory)
        assertEquals(755, byName["sys"]!!.permissions)

        assertTrue(byName.containsKey("data_mirror"))
        assertTrue(byName["data_mirror"]!!.isDirectory)

        assertTrue(byName.containsKey("init"))
        assertEquals("/init", byName["init"]!!.path)
        assertTrue(byName.containsKey("system"))
    }

    @Test
    fun parseLsOutput_keepsLstatDeniedProcEntryWhenSingleLine() {
        val sampleOutput = """
            d????????? ? ? ? ? ? proc
            ?????????? ? ? ? ? ? mnt
        """.trimIndent()
        val parsed = DefaultShizukuFileSystemApi.parseLsOutput(sampleOutput, "/")
        val proc = parsed.firstOrNull { it.name == "proc" }
        assertNotNull(proc)
        assertTrue(proc!!.isDirectory)
        assertEquals("/proc", proc.path)
        assertTrue(parsed.any { it.name == "mnt" && it.isDirectory })
    }

    @Test
    fun listDirectory_rootIncludesRealEntriesIncludingProcOnLinuxHost() {
        val tmpContextDir = tempFolder.newFolder("ctx")
        val fakeCtx = object : android.content.ContextWrapper(null) {
            override fun getCacheDir(): File = tmpContextDir
        }
        val api = DefaultShizukuFileSystemApi(fakeCtx)
        val listing = api.listDirectory("/")
        assertTrue(listing.entries.isNotEmpty())
        if (File("/proc").exists()) {
            val proc = listing.entries.firstOrNull { it.path == "/proc" }
            assertNotNull(proc)
            assertTrue(proc!!.isDirectory)
        }
    }

    @Test
    fun rootArchiveManager_pullEditCleanAndRestoreCycle() {
        val fakeRoot = tempFolder.newFolder("fake_root")
        val etcDir = File(fakeRoot, "system/etc").apply { mkdirs() }
        val propFile = File(fakeRoot, "system/build.prop").apply {
            writeText("ro.build.version.release=14\nro.secure=1\n")
        }
        val hostsFile = File(etcDir, "hosts").apply {
            writeText("127.0.0.1 localhost\n")
        }
        val bloatFile = File(etcDir, "bloat.tmp").apply {
            writeText("unwanted bloatware\n")
        }
        val binFile = File(fakeRoot, "system/bin_blob").apply {
            writeBytes(byteArrayOf(0x7F, 0x45, 0x4C, 0x46, 0x02))
        }

        val archivesDir = tempFolder.newFolder("archives")
        val stagingDir = tempFolder.newFolder("staging")
        val manager = RootArchiveManager(
            context = null,
            fsApi = FakeShizukuFsApi(FsExecutionBackend.STANDARD_IO),
            archivesDir = archivesDir,
            stagingDir = stagingDir
        )

        val pullProgressEvents = mutableListOf<Triple<Int, Int, String>>()
        val pullResult = manager.pullDirectoryToCompressedZip(sourcePath = fakeRoot.absolutePath) { done, total, path ->
            pullProgressEvents.add(Triple(done, total, path))
        }
        assertTrue(pullResult.success)
        assertEquals(4, pullResult.copiedFiles)
        assertTrue(pullProgressEvents.isNotEmpty())
        val archive = pullResult.archive!!

        val entries = manager.listArchiveEntries(archive)
        assertEquals(4, entries.size)

        val propEntry = entries.first { it.name == "build.prop" }
        val updatedText = "ro.build.version.release=14\nro.secure=0\n"
        val editedArchive = manager.updateEntryBytes(
            archive = archive,
            zipPath = propEntry.zipPath,
            newBytes = updatedText.toByteArray(Charsets.UTF_8)
        )!!
        assertEquals(updatedText, manager.readEntryText(editedArchive, propEntry.zipPath))

        // Clean/remove bloat entry from inside ZIP
        val bloatEntry = entries.first { it.name == "bloat.tmp" }
        val cleanedArchive = manager.removeEntryFromArchive(editedArchive, bloatEntry.zipPath)!!
        assertEquals(3, cleanedArchive.entryCount)
        assertNull(manager.readEntryText(cleanedArchive, bloatEntry.zipPath))

        // Simulate device directory cleanup before restore
        propFile.delete()
        hostsFile.delete()
        bloatFile.delete()
        binFile.delete()

        val restoreProgress = mutableListOf<Triple<Int, Int, String>>()
        val restoreResult = manager.restoreArchiveToOriginalLocations(
            archive = cleanedArchive,
            cleanTargetBeforeWrite = true,
            targetRootOverride = "/"
        ) { done, total, target ->
            restoreProgress.add(Triple(done, total, target))
        }
        assertTrue(restoreResult.success)
        assertEquals(3, restoreResult.restoredFiles)
        assertEquals(0, restoreResult.failedFiles)
        assertTrue(restoreProgress.isNotEmpty())

        // Verify edited prop restored to exact original path & cleaned bloat stays absent
        assertEquals(updatedText, propFile.readText())
        assertEquals("127.0.0.1 localhost\n", hostsFile.readText())
        assertArrayEquals(byteArrayOf(0x7F, 0x45, 0x4C, 0x46, 0x02), binFile.readBytes())
        assertFalse(bloatFile.exists())

        assertTrue(manager.deleteArchive(cleanedArchive))
        assertFalse(File(cleanedArchive.filePath).exists())
        assertTrue(manager.listArchives().isEmpty())
    }

    @Test
    fun mtManagerEngine_diffHashesZipSignAndSearchWork() {
        val workDir = tempFolder.newFolder("mt_work")
        val f1 = File(workDir, "alpha.txt").apply { writeText("line1\nline2\nline3") }
        val f2 = File(workDir, "beta.txt").apply { writeText("line1\nline2_mod\nline3\nline4") }

        // Text Diff
        val diff = TextDiffEngine.computeDiff(
            leftText = f1.readText(),
            rightText = f2.readText(),
            leftTitle = "alpha.txt",
            rightTitle = "beta.txt"
        )
        assertEquals(2, diff.equalCount)
        assertEquals(1, diff.removedCount)
        assertEquals(2, diff.addedCount)

        // File Hashes
        val hashes = MtFileOperations.computeHashes(f1)
        assertNotNull(hashes)
        assertEquals(8, hashes!!.crc32.length)
        assertEquals(32, hashes.md5.length)
        assertEquals(40, hashes.sha1.length)
        assertEquals(64, hashes.sha256.length)

        // Compress + List ZIP + Extract
        val zipFile = File(workDir, "bundle.zip")
        val zipped = MtFileOperations.compressPathsToZip(listOf(f1.absolutePath, f2.absolutePath), zipFile)
        assertEquals(2, zipped)
        val zipItems = MtFileOperations.listZipAsRomFiles(zipFile)
        assertEquals(2, zipItems.size)

        val extractDir = tempFolder.newFolder("mt_extract")
        val extracted = MtFileOperations.extractZipToDirectory(zipFile, extractDir)
        assertEquals(2, extracted)
        assertEquals(f1.readText(), File(extractDir, "alpha.txt").readText())

        // Regex search
        val hits = MtFileOperations.regexSearchContent(workDir.absolutePath, "line2(_mod)?", useRegex = true)
        assertEquals(2, hits.size)

        // Hex byte patch
        val bin = File(workDir, "patch.bin").apply { writeBytes(byteArrayOf(0x00, 0x11, 0x22, 0x33)) }
        assertTrue(MtFileOperations.patchHexBytesAtOffset(bin, 1L, "AA BB"))
        assertArrayEquals(byteArrayOf(0x00, 0xAA.toByte(), 0xBB.toByte(), 0x33), bin.readBytes())

        // APK Signer (JAR v1 RSA-2048)
        val unsignedApk = File(workDir, "unsigned.zip")
        ZipOutputStream(unsignedApk.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("AndroidManifest.xml"))
            zos.write(byteArrayOf(0x03, 0x00, 0x08, 0x00))
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("classes.dex"))
            zos.write("dex\n035\u0000".toByteArray())
            zos.closeEntry()
        }
        val signedApk = File(workDir, "signed.zip")
        val keystoreRoot = tempFolder.newFolder("ks")
        val signRes = ApkSignerEngine.signArchive(keystoreRoot, unsignedApk, signedApk)
        assertTrue(signRes.success)
        assertEquals(2, signRes.entriesSigned)
        ZipFile(signedApk).use { z ->
            assertNotNull(z.getEntry("META-INF/MANIFEST.MF"))
            assertNotNull(z.getEntry("META-INF/CERT.SF"))
            assertNotNull(z.getEntry("META-INF/CERT.RSA"))
        }
        assertTrue(ApkSignatureSchemeV2.verifyV2Signature(signedApk).isValid)

        // DEX / ARSC minimal validation
        val invalidDex = DexParser.parseDexBytes(byteArrayOf(1, 2, 3))
        assertNotNull(invalidDex.error)
        val invalidArsc = ArscParser.parseArscBytes(byteArrayOf(1, 2, 3))
        assertNotNull(invalidArsc.error)
    }

    @Test
    fun apkBuilder_unpackHexEditDexRepairRebuildZipalignAndVerify() {
        val workDir = tempFolder.newFolder("apk_workshop")
        val keystoreRoot = tempFolder.newFolder("apk_ks")

        // Build minimal 128-byte DEX with magic dex\n035\0
        val dexBytes = ByteArray(128)
        "dex\n035\u0000".toByteArray(Charsets.US_ASCII).copyInto(dexBytes, 0)
        dexBytes[112] = 0x12
        dexBytes[113] = 0x34

        // Create input APK with STORED resources.arsc + DEFLATED assets/cfg.txt + classes.dex
        val arscPayload = ByteArray(64) { (it + 1).toByte() }
        val inputApk = File(workDir, "sample.apk")
        ZipOutputStream(inputApk.outputStream()).use { zos ->
            val arscEntry = ZipEntry("resources.arsc").apply {
                method = ZipEntry.STORED
                size = arscPayload.size.toLong()
                compressedSize = arscPayload.size.toLong()
                crc = java.util.zip.CRC32().apply { update(arscPayload) }.value
            }
            zos.putNextEntry(arscEntry)
            zos.write(arscPayload)
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("assets/cfg.txt"))
            zos.write("mode=debug".toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("classes.dex"))
            zos.write(dexBytes)
            zos.closeEntry()
        }

        // Unpack APK
        val unpackedDir = File(workDir, "sample_unpacked")
        val unpackRes = ApkBuilderEngine.unpackApkToWorkspace(inputApk, unpackedDir)
        assertTrue(unpackRes.success)
        assertEquals(3, unpackRes.extractedFiles)
        assertTrue(unpackRes.storedEntries.contains("resources.arsc"))

        // Edit asset + hex patch DEX inside unpacked project
        File(unpackedDir, "assets/cfg.txt").writeText("mode=release")
        val dexFile = File(unpackedDir, "classes.dex")
        assertTrue(MtFileOperations.patchHexBytesAtOffset(dexFile, 112L, "AB CD", autoRepairDex = true))

        // Rebuild + Zipalign + Sign
        val rebuiltApk = File(workDir, "sample_rebuilt.apk")
        val rebuildRes = ApkBuilderEngine.rebuildApkFromWorkspace(
            workspaceDir = unpackedDir,
            outputApk = rebuiltApk,
            keystoreRootDir = keystoreRoot,
            zipAlign = true,
            signAfterBuild = true,
            autoRepairDex = true
        )
        assertTrue(rebuildRes.success)
        assertTrue(rebuildRes.signed)

        // Verify signature V1 integrity
        val verify = ApkBuilderEngine.verifyApkSignatures(rebuiltApk)
        assertTrue(verify.isSignedV1)
        assertEquals(3, verify.manifestEntriesCount)
        assertEquals(3, verify.verifiedCount)
        assertTrue(verify.tamperedOrMissing.isEmpty())

        // Verify contents + DEX Adler32 repair + smart patch inside archive + replaceAllBytes
        ZipFile(rebuiltApk).use { z ->
            val cfg = z.getInputStream(z.getEntry("assets/cfg.txt")).use { String(it.readBytes()) }
            assertEquals("mode=release", cfg)

            val rebuiltDex = z.getInputStream(z.getEntry("classes.dex")).use { it.readBytes() }
            assertEquals(0xAB.toByte(), rebuiltDex[112])
            assertEquals(0xCD.toByte(), rebuiltDex[113])
            // Confirm header checksum matches freshly computed Adler32
            val adler = java.util.zip.Adler32().apply { update(rebuiltDex, 12, rebuiltDex.size - 12) }.value.toInt()
            val storedAdler = java.nio.ByteBuffer.wrap(rebuiltDex).order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt(8)
            assertEquals(adler, storedAdler)
        }

        // Smart archive hex patch + replaceAllBytes test
        assertTrue(MtFileOperations.patchHexBytesSmart("${rebuiltApk.absolutePath}!/classes.dex", 114L, "EF", autoRepairDex = true))
        val (replaced, count) = MtFileOperations.replaceAllBytesInArray(
            byteArrayOf(0x01, 0x02, 0x03, 0x01, 0x02),
            byteArrayOf(0x01, 0x02),
            byteArrayOf(0x09, 0x09)
        )
        assertEquals(2, count)
        assertArrayEquals(byteArrayOf(0x09, 0x09, 0x03, 0x09, 0x09), replaced)

        // Strip signatures
        val strippedApk = File(workDir, "sample_stripped.apk")
        val stripRes = ApkBuilderEngine.stripSignatures(rebuiltApk, strippedApk)
        assertTrue(stripRes.success)
        assertFalse(ApkBuilderEngine.verifyApkSignatures(strippedApk).isSignedV1)
    }

    @Test
    fun rootArchiveManager_shizukuElevatedPullEmptyFoldersEditAndReplaceCycle() {
        val fakeShizuku = FakeShizukuFsApi(FsExecutionBackend.SHIZUKU)
        val base = "/nonexistent_shizuku_root_test"
        fakeShizuku.virtualDirs.addAll(
            listOf(
                base,
                "$base/apex",
                "$base/apex/empty_subdir",
                "$base/system",
                "$base/system/etc"
            )
        )
        val initRcPath = "$base/system/etc/init.rc"
        val binBlobPath = "$base/apex/libart.so"
        fakeShizuku.virtualFiles[initRcPath] = "service foo /system/bin/foo\n".toByteArray(Charsets.UTF_8)
        fakeShizuku.virtualFiles[binBlobPath] = byteArrayOf(0x7F, 0x45, 0x4C, 0x46, 0x01, 0x02)

        val archivesDir = tempFolder.newFolder("shizuku_archives")
        val stagingDir = tempFolder.newFolder("shizuku_staging")
        val manager = RootArchiveManager(
            context = null,
            fsApi = fakeShizuku,
            archivesDir = archivesDir,
            stagingDir = stagingDir
        )

        val pullResult = manager.pullDirectoryToCompressedZip(sourcePath = base)
        assertTrue(pullResult.success)
        assertEquals(2, pullResult.copiedFiles)
        val archive = pullResult.archive!!

        val entries = manager.listArchiveEntries(archive)
        assertTrue(entries.any { it.isDirectory && it.zipPath.endsWith("apex/empty_subdir/") })
        val initEntry = entries.first { it.zipPath.endsWith("system/etc/init.rc") }
        val binEntry = entries.first { it.zipPath.endsWith("apex/libart.so") }

        // Read & edit text entry inside ZIP
        assertEquals("service foo /system/bin/foo\n", manager.readEntryText(archive, initEntry.zipPath))
        val editedInitText = "service bar /system/bin/bar\n"
        val afterTextEdit = manager.updateEntryBytes(
            archive = archive,
            zipPath = initEntry.zipPath,
            newBytes = editedInitText.toByteArray(Charsets.UTF_8)
        )!!

        // Read & edit binary entry inside ZIP
        assertArrayEquals(
            byteArrayOf(0x7F, 0x45, 0x4C, 0x46, 0x01, 0x02),
            manager.readEntryBytes(afterTextEdit, binEntry.zipPath)
        )
        val patchedBin = byteArrayOf(0x7F, 0x45, 0x4C, 0x46, 0x7A, 0x7B)
        val afterBinEdit = manager.updateEntryBytes(
            archive = afterTextEdit,
            zipPath = binEntry.zipPath,
            newBytes = patchedBin
        )!!

        // Clear simulated directories before restore so directory creation is exercised too
        fakeShizuku.virtualDirs.clear()

        val restoreResult = manager.restoreArchiveToOriginalLocations(
            archive = afterBinEdit,
            cleanTargetBeforeWrite = true,
            targetRootOverride = "/"
        )
        assertTrue(restoreResult.success)
        assertEquals(2, restoreResult.restoredFiles)
        assertEquals(0, restoreResult.failedFiles)

        assertTrue(fakeShizuku.createdDirs.any { it.endsWith("apex/empty_subdir") })
        assertTrue(fakeShizuku.writeCalls.any { it.first == initRcPath && it.third })
        assertTrue(fakeShizuku.writeCalls.any { it.first == binBlobPath && it.third })
        assertEquals(editedInitText, String(fakeShizuku.virtualFiles[initRcPath]!!, Charsets.UTF_8))
        assertArrayEquals(patchedBin, fakeShizuku.virtualFiles[binBlobPath]!!)
    }

    @Test
    fun kernelTuner_and_rollbackManager_routeOperationsViaShizukuApi() {
        val fakeShizuku = FakeShizukuFsApi(FsExecutionBackend.SHIZUKU)
        val systemTarget = "/nonexistent_vendor_lib/libtest_shizuku.so"
        val elfPayload = ByteArray(64).apply {
            this[0] = 0x7F; this[1] = 'E'.code.toByte(); this[2] = 'L'.code.toByte(); this[3] = 'F'.code.toByte()
            this[4] = 2 // ELF64
            this[5] = 1 // LSB
            this[6] = 1 // EV_CURRENT
            this[16] = 3; this[17] = 0 // e_type = ET_DYN
            this[18] = 0xB7.toByte(); this[19] = 0 // e_machine = AArch64
            this[20] = 1 // e_version
            this[52] = 64 // e_ehsize
        }
        fakeShizuku.virtualFiles[systemTarget] = elfPayload

        val prevKernelApi = KernelTuner.shizukuFsApi
        val prevRollbackApi = RollbackManager.shizukuFsApi
        try {
            KernelTuner.shizukuFsApi = fakeShizuku
            RollbackManager.shizukuFsApi = fakeShizuku

            val info = KernelTuner.readKernelDashboardInfo()
            assertTrue(info.isRootActive)
            assertTrue(fakeShizuku.lastCommands.any { it == "id" || it.contains("scaling_governor") })

            val vaultRoot = tempFolder.newFolder("rollback_shizuku_vault")
            val backupRes = RollbackManager.createFileBackup(vaultRoot, systemTarget)
            assertTrue(backupRes.success)
            assertNotNull(backupRes.entry)

            // Overwrite target in virtual storage, then verify RollbackManager restores via Shizuku
            fakeShizuku.virtualFiles[systemTarget] = byteArrayOf(0x00, 0x00, 0x00)
            val restoreRes = RollbackManager.restoreBackup(backupRes.entry!!)
            assertTrue(restoreRes.success)
            assertArrayEquals(elfPayload, fakeShizuku.virtualFiles[systemTarget])
        } finally {
            KernelTuner.shizukuFsApi = prevKernelApi
            RollbackManager.shizukuFsApi = prevRollbackApi
        }
    }

    @Test
    fun defaultShizukuFsApi_rejectsUnknownOwnerAndChmodsRealTempFolderRecursively() {
        val tmpContextDir = tempFolder.newFolder("chmod_ctx")
        val fakeCtx = object : android.content.ContextWrapper(null) {
            override fun getCacheDir(): File = tmpContextDir
        }
        val api = DefaultShizukuFileSystemApi(fakeCtx)

        val dir = tempFolder.newFolder("perm_tree")
        val subDir = File(dir, "sub").apply { mkdirs() }
        val file1 = File(dir, "a.txt").apply { writeText("hello") }
        val file2 = File(subDir, "b.txt").apply { writeText("world") }

        val chownInvalid = api.chown(file1.absolutePath, "?", "root", recursive = false)
        assertFalse(chownInvalid.success)

        val progressCalls = mutableListOf<Triple<Int, Int, String>>()
        val chmodRes = api.chmodWithProgress(dir.absolutePath, 755, recursive = true) { done, total, cur ->
            progressCalls.add(Triple(done, total, cur))
        }
        assertTrue(chmodRes.success)
        assertTrue(progressCalls.isNotEmpty())
        assertTrue(file1.canExecute() && file2.canExecute())

        val singleRes = api.chmod(file1.absolutePath, 644, recursive = false)
        assertTrue(singleRes.success)
        assertFalse(file1.canExecute())
    }
}


