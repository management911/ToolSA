package com.example.data

import android.content.Context
import android.net.Uri
import android.util.Log
import java.io.*
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class RomManager(private val context: Context) {

    private val extractionDir = File(context.cacheDir, "extracted_rom")

    init {
        // Clear extraction directory on startup to save space
        clearCache()
    }

    fun clearCache() {
        if (extractionDir.exists()) {
            extractionDir.deleteRecursively()
        }
        extractionDir.mkdirs()
    }

    // Generate a default high-quality template ROM filesystem
    fun generateTemplateRom(): Pair<RomInfo, List<RomFile>> {
        clearCache()
        
        val files = mutableListOf<RomFile>()
        
        // Define default files to generate
        val templates = mapOf(
            "system/build.prop" to """
                # AOSP Build Properties
                ro.build.id=UQ1A.240505.001
                ro.build.display.id=AOSP-Vanilla-ROM-V14
                ro.build.version.incremental=1129384
                ro.build.version.sdk=34
                ro.build.version.preview_sdk=0
                ro.build.version.codename=REL
                ro.build.version.release=14
                ro.build.version.security_patch=2026-06-01
                ro.product.model=AOSP Emulator Pro
                ro.product.brand=Android
                ro.product.name=aosp_arm64
                ro.product.device=arm64
                ro.product.board=universal
                ro.product.cpu.abilist=arm64-v8a
                ro.build.type=userdebug
                ro.build.tags=release-keys
                ro.config.notification_sound=OnTheHunt.ogg
                ro.config.alarm_alert=Oxygen.ogg
            """.trimIndent(),
            
            "system/etc/init/hw/init.rc" to """
                # Default init.rc simulation
                on early-init
                    write /proc/sys/kernel/sysrq 0
                    restorecon /adb_keys
                
                on init
                    sysclktz 0
                    # Mix device-specific information into system entropy pool
                    copy /proc/cmdline /dev/urandom
                    copy /system/etc/prop.default /dev/urandom
                
                on boot
                    ifup lo
                    hostname localhost
                    domainname localdomain
            """.trimIndent(),
            
            "META-INF/com/google/android/updater-script" to """
                # ROM Installer Script
                ui_print("---------------------------------------");
                ui_print("       AOSP Vanilla Custom ROM v14     ");
                ui_print("             Chef: Smart ROM           ");
                ui_print("---------------------------------------");
                ui_print("Target: Android 14.0 (API 34)");
                ui_print("Mounting partitions...");
                mount("ext4", "EMMC", "/dev/block/bootdevice/by-name/system", "/system");
                ui_print("Extracting system files...");
                package_extract_dir("system", "/system");
                ui_print("Setting symlinks and permissions...");
                set_metadata_recursive("/system", "uid", 0, "gid", 0, "dmode", 0755, "fmode", 0644);
                set_metadata("/system/bin/sh", "uid", 0, "gid", 2000, "mode", 0755);
                ui_print("Unmounting partitions...");
                unmount("/system");
                ui_print("Installation finished successfully!");
            """.trimIndent(),
            
            "system/etc/permissions/privapp-permissions-platform.xml" to """
                <?xml version="1.0" encoding="utf-8"?>
                <permissions>
                    <privapp-permissions package="com.android.systemui">
                        <permission name="android.permission.STATUS_BAR_SERVICE"/>
                        <permission name="android.permission.MANAGE_USERS"/>
                        <permission name="android.permission.WRITE_SECURE_SETTINGS"/>
                    </privapp-permissions>
                </permissions>
            """.trimIndent(),
            
            "system/app/Calculator/Calculator.apk" to "MOCK_APK_BYTES_FOR_CALCULATOR_APP",
            "system/priv-app/SystemUI/SystemUI.apk" to "MOCK_APK_BYTES_FOR_SYSTEM_UI",
            "system/priv-app/Settings/Settings.apk" to "MOCK_APK_BYTES_FOR_SETTINGS_APP",
            "system/bin/sh" to "MOCK_BINARY_BYTES_FOR_SHELL_SH",
            "system/bin/toolbox" to "MOCK_BINARY_BYTES_FOR_TOOLBOX",
            "system/bin/app_process" to "MOCK_BINARY_BYTES_FOR_APP_PROCESS",
            "boot.img" to "MOCK_KERNEL_BOOT_IMAGE_DATA_BYTES",
            "vendor/build.prop" to "ro.vendor.build.security_patch=2026-06-01\nro.vendor.product.cpu.abilist=arm64-v8a"
        )

        // Create these files in cache extraction dir and build RomFile instances
        for ((relPath, data) in templates) {
            val fileOnDisk = File(extractionDir, relPath)
            fileOnDisk.parentFile?.mkdirs()
            fileOnDisk.writeText(data)

            val isDir = false
            val size = fileOnDisk.length()
            val permissions = if (relPath.startsWith("system/bin/")) 755 else 644
            
            files.add(
                RomFile(
                    name = fileOnDisk.name,
                    path = relPath,
                    size = size,
                    isDirectory = isDir,
                    permissions = permissions,
                    owner = "root",
                    group = "root",
                    textContent = if (isTextFile(relPath)) data else null
                )
            )
        }

        // Also add simulated folder directory entries explicitly for the tree explorer!
        val dirs = listOf(
            "system", "system/app", "system/app/Calculator", "system/priv-app",
            "system/priv-app/SystemUI", "system/priv-app/Settings", "system/bin",
            "system/etc", "system/etc/permissions", "system/etc/init", "system/etc/init/hw",
            "vendor", "META-INF", "META-INF/com", "META-INF/com/google", "META-INF/com/google/android"
        )

        for (dirPath in dirs) {
            val dirOnDisk = File(extractionDir, dirPath)
            dirOnDisk.mkdirs()
            files.add(
                RomFile(
                    name = dirPath.substringAfterLast('/'),
                    path = dirPath,
                    size = 0L,
                    isDirectory = true,
                    permissions = 755,
                    owner = "root",
                    group = "root"
                )
            )
        }

        // Sort files so folders come first, alphabetically
        files.sortBy { it.path }

        val info = RomInfo(
            name = "روم AOSP افتراضي",
            androidVersion = "14.0",
            apiLevel = 34,
            securityPatch = "2026-06-01",
            buildType = "userdebug",
            isRooted = false,
            totalFilesCount = files.size,
            sizeBytes = files.sumOf { it.size }
        )

        return Pair(info, files)
    }

    private fun isTextFile(path: String): Boolean {
        val ext = path.substringAfterLast('.', "").lowercase()
        return ext in setOf("prop", "rc", "xml", "txt", "sh", "cfg", "script", "json") || 
               path.endsWith("updater-script") || 
               path.endsWith("update-binary")
    }

    // Load actual ZIP ROM from InputStream
    fun loadRomFromZip(inputStream: InputStream, displayName: String): Pair<RomInfo, List<RomFile>> {
        clearCache()
        val files = mutableListOf<RomFile>()
        val zipIn = ZipInputStream(inputStream)
        var entry: ZipEntry? = zipIn.nextEntry

        var totalSize = 0L

        while (entry != null) {
            val relPath = entry.name
            // Normalize path to remove trailing slashes for directory matching
            val cleanPath = if (relPath.endsWith("/")) relPath.substring(0, relPath.length - 1) else relPath
            
            if (cleanPath.isNotEmpty()) {
                val fileOnDisk = File(extractionDir, cleanPath)
                if (entry.isDirectory) {
                    fileOnDisk.mkdirs()
                    files.add(
                        RomFile(
                            name = cleanPath.substringAfterLast('/'),
                            path = cleanPath,
                            size = 0L,
                            isDirectory = true,
                            permissions = 755
                        )
                    )
                } else {
                    fileOnDisk.parentFile?.mkdirs()
                    
                    // Standard buffer-based reading and caching to disk
                    val outStream = FileOutputStream(fileOnDisk)
                    val buffer = ByteArray(4096)
                    var len: Int
                    var sizeCounter = 0L
                    while (zipIn.read(buffer).also { len = it } > 0) {
                        outStream.write(buffer, 0, len)
                        sizeCounter += len
                    }
                    outStream.close()
                    totalSize += sizeCounter

                    val isText = isTextFile(cleanPath)
                    val textContent = if (isText) {
                        try {
                            fileOnDisk.readText()
                        } catch (e: Exception) {
                            null
                        }
                    } else {
                        null
                    }

                    // Guessing reasonable default permissions based on standard path
                    val defaultPerm = if (cleanPath.startsWith("system/bin/") || cleanPath.startsWith("system/xbin/")) 755 else 644

                    files.add(
                        RomFile(
                            name = cleanPath.substringAfterLast('/'),
                            path = cleanPath,
                            size = sizeCounter,
                            isDirectory = false,
                            permissions = defaultPerm,
                            textContent = textContent
                        )
                    )
                }
            }
            zipIn.closeEntry()
            entry = zipIn.nextEntry
        }
        zipIn.close()

        // Attempt to parse Android Build version from build.prop
        var androidVer = "Unknown"
        var apiLvl = 30
        var buildT = "user"
        var secPatch = "Unknown"

        val buildPropFile = files.find { it.path == "system/build.prop" }
        if (buildPropFile != null && buildPropFile.textContent != null) {
            val lines = buildPropFile.textContent!!.lines()
            for (line in lines) {
                if (line.trim().startsWith("#")) continue
                val parts = line.split("=")
                if (parts.size == 2) {
                    val key = parts[0].trim()
                    val value = parts[1].trim()
                    when (key) {
                        "ro.build.version.release" -> androidVer = value
                        "ro.build.version.sdk" -> apiLvl = value.toIntOrNull() ?: 30
                        "ro.build.type" -> buildT = value
                        "ro.build.version.security_patch" -> secPatch = value
                    }
                }
            }
        }

        // Add implicit missing parent folders in files list if ZIP structure was flat
        val finalFilesList = ensureFolderHierarchy(files)

        val info = RomInfo(
            name = displayName.removeSuffix(".zip"),
            androidVersion = androidVer,
            apiLevel = apiLvl,
            securityPatch = secPatch,
            buildType = buildT,
            isRooted = finalFilesList.any { it.path.contains("su") },
            totalFilesCount = finalFilesList.size,
            sizeBytes = totalSize,
            sourcePath = displayName
        )

        return Pair(info, finalFilesList)
    }

    private fun ensureFolderHierarchy(files: List<RomFile>): List<RomFile> {
        val result = files.toMutableList()
        val paths = files.map { it.path }.toSet()
        val foldersToAdd = mutableSetOf<String>()

        for (f in files) {
            var parent = getParentPath(f.path)
            while (parent.isNotEmpty()) {
                if (parent !in paths && parent !in foldersToAdd) {
                    foldersToAdd.add(parent)
                }
                parent = getParentPath(parent)
            }
        }

        for (fPath in foldersToAdd) {
            val dirOnDisk = File(extractionDir, fPath)
            dirOnDisk.mkdirs()
            result.add(
                RomFile(
                    name = fPath.substringAfterLast('/'),
                    path = fPath,
                    size = 0L,
                    isDirectory = true,
                    permissions = 755
                )
            )
        }

        result.sortBy { it.path }
        return result
    }

    private fun getParentPath(path: String): String {
        val idx = path.lastIndexOf('/')
        return if (idx == -1) "" else path.substring(0, idx)
    }

    // Save edited content of a text file back to cache disk
    fun saveFileContent(romFile: RomFile, newContent: String) {
        val fileOnDisk = File(extractionDir, romFile.path)
        if (fileOnDisk.exists()) {
            fileOnDisk.writeText(newContent)
            romFile.textContent = newContent
            romFile.permissions = romFile.permissions // preserve
        }
    }

    // Create a new empty file or directory in the rom
    fun createRomItem(path: String, isDir: Boolean): RomFile {
        val fileOnDisk = File(extractionDir, path)
        if (isDir) {
            fileOnDisk.mkdirs()
            return RomFile(
                name = path.substringAfterLast('/'),
                path = path,
                size = 0L,
                isDirectory = true,
                permissions = 755
            )
        } else {
            fileOnDisk.parentFile?.mkdirs()
            fileOnDisk.writeText("")
            return RomFile(
                name = path.substringAfterLast('/'),
                path = path,
                size = 0L,
                isDirectory = false,
                permissions = 644,
                textContent = ""
            )
        }
    }

    // Delete a file/folder from cache disk and return true if successful
    fun deleteRomItem(path: String): Boolean {
        val fileOnDisk = File(extractionDir, path)
        return if (fileOnDisk.exists()) {
            fileOnDisk.deleteRecursively()
        } else {
            false
        }
    }

    // Inject standard SuperSU binaries and modify build.prop properties
    fun injectSuperSU(files: MutableList<RomFile>, injectBinPath: String): List<RomFile> {
        val result = files.toMutableList()

        // 1. Ensure target injection folder exists
        val binDirOnDisk = File(extractionDir, injectBinPath)
        binDirOnDisk.mkdirs()
        
        if (result.none { it.path == injectBinPath }) {
            result.add(
                RomFile(
                    name = injectBinPath.substringAfterLast('/'),
                    path = injectBinPath,
                    size = 0,
                    isDirectory = true,
                    permissions = 755
                )
            )
        }

        // 2. Inject su binary simulation
        val suPath = "$injectBinPath/su"
        val suOnDisk = File(extractionDir, suPath)
        suOnDisk.writeText("# SuperSU su Binary Simulator\n# Root Access Daemon")
        
        // Remove old if exists
        result.removeAll { it.path == suPath }
        result.add(
            RomFile(
                name = "su",
                path = suPath,
                size = suOnDisk.length(),
                isDirectory = false,
                permissions = 4755, // SetUID root!
                owner = "root",
                group = "root",
                textContent = suOnDisk.readText()
            )
        )

        // 3. Inject daemonsu binary simulation (Specific to SuperSU)
        val daemonsuPath = "$injectBinPath/daemonsu"
        val daemonsuOnDisk = File(extractionDir, daemonsuPath)
        daemonsuOnDisk.writeText("# SuperSU daemonsu\n# Background root broker")
        result.removeAll { it.path == daemonsuPath }
        result.add(
            RomFile(
                name = "daemonsu",
                path = daemonsuPath,
                size = daemonsuOnDisk.length(),
                isDirectory = false,
                permissions = 755,
                owner = "root",
                group = "root",
                textContent = daemonsuOnDisk.readText()
            )
        )

        // 4. Inject install-recovery.sh script for SuperSU survival
        val installRecoveryPath = "system/etc/install-recovery.sh"
        val installRecoveryOnDisk = File(extractionDir, installRecoveryPath)
        installRecoveryOnDisk.parentFile.mkdirs()
        installRecoveryOnDisk.writeText("#!/system/bin/sh\n/system/xbin/daemonsu --auto-daemon &")
        result.removeAll { it.path == installRecoveryPath }
        result.add(
            RomFile(
                name = "install-recovery.sh",
                path = installRecoveryPath,
                size = installRecoveryOnDisk.length(),
                isDirectory = false,
                permissions = 755,
                owner = "root",
                group = "root",
                textContent = installRecoveryOnDisk.readText()
            )
        )

        // 5. Inject SuperSU APK simulation
        val appPath = "system/app/SuperSU"
        val appApkPath = "$appPath/SuperSU.apk"
        val appDirOnDisk = File(extractionDir, appPath)
        appDirOnDisk.mkdirs()
        
        if (result.none { it.path == appPath }) {
            result.add(
                RomFile(
                    name = "SuperSU",
                    path = appPath,
                    size = 0,
                    isDirectory = true,
                    permissions = 755
                )
            )
        }

        val apkOnDisk = File(extractionDir, appApkPath)
        apkOnDisk.writeText("SIMULATED_SUPERSU_APK_DATA")
        result.removeAll { it.path == appApkPath }
        result.add(
            RomFile(
                name = "SuperSU.apk",
                path = appApkPath,
                size = apkOnDisk.length(),
                isDirectory = false,
                permissions = 644,
                owner = "root",
                group = "root"
            )
        )

        // 6. Append properties to system/build.prop
        val buildPropFile = result.find { it.path == "system/build.prop" }
        if (buildPropFile != null) {
            val originalText = buildPropFile.textContent ?: ""
            
            // Clean up old root flags if any
            var cleanedLines = originalText.lines().filter { line ->
                !line.contains("ro.debuggable") && 
                !line.contains("ro.secure") && 
                !line.contains("persist.sys.root_access") &&
                !line.contains("# Smart ROM Kitchen Custom Root")
            }.joinToString("\n")

            val rootProps = """
                
                # Smart ROM Kitchen Custom Root
                ro.debuggable=1
                ro.secure=0
                persist.sys.root_access=3
            """.trimIndent()

            val finalPropertiesText = cleanedLines.trim() + "\n" + rootProps
            
            saveFileContent(buildPropFile, finalPropertiesText)
        }

        result.sortBy { it.path }
        return result
    }

    // Inject Magisk v27.0 specific binaries, patch configurations and optional modules
    fun injectMagiskV27(
        files: MutableList<RomFile>,
        enableZygisk: Boolean,
        patchBoot: Boolean
    ): List<RomFile> {
        val result = files.toMutableList()

        // 1. Ensure system/bin directory exists
        val binPath = "system/bin"
        val binDirOnDisk = File(extractionDir, binPath)
        binDirOnDisk.mkdirs()

        if (result.none { it.path == binPath }) {
            result.add(
                RomFile(
                    name = "bin",
                    path = binPath,
                    size = 0,
                    isDirectory = true,
                    permissions = 755
                )
            )
        }

        // 2. Inject Magisk binaries: magisk, magiskboot, magiskinit, su
        val magiskBinaries = listOf("magisk", "magiskboot", "magiskinit", "su")
        for (binName in magiskBinaries) {
            val fileRelativePath = "system/bin/$binName"
            val fileOnDisk = File(extractionDir, fileRelativePath)
            
            val content = when (binName) {
                "su" -> "#!/system/bin/sh\nexec /system/bin/magisk --daemon\n"
                "magisk" -> "# Magisk v27.0 Main Daemon Binary"
                "magiskboot" -> "# Magisk v27.0 Boot Image Packer/Unpacker Tool"
                "magiskinit" -> "# Magisk v27.0 Init Stage Daemon"
                else -> "# Magisk Binary"
            }
            fileOnDisk.writeText(content)

            result.removeAll { it.path == fileRelativePath }
            result.add(
                RomFile(
                    name = binName,
                    path = fileRelativePath,
                    size = fileOnDisk.length(),
                    isDirectory = false,
                    permissions = if (binName == "su") 4755 else 755,
                    owner = "root",
                    group = "root",
                    textContent = content
                )
            )
        }

        // 3. Inject Magisk app stub in system/priv-app/Magisk
        val appPath = "system/priv-app/Magisk"
        val apkPath = "system/priv-app/Magisk/Magisk.apk"
        val appDirOnDisk = File(extractionDir, appPath)
        appDirOnDisk.mkdirs()

        if (result.none { it.path == appPath }) {
            result.add(
                RomFile(
                    name = "Magisk",
                    path = appPath,
                    size = 0,
                    isDirectory = true,
                    permissions = 755
                )
            )
        }

        val apkOnDisk = File(extractionDir, apkPath)
        apkOnDisk.writeText("MAGISK_V27.0_STUB_APK_DATA_STREAM")
        result.removeAll { it.path == apkPath }
        result.add(
            RomFile(
                name = "Magisk.apk",
                path = apkPath,
                size = apkOnDisk.length(),
                isDirectory = false,
                permissions = 644,
                owner = "root",
                group = "root"
            )
        )

        // 4. Inject boot.img patch if requested
        if (patchBoot) {
            val bootPath = "boot.img"
            val bootOnDisk = File(extractionDir, bootPath)
            val bootContent = "ANDROID-BOOT!PATCHED-BY-MAGISK-V27.0\n[Zygisk=${if (enableZygisk) "1" else "0"}]\n[SELinux=Permissive]"
            bootOnDisk.writeText(bootContent)

            result.removeAll { it.path == bootPath }
            result.add(
                RomFile(
                    name = "boot.img",
                    path = bootPath,
                    size = bootOnDisk.length(),
                    isDirectory = false,
                    permissions = 644,
                    owner = "root",
                    group = "root",
                    textContent = "Patched Android Boot Image with Magisk v27.0 integration."
                )
            )
        }

        // 5. Append properties to system/build.prop
        val buildPropFile = result.find { it.path == "system/build.prop" }
        if (buildPropFile != null) {
            val originalText = buildPropFile.textContent ?: ""

            // Clean up old root flags if any
            var cleanedLines = originalText.lines().filter { line ->
                !line.contains("ro.debuggable") &&
                !line.contains("ro.secure") &&
                !line.contains("persist.sys.root_access") &&
                !line.contains("persist.magisk") &&
                !line.contains("# Smart ROM Kitchen Custom Root") &&
                !line.contains("# Magisk v27.0 Configuration")
            }.joinToString("\n")

            val magiskProps = """
                
                # Magisk v27.0 Configuration
                ro.debuggable=1
                ro.secure=0
                persist.sys.root_access=3
                persist.magisk.zygisk=${if (enableZygisk) "1" else "0"}
            """.trimIndent()

            val finalPropertiesText = cleanedLines.trim() + "\n" + magiskProps
            val buildPropOnDisk = File(extractionDir, "system/build.prop")
            buildPropOnDisk.writeText(finalPropertiesText)

            val index = result.indexOf(buildPropFile)
            if (index != -1) {
                result[index] = buildPropFile.copy(
                    size = buildPropOnDisk.length(),
                    textContent = finalPropertiesText
                )
            }
        }

        result.sortBy { it.path }
        return result
    }

    // Install a flashable ZIP into the loaded ROM: merges the directories of the ZIP file directly!
    fun mergeZipIntoRom(zipUri: Uri, originalFilesList: List<RomFile>): Pair<List<RomFile>, String> {
        val result = originalFilesList.toMutableList()
        var addedFilesCount = 0
        val summaryDetails = StringBuilder()

        try {
            val contentResolver = context.contentResolver
            val inputStream = contentResolver.openInputStream(zipUri) ?: return Pair(originalFilesList, "عذراً، فشل فتح الملف المضغوط.")
            val zipIn = ZipInputStream(inputStream)
            var entry: ZipEntry? = zipIn.nextEntry

            while (entry != null) {
                val relPath = entry.name
                val cleanPath = if (relPath.endsWith("/")) relPath.substring(0, relPath.length - 1) else relPath
                
                if (cleanPath.isNotEmpty()) {
                    val fileOnDisk = File(extractionDir, cleanPath)
                    if (entry.isDirectory) {
                        fileOnDisk.mkdirs()
                        if (result.none { it.path == cleanPath }) {
                            result.add(
                                RomFile(
                                    name = cleanPath.substringAfterLast('/'),
                                    path = cleanPath,
                                    size = 0L,
                                    isDirectory = true,
                                    permissions = 755
                                )
                            )
                            addedFilesCount++
                        }
                    } else {
                        fileOnDisk.parentFile?.mkdirs()
                        val outStream = FileOutputStream(fileOnDisk)
                        val buffer = ByteArray(4096)
                        var len: Int
                        var sizeCounter = 0L
                        while (zipIn.read(buffer).also { len = it } > 0) {
                            outStream.write(buffer, 0, len)
                            sizeCounter += len
                        }
                        outStream.close()

                        val isText = isTextFile(cleanPath)
                        val textContent = if (isText) fileOnDisk.readText() else null

                        // Check if it already exists, remove it first to override
                        result.removeAll { it.path == cleanPath }
                        result.add(
                            RomFile(
                                name = cleanPath.substringAfterLast('/'),
                                path = cleanPath,
                                size = sizeCounter,
                                isDirectory = false,
                                permissions = if (cleanPath.contains("bin/")) 755 else 644,
                                textContent = textContent
                            )
                        )
                        addedFilesCount++
                    }
                }
                zipIn.closeEntry()
                entry = zipIn.nextEntry
            }
            zipIn.close()
            summaryDetails.append("تم الدمج بنجاح! تم إضافة/تحديث $addedFilesCount ملف ومجلد في الروم الحالي.")
        } catch (e: Exception) {
            Log.e("RomManager", "Error merging zip", e)
            return Pair(originalFilesList, "خطأ أثناء الدمج: ${e.localizedMessage}")
        }

        val finalizedList = ensureFolderHierarchy(result)
        return Pair(finalizedList, summaryDetails.toString())
    }

    private fun generateUpdaterScript(filesList: List<RomFile>): String {
        val sb = StringBuilder()
        sb.appendLine("ui_print(\"---------------------------------------\");")
        sb.appendLine("ui_print(\"   TWRP/OrangeFox Flashable ZIP      \");")
        sb.appendLine("ui_print(\"     Generated by AI Custom ROM      \");")
        sb.appendLine("ui_print(\"---------------------------------------\");")
        sb.appendLine("ui_print(\"Mounting system...\");")
        sb.appendLine("mount(\"ext4\", \"EMMC\", \"/dev/block/bootdevice/by-name/system\", \"/system\");")
        sb.appendLine("ui_print(\"Extracting files...\");")
        sb.appendLine("package_extract_dir(\"system\", \"/system\");")
        sb.appendLine("ui_print(\"Applying permissions...\");")
        
        // Default permissions
        sb.appendLine("set_metadata_recursive(\"/system\", \"uid\", 0, \"gid\", 0, \"dmode\", 0755, \"fmode\", 0644);")
        
        // Custom specific permissions
        for (file in filesList) {
            if (file.path.startsWith("system/") && !file.isDirectory) {
                // If it's not standard 644 (or 755 for directories, but here we check files)
                if (file.permissions != 644) {
                    val uid = if (file.owner == "root") 0 else 2000
                    val gid = if (file.group == "root") 0 else 2000
                    val octal = file.permissions.toString().padStart(4, '0') // e.g., 0755, 4755
                    sb.appendLine("set_metadata(\"/${file.path}\", \"uid\", $uid, \"gid\", $gid, \"mode\", $octal);")
                }
            }
        }
        
        sb.appendLine("ui_print(\"Unmounting system...\");")
        sb.appendLine("unmount(\"/system\");")
        sb.appendLine("ui_print(\"Installation complete!\");")
        return sb.toString()
    }

    // Package current extracted ROM directories back to a single flashable ZIP
    fun exportRomToZip(outputStream: OutputStream, filesList: List<RomFile>): String {
        try {
            val zipOut = ZipOutputStream(BufferedOutputStream(outputStream))
            
            // 1. Generate updater-script dynamically
            val updaterScriptContent = generateUpdaterScript(filesList)
            
            // Write updater-script
            zipOut.putNextEntry(ZipEntry("META-INF/com/google/android/updater-script"))
            zipOut.write(updaterScriptContent.toByteArray(Charsets.UTF_8))
            zipOut.closeEntry()
            
            // Write a dummy update-binary (shell script wrapper) so TWRP can execute it
            val updateBinaryContent = "#!/sbin/sh\nupdate-binary script wrapper\n"
            zipOut.putNextEntry(ZipEntry("META-INF/com/google/android/update-binary"))
            zipOut.write(updateBinaryContent.toByteArray(Charsets.UTF_8))
            zipOut.closeEntry()
            
            // Loop over all files that have a representation on the disk cache
            for (romFile in filesList) {
                // Skip the dynamically generated files to avoid duplicates
                if (romFile.path == "META-INF/com/google/android/updater-script" || 
                    romFile.path == "META-INF/com/google/android/update-binary") {
                    continue
                }
                
                val fileOnDisk = File(extractionDir, romFile.path)
                if (fileOnDisk.exists()) {
                    if (romFile.isDirectory) {
                        // Zip entry directories require trailing slash
                        val zipEntry = ZipEntry(romFile.path + "/")
                        zipOut.putNextEntry(zipEntry)
                        zipOut.closeEntry()
                    } else {
                        val zipEntry = ZipEntry(romFile.path)
                        zipOut.putNextEntry(zipEntry)

                        val fileIn = BufferedInputStream(FileInputStream(fileOnDisk))
                        val buffer = ByteArray(4096)
                        var len: Int
                        while (fileIn.read(buffer).also { len = it } > 0) {
                            zipOut.write(buffer, 0, len)
                        }
                        fileIn.close()
                        zipOut.closeEntry()
                    }
                }
            }
            zipOut.close()
            return "تم حزم وتصدير الروم بصيغة ZIP قابلة للتفليش (TWRP/OrangeFox) بنجاح!"
        } catch (e: Exception) {
            Log.e("RomManager", "Error packaging ROM to ZIP", e)
            return "فشل حزم الروم: ${e.localizedMessage}"
        }
    }

    // Flash/Write a real .img file into the ROM cache directory
    fun flashPartitionImg(inputStream: InputStream, filename: String): RomFile {
        val fileOnDisk = File(extractionDir, filename)
        fileOnDisk.parentFile?.mkdirs()
        
        val outStream = FileOutputStream(fileOnDisk)
        val buffer = ByteArray(4096)
        var len: Int
        while (inputStream.read(buffer).also { len = it } > 0) {
            outStream.write(buffer, 0, len)
        }
        outStream.close()
        
        return RomFile(
            name = filename,
            path = filename,
            size = fileOnDisk.length(),
            isDirectory = false,
            permissions = 644,
            owner = "root",
            group = "root"
        )
    }
}
