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
import java.util.zip.ZipOutputStream

class ApkStudioEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun dalvikDisassembleAndAssemblePatch_repairsDexAndUpdatesBytecode() {
        val dex = buildSyntheticDexWithMethod(
            insns = shortArrayOf(
                0x0038.toShort(), // if-eqz v0, +3
                0x0003.toShort(),
                0x0012.toShort(), // const/4 v0, 0
                0x000F.toShort(), // return v0
                0x1012.toShort(), // const/4 v0, 1
                0x000F.toShort()  // return v0
            )
        )

        val methods = DexAssemblyEngine.inspectDexMethods(dex)
        assertEquals(1, methods.size)
        val method = methods.first()
        assertEquals("isLicensed", method.methodName)
        assertTrue(method.disassemblyLines.any { it.contains("if-eqz v0, +3") })
        assertTrue(method.disassemblyLines.any { it.contains("return v0") })

        // Test branch flip preset
        val flippedDex = DexAssemblyEngine.applyAssemblyPreset(dex, method, DalvikPatchPreset.FLIP_FIRST_BRANCH).getOrThrow()
        val flippedMethods = DexAssemblyEngine.inspectDexMethods(flippedDex)
        assertTrue(flippedMethods.first().disassemblyLines.any { it.contains("if-nez") })

        // Test custom assembly assembler
        val assembledDex = DexAssemblyEngine.assembleAndPatchMethod(
            dex,
            method,
            """
                const/4 v0, 1
                return v0
            """.trimIndent()
        ).getOrThrow()
        val patchedMethods = DexAssemblyEngine.inspectDexMethods(assembledDex)
        assertTrue(patchedMethods.first().disassemblyLines.first().contains("const/4 v0, 1"))
        assertTrue(patchedMethods.first().disassemblyLines[1].contains("return v0"))
        assertNotNull(DexParser.parseDexBytes(assembledDex).error.let { if (it == null) "ok" else null })
    }

    @Test
    fun dexStringPatch_updatesStringInPlaceAndKeepsHeaderValid() {
        val dex = buildSyntheticDexWithMethod(shortArrayOf(0x000E))
        val strings = DexAssemblyEngine.loadDexStrings(dex, filter = "isLicensed")
        assertEquals(1, strings.size)
        val patched = DexAssemblyEngine.patchDexStringInPlace(dex, strings.first().index, "checkOk").getOrThrow()
        val updated = DexAssemblyEngine.loadDexStrings(patched, filter = "checkOk")
        assertEquals(1, updated.size)
    }

    @Test
    fun arscAndAxmlStringPoolEditors_supportLongerStringsAndFlagPatches() {
        // Build minimal AXML with 4 strings: ["android", "manifest", "package", "com.old"]
        val axml = buildMinimalAxml(
            strings = listOf("android", "manifest", "package", "com.old", "debuggable"),
            attrNameIdx = 4,
            attrBoolVal = 0
        )
        val decodedBefore = AndroidManifestDecoder.decodeAxmlBytes(axml)
        assertTrue(decodedBefore.contains("debuggable=\"false\""))

        // Toggle debuggable boolean from false (0) to true (-1)
        val debugPatched = BinaryStringPoolEditor.patchAxmlAttributeIntOrBool(axml, "manifest", "debuggable", -1).getOrThrow()
        val decodedDebug = AndroidManifestDecoder.decodeAxmlBytes(debugPatched)
        assertTrue(decodedDebug.contains("debuggable=\"true\""))

        // Replace string #3 ("com.old") with a much longer package string
        val longerAxml = BinaryStringPoolEditor.replaceAxmlString(debugPatched, 3, "com.custom.repacked.longer.app").getOrThrow()
        val poolStrings = BinaryStringPoolEditor.readAxmlStringPool(longerAxml)
        assertEquals("com.custom.repacked.longer.app", poolStrings[3].value)

        // Build minimal ARSC and replace string #0 with a longer UTF-8 string
        val arsc = buildMinimalArsc(listOf("OldAppName", "Hello"))
        val updatedArsc = BinaryStringPoolEditor.replaceArscString(arsc, 0, "BrandNewLongerStudioAppName").getOrThrow()
        val report = ArscParser.parseArscBytes(updatedArsc)
        assertEquals(2, report.globalStringCount)
        assertTrue(report.sampleStrings.contains("BrandNewLongerStudioAppName"))
        assertTrue(report.sampleStrings.contains("Hello"))
    }

    @Test
    fun customX509CertificateAndPkcs7ApkSign_verifyCleanly() {
        val ksDir = tempFolder.newFolder("ks")
        val certSummary = ApkCertificateManager.generateCustomCertificate(
            keystoreRootDir = ksDir,
            commonName = "StudioTest",
            org = "mastoor alharbi",
            orgUnit = "QA",
            country = "SA",
            validityYears = 10
        ).getOrThrow()
        assertTrue(certSummary.subject.contains("StudioTest"))

        val longAssetPath = "assets/very_long_directory_name_to_trigger_jar_manifest_line_wrapping_over_72_bytes/config_payload.json"
        val serviceEntry = "META-INF/services/kotlinx.coroutines.CoroutineExceptionHandler"
        val rawApk = tempFolder.newFile("sample.apk")
        ZipOutputStream(FileOutputStream(rawApk)).use { zos ->
            zos.putNextEntry(ZipEntry("AndroidManifest.xml"))
            zos.write("<?xml version=\"1.0\"?><manifest package=\"com.test.demo\"/>".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("resources.arsc"))
            zos.write(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8))
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("classes.dex"))
            zos.write(buildSyntheticDexWithMethod(shortArrayOf(0x000E)))
            zos.closeEntry()
            zos.putNextEntry(ZipEntry(longAssetPath))
            zos.write("{\"ok\":true}".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry(serviceEntry))
            zos.write("com.example.HandlerImpl\n".toByteArray())
            zos.closeEntry()
        }

        val signedApk = File(tempFolder.root, "sample_signed.apk")
        val signRes = ApkCertificateManager.signApkWithActiveCertificate(ksDir, rawApk, signedApk)
        assertTrue(signRes.message, signRes.success)

        // 1. Verify internal verifier sees BOTH valid V1 + valid V2
        val verif = ApkBuilderEngine.verifyApkSignatures(signedApk)
        assertTrue(verif.summary, verif.isSignedV1)
        assertTrue(verif.summary, verif.hasV2V3Block)
        assertTrue(verif.tamperedOrMissing.isEmpty())
        assertEquals(5, verif.verifiedCount)

        // 2. Verify real JVM java.util.jar.JarFile verifies CERT.RSA + CERT.SF + MANIFEST.MF for every entry
        java.util.jar.JarFile(signedApk, true).use { jf ->
            val buf = ByteArray(1024)
            val entries = jf.entries().toList()
            for (je in entries) {
                if (je.isDirectory || je.name.startsWith("META-INF/")) continue
                jf.getInputStream(je).use { inp ->
                    while (inp.read(buf) != -1) {
                        // Drain stream to trigger JVM JAR signature verification
                    }
                }
                val certs = je.certificates
                assertNotNull("Missing JAR certs on ${je.name}", certs)
                assertTrue("Empty JAR certs on ${je.name}", certs!!.isNotEmpty())
            }
            assertNotNull("Service metadata in META-INF must be preserved", jf.getJarEntry(serviceEntry))
        }

        // 3. Verify cryptographic APK Signature Scheme v2 block & 1MB chunked digest
        val v2 = ApkSignatureSchemeV2.verifyV2Signature(signedApk)
        assertTrue(v2.hasV2Block)
        assertTrue(v2.error ?: "ok", v2.isValid)
        assertFalse(v2.certificates.isEmpty())

        // 4. Verify Zipalign remains intact after APK Signature Scheme v2 insertion
        val alignReport = ApkAlignmentAnalyzer.verifyZipAlignment(signedApk)
        assertTrue(alignReport.summary, alignReport.isFullyAligned)
        assertTrue(alignReport.arscIsStoredAndAligned)

        val certs = ApkCertificateManager.inspectApkCertificates(signedApk)
        assertFalse(certs.isEmpty())
        assertTrue(certs.first().subject.contains("StudioTest"))

        // 5. Verify tampering a single byte inside signedApk invalidates V2 check
        val tamperedApk = File(tempFolder.root, "sample_tampered.apk")
        val bytes = signedApk.readBytes()
        bytes[35] = (bytes[35].toInt() xor 0x01).toByte()
        tamperedApk.writeBytes(bytes)
        val tamperedV2 = ApkSignatureSchemeV2.verifyV2Signature(tamperedApk)
        assertTrue(tamperedV2.hasV2Block)
        assertFalse(tamperedV2.isValid)
    }

    // ---- Synthetic Binary Builders for Tests ----

    private fun buildSyntheticDexWithMethod(insns: ShortArray): ByteArray {
        // Construct a valid little-endian DEX binary matching DEX 035 layout
        val strs = listOf("Lcom/test/Demo;", "V", "Z", "isLicensed")
        val strDataList = strs.map { s ->
            val u = s.toByteArray(Charsets.UTF_8)
            byteArrayOf(s.length.toByte()) + u + byteArrayOf(0)
        }

        val stringIdsOff = 112
        val typeIdsOff = stringIdsOff + strs.size * 4 // 4 strings -> +16 = 128
        val protoIdsOff = typeIdsOff + 3 * 4           // 3 types: [0]=Demo, [1]=V, [2]=Z -> +12 = 140
        val methodIdsOff = protoIdsOff + 1 * 12        // 1 proto -> +12 = 152
        val classDefsOff = methodIdsOff + 1 * 8        // 1 method -> +8 = 160
        val dataOff = classDefsOff + 1 * 32            // 1 classDef -> +32 = 192

        val out = ByteArrayOutputStream()
        out.write(ByteArray(dataOff)) // header + tables placeholder

        // Write strings starting at dataOff
        val strOffsets = IntArray(strs.size)
        for (i in strDataList.indices) {
            strOffsets[i] = out.size()
            out.write(strDataList[i])
        }
        while (out.size() % 4 != 0) out.write(0)

        // Write code_item (16-byte header + insns)
        val codeOff = out.size()
        val codeHdr = ByteBuffer.allocate(16 + insns.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        codeHdr.putShort(2) // registers_size
        codeHdr.putShort(1) // ins_size
        codeHdr.putShort(0) // outs_size
        codeHdr.putShort(0) // tries_size
        codeHdr.putInt(0)   // debug_info_off
        codeHdr.putInt(insns.size)
        for (u in insns) codeHdr.putShort(u)
        out.write(codeHdr.array())

        // Write class_data_item (0 static, 0 instance, 0 direct, 1 virtual method)
        val classDataOff = out.size()
        out.write(0) // static_fields_size = 0
        out.write(0) // instance_fields_size = 0
        out.write(0) // direct_methods_size = 0
        out.write(1) // virtual_methods_size = 1
        out.write(0) // method_idx_diff = 0
        out.write(1) // access_flags = PUBLIC (1)
        // ULEB128 for codeOff
        var v = codeOff
        while (true) {
            val b = v and 0x7F
            v = v ushr 7
            if (v == 0) {
                out.write(b)
                break
            } else out.write(b or 0x80)
        }

        val raw = out.toByteArray()
        val buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        // Magic "dex\n035\0"
        System.arraycopy("dex\n035\u0000".toByteArray(Charsets.US_ASCII), 0, raw, 0, 8)
        buf.putInt(32, raw.size)
        buf.putInt(36, 112) // header_size
        buf.putInt(40, 0x12345678) // endian_tag
        buf.putInt(56, strs.size)
        buf.putInt(60, stringIdsOff)
        buf.putInt(64, 3)
        buf.putInt(68, typeIdsOff)
        buf.putInt(72, 1)
        buf.putInt(76, protoIdsOff)
        buf.putInt(88, 1)
        buf.putInt(92, methodIdsOff)
        buf.putInt(96, 1)
        buf.putInt(100, classDefsOff)
        buf.putInt(104, raw.size - dataOff)
        buf.putInt(108, dataOff)

        for (i in strOffsets.indices) buf.putInt(stringIdsOff + i * 4, strOffsets[i])
        // types: [0]=str0 (Demo), [1]=str1 (V), [2]=str2 (Z)
        buf.putInt(typeIdsOff, 0)
        buf.putInt(typeIdsOff + 4, 1)
        buf.putInt(typeIdsOff + 8, 2)
        // proto[0]: shorty="Z", ret=type[2] ("Z")
        buf.putInt(protoIdsOff, 2)
        buf.putInt(protoIdsOff + 4, 2)
        buf.putInt(protoIdsOff + 8, 0)
        // method[0]: class=0, proto=0, name=3 ("isLicensed")
        buf.putShort(methodIdsOff, 0)
        buf.putShort(methodIdsOff + 2, 0)
        buf.putInt(methodIdsOff + 4, 3)
        // class_def[0]: class=0, access=1, super=1, classDataOff=classDataOff
        buf.putInt(classDefsOff, 0)
        buf.putInt(classDefsOff + 4, 1)
        buf.putInt(classDefsOff + 8, 1)
        buf.putInt(classDefsOff + 16, -1)
        buf.putInt(classDefsOff + 24, classDataOff)

        return DexParser.repairDexHeader(raw) ?: raw
    }

    private fun buildStringPoolChunk(strings: List<String>, axmlHeaderType: Boolean): ByteArray {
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
        val buf = ByteBuffer.allocate(chunkSize).order(ByteOrder.LITTLE_ENDIAN)
        if (axmlHeaderType) buf.putInt(0x001C0001) else {
            buf.putShort(0x0001)
            buf.putShort(28)
        }
        buf.putInt(chunkSize)
        buf.putInt(strings.size)
        buf.putInt(0)
        buf.putInt(1 shl 8) // UTF-8 flag
        buf.putInt(stringsStart)
        buf.putInt(0)
        for (off in offsets) buf.putInt(off)
        val arr = buf.array()
        System.arraycopy(data.toByteArray(), 0, arr, stringsStart, data.size())
        return arr
    }

    private fun buildMinimalAxml(strings: List<String>, attrNameIdx: Int, attrBoolVal: Int): ByteArray {
        val sp = buildStringPoolChunk(strings, axmlHeaderType = true)
        val startTagSize = 36 + 20
        val startTag = ByteBuffer.allocate(startTagSize).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(0x00100102)
            putInt(startTagSize)
            putInt(1)
            putInt(-1)
            putInt(-1)
            putInt(1) // "manifest"
            putShort(0x0014)
            putShort(0x0014)
            putShort(1) // 1 attr
            putShort(0)
            putShort(0)
            putShort(0)
            // attr
            putInt(-1)
            putInt(attrNameIdx)
            putInt(-1)
            putShort(8)
            put(0)
            put(0x12) // TYPE_INT_BOOLEAN
            putInt(attrBoolVal)
        }.array()
        val endTag = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(0x00100103)
            putInt(24)
            putInt(1)
            putInt(-1)
            putInt(-1)
            putInt(1)
        }.array()
        val total = 8 + sp.size + startTag.size + endTag.size
        val out = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
        out.putInt(0x00080003)
        out.putInt(total)
        out.put(sp)
        out.put(startTag)
        out.put(endTag)
        return out.array()
    }

    private fun buildMinimalArsc(strings: List<String>): ByteArray {
        val sp = buildStringPoolChunk(strings, axmlHeaderType = false)
        val total = 12 + sp.size
        val out = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
        out.putShort(0x0002)
        out.putShort(12)
        out.putInt(total)
        out.putInt(0)
        out.put(sp)
        return out.array()
    }
}
