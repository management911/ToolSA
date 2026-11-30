package com.example.data

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.Locale
import java.util.zip.ZipFile
import kotlin.math.min

/**
 * Curated Exodus/AppManager-style tracker signature database and read-only APK/DEX scanner.
 * Scans DEX class path strings and native library entries inside an APK without executing any code.
 */
object TrackerDatabase {

    val signatures: List<TrackerSignature> = listOf(
        TrackerSignature(
            name = "Google Firebase Analytics",
            category = "Analytics",
            website = "https://firebase.google.com",
            riskLevel = "Medium",
            codeSignatures = listOf("com/google/firebase/analytics/", "com/google/android/gms/measurement/")
        ),
        TrackerSignature(
            name = "Google Crashlytics",
            category = "Crash Reporting",
            website = "https://firebase.google.com/products/crashlytics",
            riskLevel = "Low",
            codeSignatures = listOf("com/google/firebase/crashlytics/", "com/crashlytics/android/")
        ),
        TrackerSignature(
            name = "Google AdMob / Ads",
            category = "Advertisement",
            website = "https://admob.google.com",
            riskLevel = "High",
            codeSignatures = listOf("com/google/android/gms/ads/", "com/google/ads/")
        ),
        TrackerSignature(
            name = "Facebook / Meta SDK",
            category = "Analytics & Ads",
            website = "https://developers.facebook.com",
            riskLevel = "High",
            codeSignatures = listOf("com/facebook/appevents/", "com/facebook/ads/", "com/facebook/FacebookSdk")
        ),
        TrackerSignature(
            name = "AppsFlyer",
            category = "Attribution & Tracking",
            website = "https://www.appsflyer.com",
            riskLevel = "High",
            codeSignatures = listOf("com/appsflyer/")
        ),
        TrackerSignature(
            name = "Adjust SDK",
            category = "Attribution & Tracking",
            website = "https://www.adjust.com",
            riskLevel = "High",
            codeSignatures = listOf("com/adjust/sdk/")
        ),
        TrackerSignature(
            name = "AppLovin MAX",
            category = "Advertisement",
            website = "https://www.applovin.com",
            riskLevel = "High",
            codeSignatures = listOf("com/applovin/")
        ),
        TrackerSignature(
            name = "Unity Ads",
            category = "Advertisement",
            website = "https://unity.com/products/unity-ads",
            riskLevel = "High",
            codeSignatures = listOf("com/unity3d/ads/", "com/unity3d/services/")
        ),
        TrackerSignature(
            name = "IronSource",
            category = "Advertisement",
            website = "https://www.is.com",
            riskLevel = "High",
            codeSignatures = listOf("com/ironsource/mediationsdk/")
        ),
        TrackerSignature(
            name = "Vungle / Liftoff",
            category = "Advertisement",
            website = "https://liftoff.io",
            riskLevel = "High",
            codeSignatures = listOf("com/vungle/warren/", "com/vungle/ads/")
        ),
        TrackerSignature(
            name = "ByteDance Pangle",
            category = "Advertisement",
            website = "https://www.pangleglobal.com",
            riskLevel = "High",
            codeSignatures = listOf("com/bytedance/sdk/openadsdk/")
        ),
        TrackerSignature(
            name = "InMobi",
            category = "Advertisement",
            website = "https://www.inmobi.com",
            riskLevel = "High",
            codeSignatures = listOf("com/inmobi/")
        ),
        TrackerSignature(
            name = "Sentry",
            category = "Crash Reporting",
            website = "https://sentry.io",
            riskLevel = "Low",
            codeSignatures = listOf("io/sentry/")
        ),
        TrackerSignature(
            name = "Bugsnag",
            category = "Crash Reporting",
            website = "https://www.bugsnag.com",
            riskLevel = "Low",
            codeSignatures = listOf("com/bugsnag/android/")
        ),
        TrackerSignature(
            name = "Mixpanel",
            category = "Analytics",
            website = "https://mixpanel.com",
            riskLevel = "Medium",
            codeSignatures = listOf("com/mixpanel/android/")
        ),
        TrackerSignature(
            name = "Amplitude",
            category = "Analytics",
            website = "https://amplitude.com",
            riskLevel = "Medium",
            codeSignatures = listOf("com/amplitude/api/", "com/amplitude/android/")
        ),
        TrackerSignature(
            name = "Flurry Analytics",
            category = "Analytics",
            website = "https://www.flurry.com",
            riskLevel = "Medium",
            codeSignatures = listOf("com/flurry/android/")
        ),
        TrackerSignature(
            name = "OneSignal",
            category = "Push & Profiling",
            website = "https://onesignal.com",
            riskLevel = "Medium",
            codeSignatures = listOf("com/onesignal/")
        ),
        TrackerSignature(
            name = "Branch.io",
            category = "Attribution & Deep Linking",
            website = "https://branch.io",
            riskLevel = "Medium",
            codeSignatures = listOf("io/branch/referral/")
        ),
        TrackerSignature(
            name = "Yandex AppMetrica",
            category = "Analytics & Location",
            website = "https://appmetrica.yandex.com",
            riskLevel = "High",
            codeSignatures = listOf("com/yandex/metrica/", "io/appmetrica/analytics/")
        ),
        TrackerSignature(
            name = "Braze (Appboy)",
            category = "Marketing & Profiling",
            website = "https://www.braze.com",
            riskLevel = "Medium",
            codeSignatures = listOf("com/braze/", "com/appboy/")
        ),
        TrackerSignature(
            name = "CleverTap",
            category = "Analytics & Profiling",
            website = "https://clevertap.com",
            riskLevel = "Medium",
            codeSignatures = listOf("com/clevertap/android/")
        ),
        TrackerSignature(
            name = "Huawei HMS Analytics",
            category = "Analytics",
            website = "https://developer.huawei.com",
            riskLevel = "Medium",
            codeSignatures = listOf("com/huawei/hms/analytics/")
        ),
        TrackerSignature(
            name = "Kochava",
            category = "Attribution & Tracking",
            website = "https://www.kochava.com",
            riskLevel = "High",
            codeSignatures = listOf("com/kochava/base/", "com/kochava/tracker/")
        ),
        TrackerSignature(
            name = "Mapbox Telemetry",
            category = "Location Telemetry",
            website = "https://www.mapbox.com",
            riskLevel = "Medium",
            codeSignatures = listOf("com/mapbox/android/telemetry/")
        )
    )

    fun scanApkArchives(apkPaths: List<String>, maxDexBytesPerEntry: Long = 16L * 1024L * 1024L): ApkScanResult {
        val matched = LinkedHashMap<String, TrackerMatch>()
        val nativeLibs = LinkedHashSet<String>()
        var dexCount = 0

        for (rawPath in apkPaths) {
            val file = File(rawPath)
            if (!file.exists() || !file.isFile || !file.canRead()) continue
            try {
                ZipFile(file).use { zip ->
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val entry = entries.nextElement()
                        val entryName = entry.name
                        if (entryName.startsWith("lib/") && entryName.endsWith(".so", ignoreCase = true)) {
                            nativeLibs.add(entryName)
                        } else if (entryName.matches(Regex("^classes[0-9]*\\.dex$"))) {
                            dexCount++
                            if (matched.size < signatures.size) {
                                zip.getInputStream(entry).use { stream ->
                                    scanStreamIntoMap(stream, matched, maxDexBytesPerEntry)
                                }
                            }
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }

        return ApkScanResult(
            detectedTrackers = matched.values.sortedBy { it.name.lowercase(Locale.US) },
            nativeLibraries = nativeLibs.sorted(),
            dexCount = dexCount
        )
    }

    fun scanRawBytesForTrackers(bytes: ByteArray): List<TrackerMatch> {
        val matched = LinkedHashMap<String, TrackerMatch>()
        val text = String(bytes, Charsets.ISO_8859_1)
        for (sig in signatures) {
            for (needle in sig.codeSignatures) {
                if (text.contains(needle)) {
                    matched[sig.name] = TrackerMatch(
                        name = sig.name,
                        category = sig.category,
                        matchedSignature = needle,
                        website = sig.website,
                        riskLevel = sig.riskLevel
                    )
                    break
                }
            }
        }
        return matched.values.sortedBy { it.name.lowercase(Locale.US) }
    }

    private fun scanStreamIntoMap(
        stream: InputStream,
        matched: MutableMap<String, TrackerMatch>,
        maxBytes: Long
    ) {
        val chunkSize = 128 * 1024
        val overlapSize = 128
        val buffer = ByteArray(chunkSize + overlapSize)
        var carry = 0
        var totalRead = 0L

        while (totalRead < maxBytes) {
            val toRead = min(chunkSize.toLong(), maxBytes - totalRead).toInt()
            val n = stream.read(buffer, carry, toRead)
            if (n <= 0) break
            val available = carry + n
            val chunkStr = String(buffer, 0, available, Charsets.ISO_8859_1)

            for (sig in signatures) {
                if (matched.containsKey(sig.name)) continue
                for (needle in sig.codeSignatures) {
                    if (chunkStr.contains(needle)) {
                        matched[sig.name] = TrackerMatch(
                            name = sig.name,
                            category = sig.category,
                            matchedSignature = needle,
                            website = sig.website,
                            riskLevel = sig.riskLevel
                        )
                        break
                    }
                }
            }

            if (matched.size == signatures.size) break
            totalRead += n

            if (available >= overlapSize) {
                System.arraycopy(buffer, available - overlapSize, buffer, 0, overlapSize)
                carry = overlapSize
            } else {
                carry = 0
            }
        }
    }
}
