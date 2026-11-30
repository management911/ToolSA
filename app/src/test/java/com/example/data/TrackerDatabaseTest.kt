package com.example.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class TrackerDatabaseTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun scanRawBytesForTrackers_detectsMultipleSdks() {
        val fakeDex = ("L" + "com/google/firebase/analytics/FirebaseAnalytics;" +
            "Lcom/appsflyer/AppsFlyerLib;" +
            "Lio/sentry/Sentry;").toByteArray(Charsets.ISO_8859_1)

        val matches = TrackerDatabase.scanRawBytesForTrackers(fakeDex)
        val names = matches.map { it.name }.toSet()

        assertTrue(names.contains("Google Firebase Analytics"))
        assertTrue(names.contains("AppsFlyer"))
        assertTrue(names.contains("Sentry"))
    }

    @Test
    fun scanApkArchives_countsDexAndExtractsNativeLibsAndTrackers() {
        val apkFile = tempFolder.newFile("sample_app.apk")
        ZipOutputStream(FileOutputStream(apkFile)).use { zos ->
            zos.putNextEntry(ZipEntry("classes.dex"))
            zos.write("com/google/android/gms/ads/AdView".toByteArray(Charsets.ISO_8859_1))
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("classes2.dex"))
            zos.write("com/adjust/sdk/Adjust".toByteArray(Charsets.ISO_8859_1))
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("lib/arm64-v8a/libnative-lib.so"))
            zos.write(byteArrayOf(0x7F, 0x45, 0x4C, 0x46))
            zos.closeEntry()
        }

        val scan = TrackerDatabase.scanApkArchives(listOf(apkFile.absolutePath))
        assertEquals(2, scan.dexCount)
        assertEquals(listOf("lib/arm64-v8a/libnative-lib.so"), scan.nativeLibraries)
        assertEquals(2, scan.detectedTrackers.size)
        assertTrue(scan.detectedTrackers.any { it.name == "Google AdMob / Ads" })
        assertTrue(scan.detectedTrackers.any { it.name == "Adjust SDK" })
    }

    @Test
    fun parseAppOpsOutput_parsesValidModesAndIgnoresHeader() {
        val sample = """
            Uid mode: COARSE_LOCATION: ignore
            FINE_LOCATION: deny; duration=+1m20s
            CAMERA: allow; time=+5m0s
            RUN_IN_BACKGROUND: ignore
        """.trimIndent()

        val parsed = AppManagerRepository.parseAppOpsOutput(sample)
        assertEquals(3, parsed.size)
        assertEquals("FINE_LOCATION", parsed[0].opName)
        assertEquals("deny", parsed[0].mode)
        assertEquals("CAMERA", parsed[1].opName)
        assertEquals("allow", parsed[1].mode)
        assertEquals("RUN_IN_BACKGROUND", parsed[2].opName)
        assertEquals("ignore", parsed[2].mode)
    }
}
