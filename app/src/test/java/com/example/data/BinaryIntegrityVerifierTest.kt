package com.example.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.ByteBuffer
import java.nio.ByteOrder

class BinaryIntegrityVerifierTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun buildValidElf64SharedObject(payloadByte: Byte = 0x11): ByteArray {
        val totalSize = 256
        val bytes = ByteArray(totalSize)
        // ELF magic
        bytes[0] = 0x7F
        bytes[1] = 'E'.code.toByte()
        bytes[2] = 'L'.code.toByte()
        bytes[3] = 'F'.code.toByte()
        bytes[4] = 2 // ELFCLASS64
        bytes[5] = 1 // ELFDATA2LSB
        bytes[6] = 1 // EV_CURRENT

        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.putShort(16, 3.toShort()) // ET_DYN (Shared Object .so)
        buf.putShort(18, 183.toShort()) // EM_AARCH64
        buf.putInt(20, 1) // EV_CURRENT
        buf.putLong(32, 64L) // e_phoff
        buf.putLong(40, 128L) // e_shoff
        buf.putShort(52, 64.toShort()) // e_ehsize
        buf.putShort(54, 56.toShort()) // e_phentsize
        buf.putShort(56, 1.toShort()) // e_phnum
        buf.putShort(58, 64.toShort()) // e_shentsize
        buf.putShort(60, 1.toShort()) // e_shnum

        bytes[200] = payloadByte
        return bytes
    }

    @Test
    fun verifyElfBinary_validArm64SharedObject_succeeds() {
        val file = tempFolder.newFile("sample.so")
        file.writeBytes(buildValidElf64SharedObject(0x01))

        val report = BinaryIntegrityVerifier.verifyElfBinary(file)
        assertTrue(report.exists)
        assertTrue(report.isReadable)
        assertTrue(report.isValidElf)
        assertTrue(report.headersWithinBounds)
        assertEquals("ELF64", report.elfClass)
        assertEquals("Little-Endian", report.endianness)
        assertEquals("Shared Object (.so)", report.elfType)
        assertEquals("ARM64 (EM_AARCH64)", report.architecture)
        assertEquals(64, report.sha256?.length)
        assertEquals(32, report.md5?.length)
    }

    @Test
    fun verifyElfBinary_inputStream_computesMd5AndSha256() {
        val bytes = buildValidElf64SharedObject(0x33)
        val report = BinaryIntegrityVerifier.verifyElfBinary(bytes.inputStream(), "libbinderdebug.so")
        assertTrue(report.isValidElf)
        assertEquals(32, report.md5?.length)
        assertEquals(64, report.sha256?.length)
    }

    @Test
    fun verifyElfBinary_invalidMagic_returnsInvalid() {
        val file = tempFolder.newFile("corrupt.so")
        file.writeBytes(ByteArray(128) { 0x42 })

        val report = BinaryIntegrityVerifier.verifyElfBinary(file)
        assertTrue(report.exists)
        assertFalse(report.isValidElf)
        assertFalse(report.headersWithinBounds)
        assertNotNull(report.sha256)
        assertNotNull(report.md5)
    }

    @Test
    fun verifyBeforeAndAfter_updatedValidElf_succeedsAndDetectsHashChange() {
        val beforeFile = tempFolder.newFile("before.so")
        beforeFile.writeBytes(buildValidElf64SharedObject(0x10))

        val beforeSnapshot = BinaryIntegrityVerifier.verifyElfBinary(beforeFile)
        val expectedHash = beforeSnapshot.sha256
        assertNotNull(expectedHash)

        val afterFile = tempFolder.newFile("after.so")
        afterFile.writeBytes(buildValidElf64SharedObject(0x20))

        val comparison = BinaryIntegrityVerifier.verifyBeforeAndAfter(
            beforeSnapshot = beforeSnapshot,
            afterFile = afterFile,
            expectedOriginalSha256 = expectedHash
        )

        assertTrue(comparison.expectedOriginalSha256Matched)
        assertTrue(comparison.bothValidElf)
        assertTrue(comparison.architectureConsistent)
        assertTrue(comparison.hashChanged)
        assertTrue(comparison.isSuccess)
        assertNotEquals(comparison.beforeSha256, comparison.afterSha256)
        assertNotEquals(comparison.beforeMd5, comparison.afterMd5)
    }

    @Test
    fun verifyBeforeAndAfter_outOfBoundsHeaders_failsIntegrity() {
        val beforeBytes = buildValidElf64SharedObject(0x10)
        val afterBytes = buildValidElf64SharedObject(0x20)
        // Corrupt e_shoff beyond file length
        ByteBuffer.wrap(afterBytes).order(ByteOrder.LITTLE_ENDIAN).putLong(40, 4096L)

        val comparison = BinaryIntegrityVerifier.verifyBeforeAndAfter(beforeBytes, afterBytes)
        assertFalse(comparison.bothValidElf)
        assertFalse(comparison.isSuccess)
    }
}
