package com.example.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream

class BinaryFileReaderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun detectMagicSignature_recognizesElfZipAndText() {
        val elf64 = byteArrayOf(0x7F, 0x45, 0x4C, 0x46, 0x02, 0x01, 0x01, 0x00)
        val zipHeader = byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x14, 0x00)
        val asciiHeader = "ro.build.version.release=14".toByteArray(Charsets.UTF_8)

        assertEquals("ELF 64-bit Binary", BinaryFileReader.detectMagicSignature(elf64))
        assertEquals("ZIP / APK / JAR Archive", BinaryFileReader.detectMagicSignature(zipHeader))
        assertEquals("UTF-8 / ASCII Text", BinaryFileReader.detectMagicSignature(asciiHeader))
    }

    @Test
    fun formatRows_producesAccurateHexBitsAndAscii() {
        val sample = byteArrayOf(0x7F, 0x45, 0x4C, 0x46)
        val rows = BinaryFileReader.formatRows(sample, baseOffset = 16L, bytesPerRow = 4)

        assertEquals(1, rows.size)
        assertEquals(16L, rows[0].offset)
        assertEquals("7F 45 4C 46", rows[0].hexColumn)
        assertEquals("01111111 01000101 01001100 01000110", rows[0].bitsColumn)
        assertEquals(".ELF", rows[0].asciiColumn)
    }

    @Test
    fun readFileSlice_readsExactPagedRange() {
        val file = tempFolder.newFile("sample.bin")
        val content = ByteArray(1024) { idx -> (idx and 0xFF).toByte() }
        content[0] = 0x7F
        content[1] = 0x45
        content[2] = 0x4C
        content[3] = 0x46
        content[4] = 0x02
        file.writeBytes(content)

        val page2 = BinaryFileReader.readFileSlice(file, offset = 512L, length = 128)
        assertNull(page2.errorMessage)
        assertEquals(1024L, page2.totalSize)
        assertEquals(512L, page2.offset)
        assertEquals(128, page2.bytes.size)
        assertEquals("ELF 64-bit Binary", page2.magicSignature)
        assertArrayEquals(content.copyOfRange(512, 640), page2.bytes)
    }

    @Test
    fun readInputStreamSlice_skipsAndReadsExactBytes() {
        val data = ByteArray(300) { (it * 3 and 0xFF).toByte() }
        data[0] = 0x50
        data[1] = 0x4B
        data[2] = 0x03
        data[3] = 0x04

        val page = BinaryFileReader.readInputStreamSlice(
            openStream = { ByteArrayInputStream(data) },
            offset = 64L,
            length = 48,
            totalSizeHint = data.size.toLong()
        )
        assertNull(page.errorMessage)
        assertEquals(64L, page.offset)
        assertEquals(300L, page.totalSize)
        assertEquals("ZIP / APK / JAR Archive", page.magicSignature)
        assertArrayEquals(data.copyOfRange(64, 112), page.bytes)
    }

    @Test
    fun parseOffsetAndSearchQuery_andFindBytesWorkAcrossStream() {
        assertEquals(256L, BinaryFileReader.parseOffsetInput("0x100"))
        assertEquals(256L, BinaryFileReader.parseOffsetInput("256"))
        assertEquals(31L, BinaryFileReader.parseOffsetInput("1Fh"))
        assertNull(BinaryFileReader.parseOffsetInput("not_a_number"))

        val hexPattern = BinaryFileReader.parseSearchQuery("7F 45 4C 46", isHexQuery = true)!!
        assertArrayEquals(byteArrayOf(0x7F, 0x45, 0x4C, 0x46), hexPattern)

        val haystack = ByteArray(20_000) { 0x11 }
        // Place pattern spanning an 8192-byte chunk boundary
        haystack[8190] = 0x7F
        haystack[8191] = 0x45
        haystack[8192] = 0x4C
        haystack[8193] = 0x46

        val found = BinaryFileReader.findBytesInStream(ByteArrayInputStream(haystack), hexPattern, startOffset = 0L)
        assertEquals(8190L, found)
    }

    @Test
    fun extractPrintableStrings_findsEmbeddedStringsWithOffsets() {
        val payload = byteArrayOf(0x00, 0x01, 0x02) +
            "libbinderdebug.so".toByteArray(Charsets.US_ASCII) +
            byteArrayOf(0x00, 0x7F) +
            "BinderState".toByteArray(Charsets.US_ASCII)

        val strings = BinaryFileReader.extractPrintableStrings(payload, baseOffset = 0L, minLength = 4)
        assertEquals(2, strings.size)
        assertTrue(strings[0].offset == 3L && strings[0].value == "libbinderdebug.so")
        assertTrue(strings[1].value == "BinderState")
    }
}
