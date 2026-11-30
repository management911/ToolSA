package com.example.data

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.content.pm.Signature
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import rikka.shizuku.Shizuku
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Locale
import java.util.Properties
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class AppManagerRepository(private val context: Context) {

    private val pm: PackageManager = context.packageManager
    private val backupDir: File = File(context.filesDir, "app_backups").apply { mkdirs() }
    private val tempExternalApkDir: File = File(context.cacheDir, "external_apk_inspect").apply { mkdirs() }

    private val safeTokenRegex = Regex("^[a-zA-Z0-9._\\-$/:]+$")

    fun loadInstalledApps(): List<ManagedAppSummary> {
        val seenPackages = LinkedHashMap<String, PackageInfo>()

        try {
            val installed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledPackages(0)
            }
            for (pkg in installed) {
                seenPackages[pkg.packageName] = pkg
            }
        } catch (_: Exception) {
        }

        // Discover additional launcher apps via <queries> on Android 11+
        try {
            val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(launcherIntent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(launcherIntent, 0)
            }
            for (ri in resolved) {
                val pkgName = ri.activityInfo?.packageName ?: continue
                if (!seenPackages.containsKey(pkgName)) {
                    getPackageInfoCompat(pkgName, 0)?.let { seenPackages[pkgName] = it }
                }
            }
        } catch (_: Exception) {
        }

        // Also query via privileged shell (Shizuku/Root) if available so disabled/system apps appear
        try {
            val pmListRes = runPrivilegedShell("pm list packages -u", "")
            if (pmListRes.success && pmListRes.commandOutput.isNotBlank()) {
                for (line in pmListRes.commandOutput.lines()) {
                    val trimmed = line.trim()
                    if (trimmed.startsWith("package:")) {
                        val pkgName = trimmed.removePrefix("package:").trim()
                        if (pkgName.isNotEmpty() && !seenPackages.containsKey(pkgName)) {
                            val pkgFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                                PackageManager.MATCH_UNINSTALLED_PACKAGES or PackageManager.MATCH_DISABLED_COMPONENTS
                            } else {
                                0
                            }
                            getPackageInfoCompat(pkgName, pkgFlags)?.let { seenPackages[pkgName] = it }
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }

        return seenPackages.values
            .mapNotNull { toManagedAppSummary(it) }
            .sortedBy { it.appName.lowercase(Locale.US) }
    }

    fun inspectPackage(packageName: String): AppDetailInspection? {
        val flags = baseInspectionFlags()
        val pkgInfo = getPackageInfoCompat(packageName, flags)
            ?: getPackageInfoSafelySplit(packageName)
            ?: return null
        val summary = toManagedAppSummary(pkgInfo) ?: return null
        return buildInspectionFromPackageInfo(pkgInfo, summary)
    }

    private fun getPackageInfoSafelySplit(packageName: String): PackageInfo? {
        val base = getPackageInfoCompat(
            packageName,
            PackageManager.GET_PERMISSIONS or PackageManager.GET_CONFIGURATIONS or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES
                else @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
        ) ?: return null

        base.activities = getPackageInfoCompat(packageName, PackageManager.GET_ACTIVITIES)?.activities
        base.services = getPackageInfoCompat(packageName, PackageManager.GET_SERVICES)?.services
        base.receivers = getPackageInfoCompat(packageName, PackageManager.GET_RECEIVERS)?.receivers
        base.providers = getPackageInfoCompat(packageName, PackageManager.GET_PROVIDERS)?.providers
        return base
    }

    fun inspectExternalApk(uri: Uri, displayName: String): AppDetailInspection? {
        val safeName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "inspect.apk" }
        val tempFile = File(tempExternalApkDir, safeName)
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(tempFile).use { out -> input.copyTo(out) }
        } ?: return null

        val flags = baseInspectionFlags()
        val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(tempFile.absolutePath, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(tempFile.absolutePath, flags)
        } ?: return null

        pkgInfo.applicationInfo?.let { appInfo ->
            appInfo.sourceDir = tempFile.absolutePath
            appInfo.publicSourceDir = tempFile.absolutePath
        }

        val label = pkgInfo.applicationInfo?.loadLabel(pm)?.toString()?.takeIf { it.isNotBlank() }
            ?: displayName.substringBeforeLast('.')
        val versionCodeCompat = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkgInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            pkgInfo.versionCode.toLong()
        }

        val summary = ManagedAppSummary(
            packageName = pkgInfo.packageName ?: safeName,
            appName = label,
            versionName = pkgInfo.versionName ?: "?",
            versionCode = versionCodeCompat,
            isSystemApp = false,
            isUpdatedSystemApp = false,
            isEnabled = true,
            isSplitApk = false,
            splitNames = emptyList(),
            splitPaths = emptyList(),
            apkSizeBytes = tempFile.length(),
            firstInstallTime = tempFile.lastModified(),
            lastUpdateTime = tempFile.lastModified(),
            targetSdk = pkgInfo.applicationInfo?.targetSdkVersion ?: 0,
            minSdk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                pkgInfo.applicationInfo?.minSdkVersion ?: 0
            } else 0,
            uid = -1,
            sourceDir = tempFile.absolutePath,
            dataDir = "",
            installerPackage = "External APK",
            hasLauncher = false,
            isExternalArchive = true
        )

        return buildInspectionFromPackageInfo(pkgInfo, summary)
    }

    fun loadAppIconBitmap(packageName: String, sourceDir: String? = null, sizePx: Int = 96): Bitmap? {
        return try {
            val drawable: Drawable = if (!sourceDir.isNullOrBlank() && sourceDir.contains("external_apk_inspect")) {
                val flags = 0
                val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageArchiveInfo(sourceDir, PackageManager.PackageInfoFlags.of(flags.toLong()))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageArchiveInfo(sourceDir, flags)
                }
                info?.applicationInfo?.apply {
                    this.sourceDir = sourceDir
                    this.publicSourceDir = sourceDir
                }?.loadIcon(pm) ?: pm.defaultActivityIcon
            } else {
                pm.getApplicationIcon(packageName)
            }
            drawableToBitmap(drawable, sizePx)
        } catch (_: Exception) {
            null
        }
    }

    fun launchApp(packageName: String): AppActionResult {
        val intent = pm.getLaunchIntentForPackage(packageName)
            ?: return AppActionResult(false, "هذا التطبيق لا يحتوي على نشاط تشغيل رئيسي.")
        return try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            AppActionResult(true, "تم فتح التطبيق: $packageName")
        } catch (e: Exception) {
            AppActionResult(false, "تعذر فتح التطبيق: ${e.localizedMessage}")
        }
    }

    fun openSystemAppSettings(packageName: String): AppActionResult {
        return try {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", packageName, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            AppActionResult(true, "تم فتح إعدادات التطبيق في النظام.")
        } catch (e: Exception) {
            AppActionResult(false, "تعذر فتح إعدادات التطبيق: ${e.localizedMessage}")
        }
    }

    fun requestUninstallApp(packageName: String): AppActionResult {
        return try {
            val intent = Intent(Intent.ACTION_DELETE).apply {
                data = Uri.fromParts("package", packageName, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            AppActionResult(true, "تم إرسال طلب إلغاء التثبيت للنظام.")
        } catch (e: Exception) {
            AppActionResult(false, "تعذر بدء إلغاء التثبيت: ${e.localizedMessage}")
        }
    }

    fun backupAppApk(summary: ManagedAppSummary): ApkBackupEntry? {
        val baseApk = File(summary.sourceDir)
        if (!baseApk.exists() || !baseApk.canRead()) return null

        val safePkg = summary.packageName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val safeVer = summary.versionName.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "v${summary.versionCode}" }
        val isSplit = summary.splitPaths.isNotEmpty()
        val ext = if (isSplit) "apks" else "apk"
        val outFile = File(backupDir, "${safePkg}_${safeVer}.$ext")

        if (isSplit) {
            ZipOutputStream(FileOutputStream(outFile)).use { zos ->
                zos.putNextEntry(ZipEntry("base.apk"))
                FileInputStream(baseApk).use { it.copyTo(zos) }
                zos.closeEntry()

                summary.splitPaths.forEachIndexed { idx, splitPath ->
                    val splitFile = File(splitPath)
                    if (splitFile.exists() && splitFile.canRead()) {
                        val splitName = splitFile.name.ifBlank { "split_$idx.apk" }
                        zos.putNextEntry(ZipEntry(splitName))
                        FileInputStream(splitFile).use { it.copyTo(zos) }
                        zos.closeEntry()
                    }
                }
            }
        } else {
            FileInputStream(baseApk).use { input ->
                FileOutputStream(outFile).use { output ->
                    input.copyTo(output)
                }
            }
        }

        val sha = BinaryIntegrityVerifier.computeSha256(outFile) ?: ""
        val entry = ApkBackupEntry(
            fileName = outFile.name,
            packageName = summary.packageName,
            versionName = summary.versionName,
            filePath = outFile.absolutePath,
            sizeBytes = outFile.length(),
            createdAt = System.currentTimeMillis(),
            isSplitBundle = isSplit,
            sha256 = sha
        )
        writeBackupMetadata(entry)
        return entry
    }

    fun listBackups(): List<ApkBackupEntry> {
        val files = backupDir.listFiles { file ->
            file.isFile && (file.name.endsWith(".apk", true) || file.name.endsWith(".apks", true))
        } ?: return emptyList()

        return files.map { file ->
            val props = readBackupMetadata(file)
            ApkBackupEntry(
                fileName = file.name,
                packageName = props?.getProperty("packageName") ?: file.nameWithoutExtension,
                versionName = props?.getProperty("versionName") ?: "?",
                filePath = file.absolutePath,
                sizeBytes = file.length(),
                createdAt = props?.getProperty("createdAt")?.toLongOrNull() ?: file.lastModified(),
                isSplitBundle = file.name.endsWith(".apks", true),
                sha256 = props?.getProperty("sha256") ?: (BinaryIntegrityVerifier.computeSha256(file) ?: "")
            )
        }.sortedByDescending { it.createdAt }
    }

    fun deleteBackup(entry: ApkBackupEntry): Boolean {
        val file = File(entry.filePath)
        val meta = File("${entry.filePath}.meta")
        if (meta.exists()) meta.delete()
        return !file.exists() || file.delete()
    }

    fun shareBackupFile(entry: ApkBackupEntry): AppActionResult {
        val file = File(entry.filePath)
        if (!file.exists()) return AppActionResult(false, "ملف النسخة الاحتياطية غير موجود.")
        return try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val mime = if (entry.isSplitBundle) "application/zip" else "application/vnd.android.package-archive"
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, "مشاركة ${entry.fileName}").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            AppActionResult(true, "جاري مشاركة ${entry.fileName}")
        } catch (e: Exception) {
            AppActionResult(false, "فشل مشاركة الملف: ${e.localizedMessage}")
        }
    }

    fun installBackupApk(entry: ApkBackupEntry): AppActionResult {
        val file = File(entry.filePath)
        if (!file.exists()) return AppActionResult(false, "ملف النسخة الاحتياطية غير موجود.")

        if (!entry.isSplitBundle) {
            val shellRes = runPrivilegedShell("pm install -r '${file.absolutePath}'", "تم تثبيت التطبيق بنجاح: ${entry.packageName}")
            if (shellRes.success) return shellRes

            return try {
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(intent)
                AppActionResult(true, "تم فتح مثبت الحزم للنظام لمتابعة التثبيت.")
            } catch (e: Exception) {
                AppActionResult(false, "تعذر بدء التثبيت: ${e.localizedMessage}")
            }
        } else {
            // Split APKS bundle install via pm install-create/write/commit when Shizuku/Root is active
            val tempUnpack = File(tempExternalApkDir, "install_split_${System.currentTimeMillis()}").apply { mkdirs() }
            return try {
                val apkFiles = mutableListOf<File>()
                java.util.zip.ZipFile(file).use { zip ->
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val ze = entries.nextElement()
                        if (!ze.isDirectory && ze.name.endsWith(".apk", true)) {
                            val outApk = File(tempUnpack, File(ze.name).name)
                            zip.getInputStream(ze).use { inp -> FileOutputStream(outApk).use { out -> inp.copyTo(out) } }
                            apkFiles.add(outApk)
                        }
                    }
                }
                if (apkFiles.isEmpty()) return AppActionResult(false, "حزمة APKS لا تحتوي على ملفات APK صالحة.")
                val totalSize = apkFiles.sumOf { it.length() }
                val createCmd = buildString {
                    append("SID=$(pm install-create -S $totalSize | sed -n 's/.*\\[\\([0-9]*\\)\\].*/\\1/p'); ")
                    append("if [ -z \"\$SID\" ]; then exit 1; fi; ")
                    apkFiles.forEachIndexed { idx, f ->
                        append("pm install-write -S ${f.length()} \"\$SID\" split_$idx.apk '${f.absolutePath}' || exit 1; ")
                    }
                    append("pm install-commit \"\$SID\"")
                }
                runPrivilegedShell(createCmd, "تم تثبيت حزمة Split APKS بنجاح: ${entry.packageName}")
            } finally {
                tempUnpack.deleteRecursively()
            }
        }
    }

    fun launchComponentActivity(packageName: String, activityClass: String): AppActionResult {
        if (!isSafeToken(packageName) || !isSafeToken(activityClass)) {
            return AppActionResult(false, "معرف النشاط غير صالح.")
        }
        return try {
            val intent = Intent().apply {
                component = ComponentName(packageName, activityClass)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            AppActionResult(true, "تم تشغيل النشاط: ${activityClass.substringAfterLast('.')}")
        } catch (_: Exception) {
            runPrivilegedShell("am start -n '$packageName/$activityClass'", "تم تشغيل النشاط عبر الشيل: ${activityClass.substringAfterLast('.')}")
        }
    }

    fun loadRunningProcesses(): List<RunningProcessEntry> {
        val shellRes = runPrivilegedShell("ps -A -o PID,USER,RSS,NAME", "")
        val fallbackRes = if (!shellRes.success || shellRes.commandOutput.isBlank()) {
            runUnprivilegedShell("ps -o PID,USER,RSS,NAME")
        } else shellRes

        if (fallbackRes.commandOutput.isNotBlank()) {
            val parsed = parsePsProcesses(fallbackRes.commandOutput)
            if (parsed.isNotEmpty()) return parsed
        }

        return try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            am?.runningAppProcesses?.map { proc ->
                RunningProcessEntry(
                    pid = proc.pid,
                    user = "uid:${proc.uid}",
                    processName = proc.processName,
                    memoryKb = 0L,
                    packageNameHint = proc.pkgList?.firstOrNull() ?: proc.processName.substringBefore(':')
                )
            } ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun scanUserAppsForTrackers(apps: List<ManagedAppSummary>): List<GlobalTrackerScanItem> {
        val targets = apps.filter { !it.isSystemApp || it.isUpdatedSystemApp }
        val results = mutableListOf<GlobalTrackerScanItem>()
        for (app in targets) {
            val paths = buildList {
                if (app.sourceDir.isNotBlank()) add(app.sourceDir)
                addAll(app.splitPaths)
            }
            val scan = TrackerDatabase.scanApkArchives(paths, maxDexBytesPerEntry = 6L * 1024L * 1024L)
            if (scan.detectedTrackers.isNotEmpty()) {
                results.add(
                    GlobalTrackerScanItem(
                        packageName = app.packageName,
                        appName = app.appName,
                        trackersCount = scan.detectedTrackers.size,
                        highRiskCount = scan.detectedTrackers.count { it.riskLevel == "High" },
                        trackerNames = scan.detectedTrackers.map { it.name }
                    )
                )
            }
        }
        return results.sortedWith(compareByDescending<GlobalTrackerScanItem> { it.trackersCount }.thenBy { it.appName.lowercase(Locale.US) })
    }

    fun exportPackageRulesSummary(detail: AppDetailInspection): String {
        val pkg = detail.summary.packageName
        val disabledComps = (detail.activities + detail.services + detail.receivers + detail.providers)
            .filter { !it.isEnabled }
        val deniedPerms = detail.permissions.filter { it.isRuntime && !it.isGranted }
        val restrictedOps = detail.appOps.filter { it.mode == "ignore" || it.mode == "deny" }

        return buildString {
            appendLine("# AppManager Rules Export for $pkg")
            appendLine("package=$pkg")
            appendLine("version=${detail.summary.versionName} (${detail.summary.versionCode})")
            appendLine()
            appendLine("[disabled_components]")
            if (disabledComps.isEmpty()) appendLine("# none")
            disabledComps.forEach { appendLine("${it.type.name}: ${it.name}") }
            appendLine()
            appendLine("[denied_runtime_permissions]")
            if (deniedPerms.isEmpty()) appendLine("# none")
            deniedPerms.forEach { appendLine(it.name) }
            appendLine()
            appendLine("[restricted_app_ops]")
            if (restrictedOps.isEmpty()) appendLine("# none")
            restrictedOps.forEach { appendLine("${it.opName}=${it.mode}") }
        }
    }

    fun forceStopApp(packageName: String): AppActionResult {
        if (!isSafeToken(packageName)) return AppActionResult(false, "اسم حزمة غير صالح.")
        return runPrivilegedShell("am force-stop '$packageName'", "تم إيقاف التطبيق إجبارياً: $packageName")
    }

    fun setAppEnabled(packageName: String, enabled: Boolean): AppActionResult {
        if (!isSafeToken(packageName)) return AppActionResult(false, "اسم حزمة غير صالح.")
        val cmd = if (enabled) "pm enable '$packageName'" else "pm disable-user --user 0 '$packageName'"
        val okMsg = if (enabled) "تم تفعيل التطبيق: $packageName" else "تم تجميد/تعطيل التطبيق: $packageName"
        return runPrivilegedShell(cmd, okMsg)
    }

    fun clearAppData(packageName: String): AppActionResult {
        if (!isSafeToken(packageName)) return AppActionResult(false, "اسم حزمة غير صالح.")
        return runPrivilegedShell("pm clear '$packageName'", "تم مسح بيانات التطبيق: $packageName")
    }

    fun setComponentEnabled(packageName: String, componentClass: String, enabled: Boolean): AppActionResult {
        if (!isSafeToken(packageName) || !isSafeToken(componentClass)) {
            return AppActionResult(false, "معرف مكون غير صالح.")
        }
        val action = if (enabled) "enable" else "disable"
        val component = "$packageName/$componentClass"
        return runPrivilegedShell(
            "pm $action '$component'",
            if (enabled) "تم تفعيل المكون: ${componentClass.substringAfterLast('.')}"
            else "تم تعطيل المكون: ${componentClass.substringAfterLast('.')}"
        )
    }

    fun setRuntimePermission(packageName: String, permissionName: String, grant: Boolean): AppActionResult {
        if (!isSafeToken(packageName) || !isSafeToken(permissionName)) {
            return AppActionResult(false, "اسم صلاحية غير صالح.")
        }
        val cmd = if (grant) "pm grant '$packageName' '$permissionName'" else "pm revoke '$packageName' '$permissionName'"
        val okMsg = if (grant) "تم منح الصلاحية" else "تم سحب الصلاحية"
        return runPrivilegedShell(cmd, okMsg)
    }

    fun setAppOpMode(packageName: String, opName: String, mode: String): AppActionResult {
        if (!isSafeToken(packageName) || !isSafeToken(opName) || mode !in setOf("allow", "ignore", "deny", "default")) {
            return AppActionResult(false, "معاملات AppOps غير صالحة.")
        }
        return runPrivilegedShell("cmd appops set '$packageName' '$opName' $mode", "تم ضبط $opName -> $mode")
    }

    fun fetchAppOps(packageName: String): List<AppOpEntry> {
        if (!isSafeToken(packageName)) return emptyList()
        val result = runPrivilegedShell("cmd appops get '$packageName'", "")
        if (!result.success || result.commandOutput.isBlank()) return emptyList()
        return parseAppOpsOutput(result.commandOutput)
    }

    private fun buildInspectionFromPackageInfo(
        pkgInfo: PackageInfo,
        summary: ManagedAppSummary
    ): AppDetailInspection {
        val pkgName = summary.packageName

        val activities = (pkgInfo.activities ?: emptyArray()).map { info ->
            val componentName = info.name
            val enabledState = safeGetComponentEnabled(pkgName, componentName, info.enabled)
            AppComponentEntry(
                name = componentName,
                shortName = componentName.substringAfterLast('.'),
                type = AppComponentType.ACTIVITY,
                isExported = info.exported,
                isEnabled = enabledState,
                permission = info.permission,
                processName = info.processName
            )
        }.sortedBy { it.shortName }

        val services = (pkgInfo.services ?: emptyArray()).map { info ->
            val componentName = info.name
            val enabledState = safeGetComponentEnabled(pkgName, componentName, info.enabled)
            AppComponentEntry(
                name = componentName,
                shortName = componentName.substringAfterLast('.'),
                type = AppComponentType.SERVICE,
                isExported = info.exported,
                isEnabled = enabledState,
                permission = info.permission,
                processName = info.processName
            )
        }.sortedBy { it.shortName }

        val receivers = (pkgInfo.receivers ?: emptyArray()).map { info ->
            val componentName = info.name
            val enabledState = safeGetComponentEnabled(pkgName, componentName, info.enabled)
            AppComponentEntry(
                name = componentName,
                shortName = componentName.substringAfterLast('.'),
                type = AppComponentType.RECEIVER,
                isExported = info.exported,
                isEnabled = enabledState,
                permission = info.permission,
                processName = info.processName
            )
        }.sortedBy { it.shortName }

        val providers = (pkgInfo.providers ?: emptyArray()).map { info ->
            val componentName = info.name
            val enabledState = safeGetComponentEnabled(pkgName, componentName, info.enabled)
            AppComponentEntry(
                name = componentName,
                shortName = componentName.substringAfterLast('.'),
                type = AppComponentType.PROVIDER,
                isExported = info.exported,
                isEnabled = enabledState,
                permission = info.readPermission ?: info.writePermission,
                processName = info.processName
            )
        }.sortedBy { it.shortName }

        val reqPerms = pkgInfo.requestedPermissions ?: emptyArray()
        val reqFlags = pkgInfo.requestedPermissionsFlags ?: IntArray(0)
        val permissions = reqPerms.mapIndexed { idx, permName ->
            val granted = if (summary.isExternalArchive) {
                false
            } else {
                (reqFlags.getOrNull(idx) ?: 0) and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0
            }
            val (levelStr, isRuntime) = resolvePermissionProtection(permName)
            AppPermissionEntry(
                name = permName,
                shortName = permName.substringAfterLast('.'),
                isGranted = granted,
                protectionLevel = levelStr,
                isRuntime = isRuntime
            )
        }.sortedBy { it.shortName }

        val certs = extractSigningCerts(pkgInfo)
        val allApkPaths = buildList {
            if (summary.sourceDir.isNotBlank()) add(summary.sourceDir)
            addAll(summary.splitPaths)
        }
        val apkSha256 = File(summary.sourceDir).takeIf { it.exists() && it.canRead() }
            ?.let { BinaryIntegrityVerifier.computeSha256(it) }

        val sharedLibs = (pkgInfo.applicationInfo?.sharedLibraryFiles ?: emptyArray()).toList()
        val features = (pkgInfo.reqFeatures ?: emptyArray()).mapNotNull { fi ->
            fi.name ?: fi.glEsVersion?.let { "OpenGL ES $it" }
        }.distinct().sorted()

        val scanResult = TrackerDatabase.scanApkArchives(allApkPaths)
        val appOps = if (summary.isExternalArchive) emptyList() else fetchAppOps(pkgName)
        val manifestXml = AndroidManifestDecoder.decodeFromApk(summary.sourceDir)

        return AppDetailInspection(
            summary = summary,
            activities = activities,
            services = services,
            receivers = receivers,
            providers = providers,
            permissions = permissions,
            appOps = appOps,
            signingCerts = certs,
            apkSha256 = apkSha256,
            sharedLibraries = sharedLibs,
            nativeLibraries = scanResult.nativeLibraries,
            requestedFeatures = features,
            detectedTrackers = scanResult.detectedTrackers,
            dexCount = scanResult.dexCount,
            decodedManifestXml = manifestXml,
            isScanningTrackers = false
        )
    }

    private fun safeGetComponentEnabled(packageName: String, className: String, manifestDefault: Boolean): Boolean {
        return try {
            val state = pm.getComponentEnabledSetting(android.content.ComponentName(packageName, className))
            when (state) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER,
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED -> false
                else -> manifestDefault
            }
        } catch (_: Exception) {
            manifestDefault
        }
    }

    private fun resolvePermissionProtection(permName: String): Pair<String, Boolean> {
        return try {
            val info = pm.getPermissionInfo(permName, 0)
            val base = info.protectionLevel and PermissionInfo.PROTECTION_MASK_BASE
            val isRuntime = base == PermissionInfo.PROTECTION_DANGEROUS
            val label = when (base) {
                PermissionInfo.PROTECTION_DANGEROUS -> "Dangerous (Runtime)"
                PermissionInfo.PROTECTION_SIGNATURE -> "Signature"
                PermissionInfo.PROTECTION_SIGNATURE_OR_SYSTEM -> "Signature | System"
                PermissionInfo.PROTECTION_NORMAL -> "Normal"
                else -> "Other"
            }
            label to isRuntime
        } catch (_: Exception) {
            "Normal / Custom" to false
        }
    }

    private fun extractSigningCerts(pkgInfo: PackageInfo): List<AppSigningCertInfo> {
        val rawSignatures: Array<Signature> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = pkgInfo.signingInfo
            if (signingInfo != null) {
                if (signingInfo.hasMultipleSigners()) {
                    signingInfo.apkContentsSigners
                } else {
                    signingInfo.signingCertificateHistory ?: signingInfo.apkContentsSigners
                }
            } else {
                emptyArray()
            }
        } else {
            @Suppress("DEPRECATION")
            pkgInfo.signatures ?: emptyArray()
        }

        val cf = CertificateFactory.getInstance("X.509")
        return rawSignatures.mapNotNull { sig ->
            try {
                val certBytes = sig.toByteArray()
                val cert = cf.generateCertificate(ByteArrayInputStream(certBytes)) as? X509Certificate
                AppSigningCertInfo(
                    subject = cert?.subjectX500Principal?.name ?: "Unknown",
                    issuer = cert?.issuerX500Principal?.name ?: "Unknown",
                    serialNumber = cert?.serialNumber?.toString(16)?.uppercase(Locale.US) ?: "-",
                    sigAlgName = cert?.sigAlgName ?: "Unknown",
                    validFrom = cert?.notBefore?.time ?: 0L,
                    validUntil = cert?.notAfter?.time ?: 0L,
                    md5 = digestHex(certBytes, "MD5"),
                    sha1 = digestHex(certBytes, "SHA-1"),
                    sha256 = digestHex(certBytes, "SHA-256")
                )
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun digestHex(bytes: ByteArray, algorithm: String): String {
        val digest = MessageDigest.getInstance(algorithm).digest(bytes)
        return digest.joinToString(":") { String.format(Locale.US, "%02X", it.toInt() and 0xFF) }
    }

    private fun toManagedAppSummary(pkgInfo: PackageInfo): ManagedAppSummary? {
        val appInfo = pkgInfo.applicationInfo ?: return null
        val isSys = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
        val isUpdatedSys = (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
        val label = try {
            pm.getApplicationLabel(appInfo).toString().ifBlank { pkgInfo.packageName }
        } catch (_: Exception) {
            pkgInfo.packageName
        }

        val splitDirs = appInfo.splitSourceDirs?.toList() ?: emptyList()
        val splitNames = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            pkgInfo.splitNames?.toList() ?: emptyList()
        } else {
            emptyList()
        }

        var totalApkSize = File(appInfo.sourceDir).takeIf { it.exists() }?.length() ?: 0L
        for (sp in splitDirs) {
            totalApkSize += File(sp).takeIf { it.exists() }?.length() ?: 0L
        }

        val versionCodeCompat = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkgInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            pkgInfo.versionCode.toLong()
        }

        val installer = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                pm.getInstallSourceInfo(pkgInfo.packageName).installingPackageName
            } else {
                @Suppress("DEPRECATION")
                pm.getInstallerPackageName(pkgInfo.packageName)
            }
        } catch (_: Exception) {
            null
        }

        val hasLauncher = try {
            pm.getLaunchIntentForPackage(pkgInfo.packageName) != null
        } catch (_: Exception) {
            false
        }

        return ManagedAppSummary(
            packageName = pkgInfo.packageName,
            appName = label,
            versionName = pkgInfo.versionName ?: "1.0",
            versionCode = versionCodeCompat,
            isSystemApp = isSys,
            isUpdatedSystemApp = isUpdatedSys,
            isEnabled = appInfo.enabled,
            isSplitApk = splitDirs.isNotEmpty(),
            splitNames = splitNames,
            splitPaths = splitDirs,
            apkSizeBytes = totalApkSize,
            firstInstallTime = pkgInfo.firstInstallTime,
            lastUpdateTime = pkgInfo.lastUpdateTime,
            targetSdk = appInfo.targetSdkVersion,
            minSdk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) appInfo.minSdkVersion else 0,
            uid = appInfo.uid,
            sourceDir = appInfo.sourceDir ?: "",
            dataDir = appInfo.dataDir ?: "",
            installerPackage = installer,
            hasLauncher = hasLauncher
        )
    }

    private fun getPackageInfoCompat(packageName: String, flags: Int): PackageInfo? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, flags)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun baseInspectionFlags(): Int {
        var flags = PackageManager.GET_ACTIVITIES or
            PackageManager.GET_SERVICES or
            PackageManager.GET_RECEIVERS or
            PackageManager.GET_PROVIDERS or
            PackageManager.GET_PERMISSIONS or
            PackageManager.GET_CONFIGURATIONS or
            PackageManager.GET_SHARED_LIBRARY_FILES or
            PackageManager.GET_META_DATA

        flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            flags or PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            flags or PackageManager.GET_SIGNATURES
        }
        return flags
    }

    private fun isSafeToken(value: String): Boolean {
        return value.isNotBlank() && safeTokenRegex.matches(value)
    }

    private fun runPrivilegedShell(command: String, successMessage: String): AppActionResult {
        // 1. Prefer Shizuku if binder is alive and user granted API_V23 permission
        try {
            if (Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                val newProcMethod = Shizuku::class.java.getDeclaredMethod(
                    "newProcess",
                    Array<String>::class.java,
                    Array<String>::class.java,
                    String::class.java
                )
                newProcMethod.isAccessible = true
                val proc = newProcMethod.invoke(null, arrayOf("sh", "-c", command), null, null) as Process
                val out = proc.inputStream.bufferedReader().readText()
                val err = proc.errorStream.bufferedReader().readText()
                val exit = proc.waitFor()
                if (exit == 0) {
                    return AppActionResult(
                        success = true,
                        message = successMessage.ifBlank { "تم التنفيذ عبر Shizuku بنجاح" },
                        commandOutput = out
                    )
                } else {
                    val detail = err.ifBlank { out }.ifBlank { "Exit $exit" }
                    return AppActionResult(false, "تعذر التنفيذ عبر Shizuku: $detail", detail)
                }
            }
        } catch (_: Throwable) {
        }

        // 2. Fallback to authorized su shell if available
        return try {
            val suProc = Runtime.getRuntime().exec(arrayOf("su", "-c", command))
            val out = suProc.inputStream.bufferedReader().readText()
            val err = suProc.errorStream.bufferedReader().readText()
            val exit = suProc.waitFor()
            if (exit == 0) {
                AppActionResult(
                    success = true,
                    message = successMessage.ifBlank { "تم تنفيذ العملية بنجاح" },
                    commandOutput = out
                )
            } else {
                val detail = err.ifBlank { out }.ifBlank { "Exit $exit" }
                AppActionResult(
                    success = false,
                    message = "تتطلب هذه العملية تفعيل Shizuku أو صلاحية Root: $detail",
                    commandOutput = detail
                )
            }
        } catch (e: Exception) {
            AppActionResult(
                success = false,
                message = "يتطلب هذا الإجراء تفعيل Shizuku أو صلاحية Root: ${e.localizedMessage ?: "Permission denied"}"
            )
        }
    }

    private fun runUnprivilegedShell(command: String): AppActionResult {
        return try {
            val proc = Runtime.getRuntime().exec(arrayOf("sh", "-c", command))
            val out = proc.inputStream.bufferedReader().readText()
            val exit = proc.waitFor()
            AppActionResult(exit == 0, "", out)
        } catch (_: Exception) {
            AppActionResult(false, "", "")
        }
    }

    private fun parsePsProcesses(rawOutput: String): List<RunningProcessEntry> {
        val list = mutableListOf<RunningProcessEntry>()
        for (line in rawOutput.lines()) {
            val parts = line.trim().split(Regex("\\s+"))
            if (parts.size < 4) continue
            val pid = parts[0].toIntOrNull() ?: continue
            val user = parts[1]
            val rss = parts[2].toLongOrNull() ?: 0L
            val name = parts.drop(3).joinToString(" ")
            val pkgHint = name.substringBefore(':').trim()
            if (pkgHint.contains('.')) {
                list.add(
                    RunningProcessEntry(
                        pid = pid,
                        user = user,
                        processName = name,
                        memoryKb = rss,
                        packageNameHint = pkgHint
                    )
                )
            }
        }
        return list.sortedByDescending { it.memoryKb }
    }

    private fun writeBackupMetadata(entry: ApkBackupEntry) {
        val props = Properties().apply {
            setProperty("packageName", entry.packageName)
            setProperty("versionName", entry.versionName)
            setProperty("createdAt", entry.createdAt.toString())
            setProperty("sha256", entry.sha256)
        }
        FileOutputStream(File("${entry.filePath}.meta")).use { out ->
            props.store(out, "AppManager Backup Metadata")
        }
    }

    private fun readBackupMetadata(apkFile: File): Properties? {
        val meta = File("${apkFile.absolutePath}.meta")
        if (!meta.exists()) return null
        return try {
            Properties().apply {
                FileInputStream(meta).use { load(it) }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun drawableToBitmap(drawable: Drawable, sizePx: Int): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            return drawable.bitmap
        }
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bitmap
    }

    companion object {
        fun parseAppOpsOutput(rawOutput: String): List<AppOpEntry> {
            val entries = mutableListOf<AppOpEntry>()
            val lines = rawOutput.lines()
            for (line in lines) {
                val trimmed = line.trim()
                if (trimmed.isEmpty() || !trimmed.contains(':')) continue
                val opName = trimmed.substringBefore(':').trim()
                val rest = trimmed.substringAfter(':').trim()
                if (opName.equals("Uid mode", ignoreCase = true)) continue
                val modeToken = rest.substringBefore(';').substringBefore(' ').trim()
                if (modeToken.isNotEmpty() && opName.all { it.isLetterOrDigit() || it == '_' }) {
                    entries.add(AppOpEntry(opName = opName, mode = modeToken, details = rest))
                }
            }
            return entries
        }
    }
}
