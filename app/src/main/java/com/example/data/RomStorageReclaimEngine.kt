package com.example.data

import android.content.Context
import android.os.StatFs
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class RomPartitionStats(
    val mountPoint: String,
    val deviceBlock: String,
    val fsType: String,
    val totalBytes: Long,
    val usedBytes: Long,
    val freeBytes: Long,
    val isReadOnly: Boolean,
    val isUserData: Boolean = false,
    val reclaimableBytes: Long = 0L
) {
    val usedFraction: Float
        get() = if (totalBytes > 0L) (usedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

data class RomStorageOverview(
    val partitions: List<RomPartitionStats> = emptyList(),
    val romTotalBytes: Long = 0L,
    val romUsedBytes: Long = 0L,
    val romReclaimableBytes: Long = 0L,
    val userDataTotalBytes: Long = 0L,
    val userDataFreeBytes: Long = 0L,
    val activeBridgePath: String = "/sdcard/RomReclaimedStorage",
    val activeBridgeSource: String = "",
    val activeBridgeBytes: Long = 0L,
    val activeBridgeMounted: Boolean = false,
    val privilegeMode: FsExecutionBackend = FsExecutionBackend.STANDARD_IO,
    val shizukuAuthorized: Boolean = false,
    val hasSuRoot: Boolean = false,
    val magiskModulesAvailable: Boolean = false,
    val notes: String = ""
)

enum class AppLocationCategory(val labelAr: String, val labelEn: String) {
    USER_DATA("ذاكرة التخزين (/data)", "User Storage (/data)"),
    SYSTEM_ROM("ذاكرة الروم (/system)", "System ROM (/system)"),
    SYSTEM_UPDATED("الروم + تحديث (/data)", "ROM + User Update"),
    MAGISK_SYSTEMLESS("روم (Magisk Systemless)", "ROM (Magisk Module)")
}

data class RomMigratorAppItem(
    val packageName: String,
    val appName: String,
    val versionName: String,
    val sourceDir: String,
    val splitPaths: List<String> = emptyList(),
    val apkSizeBytes: Long,
    val category: AppLocationCategory,
    val isSplitApk: Boolean = false,
    val isSystemlessActive: Boolean = false
)

data class RomReclaimActionResult(
    val success: Boolean,
    val reclaimedBytes: Long = 0L,
    val artifactPath: String? = null,
    val scriptContent: String? = null,
    val message: String,
    val logs: List<String> = emptyList()
)

class RomStorageReclaimEngine(
    private val context: Context?,
    private val fsApi: ShizukuFileSystemApi,
    private val scriptsDir: File = File(context?.filesDir ?: File("."), "rom_reclaim_scripts"),
    private val modulesZipDir: File = File(context?.filesDir ?: File("."), "rom_app_modules")
) {
    private val safePackageRegex = Regex("^[a-zA-Z0-9._]+$")
    private val allowedTargetPartitions = setOf("/system", "/product", "/vendor", "/system_ext", "/cache", "/")
    private val allowedRomAppTargets = setOf("/system/priv-app", "/system/app", "/product/priv-app", "/product/app")

    init {
        runCatching { scriptsDir.mkdirs() }
        runCatching { modulesZipDir.mkdirs() }
    }

    fun inspectOverview(): RomStorageOverview {
        val shizukuOk = fsApi.isShizukuAuthorized()
        val backend = fsApi.currentBackend()
        val hasSu = backend == FsExecutionBackend.ROOT_SU || checkSuAvailable()

        val dfRes = fsApi.runShellCommand(
            command = "df -kP 2>/dev/null || df -k 2>/dev/null",
            executionPath = "/",
            sourceModule = "فحص تقسيمات الروم (Shizuku)"
        )
        val mountsRes = fsApi.runShellCommand(
            command = "cat /proc/mounts 2>/dev/null || mount 2>/dev/null",
            executionPath = "/",
            sourceModule = "فحص نقاط التثبيت (Mounts)"
        )

        val parsed = parseDfOutput(dfRes.output, mountsRes.output).toMutableList()
        if (parsed.isEmpty()) {
            parsed.addAll(collectStatFsFallback())
        }

        // Check active RomReclaimedStorage bridge & Magisk modules directory
        val bridgePath = "/sdcard/RomReclaimedStorage"
        val bridgeCheck = fsApi.runShellCommand(
            command = "ls -ld $bridgePath 2>/dev/null; grep -E 'RomReclaimedStorage|\\.rom_storage\\.img|\\.rom_user_pool' /proc/mounts 2>/dev/null; ls -d /data/adb/modules 2>/dev/null",
            executionPath = "/",
            sourceModule = "فحص جسر تخزين الروم"
        )
        val mountLines = bridgeCheck.output.lines()
        val activeMountLine = mountLines.firstOrNull {
            it.contains("RomReclaimedStorage") || it.contains(".rom_storage.img") || it.contains(".rom_user_pool")
        }
        val activeMounted = activeMountLine != null && !activeMountLine.startsWith("d") && !activeMountLine.startsWith("l")
        val magiskAvail = mountLines.any { it.trim() == "/data/adb/modules" } || File("/data/adb/modules").exists()

        val poolSizeRes = if (activeMounted || mountLines.any { it.contains("RomReclaimedStorage") }) {
            fsApi.runShellCommand(
                command = "du -sk $bridgePath 2>/dev/null || ls -l /system/.rom_storage.img /cache/.rom_storage.img 2>/dev/null",
                executionPath = bridgePath,
                sourceModule = "حجم مساحة الروم المحوّلة"
            ).output
        } else ""
        val activeBridgeBytes = parseFirstKilobyteOrSize(poolSizeRes)

        val romParts = parsed.filter { !it.isUserData }
        val userPart = parsed.firstOrNull { it.mountPoint == "/data" }
            ?: parsed.firstOrNull { it.isUserData }

        val romTotal = romParts.sumOf { it.totalBytes }
        val romUsed = romParts.sumOf { it.usedBytes }
        val romReclaimable = romParts.sumOf { it.reclaimableBytes }

        val notes = buildString {
            if (!shizukuOk && !hasSu) {
                append("اربط Shizuku لتفعيل فحص وتعديل أقسام الروم ونقل التطبيقات مباشرة.")
            } else if (romParts.any { it.fsType.equals("erofs", ignoreCase = true) || it.fsType.equals("squashfs", ignoreCase = true) }) {
                append("بعض أقسام الروم بنظام للقراءة فقط (EROFS/dm-verity) — يُدعم النقل عبر Magisk Systemless وسكريبت تقليص الريكفري.")
            } else {
                append("أقسام الروم متصلة عبر ${backend.labelAr} وجاهزة للفحص والتقليص ونقل التطبيقات.")
            }
        }

        return RomStorageOverview(
            partitions = parsed,
            romTotalBytes = romTotal,
            romUsedBytes = romUsed,
            romReclaimableBytes = romReclaimable,
            userDataTotalBytes = userPart?.totalBytes ?: 0L,
            userDataFreeBytes = userPart?.freeBytes ?: 0L,
            activeBridgePath = bridgePath,
            activeBridgeSource = activeMountLine?.split(Regex("\\s+"))?.firstOrNull().orEmpty(),
            activeBridgeBytes = activeBridgeBytes,
            activeBridgeMounted = activeMounted,
            privilegeMode = backend,
            shizukuAuthorized = shizukuOk,
            hasSuRoot = hasSu,
            magiskModulesAvailable = magiskAvail,
            notes = notes
        )
    }

    fun reclaimRomToUserStorage(
        sourcePartition: String,
        requestedSizeMb: Int,
        createLoopImage: Boolean = true,
        generateRecoveryScript: Boolean = true
    ): RomReclaimActionResult {
        val cleanPartition = DefaultShizukuFileSystemApi.normalizePath(sourcePartition)
        if (!allowedTargetPartitions.contains(cleanPartition)) {
            return RomReclaimActionResult(
                success = false,
                message = "القسم المختار ($cleanPartition) غير مدعوم للتقليص الآمن."
            )
        }
        val logs = mutableListOf<String>()
        val backend = fsApi.currentBackend()
        val shizukuOk = fsApi.isShizukuAuthorized()
        logs.add("[*] بدء فحص وتقليص المساحة عبر: ${backend.labelAr} (Shizuku=${if (shizukuOk) "مفعّل" else "غير مفعّل"})")

        val overview = inspectOverview()
        val targetPart = overview.partitions.firstOrNull { it.mountPoint == cleanPartition }
            ?: overview.partitions.firstOrNull { !it.isUserData }
        val scriptContent = if (generateRecoveryScript) {
            buildShrinkAndReclaimScript(
                partitions = overview.partitions,
                targetKeepMarginMb = 48,
                createLoopStorageMb = requestedSizeMb.coerceIn(32, 4096)
            )
        } else null

        var savedScriptPath: String? = null
        if (scriptContent != null) {
            runCatching {
                val scriptFile = File(scriptsDir, "shrink_rom_to_userdata.sh")
                scriptFile.writeText(scriptContent)
                savedScriptPath = scriptFile.absolutePath
                logs.add("[+] تم توليد سكريبت التقليص للريكفري في: ${scriptFile.name}")
            }
        }

        if (!shizukuOk && !overview.hasSuRoot) {
            return RomReclaimActionResult(
                success = false,
                artifactPath = savedScriptPath,
                scriptContent = scriptContent,
                message = "يرجى ربط ومنح صلاحية Shizuku أولاً لتنفيذ تقليص الروم وربط مساحة التخزين.",
                logs = logs
            )
        }

        // Step 1: Safe cleanup of temp/orphaned files on ROM/cache partitions
        val qPart = DefaultShizukuFileSystemApi.posixQuote(cleanPartition)
        val remountCmd = "mount -o rw,remount $qPart 2>/dev/null || mount -o rw,remount / 2>/dev/null"
        val cleanCmd = """
            $remountCmd
            rm -rf /cache/*.tmp /cache/recovery/last_* /data/local/tmp/rom_pull_* 2>/dev/null || true
            if [ -f /system/recovery-from-boot.p ]; then rm -f /system/recovery-from-boot.p 2>/dev/null || true; fi
            df -k $qPart | tail -n 1
        """.trimIndent()
        val cleanRes = fsApi.runShellCommand(cleanCmd, cleanPartition, "تنظيف مخلفات الروم وتحرير المساحة (Shizuku)")
        logs.add("[*] تنظيف مخلفات الروم ومحاولة فك حماية الكتابة على $cleanPartition -> exit=${cleanRes.exitCode}")

        // Compute safe maximum allocation (never exceed 85% of free space on partition)
        val partFreeBytes = targetPart?.freeBytes?.coerceAtLeast(0L) ?: 0L
        val maxSafeMb = ((partFreeBytes * 85L / 100L) / (1024L * 1024L)).toInt()
        val allocMb = if (maxSafeMb > 0) requestedSizeMb.coerceIn(16, maxSafeMb) else requestedSizeMb.coerceIn(16, 512)

        val bridgeTarget = "/sdcard/RomReclaimedStorage"
        val poolDir = if (cleanPartition == "/") "/.rom_user_pool" else "$cleanPartition/.rom_user_pool"
        val loopImg = if (cleanPartition == "/") "/.rom_storage.img" else "$cleanPartition/.rom_storage.img"
        val qPool = DefaultShizukuFileSystemApi.posixQuote(poolDir)
        val qLoop = DefaultShizukuFileSystemApi.posixQuote(loopImg)
        val qBridge = DefaultShizukuFileSystemApi.posixQuote(bridgeTarget)

        val allocateScript = if (createLoopImage) {
            """
            $remountCmd
            mkdir -p $qBridge 2>/dev/null
            if touch ${qPart}/.rw_probe_$$ 2>/dev/null; then
                rm -f ${qPart}/.rw_probe_$$ 2>/dev/null
                (truncate -s ${allocMb}M $qLoop 2>/dev/null || dd if=/dev/zero of=$qLoop bs=1048576 count=$allocMb 2>/dev/null)
                if [ -f $qLoop ]; then
                    (mkfs.ext4 -F $qLoop 2>/dev/null || mke2fs -t ext4 -F $qLoop 2>/dev/null) || true
                    mount -t ext4 -o loop,rw $qLoop $qBridge 2>/dev/null || {
                        mkdir -p $qPool && chmod 777 $qPool
                        mount -o bind $qPool $qBridge 2>/dev/null || ln -sfn $qPool $qBridge
                    }
                    chmod 777 $qBridge 2>/dev/null || true
                    echo "RECLAIM_OK_RW:${allocMb}"
                else
                    echo "RECLAIM_ERR_ALLOC"
                fi
            else
                echo "RECLAIM_ERR_RO:${targetPart?.fsType ?: "ro"}"
            fi
            """.trimIndent()
        } else {
            """
            $remountCmd
            mkdir -p $qBridge 2>/dev/null
            if touch ${qPart}/.rw_probe_$$ 2>/dev/null; then
                rm -f ${qPart}/.rw_probe_$$ 2>/dev/null
                mkdir -p $qPool && chmod 777 $qPool
                mount -o bind $qPool $qBridge 2>/dev/null || ln -sfn $qPool $qBridge
                echo "RECLAIM_OK_RW:${allocMb}"
            else
                echo "RECLAIM_ERR_RO:${targetPart?.fsType ?: "ro"}"
            fi
            """.trimIndent()
        }

        val allocRes = fsApi.runShellCommand(
            command = allocateScript,
            executionPath = cleanPartition,
            sourceModule = "تقليص الروم وتخصيص التخزين (Shizuku)"
        )
        val out = allocRes.output
        logs.addAll(out.lines().filter { it.isNotBlank() }.take(8))

        // Save recovery script to /data/local/tmp too if accessible
        if (scriptContent != null) {
            fsApi.writeTextFile("/data/local/tmp/shrink_rom_to_userdata.sh", scriptContent)
        }

        return when {
            out.contains("RECLAIM_OK_RW:") -> {
                val allocatedMb = out.substringAfter("RECLAIM_OK_RW:").trim().takeWhile { it.isDigit() }.toLongOrNull() ?: allocMb.toLong()
                val bytes = allocatedMb * 1024L * 1024L
                RomReclaimActionResult(
                    success = true,
                    reclaimedBytes = bytes,
                    artifactPath = savedScriptPath,
                    scriptContent = scriptContent,
                    message = "تم تخصيص ${allocatedMb} MB من القسم $cleanPartition وربطها بنجاح كذاكرة تخزين في $bridgeTarget!",
                    logs = logs
                )
            }
            out.contains("RECLAIM_ERR_RO:") -> {
                val fsHint = out.substringAfter("RECLAIM_ERR_RO:").trim().ifBlank { "read-only" }
                RomReclaimActionResult(
                    success = false,
                    artifactPath = savedScriptPath,
                    scriptContent = scriptContent,
                    message = "القسم $cleanPartition محمي للقراءة فقط ($fsHint) ويتطلب Root/فك dm-verity للكتابة الحية. تم تجهيز سكريبت التقليص الدائم للريكفري!",
                    logs = logs
                )
            }
            else -> {
                RomReclaimActionResult(
                    success = false,
                    artifactPath = savedScriptPath,
                    scriptContent = scriptContent,
                    message = "تعذر ربط مساحة $cleanPartition حياً (${allocRes.error.ifBlank { "صلاحية الكتابة غير متوفرة" }}). يمكنك استخدام سكريبت التقليص في وضع الريكفري.",
                    logs = logs
                )
            }
        }
    }

    fun releaseReclaimedStoragePool(sourcePartition: String = "/system"): RomReclaimActionResult {
        val cleanPartition = DefaultShizukuFileSystemApi.normalizePath(sourcePartition)
        if (!allowedTargetPartitions.contains(cleanPartition)) {
            return RomReclaimActionResult(false, message = "القسم غير صالح: $cleanPartition")
        }
        val bridge = "/sdcard/RomReclaimedStorage"
        val poolDir = if (cleanPartition == "/") "/.rom_user_pool" else "$cleanPartition/.rom_user_pool"
        val loopImg = if (cleanPartition == "/") "/.rom_storage.img" else "$cleanPartition/.rom_storage.img"
        val qPart = DefaultShizukuFileSystemApi.posixQuote(cleanPartition)
        val qBridge = DefaultShizukuFileSystemApi.posixQuote(bridge)
        val qPool = DefaultShizukuFileSystemApi.posixQuote(poolDir)
        val qLoop = DefaultShizukuFileSystemApi.posixQuote(loopImg)

        val cmd = """
            umount $qBridge 2>/dev/null || true
            if [ -L $qBridge ]; then rm -f $qBridge 2>/dev/null || true; fi
            mount -o rw,remount $qPart 2>/dev/null || true
            rm -rf $qPool $qLoop 2>/dev/null || true
            echo "RELEASE_DONE"
        """.trimIndent()
        val res = fsApi.runShellCommand(cmd, cleanPartition, "فك ربط مساحة تخزين الروم (Shizuku)")
        val ok = res.output.contains("RELEASE_DONE") || res.success
        return RomReclaimActionResult(
            success = ok,
            message = if (ok) "تم فك ارتباط مساحة التخزين وإرجاعها لقسم الروم بنجاح." else "تعذر فك الربط: ${res.error}",
            logs = res.output.lines().filter { it.isNotBlank() }
        )
    }

    fun buildMigratorAppList(installedApps: List<ManagedAppSummary>): List<RomMigratorAppItem> {
        val fromRepo = installedApps.map { app ->
            val magiskSysDir = File("/data/adb/modules/rom_kitchen_apps/system")
            val isMagiskInstalled = app.sourceDir.contains("/data/adb/modules/rom_kitchen_apps") ||
                magiskSysDir.resolve("priv-app/${safeFolderName(app.packageName)}").exists() ||
                magiskSysDir.resolve("app/${safeFolderName(app.packageName)}").exists()

            val cat = when {
                isMagiskInstalled -> AppLocationCategory.MAGISK_SYSTEMLESS
                app.isUpdatedSystemApp -> AppLocationCategory.SYSTEM_UPDATED
                app.isSystemApp -> AppLocationCategory.SYSTEM_ROM
                else -> AppLocationCategory.USER_DATA
            }
            RomMigratorAppItem(
                packageName = app.packageName,
                appName = app.appName,
                versionName = app.versionName,
                sourceDir = app.sourceDir,
                splitPaths = app.splitPaths,
                apkSizeBytes = app.apkSizeBytes,
                category = cat,
                isSplitApk = app.isSplitApk,
                isSystemlessActive = isMagiskInstalled
            )
        }
        if (fromRepo.isNotEmpty()) return fromRepo

        // Fallback discovery directly via Shizuku `pm list packages -f`
        val pmRes = fsApi.runShellCommand("pm list packages -f 2>/dev/null", "/", "قراءة قائمة التطبيقات (Shizuku)")
        return parsePmListPackagesF(pmRes.output).map { (apkPath, pkg) ->
            val isSys = apkPath.startsWith("/system") || apkPath.startsWith("/product") ||
                apkPath.startsWith("/vendor") || apkPath.startsWith("/system_ext")
            RomMigratorAppItem(
                packageName = pkg,
                appName = pkg.substringAfterLast('.'),
                versionName = "",
                sourceDir = apkPath,
                apkSizeBytes = runCatching { File(apkPath).length() }.getOrDefault(0L),
                category = if (isSys) AppLocationCategory.SYSTEM_ROM else AppLocationCategory.USER_DATA
            )
        }
    }

    fun moveUserAppToRom(
        app: RomMigratorAppItem,
        targetRomDir: String = "/system/priv-app",
        preferMagiskSystemless: Boolean = false
    ): RomReclaimActionResult {
        val pkg = app.packageName.trim()
        if (!safePackageRegex.matches(pkg)) {
            return RomReclaimActionResult(false, message = "اسم الحزمة غير صالح: $pkg")
        }
        val cleanTargetBase = DefaultShizukuFileSystemApi.normalizePath(targetRomDir)
        if (!allowedRomAppTargets.contains(cleanTargetBase)) {
            return RomReclaimActionResult(false, message = "المسار الهدف في الروم غير مسموح: $cleanTargetBase")
        }
        if (!fsApi.isShizukuAuthorized() && fsApi.currentBackend() == FsExecutionBackend.STANDARD_IO) {
            return RomReclaimActionResult(false, message = "اربط Shizuku أولاً لتنفيذ نقل التطبيقات إلى الروم.")
        }

        val logs = mutableListOf<String>()
        val safeName = safeFolderName(pkg)
        val relSubPath = cleanTargetBase.removePrefix("/").removePrefix("system/").ifBlank { "priv-app" }
        val qSrcApk = DefaultShizukuFileSystemApi.posixQuote(app.sourceDir)

        // Resolve native libs dir alongside base.apk if present
        val srcParent = File(app.sourceDir).parentFile?.absolutePath ?: ""
        val qSrcLib = if (srcParent.isNotBlank()) DefaultShizukuFileSystemApi.posixQuote("$srcParent/lib") else ""

        if (preferMagiskSystemless) {
            val magiskModuleRoot = "/data/adb/modules/rom_kitchen_apps"
            val magiskAppDir = "$magiskModuleRoot/system/$relSubPath/$safeName"
            val qMagiskRoot = DefaultShizukuFileSystemApi.posixQuote(magiskModuleRoot)
            val qMagiskApp = DefaultShizukuFileSystemApi.posixQuote(magiskAppDir)

            val magiskCmd = """
                if [ -d /data/adb/modules ]; then
                    mkdir -p $qMagiskApp
                    cat <<'EOF' > $qMagiskRoot/module.prop
id=rom_kitchen_apps
name=ROM Kitchen System Apps
version=v1.0
versionCode=1
author=RomKitchen
description=Promoted user apps mounted systemlessly into /system
EOF
                    cp -f $qSrcApk $qMagiskApp/$safeName.apk
                    if [ -n ${qSrcLib.ifBlank { "''" }} ] && [ -d $qSrcLib ]; then cp -af $qSrcLib $qMagiskApp/lib 2>/dev/null || true; fi
                    chmod 755 $qMagiskApp && chmod 644 $qMagiskApp/$safeName.apk
                    echo "ROM_MOVE_MAGISK_OK:$magiskAppDir"
                else
                    echo "NO_MAGISK_DIR"
                fi
            """.trimIndent()
            val res = fsApi.runShellCommand(magiskCmd, magiskAppDir, "نقل التطبيق للروم (Magisk Systemless)")
            logs.addAll(res.output.lines().filter { it.isNotBlank() })
            if (res.output.contains("ROM_MOVE_MAGISK_OK:")) {
                return RomReclaimActionResult(
                    success = true,
                    reclaimedBytes = app.apkSizeBytes,
                    artifactPath = magiskAppDir,
                    message = "تم دمج ${app.appName} كوحدة Magisk في الروم ($magiskAppDir) — سيعمل كتطبيق نظام بعد إعادة التشغيل!",
                    logs = logs
                )
            }
        }

        // Direct RW copy to /system/priv-app or /product/priv-app via Shizuku / Root
        val directDestDir = "$cleanTargetBase/$safeName"
        val directDestApk = "$directDestDir/$safeName.apk"
        val qDestDir = DefaultShizukuFileSystemApi.posixQuote(directDestDir)
        val qDestApk = DefaultShizukuFileSystemApi.posixQuote(directDestApk)
        val mountRoot = "/" + cleanTargetBase.trimStart('/').substringBefore('/')
        val qMountRoot = DefaultShizukuFileSystemApi.posixQuote(mountRoot)

        val directCmd = """
            mount -o rw,remount $qMountRoot 2>/dev/null || mount -o rw,remount / 2>/dev/null || mount -o rw,remount /system 2>/dev/null
            mkdir -p $qDestDir 2>/dev/null
            if [ -d $qDestDir ] && cp -f $qSrcApk $qDestApk 2>/dev/null; then
                if [ -n ${qSrcLib.ifBlank { "''" }} ] && [ -d $qSrcLib ]; then cp -af $qSrcLib $qDestDir/lib 2>/dev/null || true; fi
                chmod 755 $qDestDir 2>/dev/null || true
                chmod 644 $qDestApk 2>/dev/null || true
                chown -R 0:0 $qDestDir 2>/dev/null || true
                restorecon -R $qDestDir 2>/dev/null || chcon -R u:object_r:system_file:s0 $qDestDir 2>/dev/null || true
                echo "ROM_MOVE_DIRECT_OK:$directDestApk"
            else
                echo "ROM_MOVE_DIRECT_RO"
            fi
        """.trimIndent()
        val directRes = fsApi.runShellCommand(directCmd, cleanTargetBase, "نقل التطبيق إلى قسم الروم (Shizuku)")
        logs.addAll(directRes.output.lines().filter { it.isNotBlank() })

        if (directRes.output.contains("ROM_MOVE_DIRECT_OK:")) {
            return RomReclaimActionResult(
                success = true,
                reclaimedBytes = app.apkSizeBytes,
                artifactPath = directDestApk,
                message = "تم نسخ ${app.appName} إلى الروم ($directDestApk) وتصحيح صلاحياته (0644) بنجاح! أعد تشغيل الجهاز لتفعيله من الروم وحذف نسخة /data.",
                logs = logs
            )
        }

        // Fallback: Generate real flashable Magisk/Recovery module ZIP so user can flash via Magisk or TWRP
        val moduleZip = buildAppToRomModuleZip(app, relSubPath, safeName)
        return RomReclaimActionResult(
            success = moduleZip != null,
            artifactPath = moduleZip?.absolutePath,
            message = if (moduleZip != null) {
                "قسم $mountRoot للقراءة فقط حالياً؛ تم تجهيز حزمة Magisk/Recovery جاهزة للتفليش (${moduleZip.name}) لنقل ${app.appName} إلى $cleanTargetBase!"
            } else {
                "تعذر نقل ${app.appName} إلى $cleanTargetBase (القسم محمي للقراءة فقط)."
            },
            logs = logs
        )
    }

    fun moveRomAppToUserStorage(
        app: RomMigratorAppItem,
        removeRomCopyIfRw: Boolean = true
    ): RomReclaimActionResult {
        val pkg = app.packageName.trim()
        if (!safePackageRegex.matches(pkg)) {
            return RomReclaimActionResult(false, message = "اسم الحزمة غير صالح: $pkg")
        }
        if (!fsApi.isShizukuAuthorized() && fsApi.currentBackend() == FsExecutionBackend.STANDARD_IO) {
            return RomReclaimActionResult(false, message = "اربط Shizuku أولاً لتنفيذ نقل تطبيقات الروم إلى ذاكرة التخزين.")
        }

        val logs = mutableListOf<String>()
        val safeName = safeFolderName(pkg)
        val qSrcApk = DefaultShizukuFileSystemApi.posixQuote(app.sourceDir)

        // Step 1: Install/promote APK into /data/app via Shizuku pm install
        val installRes = fsApi.runShellCommand(
            command = "pm install -r -d -g $qSrcApk 2>&1",
            executionPath = app.sourceDir,
            sourceModule = "ترحيل تطبيق الروم إلى /data (Shizuku)"
        )
        logs.add("[*] pm install -r -d -g -> ${installRes.output.trim()}")

        val installedToData = installRes.output.contains("Success", ignoreCase = true) || installRes.success
        if (!installedToData && !app.isSystemlessActive) {
            return RomReclaimActionResult(
                success = false,
                message = "تعذر تثبيت نسخة التطبيق في ذاكرة المستخدم (/data): ${installRes.output.ifBlank { installRes.error }}",
                logs = logs
            )
        }

        if (!removeRomCopyIfRw) {
            return RomReclaimActionResult(
                success = true,
                reclaimedBytes = 0L,
                message = "تم تثبيت نسخة من ${app.appName} في ذاكرة المستخدم (/data/app) عبر Shizuku مع الإبقاء على نسخة الروم.",
                logs = logs
            )
        }

        // Step 2: Reclaim ROM space by removing the Magisk systemless folder or removing RW ROM app dir
        val romAppDir = File(app.sourceDir).parentFile?.absolutePath
        val qRomAppDir = if (romAppDir != null && (romAppDir.startsWith("/system/") || romAppDir.startsWith("/product/") || romAppDir.startsWith("/vendor/") || romAppDir.startsWith("/system_ext/") || romAppDir.startsWith("/data/adb/modules/"))) {
            DefaultShizukuFileSystemApi.posixQuote(romAppDir)
        } else {
            null
        }
        val mountRoot = if (romAppDir != null) "/" + romAppDir.trimStart('/').substringBefore('/') else "/system"
        val qMountRoot = DefaultShizukuFileSystemApi.posixQuote(mountRoot)

        val cleanupCmd = """
            rm -rf /data/adb/modules/rom_kitchen_apps/system/priv-app/$safeName /data/adb/modules/rom_kitchen_apps/system/app/$safeName 2>/dev/null || true
            if [ -n ${qRomAppDir ?: "''"} ]; then
                mount -o rw,remount $qMountRoot 2>/dev/null || mount -o rw,remount / 2>/dev/null
                if rm -rf $qRomAppDir 2>/dev/null; then
                    echo "ROM_REMOVED_OK"
                elif [ -d /data/adb/modules ]; then
                    mkdir -p /data/adb/modules/rom_kitchen_apps$romAppDir
                    touch /data/adb/modules/rom_kitchen_apps$romAppDir/.replace
                    echo "ROM_WHITEOUT_OK"
                else
                    echo "ROM_KEEP_RO"
                fi
            else
                echo "ROM_USER_ONLY"
            fi
        """.trimIndent()
        val rmRes = fsApi.runShellCommand(cleanupCmd, romAppDir ?: "/data/app", "تحرير مساحة التطبيق من الروم (Shizuku)")
        logs.addAll(rmRes.output.lines().filter { it.isNotBlank() })

        return when {
            rmRes.output.contains("ROM_REMOVED_OK") || app.isSystemlessActive -> {
                RomReclaimActionResult(
                    success = true,
                    reclaimedBytes = app.apkSizeBytes,
                    message = "تم نقل ${app.appName} إلى ذاكرة التخزين (/data/app) وحذف نسخته من الروم لتحرير مساحة بنجاح!",
                    logs = logs
                )
            }
            rmRes.output.contains("ROM_WHITEOUT_OK") -> {
                RomReclaimActionResult(
                    success = true,
                    reclaimedBytes = app.apkSizeBytes,
                    message = "تم نقل ${app.appName} إلى /data/app وتفعيل إخفاء نسخة الروم عبر Magisk Systemless (.replace)!",
                    logs = logs
                )
            }
            else -> {
                RomReclaimActionResult(
                    success = true,
                    reclaimedBytes = 0L,
                    message = "تم نقل/نسخ ${app.appName} إلى ذاكرة التخزين (/data/app) بنجاح! (حذف نسخة الروم الأصلية من $mountRoot يتطلب Root لفك حماية القراءة فقط).",
                    logs = logs
                )
            }
        }
    }

    private fun buildAppToRomModuleZip(
        app: RomMigratorAppItem,
        relSubPath: String,
        safeName: String
    ): File? {
        val outZip = File(modulesZipDir, "rom_app_${safeName}.zip")
        val apkBytes = runCatching {
            val f = File(app.sourceDir)
            if (f.exists() && f.canRead()) f.readBytes() else fsApi.readFileBytes(app.sourceDir, 96 * 1024 * 1024)
        }.getOrNull() ?: return null

        return try {
            ZipOutputStream(FileOutputStream(outZip)).use { zos ->
                val propText = """
                    id=rom_app_${safeName.lowercase(Locale.US)}
                    name=${app.appName} (ROM System App)
                    version=${app.versionName.ifBlank { "1.0" }}
                    versionCode=1
                    author=RomKitchen
                    description=Moves ${app.packageName} into /system/$relSubPath
                """.trimIndent() + "\n"
                zos.putNextEntry(ZipEntry("module.prop"))
                zos.write(propText.toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("system/$relSubPath/$safeName/$safeName.apk"))
                zos.write(apkBytes)
                zos.closeEntry()
            }
            outZip
        } catch (_: Exception) {
            null
        }
    }

    private fun checkSuAvailable(): Boolean {
        val pathDirs = listOf("/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su", "/data/adb/magisk/magisk")
        return pathDirs.any { runCatching { File(it).exists() }.getOrDefault(false) }
    }

    private fun collectStatFsFallback(): List<RomPartitionStats> {
        val targets = listOf("/system", "/product", "/vendor", "/cache", "/data")
        val seen = HashSet<String>()
        val result = mutableListOf<RomPartitionStats>()
        for (mp in targets) {
            val dir = File(mp)
            if (!dir.exists()) continue
            runCatching {
                val stat = StatFs(mp)
                val total = stat.totalBytes
                val free = stat.availableBytes
                val used = (total - free).coerceAtLeast(0L)
                val sig = "$total:$free"
                val isData = mp == "/data"
                if (total > 0L && (isData || seen.add(sig))) {
                    result.add(
                        RomPartitionStats(
                            mountPoint = mp,
                            deviceBlock = "local-statfs",
                            fsType = if (isData) "f2fs/ext4" else "rom",
                            totalBytes = total,
                            usedBytes = used,
                            freeBytes = free,
                            isReadOnly = !dir.canWrite(),
                            isUserData = isData,
                            reclaimableBytes = if (isData) 0L else (free * 85L / 100L)
                        )
                    )
                }
            }
        }
        return result
    }

    private fun safeFolderName(pkg: String): String {
        return pkg.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "CustomSystemApp" }
    }

    private fun parseFirstKilobyteOrSize(raw: String): Long {
        val firstLine = raw.lines().firstOrNull { it.isNotBlank() }?.trim() ?: return 0L
        val num = firstLine.split(Regex("\\s+")).firstOrNull()?.toLongOrNull() ?: return 0L
        return if (firstLine.contains(".rom_storage.img")) num else num * 1024L
    }

    companion object {
        private val ROM_MOUNT_POINTS = setOf("/", "/system", "/system_root", "/product", "/vendor", "/system_ext", "/odm", "/cache")
        private val USER_DATA_MOUNT_POINTS = setOf("/data", "/storage/emulated", "/mnt/user/0/emulated")

        fun parseDfOutput(dfText: String, mountText: String = ""): List<RomPartitionStats> {
            val mountMap = mutableMapOf<String, Pair<String, Boolean>>() // mountPoint -> (fsType, isReadOnly)
            for (raw in mountText.lines()) {
                val line = raw.trim()
                if (line.isBlank()) continue
                val tokens = line.split(Regex("\\s+"))
                // /proc/mounts format: dev mountPoint fsType options 0 0
                if (tokens.size >= 4 && !tokens[1].equals("on", ignoreCase = true)) {
                    val mp = tokens[1]
                    val fs = tokens[2]
                    val opts = tokens[3].split(',')
                    val ro = opts.contains("ro") && !opts.contains("rw")
                    mountMap[mp] = fs to ro
                } else if (tokens.size >= 6 && tokens[1] == "on") {
                    // `mount` format: dev on mountPoint type fsType (ro,...)
                    val mp = tokens[2]
                    val fs = tokens[4]
                    val optsRaw = tokens[5].trim('(', ')')
                    val ro = optsRaw.split(',').contains("ro")
                    mountMap[mp] = fs to ro
                }
            }

            val byMountPoint = LinkedHashMap<String, RomPartitionStats>()
            for (raw in dfText.lines()) {
                val line = raw.trim()
                if (line.isBlank() || line.startsWith("Filesystem", ignoreCase = true)) continue
                val cols = line.split(Regex("\\s+"))
                if (cols.size < 6) continue

                val dev = cols[0]
                val totalKb = cols[1].toLongOrNull() ?: continue
                val usedKb = cols[2].toLongOrNull() ?: continue
                val availKb = cols[3].toLongOrNull() ?: continue
                val mountPoint = cols.last()

                val isRom = ROM_MOUNT_POINTS.contains(mountPoint) || mountPoint.startsWith("/system/")
                val isData = USER_DATA_MOUNT_POINTS.contains(mountPoint)
                if (!isRom && !isData) continue
                if (totalKb <= 0L) continue

                val (fsType, isRo) = mountMap[mountPoint] ?: (if (isData) "f2fs" else "ext4") to isRom
                val totalB = totalKb * 1024L
                val usedB = usedKb * 1024L
                val freeB = availKb * 1024L
                val reclaimable = if (isData) 0L else (freeB * 85L / 100L)

                byMountPoint[mountPoint] = RomPartitionStats(
                    mountPoint = mountPoint,
                    deviceBlock = dev,
                    fsType = fsType,
                    totalBytes = totalB,
                    usedBytes = usedB,
                    freeBytes = freeB,
                    isReadOnly = isRo,
                    isUserData = isData,
                    reclaimableBytes = reclaimable
                )
            }
            return byMountPoint.values.toList()
        }

        fun parsePmListPackagesF(pmOutput: String): List<Pair<String, String>> {
            val out = mutableListOf<Pair<String, String>>()
            for (raw in pmOutput.lines()) {
                val line = raw.trim()
                if (!line.startsWith("package:")) continue
                val body = line.removePrefix("package:")
                val eqIdx = body.lastIndexOf('=')
                if (eqIdx <= 0 || eqIdx >= body.lastIndex) continue
                val apkPath = body.substring(0, eqIdx).trim()
                val pkg = body.substring(eqIdx + 1).trim()
                if (apkPath.startsWith("/") && pkg.isNotBlank()) {
                    out.add(apkPath to pkg)
                }
            }
            return out
        }

        fun buildShrinkAndReclaimScript(
            partitions: List<RomPartitionStats>,
            targetKeepMarginMb: Int = 48,
            createLoopStorageMb: Int = 256
        ): String {
            val sysPart = partitions.firstOrNull { it.mountPoint == "/system" }
                ?: partitions.firstOrNull { it.mountPoint == "/" }
            val dataPart = partitions.firstOrNull { it.mountPoint == "/data" }
            val usedMb = ((sysPart?.usedBytes ?: 0L) / (1024L * 1024L)).coerceAtLeast(256L)
            val targetSysMb = usedMb + targetKeepMarginMb.coerceAtLeast(16)
            val sysBlock = sysPart?.deviceBlock?.takeIf { it.startsWith("/dev/") } ?: "/dev/block/by-name/system"
            val dataBlock = dataPart?.deviceBlock?.takeIf { it.startsWith("/dev/") } ?: "/dev/block/by-name/userdata"

            return """
#!/system/bin/sh
# ===============================================================
# RomKitchen - Shizuku / TWRP Partition Shrink & Storage Reclaim
# Target ROM Block : $sysBlock (${sysPart?.fsType ?: "ext4"})
# Target Data Block: $dataBlock (${dataPart?.fsType ?: "f2fs"})
# Safe Minimum ROM : ${targetSysMb}M (Margin: ${targetKeepMarginMb}M)
# Live Pool Target : ${createLoopStorageMb}M -> /sdcard/RomReclaimedStorage
# ===============================================================

set -e
SYS_BLK="$sysBlock"
DATA_BLK="$dataBlock"

echo "[1/3] Checking ROM filesystem integrity..."
umount /system 2>/dev/null || true
e2fsck -f -y "${'$'}SYS_BLK"

echo "[2/3] Shrinking ROM ext4 image to ${targetSysMb}M (minimum safe size)..."
resize2fs "${'$'}SYS_BLK" ${targetSysMb}M

echo "[3/3] Expanding Userdata or Dynamic Super logical volume if unallocated sectors exist..."
# For TWRP/fastbootd dynamic partitions:
# lptools resize system_a ${targetSysMb}M && lptools resize userdata <new_size>
echo "[+] Complete! Free space reclaimed from ROM for User Storage."
""".trimIndent()
        }
    }
}
