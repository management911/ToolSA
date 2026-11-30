package com.example.data

enum class AppFilterMode {
    ALL,
    USER,
    SYSTEM,
    UPDATED_SYSTEM,
    DISABLED,
    SPLIT_APK
}

enum class AppSortMode {
    NAME,
    PACKAGE_NAME,
    UPDATE_TIME,
    INSTALL_TIME,
    APK_SIZE,
    TARGET_SDK
}

enum class AppComponentType {
    ACTIVITY,
    SERVICE,
    RECEIVER,
    PROVIDER
}

enum class AppDetailTab {
    OVERVIEW,
    COMPONENTS,
    PERMISSIONS,
    APP_OPS,
    TRACKERS,
    SIGNATURES,
    MANIFEST,
    LIBRARIES
}

data class ManagedAppSummary(
    val packageName: String,
    val appName: String,
    val versionName: String,
    val versionCode: Long,
    val isSystemApp: Boolean,
    val isUpdatedSystemApp: Boolean,
    val isEnabled: Boolean,
    val isSplitApk: Boolean,
    val splitNames: List<String>,
    val splitPaths: List<String>,
    val apkSizeBytes: Long,
    val firstInstallTime: Long,
    val lastUpdateTime: Long,
    val targetSdk: Int,
    val minSdk: Int,
    val uid: Int,
    val sourceDir: String,
    val dataDir: String,
    val installerPackage: String?,
    val hasLauncher: Boolean,
    val isExternalArchive: Boolean = false
)

data class AppComponentEntry(
    val name: String,
    val shortName: String,
    val type: AppComponentType,
    val isExported: Boolean,
    val isEnabled: Boolean,
    val permission: String?,
    val processName: String?
)

data class AppPermissionEntry(
    val name: String,
    val shortName: String,
    val isGranted: Boolean,
    val protectionLevel: String,
    val isRuntime: Boolean
)

data class AppOpEntry(
    val opName: String,
    val mode: String,
    val details: String
)

data class AppSigningCertInfo(
    val subject: String,
    val issuer: String,
    val serialNumber: String,
    val sigAlgName: String,
    val validFrom: Long,
    val validUntil: Long,
    val md5: String,
    val sha1: String,
    val sha256: String
)

data class TrackerSignature(
    val name: String,
    val category: String,
    val website: String,
    val riskLevel: String,
    val codeSignatures: List<String>
)

data class TrackerMatch(
    val name: String,
    val category: String,
    val matchedSignature: String,
    val website: String,
    val riskLevel: String
)

data class ApkScanResult(
    val detectedTrackers: List<TrackerMatch>,
    val nativeLibraries: List<String>,
    val dexCount: Int
)

data class AppDetailInspection(
    val summary: ManagedAppSummary,
    val activities: List<AppComponentEntry>,
    val services: List<AppComponentEntry>,
    val receivers: List<AppComponentEntry>,
    val providers: List<AppComponentEntry>,
    val permissions: List<AppPermissionEntry>,
    val appOps: List<AppOpEntry>,
    val signingCerts: List<AppSigningCertInfo>,
    val apkSha256: String?,
    val sharedLibraries: List<String>,
    val nativeLibraries: List<String>,
    val requestedFeatures: List<String>,
    val detectedTrackers: List<TrackerMatch>,
    val dexCount: Int,
    val decodedManifestXml: String = "",
    val isScanningTrackers: Boolean = false
)

data class RunningProcessEntry(
    val pid: Int,
    val user: String,
    val processName: String,
    val memoryKb: Long,
    val packageNameHint: String
)

data class GlobalTrackerScanItem(
    val packageName: String,
    val appName: String,
    val trackersCount: Int,
    val highRiskCount: Int,
    val trackerNames: List<String>
)

data class ApkBackupEntry(
    val fileName: String,
    val packageName: String,
    val versionName: String,
    val filePath: String,
    val sizeBytes: Long,
    val createdAt: Long,
    val isSplitBundle: Boolean,
    val sha256: String
)

data class AppActionResult(
    val success: Boolean,
    val message: String,
    val commandOutput: String = ""
)
