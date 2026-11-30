package com.example.data

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class AndroidManifestDecoderTest {

    @Test
    fun decodeAxmlBytes_decodesMinimalBinaryManifest() {
        val strings = listOf(
            "http://schemas.android.com/apk/res/android",
            "android",
            "manifest",
            "package",
            "com.example.demo",
            "application",
            "debuggable"
        )
        val axml = buildMinimalAxml(strings)
        val xml = AndroidManifestDecoder.decodeAxmlBytes(axml)

        assertTrue(xml.contains("<manifest"))
        assertTrue(xml.contains("package=\"com.example.demo\""))
        assertTrue(xml.contains("<application"))
        assertTrue(xml.contains("android:debuggable=\"true\""))
        assertTrue(xml.contains("</application>"))
        assertTrue(xml.contains("</manifest>"))
    }

    private fun buildMinimalAxml(strings: List<String>): ByteArray {
        val stringPool = buildUtf16StringPool(strings)
        val startNs = chunk(0x00100100) { b ->
            b.putInt(1) // line
            b.putInt(-1) // comment
            b.putInt(1) // prefix "android"
            b.putInt(0) // uri
        }
        val startManifest = buildStartTag(
            nsIdx = -1,
            nameIdx = 2, // "manifest"
            attrs = listOf(intArrayOf(-1, 3, 4, 0x03 shl 24, 4))
        )
        val startApp = buildStartTag(
            nsIdx = -1,
            nameIdx = 5, // "application"
            attrs = listOf(intArrayOf(0, 6, -1, 0x12 shl 24, 1))
        )
        val endApp = buildEndTag(-1, 5)
        val endManifest = buildEndTag(-1, 2)

        val bodySize = stringPool.size + startNs.size + startManifest.size + startApp.size + endApp.size + endManifest.size
        val out = ByteBuffer.allocate(8 + bodySize).order(ByteOrder.LITTLE_ENDIAN)
        out.putInt(0x00080003)
        out.putInt(8 + bodySize)
        out.put(stringPool)
        out.put(startNs)
        out.put(startManifest)
        out.put(startApp)
        out.put(endApp)
        out.put(endManifest)
        return out.array()
    }

    private fun buildUtf16StringPool(strings: List<String>): ByteArray {
        val strBytes = ByteArrayOutputStream()
        val offsets = IntArray(strings.size)
        for (i in strings.indices) {
            offsets[i] = strBytes.size()
            val s = strings[i]
            val len = s.length
            strBytes.write(len and 0xFF)
            strBytes.write((len ushr 8) and 0xFF)
            for (c in s) {
                val code = c.code
                strBytes.write(code and 0xFF)
                strBytes.write((code ushr 8) and 0xFF)
            }
            strBytes.write(0)
            strBytes.write(0)
        }
        while (strBytes.size() % 4 != 0) strBytes.write(0)

        val headerSize = 28
        val offsetsSize = strings.size * 4
        val stringsStart = headerSize + offsetsSize
        val totalSize = stringsStart + strBytes.size()

        val buf = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(0x001C0001)
        buf.putInt(totalSize)
        buf.putInt(strings.size)
        buf.putInt(0) // styleCount
        buf.putInt(0) // flags UTF-16
        buf.putInt(stringsStart)
        buf.putInt(0) // stylesStart
        for (off in offsets) buf.putInt(off)
        buf.put(strBytes.toByteArray())
        return buf.array()
    }

    private fun buildStartTag(nsIdx: Int, nameIdx: Int, attrs: List<IntArray>): ByteArray {
        val totalSize = 36 + attrs.size * 20
        val b = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(0x00100102)
        b.putInt(totalSize)
        b.putInt(1) // line
        b.putInt(-1) // comment
        b.putInt(nsIdx)
        b.putInt(nameIdx)
        b.putShort(0x14) // attrStart
        b.putShort(0x14) // attrSize
        b.putShort(attrs.size.toShort())
        b.putShort(0)
        b.putShort(0)
        b.putShort(0)
        for (a in attrs) {
            b.putInt(a[0]) // ns
            b.putInt(a[1]) // name
            b.putInt(a[2]) // rawValue
            b.putShort(8) // valueSize
            b.put(0) // res0
            b.put(((a[3] ushr 24) and 0xFF).toByte()) // valueType
            b.putInt(a[4]) // valueData
        }
        return b.array()
    }

    private fun buildEndTag(nsIdx: Int, nameIdx: Int): ByteArray {
        return chunk(0x00100103) { b ->
            b.putInt(1)
            b.putInt(-1)
            b.putInt(nsIdx)
            b.putInt(nameIdx)
        }
    }

    private fun chunk(type: Int, writer: (ByteBuffer) -> Unit): ByteArray {
        val inner = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN)
        writer(inner)
        val payloadLen = inner.position()
        val total = 8 + payloadLen
        val res = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
        res.putInt(type)
        res.putInt(total)
        res.put(inner.array(), 0, payloadLen)
        return res.array()
    }
}
