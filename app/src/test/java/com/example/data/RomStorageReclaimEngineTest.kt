package com.example.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipFile

class RomStorageReclaimEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class MockShizukuFsApi(
        private val authorized: Boolean = true,
        private val backend: FsExecutionBackend = FsExecutionBackend.SHIZUKU,
        var onShell: (String) -> ShizukuFsCommandResult = { ShizukuFsCommandResult(true, backend, exitCode = 0) }
    ) : ShizukuFileSystemApi {
        val executedCommands = mutableListOf<String>()
        val writtenTextFiles = mutableMapOf<String, String>()

        override fun currentBackend(): FsExecutionBackend = backend
        override fun isShizukuAuthorized(): Boolean = authorized
        override fun listDirectory(path: String) = ShizukuDirectoryListing(path, emptyList(), backend)
        override fun readTextFile(path: String, maxBytes: Int) = ShizukuTextReadResult(false, "", backend)
        override fun writeTextFile(path: String, content: String): ShizukuFsCommandResult {
            writtenTextFiles[path] = content
            return ShizukuFsCommandResult(true, backend, exitCode = 0)
        }
        override fun chmod(path: String, octalPermissions: Int, recursive: Boolean) = ShizukuFsCommandResult(true, backend)
        override fun chmodWithProgress(path: String, octalPermissions: Int, recursive: Boolean, onProgress: (Int, Int, String) -> Unit) =
            ShizukuFsCommandResult(true, backend)
        override fun chown(path: String, owner: String, group: String, recursive: Boolean) = ShizukuFsCommandResult(true, backend)
        override fun createEntry(path: String, isDirectory: Boolean) = ShizukuFsCommandResult(true, backend)
        override fun deleteEntry(path: String) = ShizukuFsCommandResult(true, backend)
        override fun readFileBytes(path: String, maxBytes: Int): ByteArray? = null
        override fun runShellCommand(command: String): ShizukuFsCommandResult {
            executedCommands.add(command)
            return onShell(command)
        }
    }

    @Test
    fun parseDfOutput_parsesRomAndUserDataPartitionsWithMountFlags() {
        val dfText = """
            Filesystem           1K-blocks      Used Available Use% Mounted on
            /dev/block/dm-0        3145728   2400000    745728  77% /system
            /dev/block/dm-1        1048576    800000    248576  77% /product
            /dev/block/sda20      52428800  20480000  31948800  40% /data
        """.trimIndent()

        val mountsText = """
            /dev/block/dm-0 /system ext4 rw,seclabel,relatime 0 0
            /dev/block/dm-1 /product erofs ro,seclabel,relatime 0 0
            /dev/block/sda20 /data f2fs rw,lazytime,seclabel 0 0
        """.trimIndent()

        val parsed = RomStorageReclaimEngine.parseDfOutput(dfText, mountsText)
        assertEquals(3, parsed.size)

        val sys = parsed.first { it.mountPoint == "/system" }
        assertEquals("ext4", sys.fsType)
        assertFalse(sys.isReadOnly)
        assertFalse(sys.isUserData)
        assertTrue(sys.reclaimableBytes > 600L * 1024L * 1024L)

        val prod = parsed.first { it.mountPoint == "/product" }
        assertEquals("erofs", prod.fsType)
        assertTrue(prod.isReadOnly)

        val data = parsed.first { it.mountPoint == "/data" }
        assertEquals("f2fs", data.fsType)
        assertTrue(data.isUserData)
        assertEquals(0L, data.reclaimableBytes)
    }

    @Test
    fun parsePmListPackagesF_handlesPathsAndEqualsSafely() {
        val pmOut = """
            package:/system/priv-app/Settings/Settings.apk=com.android.settings
            package:/data/app/~~abc==/com.example.demo-xyz==/base.apk=com.example.demo
        """.trimIndent()

        val parsed = RomStorageReclaimEngine.parsePmListPackagesF(pmOut)
        assertEquals(2, parsed.size)
        assertEquals("/system/priv-app/Settings/Settings.apk", parsed[0].first)
        assertEquals("com.android.settings", parsed[0].second)
        assertEquals("/data/app/~~abc==/com.example.demo-xyz==/base.apk", parsed[1].first)
        assertEquals("com.example.demo", parsed[1].second)
    }

    @Test
    fun reclaimRomToUserStorage_andReleasePool_workViaShizuku() {
        val dfSample = """
            Filesystem           1K-blocks      Used Available Use% Mounted on
            /dev/block/dm-0        2097152   1048576   1048576  50% /system
            /dev/block/sda20      52428800  10485760  41943040  20% /data
        """.trimIndent()
        val mockFs = MockShizukuFsApi(authorized = true) { cmd ->
            when {
                cmd.contains("df -kP") -> ShizukuFsCommandResult(true, FsExecutionBackend.SHIZUKU, output = dfSample, exitCode = 0)
                cmd.contains("/proc/mounts") -> ShizukuFsCommandResult(true, FsExecutionBackend.SHIZUKU, output = "/dev/block/dm-0 /system ext4 rw 0 0", exitCode = 0)
                cmd.contains(".rw_probe_") -> ShizukuFsCommandResult(true, FsExecutionBackend.SHIZUKU, output = "RECLAIM_OK_RW:256", exitCode = 0)
                cmd.contains("umount ") -> ShizukuFsCommandResult(true, FsExecutionBackend.SHIZUKU, output = "RELEASE_DONE", exitCode = 0)
                else -> ShizukuFsCommandResult(true, FsExecutionBackend.SHIZUKU, output = "", exitCode = 0)
            }
        }

        val scriptsDir = tempFolder.newFolder("scripts")
        val modulesDir = tempFolder.newFolder("modules")
        val engine = RomStorageReclaimEngine(null, mockFs, scriptsDir, modulesDir)

        val reclaimRes = engine.reclaimRomToUserStorage(
            sourcePartition = "/system",
            requestedSizeMb = 256,
            createLoopImage = true,
            generateRecoveryScript = true
        )
        assertTrue(reclaimRes.success)
        assertEquals(256L * 1024L * 1024L, reclaimRes.reclaimedBytes)
        assertNotNull(reclaimRes.scriptContent)
        assertTrue(reclaimRes.scriptContent!!.contains("resize2fs"))
        assertTrue(File(scriptsDir, "shrink_rom_to_userdata.sh").exists())
        assertTrue(mockFs.writtenTextFiles.containsKey("/data/local/tmp/shrink_rom_to_userdata.sh"))

        val releaseRes = engine.releaseReclaimedStoragePool("/system")
        assertTrue(releaseRes.success)
        assertTrue(mockFs.executedCommands.any { it.contains("umount") && it.contains("RomReclaimedStorage") })
    }

    @Test
    fun moveAppToRomAndBackToUserStorage_worksAcrossModes() {
        val sampleApk = File(tempFolder.newFolder("app_src"), "base.apk").apply {
            writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x11, 0x22))
        }
        val scriptsDir = tempFolder.newFolder("scripts_app")
        val modulesDir = tempFolder.newFolder("modules_app")

        // 1. Direct RW move to /system/priv-app
        val rwFs = MockShizukuFsApi(authorized = true) { cmd ->
            when {
                cmd.contains("ROM_MOVE_DIRECT_OK") -> ShizukuFsCommandResult(
                    true, FsExecutionBackend.SHIZUKU, output = "ROM_MOVE_DIRECT_OK:/system/priv-app/com.example.tool/com.example.tool.apk", exitCode = 0
                )
                cmd.contains("pm install") -> ShizukuFsCommandResult(true, FsExecutionBackend.SHIZUKU, output = "Success", exitCode = 0)
                cmd.contains("ROM_REMOVED_OK") -> ShizukuFsCommandResult(true, FsExecutionBackend.SHIZUKU, output = "ROM_REMOVED_OK", exitCode = 0)
                else -> ShizukuFsCommandResult(true, FsExecutionBackend.SHIZUKU, output = "", exitCode = 0)
            }
        }
        val rwEngine = RomStorageReclaimEngine(null, rwFs, scriptsDir, modulesDir)
        val userApp = RomMigratorAppItem(
            packageName = "com.example.tool",
            appName = "Tool",
            versionName = "1.0",
            sourceDir = sampleApk.absolutePath,
            apkSizeBytes = sampleApk.length(),
            category = AppLocationCategory.USER_DATA
        )
        val toRomRes = rwEngine.moveUserAppToRom(userApp, targetRomDir = "/system/priv-app", preferMagiskSystemless = false)
        assertTrue(toRomRes.success)
        assertTrue(toRomRes.artifactPath!!.contains("/system/priv-app/com.example.tool"))

        // 2. Move ROM app back to user storage (/data/app) and remove ROM copy
        val romApp = userApp.copy(
            sourceDir = "/system/priv-app/com.example.tool/com.example.tool.apk",
            category = AppLocationCategory.SYSTEM_ROM
        )
        val toUserRes = rwEngine.moveRomAppToUserStorage(romApp, removeRomCopyIfRw = true)
        assertTrue(toUserRes.success)
        assertTrue(rwFs.executedCommands.any { it.contains("pm install -r -d -g") })
        assertEquals(romApp.apkSizeBytes, toUserRes.reclaimedBytes)

        // 3. When /system is strictly Read-Only, verify real Magisk/Recovery ZIP fallback is created
        val roFs = MockShizukuFsApi(authorized = true) { cmd ->
            if (cmd.contains("ROM_MOVE_DIRECT_RO")) {
                ShizukuFsCommandResult(true, FsExecutionBackend.SHIZUKU, output = "ROM_MOVE_DIRECT_RO", exitCode = 0)
            } else {
                ShizukuFsCommandResult(false, FsExecutionBackend.SHIZUKU, output = "", exitCode = 1)
            }
        }
        val roEngine = RomStorageReclaimEngine(null, roFs, scriptsDir, modulesDir)
        val zipFallbackRes = roEngine.moveUserAppToRom(userApp, targetRomDir = "/system/priv-app", preferMagiskSystemless = false)
        assertTrue(zipFallbackRes.success)
        val generatedZip = File(zipFallbackRes.artifactPath!!)
        assertTrue(generatedZip.exists())
        ZipFile(generatedZip).use { z ->
            assertNotNull(z.getEntry("module.prop"))
            assertNotNull(z.getEntry("system/priv-app/com.example.tool/com.example.tool.apk"))
        }
    }
}
