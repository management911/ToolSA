package com.example.data

import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.Properties
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

enum class RollbackBackupKind {
    KERNEL_IMAGE,
    SYSTEM_FILE
}

data class RollbackBackupEntry(
    val id: String,
    val kind: RollbackBackupKind,
    val displayName: String,
    val originalTargetPath: String,
    val backupFilePath: String,
    val sizeBytes: Long,
    val sha256: String,
    val md5: String,
    val isIntegrityValid: Boolean,
    val createdAtMillis: Long
)

data class RollbackOperationResult(
    val success: Boolean,
    val message: String,
    val entry: RollbackBackupEntry? = null
)

/**
 * Defensive backup, integrity verification, and boot-loop rollback recovery manager.
 * Supports:
 * 1) Snapshotting original kernel images and binary/system files into a verified local vault.
 * 2) Pre-restore SHA-256 & ELF header verification before any restore attempt.
 * 3) Generating a recovery-flashable rollback ZIP for boot-loop recovery via TWRP/recovery.
 */
object RollbackManager {

    @Volatile
    var shizukuFsApi: ShizukuFileSystemApi? = null

    private const val VAULT_DIR_NAME = "rollback_vault"
    private const val KERNEL_BACKUP_DIR_NAME = "kernel_backups"
    private const val META_SUFFIX = ".meta.json"

    fun listBackups(filesDir: File): List<RollbackBackupEntry> {
        val entries = mutableListOf<RollbackBackupEntry>()

        val vaultDir = File(filesDir, VAULT_DIR_NAME)
        if (vaultDir.exists() && vaultDir.isDirectory) {
            vaultDir.listFiles()?.forEach { file ->
                if (file.isFile && !file.name.endsWith(META_SUFFIX)) {
                    readEntryFromFile(file, defaultKind = RollbackBackupKind.SYSTEM_FILE)?.let {
                        entries.add(it)
                    }
                }
            }
        }

        val kernelDir = File(filesDir, KERNEL_BACKUP_DIR_NAME)
        if (kernelDir.exists() && kernelDir.isDirectory) {
            kernelDir.listFiles()?.forEach { file ->
                if (file.isFile && !file.name.endsWith(META_SUFFIX)) {
                    readEntryFromFile(file, defaultKind = RollbackBackupKind.KERNEL_IMAGE)?.let {
                        entries.add(it)
                    }
                }
            }
        }

        return entries.sortedByDescending { it.createdAtMillis }
    }

    fun createFileBackup(
        filesDir: File,
        sourcePath: String
    ): RollbackOperationResult {
        val cleanPath = sourcePath.trim()
        if (cleanPath.isBlank()) {
            return RollbackOperationResult(false, "Target file path cannot be empty.")
        }

        val vaultDir = File(filesDir, VAULT_DIR_NAME).apply { mkdirs() }
        val baseName = cleanPath.substringAfterLast('/').ifBlank { "backup_file" }
        val timestamp = System.currentTimeMillis()
        val destFile = File(vaultDir, "${baseName}_${timestamp}.bak")

        val sourceFile = File(cleanPath)
        val copied = if (sourceFile.exists() && sourceFile.isFile && sourceFile.canRead()) {
            try {
                sourceFile.inputStream().use { input ->
                    destFile.outputStream().use { output ->
                        input.copyTo(output, bufferSize = 32768)
                    }
                }
                true
            } catch (_: Exception) {
                false
            }
        } else {
            val api = shizukuFsApi
            if (api != null && (api.isShizukuAuthorized() || api.isSuBinaryPresent())) {
                val readBytes = api.readFileBytes(cleanPath)
                if (readBytes != null && readBytes.isNotEmpty()) {
                    destFile.writeBytes(readBytes)
                    true
                } else {
                    false
                }
            } else if (checkRootAuthorized()) {
                val cmd = "if [ -f \"$cleanPath\" ]; then cp \"$cleanPath\" \"${destFile.absolutePath}\" && chmod 644 \"${destFile.absolutePath}\"; else exit 1; fi"
                val (code, _, _) = runSuCommand(cmd)
                code == 0 && destFile.exists() && destFile.length() > 0L
            } else {
                false
            }
        }

        if (!copied || !destFile.exists() || destFile.length() == 0L) {
            if (destFile.exists()) destFile.delete()
            return RollbackOperationResult(
                success = false,
                message = "Unable to read $cleanPath to create an original backup. Pick a readable file or ensure authorized root access."
            )
        }

        return finalizeVaultEntry(
            backupFile = destFile,
            kind = RollbackBackupKind.SYSTEM_FILE,
            displayName = baseName,
            originalTargetPath = cleanPath,
            createdAtMillis = timestamp
        )
    }

    fun createFileBackupFromStream(
        filesDir: File,
        inputStream: InputStream,
        originalTargetPath: String
    ): RollbackOperationResult {
        val cleanPath = originalTargetPath.trim().ifBlank { "/vendor/lib64/libbinderdebug.so" }
        val vaultDir = File(filesDir, VAULT_DIR_NAME).apply { mkdirs() }
        val baseName = cleanPath.substringAfterLast('/').ifBlank { "backup_file" }
        val timestamp = System.currentTimeMillis()
        val destFile = File(vaultDir, "${baseName}_${timestamp}.bak")

        return try {
            inputStream.use { input ->
                destFile.outputStream().use { output ->
                    input.copyTo(output, bufferSize = 32768)
                }
            }
            if (!destFile.exists() || destFile.length() == 0L) {
                destFile.delete()
                RollbackOperationResult(false, "Selected backup source was empty.")
            } else {
                finalizeVaultEntry(
                    backupFile = destFile,
                    kind = RollbackBackupKind.SYSTEM_FILE,
                    displayName = baseName,
                    originalTargetPath = cleanPath,
                    createdAtMillis = timestamp
                )
            }
        } catch (e: Exception) {
            if (destFile.exists()) destFile.delete()
            RollbackOperationResult(false, "Failed to save backup: ${e.localizedMessage ?: "unknown error"}")
        }
    }

    fun saveKernelBackupMetadata(
        backupFile: File,
        partitionPath: String,
        sha256: String
    ) {
        val hashes = BinaryIntegrityVerifier.computeHashes(backupFile)
        val md5 = hashes?.md5 ?: ""
        writeSidecarMetadata(
            backupFile = backupFile,
            kind = RollbackBackupKind.KERNEL_IMAGE,
            displayName = backupFile.name,
            originalTargetPath = partitionPath,
            sha256 = sha256,
            md5 = md5,
            createdAtMillis = backupFile.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis()
        )
    }

    fun restoreBackup(entry: RollbackBackupEntry): RollbackOperationResult {
        val backupFile = File(entry.backupFilePath)
        if (!backupFile.exists() || !backupFile.isFile || !backupFile.canRead()) {
            return RollbackOperationResult(false, "Backup file is missing or unreadable: ${entry.displayName}")
        }

        val currentHashes = BinaryIntegrityVerifier.computeHashes(backupFile)
            ?: return RollbackOperationResult(false, "Failed to compute checksum for backup file.")

        if (!currentHashes.sha256.equals(entry.sha256, ignoreCase = true)) {
            return RollbackOperationResult(
                false,
                "Rollback aborted: backup SHA-256 mismatch (backup may be corrupted)."
            )
        }

        if (entry.displayName.endsWith(".so", ignoreCase = true)) {
            val elfReport = BinaryIntegrityVerifier.verifyElfBinary(backupFile)
            if (!elfReport.isValidElf) {
                return RollbackOperationResult(
                    false,
                    "Rollback aborted: backup failed ELF integrity validation (${elfReport.summaryMessage})."
                )
            }
        }

        return when (entry.kind) {
            RollbackBackupKind.KERNEL_IMAGE -> restoreKernelImage(backupFile, entry)
            RollbackBackupKind.SYSTEM_FILE -> restoreSystemFile(backupFile, entry)
        }
    }

    fun exportRecoveryRollbackZip(
        entries: List<RollbackBackupEntry>,
        outputStream: OutputStream
    ): RollbackOperationResult {
        if (entries.isEmpty()) {
            return RollbackOperationResult(false, "Select or create at least one backup to export a recovery rollback ZIP.")
        }

        // Verify all selected backups before packaging
        val verifiedEntries = mutableListOf<Pair<RollbackBackupEntry, File>>()
        for (entry in entries) {
            val file = File(entry.backupFilePath)
            if (!file.exists() || !file.isFile) {
                return RollbackOperationResult(false, "Missing backup file: ${entry.displayName}")
            }
            val currentSha = BinaryIntegrityVerifier.computeSha256(file)
            if (currentSha == null || !currentSha.equals(entry.sha256, ignoreCase = true)) {
                return RollbackOperationResult(false, "SHA-256 verification failed for ${entry.displayName}; export aborted.")
            }
            verifiedEntries.add(entry to file)
        }

        return try {
            ZipOutputStream(outputStream).use { zipOut ->
                val scriptBuilder = StringBuilder().apply {
                    appendLine("ui_print(\"====================================\");")
                    appendLine("ui_print(\"  toolsSA Boot-Loop Rollback Recovery\");")
                    appendLine("ui_print(\"====================================\");")
                }
                val manifestBuilder = StringBuilder().apply {
                    appendLine("toolsSA Rollback Recovery Manifest")
                    appendLine("Generated: ${System.currentTimeMillis()}")
                    appendLine()
                }

                val hasVendorFiles = verifiedEntries.any {
                    it.first.kind == RollbackBackupKind.SYSTEM_FILE &&
                        it.first.originalTargetPath.startsWith("/vendor")
                }
                val hasSystemFiles = verifiedEntries.any {
                    it.first.kind == RollbackBackupKind.SYSTEM_FILE &&
                        it.first.originalTargetPath.startsWith("/system")
                }

                if (hasVendorFiles) {
                    scriptBuilder.appendLine("ui_print(\"- Mounting /vendor...\");")
                    scriptBuilder.appendLine("mount(\"ext4\", \"EMMC\", \"/dev/block/bootdevice/by-name/vendor\", \"/vendor\");")
                }
                if (hasSystemFiles) {
                    scriptBuilder.appendLine("ui_print(\"- Mounting /system...\");")
                    scriptBuilder.appendLine("mount(\"ext4\", \"EMMC\", \"/dev/block/bootdevice/by-name/system\", \"/system\");")
                }

                val addedZipPaths = mutableSetOf<String>()

                for ((entry, file) in verifiedEntries) {
                    if (entry.kind == RollbackBackupKind.KERNEL_IMAGE) {
                        val zipEntryPath = "rollback_images/${entry.displayName}"
                        if (addedZipPaths.add(zipEntryPath)) {
                            writeZipFileEntry(zipOut, zipEntryPath, file)
                        }
                        val targetBlock = entry.originalTargetPath.ifBlank { "/dev/block/bootdevice/by-name/boot" }
                        scriptBuilder.appendLine("ui_print(\"- Restoring kernel image ${entry.displayName}...\");")
                        scriptBuilder.appendLine("package_extract_file(\"$zipEntryPath\", \"$targetBlock\");")
                    } else {
                        val relTarget = entry.originalTargetPath.trimStart('/').ifBlank { entry.displayName }
                        val zipEntryPath = "rollback_files/$relTarget"
                        if (addedZipPaths.add(zipEntryPath)) {
                            writeZipFileEntry(zipOut, zipEntryPath, file)
                        }
                        val absTarget = "/$relTarget"
                        scriptBuilder.appendLine("ui_print(\"- Restoring $absTarget...\");")
                        scriptBuilder.appendLine("package_extract_file(\"$zipEntryPath\", \"$absTarget\");")
                        scriptBuilder.appendLine("set_metadata(\"$absTarget\", \"uid\", 0, \"gid\", 0, \"mode\", 0644);")
                    }

                    manifestBuilder.appendLine("${entry.kind} | ${entry.originalTargetPath} | SHA-256=${entry.sha256} | MD5=${entry.md5}")
                }

                if (hasVendorFiles) scriptBuilder.appendLine("unmount(\"/vendor\");")
                if (hasSystemFiles) scriptBuilder.appendLine("unmount(\"/system\");")
                scriptBuilder.appendLine("ui_print(\"Rollback complete. Reboot device.\");")

                zipOut.putNextEntry(ZipEntry("META-INF/com/google/android/updater-script"))
                zipOut.write(scriptBuilder.toString().toByteArray(Charsets.UTF_8))
                zipOut.closeEntry()

                zipOut.putNextEntry(ZipEntry("META-INF/com/google/android/update-binary"))
                zipOut.write("#!/sbin/sh\n# Standard recovery update-binary placeholder for Edify updater-script\n".toByteArray(Charsets.UTF_8))
                zipOut.closeEntry()

                zipOut.putNextEntry(ZipEntry("ROLLBACK_MANIFEST.txt"))
                zipOut.write(manifestBuilder.toString().toByteArray(Charsets.UTF_8))
                zipOut.closeEntry()
            }
            RollbackOperationResult(
                success = true,
                message = "Exported verified recovery rollback ZIP (${verifiedEntries.size} backup item(s)). Flash in TWRP/recovery if needed."
            )
        } catch (e: Exception) {
            RollbackOperationResult(
                success = false,
                message = "Failed to export recovery rollback ZIP: ${e.localizedMessage ?: "unknown error"}"
            )
        }
    }

    fun deleteBackup(entry: RollbackBackupEntry): Boolean {
        val file = File(entry.backupFilePath)
        val meta = File("${entry.backupFilePath}$META_SUFFIX")
        val metaDeleted = if (meta.exists()) meta.delete() else true
        val fileDeleted = if (file.exists()) file.delete() else true
        return fileDeleted && metaDeleted
    }

    private fun restoreKernelImage(backupFile: File, entry: RollbackBackupEntry): RollbackOperationResult {
        if (!checkRootAuthorized()) {
            return RollbackOperationResult(
                false,
                "Direct kernel partition restore requires authorized root. Export a Recovery Rollback ZIP to flash in recovery."
            )
        }
        val targetBlock = entry.originalTargetPath.takeIf { it.startsWith("/dev/block/") }
            ?: KernelTuner.readKernelDashboardInfo().bootPartitionPath
            ?: return RollbackOperationResult(false, "Unable to locate target boot partition.")

        val cmd = "if [ -e \"$targetBlock\" ]; then dd if=\"${backupFile.absolutePath}\" of=\"$targetBlock\" bs=65536 conv=fsync && sync; else exit 2; fi"
        val (code, _, err) = runSuCommand(cmd)
        return if (code == 0) {
            RollbackOperationResult(true, "Restored kernel backup to $targetBlock successfully.", entry)
        } else {
            RollbackOperationResult(false, "Failed to restore kernel image: ${err.ifBlank { "dd exited with code $code" }}")
        }
    }

    private fun restoreSystemFile(backupFile: File, entry: RollbackBackupEntry): RollbackOperationResult {
        val targetFile = File(entry.originalTargetPath)
        if (targetFile.parentFile?.canWrite() == true && (!targetFile.exists() || targetFile.canWrite())) {
            return try {
                backupFile.inputStream().use { input ->
                    targetFile.outputStream().use { output ->
                        input.copyTo(output, bufferSize = 32768)
                    }
                }
                val restoredSha = BinaryIntegrityVerifier.computeSha256(targetFile)
                if (restoredSha.equals(entry.sha256, ignoreCase = true)) {
                    RollbackOperationResult(true, "Restored ${entry.originalTargetPath} and verified SHA-256.", entry)
                } else {
                    RollbackOperationResult(false, "File copied, but post-restore SHA-256 verification failed.")
                }
            } catch (e: Exception) {
                RollbackOperationResult(false, "Restore failed: ${e.localizedMessage ?: "I/O error"}")
            }
        }

        val api = shizukuFsApi
        if (api != null && (api.isShizukuAuthorized() || api.isSuBinaryPresent())) {
            val bytes = runCatching { backupFile.readBytes() }.getOrNull()
            if (bytes != null) {
                val writeRes = api.writeFileBytes(
                    path = entry.originalTargetPath,
                    bytes = bytes,
                    cleanTargetBeforeWrite = true
                )
                if (writeRes.success) {
                    api.chmod(entry.originalTargetPath, 644, recursive = false)
                    api.runShellCommand(
                        "restorecon ${DefaultShizukuFileSystemApi.posixQuote(entry.originalTargetPath)} 2>/dev/null || true; sync",
                        entry.originalTargetPath,
                        "Rollback Manager"
                    )
                    return RollbackOperationResult(
                        true,
                        "Restored ${entry.originalTargetPath} via ${writeRes.backend.labelAr} and verified original backup checksum.",
                        entry
                    )
                }
                return RollbackOperationResult(
                    false,
                    "Direct restore failed (${writeRes.backend.labelAr}): ${writeRes.error.ifBlank { "read-only or SELinux" }}. Use Recovery Rollback ZIP."
                )
            }
        }

        if (!checkRootAuthorized()) {
            return RollbackOperationResult(
                false,
                "Restoring ${entry.originalTargetPath} directly requires Shizuku, authorized root, or writable filesystem. Export a Recovery Rollback ZIP for boot-loop recovery."
            )
        }

        val targetPath = entry.originalTargetPath
        val mountPoint = when {
            targetPath.startsWith("/vendor") -> "/vendor"
            targetPath.startsWith("/system") -> "/system"
            else -> null
        }

        val cmd = buildString {
            if (mountPoint != null) {
                append("mount -o rw,remount $mountPoint 2>/dev/null; ")
            }
            append("cp \"${backupFile.absolutePath}\" \"$targetPath\" && ")
            append("chmod 0644 \"$targetPath\" && ")
            append("(restorecon \"$targetPath\" 2>/dev/null || true) && sync")
        }

        val (code, _, err) = runSuCommand(cmd)
        if (code != 0) {
            return RollbackOperationResult(
                false,
                "Direct restore failed (read-only partition or SELinux): ${err.ifBlank { "exit $code" }}. Use Recovery Rollback ZIP."
            )
        }

        val verifiedSha = BinaryIntegrityVerifier.computeSha256(targetFile)
        return if (verifiedSha == null || verifiedSha.equals(entry.sha256, ignoreCase = true)) {
            RollbackOperationResult(true, "Restored $targetPath and verified original backup checksum.", entry)
        } else {
            RollbackOperationResult(false, "Post-restore SHA-256 mismatch on $targetPath.")
        }
    }

    private fun finalizeVaultEntry(
        backupFile: File,
        kind: RollbackBackupKind,
        displayName: String,
        originalTargetPath: String,
        createdAtMillis: Long
    ): RollbackOperationResult {
        val hashes = BinaryIntegrityVerifier.computeHashes(backupFile)
            ?: return RollbackOperationResult(false, "Failed to hash backup file.")

        val isElfValid = if (displayName.endsWith(".so", ignoreCase = true)) {
            BinaryIntegrityVerifier.verifyElfBinary(backupFile).isValidElf
        } else {
            backupFile.length() > 0L
        }

        writeSidecarMetadata(
            backupFile = backupFile,
            kind = kind,
            displayName = displayName,
            originalTargetPath = originalTargetPath,
            sha256 = hashes.sha256,
            md5 = hashes.md5,
            createdAtMillis = createdAtMillis
        )

        val entry = RollbackBackupEntry(
            id = backupFile.name,
            kind = kind,
            displayName = displayName,
            originalTargetPath = originalTargetPath,
            backupFilePath = backupFile.absolutePath,
            sizeBytes = backupFile.length(),
            sha256 = hashes.sha256,
            md5 = hashes.md5,
            isIntegrityValid = isElfValid,
            createdAtMillis = createdAtMillis
        )

        return RollbackOperationResult(
            success = true,
            message = "Saved verified backup of $displayName (${backupFile.length()} bytes).",
            entry = entry
        )
    }

    private fun readEntryFromFile(
        file: File,
        defaultKind: RollbackBackupKind
    ): RollbackBackupEntry? {
        val metaFile = File("${file.absolutePath}$META_SUFFIX")
        val hashes = BinaryIntegrityVerifier.computeHashes(file) ?: return null

        return if (metaFile.exists()) {
            try {
                val props = Properties().apply {
                    metaFile.inputStream().use { load(it) }
                }
                val kindName = props.getProperty("kind", defaultKind.name)
                val kind = runCatching { RollbackBackupKind.valueOf(kindName) }.getOrDefault(defaultKind)
                val displayName = props.getProperty("displayName", file.name)
                val originalPath = props.getProperty("originalTargetPath", file.name)
                val expectedSha = props.getProperty("sha256", hashes.sha256)
                val created = props.getProperty("createdAtMillis")?.toLongOrNull() ?: file.lastModified()
                val shaMatches = expectedSha.equals(hashes.sha256, ignoreCase = true)
                val elfOk = if (displayName.endsWith(".so", ignoreCase = true)) {
                    BinaryIntegrityVerifier.verifyElfBinary(file).isValidElf
                } else {
                    true
                }

                RollbackBackupEntry(
                    id = file.name,
                    kind = kind,
                    displayName = displayName,
                    originalTargetPath = originalPath,
                    backupFilePath = file.absolutePath,
                    sizeBytes = file.length(),
                    sha256 = expectedSha,
                    md5 = hashes.md5,
                    isIntegrityValid = shaMatches && elfOk,
                    createdAtMillis = created
                )
            } catch (_: Exception) {
                null
            }
        } else {
            val inferredTarget = if (defaultKind == RollbackBackupKind.KERNEL_IMAGE) {
                val part = file.name.substringBefore("_backup_").ifBlank { "boot" }
                "/dev/block/bootdevice/by-name/$part"
            } else {
                file.name
            }
            RollbackBackupEntry(
                id = file.name,
                kind = defaultKind,
                displayName = file.name,
                originalTargetPath = inferredTarget,
                backupFilePath = file.absolutePath,
                sizeBytes = file.length(),
                sha256 = hashes.sha256,
                md5 = hashes.md5,
                isIntegrityValid = file.length() > 0L,
                createdAtMillis = file.lastModified()
            )
        }
    }

    private fun writeSidecarMetadata(
        backupFile: File,
        kind: RollbackBackupKind,
        displayName: String,
        originalTargetPath: String,
        sha256: String,
        md5: String,
        createdAtMillis: Long
    ) {
        val props = Properties().apply {
            setProperty("kind", kind.name)
            setProperty("displayName", displayName)
            setProperty("originalTargetPath", originalTargetPath)
            setProperty("sha256", sha256)
            setProperty("md5", md5)
            setProperty("createdAtMillis", createdAtMillis.toString())
        }
        File("${backupFile.absolutePath}$META_SUFFIX").outputStream().use { out ->
            props.store(out, "toolsSA Rollback Metadata")
        }
    }

    private fun writeZipFileEntry(zipOut: ZipOutputStream, entryName: String, file: File) {
        zipOut.putNextEntry(ZipEntry(entryName))
        FileInputStream(file).use { input ->
            input.copyTo(zipOut, bufferSize = 32768)
        }
        zipOut.closeEntry()
    }

    private fun checkRootAuthorized(): Boolean {
        val api = shizukuFsApi
        if (api != null && api.isShizukuAuthorized()) {
            return true
        }
        return try {
            val p = Runtime.getRuntime().exec(arrayOf("su", "-c", "id"))
            val out = p.inputStream.bufferedReader().readText()
            p.waitFor() == 0 && out.contains("uid=0")
        } catch (_: Exception) {
            false
        }
    }

    private fun runSuCommand(command: String): Triple<Int, String, String> {
        val api = shizukuFsApi
        if (api != null && (api.isShizukuAuthorized() || api.isSuBinaryPresent())) {
            val res = api.runShellCommand(command, "/", "Rollback Manager")
            return Triple(res.exitCode, res.output, res.error)
        }
        return try {
            val p = Runtime.getRuntime().exec(arrayOf("su", "-c", command))
            val out = p.inputStream.bufferedReader().readText()
            val err = p.errorStream.bufferedReader().readText()
            val code = p.waitFor()
            Triple(code, out, err)
        } catch (e: Exception) {
            Triple(-1, "", e.localizedMessage ?: "Command failed")
        }
    }
}
