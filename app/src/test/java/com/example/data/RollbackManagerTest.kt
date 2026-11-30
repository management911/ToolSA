package com.example.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipInputStream

class RollbackManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun buildValidElf64(payload: Byte): ByteArray {
        val bytes = ByteArray(256)
        bytes[0] = 0x7F
        bytes[1] = 'E'.code.toByte()
        bytes[2] = 'L'.code.toByte()
        bytes[3] = 'F'.code.toByte()
        bytes[4] = 2
        bytes[5] = 1
        bytes[6] = 1

        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.putShort(16, 3.toShort())
        buf.putShort(18, 183.toShort())
        buf.putInt(20, 1)
        buf.putLong(32, 64L)
        buf.putLong(40, 128L)
        buf.putShort(52, 64.toShort())
        buf.putShort(54, 56.toShort())
        buf.putShort(56, 1.toShort())
        buf.putShort(58, 64.toShort())
        buf.putShort(60, 1.toShort())
        bytes[200] = payload
        return bytes
    }

    @Test
    fun backupAndRestore_verifiedOriginalSoFile_restoresExactBytes() {
        val filesDir = tempFolder.newFolder("app_files")
        val targetFile = tempFolder.newFile("libbinderdebug.so")
        val originalBytes = buildValidElf64(0x11)
        targetFile.writeBytes(originalBytes)
        val originalSha = BinaryIntegrityVerifier.computeSha256(originalBytes)

        val backupResult = RollbackManager.createFileBackup(filesDir, targetFile.absolutePath)
        assertTrue(backupResult.success)
        val entry = backupResult.entry
        assertNotNull(entry)
        assertTrue(entry!!.isIntegrityValid)
        assertEquals(originalSha, entry.sha256)

        // Simulate modification of target file
        targetFile.writeBytes(buildValidElf64(0x77))

        val restoreResult = RollbackManager.restoreBackup(entry)
        assertTrue(restoreResult.success)
        assertEquals(originalSha, BinaryIntegrityVerifier.computeSha256(targetFile))
    }

    @Test
    fun restoreBackup_corruptedBackupFile_abortsSafely() {
        val filesDir = tempFolder.newFolder("app_files_corrupt")
        val targetFile = tempFolder.newFile("sample.so")
        targetFile.writeBytes(buildValidElf64(0x22))

        val backupResult = RollbackManager.createFileBackup(filesDir, targetFile.absolutePath)
        assertTrue(backupResult.success)
        val entry = backupResult.entry!!

        // Tamper with backup file on disk
        File(entry.backupFilePath).writeBytes(buildValidElf64(0x99.toByte()))

        val restoreResult = RollbackManager.restoreBackup(entry)
        assertFalse(restoreResult.success)
        assertTrue(restoreResult.message.contains("mismatch", ignoreCase = true))
    }

    @Test
    fun exportRecoveryRollbackZip_containsUpdaterScriptAndManifest() {
        val filesDir = tempFolder.newFolder("app_files_zip")
        val libBytes = buildValidElf64(0x44)
        val createRes = RollbackManager.createFileBackupFromStream(
            filesDir = filesDir,
            inputStream = ByteArrayInputStream(libBytes),
            originalTargetPath = "/vendor/lib64/libbinderdebug.so"
        )
        assertTrue(createRes.success)

        val entries = RollbackManager.listBackups(filesDir)
        assertEquals(1, entries.size)

        val zipBytesOut = ByteArrayOutputStream()
        val exportRes = RollbackManager.exportRecoveryRollbackZip(entries, zipBytesOut)
        assertTrue(exportRes.success)

        val zipEntries = mutableSetOf<String>()
        ZipInputStream(ByteArrayInputStream(zipBytesOut.toByteArray())).use { zis ->
            var ze = zis.nextEntry
            while (ze != null) {
                zipEntries.add(ze.name)
                ze = zis.nextEntry
            }
        }

        assertTrue(zipEntries.contains("META-INF/com/google/android/updater-script"))
        assertTrue(zipEntries.contains("ROLLBACK_MANIFEST.txt"))
        assertTrue(zipEntries.contains("rollback_files/vendor/lib64/libbinderdebug.so"))
    }
}
