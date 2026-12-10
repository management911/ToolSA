package com.example.data

import android.os.Build
import android.system.Os
import java.io.File

data class KernelDashboardInfo(
    val kernelRelease: String = "Unknown",
    val fullProcVersion: String = "Unavailable",
    val architecture: String = Build.SUPPORTED_ABIS?.firstOrNull() ?: "arm64-v8a",
    val cpuCores: Int = Runtime.getRuntime().availableProcessors(),
    val activeGovernor: String = "Unavailable",
    val availableGovernors: List<String> = emptyList(),
    val availableFrequenciesKhz: List<Long> = emptyList(),
    val cpuInfoMinFreqKhz: Long = 300_000L,
    val cpuInfoMaxFreqKhz: Long = 2_400_000L,
    val currentMinFreqKhz: Long = 300_000L,
    val currentMaxFreqKhz: Long = 2_400_000L,
    val currentFreqKhz: Long? = null,
    val activeIoScheduler: String = "Unavailable",
    val availableIoSchedulers: List<String> = emptyList(),
    val isSysfsReadable: Boolean = false,
    val isRootActive: Boolean = false,
    val bootPartitionPath: String? = null,
    val lastBackupPath: String? = null,
    val lastBackupSizeBytes: Long? = null,
    val lastBackupSha256: String? = null
)

data class KernelApplyResult(
    val success: Boolean,
    val message: String
)

data class KernelBackupResult(
    val success: Boolean,
    val backupFilePath: String? = null,
    val sizeBytes: Long = 0L,
    val sha256: String? = null,
    val message: String
)

object KernelTuner {

    @Volatile
    var shizukuFsApi: ShizukuFileSystemApi? = null

    private const val CPUFREQ_BASE = "/sys/devices/system/cpu/cpu0/cpufreq"

    val STANDARD_GOVERNORS = listOf(
        "schedutil",
        "interactive",
        "performance",
        "powersave",
        "ondemand",
        "conservative"
    )

    private val BOOT_PARTITION_CANDIDATES = listOf(
        "/dev/block/bootdevice/by-name/boot",
        "/dev/block/bootdevice/by-name/boot_a",
        "/dev/block/bootdevice/by-name/boot_b",
        "/dev/block/by-name/boot",
        "/dev/block/by-name/boot_a",
        "/dev/block/by-name/boot_b",
        "/dev/block/bootdevice/by-name/init_boot",
        "/dev/block/bootdevice/by-name/init_boot_a"
    )

    private val IO_SCHEDULER_CANDIDATES = listOf(
        "/sys/block/sda/queue/scheduler",
        "/sys/block/mmcblk0/queue/scheduler",
        "/sys/block/dm-0/queue/scheduler"
    )

    fun readKernelDashboardInfo(
        previousBackupPath: String? = null,
        previousBackupSize: Long? = null,
        previousBackupSha256: String? = null
    ): KernelDashboardInfo {
        val uname = try { Os.uname() } catch (_: Exception) { null }
        val kernelRelease = uname?.release?.takeIf { it.isNotBlank() }
            ?: System.getProperty("os.version")
            ?: "Unknown"

        val isRooted = checkRootAuthorized()

        val procVersion = readSysFile("/proc/version", isRooted)?.trim()?.takeIf { it.isNotBlank() }
            ?: uname?.let { "${it.sysname} ${it.release} ${it.version} (${it.machine})" }
            ?: "Unavailable"

        val arch = Build.SUPPORTED_ABIS?.firstOrNull()
            ?: uname?.machine
            ?: "arm64-v8a"

        val activeGov = readSysFile("$CPUFREQ_BASE/scaling_governor", isRooted)?.trim()
        val rawGovs = readSysFile("$CPUFREQ_BASE/scaling_available_governors", isRooted)?.trim()
        val parsedGovs = rawGovs
            ?.split(Regex("\\s+"))
            ?.filter { it.isNotBlank() }
            ?.distinct()
            .orEmpty()

        val rawFreqs = readSysFile("$CPUFREQ_BASE/scaling_available_frequencies", isRooted)?.trim()
        val parsedFreqs = rawFreqs
            ?.split(Regex("\\s+"))
            ?.mapNotNull { it.toLongOrNull() }
            ?.filter { it > 0L }
            ?.distinct()
            ?.sorted()
            .orEmpty()

        val hwMin = readSysFile("$CPUFREQ_BASE/cpuinfo_min_freq", isRooted)?.trim()?.toLongOrNull()
            ?: parsedFreqs.firstOrNull()
            ?: 300_000L
        val hwMax = readSysFile("$CPUFREQ_BASE/cpuinfo_max_freq", isRooted)?.trim()?.toLongOrNull()
            ?: parsedFreqs.lastOrNull()
            ?: 2_400_000L

        val safeMinBound = minOf(hwMin, hwMax)
        val safeMaxBound = maxOf(hwMin, hwMax).coerceAtLeast(safeMinBound + 100_000L)

        val curMin = readSysFile("$CPUFREQ_BASE/scaling_min_freq", isRooted)?.trim()?.toLongOrNull()
            ?.coerceIn(safeMinBound, safeMaxBound)
            ?: safeMinBound
        val curMax = readSysFile("$CPUFREQ_BASE/scaling_max_freq", isRooted)?.trim()?.toLongOrNull()
            ?.coerceIn(curMin, safeMaxBound)
            ?: safeMaxBound
        val curFreq = readSysFile("$CPUFREQ_BASE/cpuinfo_cur_freq", isRooted)?.trim()?.toLongOrNull()
            ?: readSysFile("$CPUFREQ_BASE/scaling_cur_freq", isRooted)?.trim()?.toLongOrNull()

        var activeSched = "Unavailable"
        var availScheds = emptyList<String>()
        for (schedPath in IO_SCHEDULER_CANDIDATES) {
            val rawSched = readSysFile(schedPath, isRooted)?.trim()
            if (!rawSched.isNullOrBlank()) {
                val tokens = rawSched.split(Regex("\\s+")).filter { it.isNotBlank() }
                availScheds = tokens.map { it.removeSurrounding("[", "]") }.distinct()
                activeSched = tokens.firstOrNull { it.startsWith("[") && it.endsWith("]") }
                    ?.removeSurrounding("[", "]")
                    ?: availScheds.firstOrNull()
                    ?: "Unavailable"
                break
            }
        }

        val sysfsReadable = activeGov != null || parsedGovs.isNotEmpty() || parsedFreqs.isNotEmpty()
        val detectedBoot = detectBootPartition(isRooted)

        return KernelDashboardInfo(
            kernelRelease = kernelRelease,
            fullProcVersion = procVersion,
            architecture = arch,
            cpuCores = Runtime.getRuntime().availableProcessors(),
            activeGovernor = activeGov ?: "Restricted",
            availableGovernors = parsedGovs,
            availableFrequenciesKhz = parsedFreqs,
            cpuInfoMinFreqKhz = safeMinBound,
            cpuInfoMaxFreqKhz = safeMaxBound,
            currentMinFreqKhz = curMin,
            currentMaxFreqKhz = curMax,
            currentFreqKhz = curFreq,
            activeIoScheduler = activeSched,
            availableIoSchedulers = availScheds,
            isSysfsReadable = sysfsReadable,
            isRootActive = isRooted,
            bootPartitionPath = detectedBoot,
            lastBackupPath = previousBackupPath,
            lastBackupSizeBytes = previousBackupSize,
            lastBackupSha256 = previousBackupSha256
        )
    }

    fun applyPerformanceParameters(
        governor: String,
        minFreqKhz: Long,
        maxFreqKhz: Long,
        ioScheduler: String? = null
    ): KernelApplyResult {
        val safeMin = minOf(minFreqKhz, maxFreqKhz)
        val safeMax = maxOf(minFreqKhz, maxFreqKhz)
        val isRooted = checkRootAuthorized()

        val cpuDirs = File("/sys/devices/system/cpu").listFiles { file ->
            file.isDirectory && file.name.matches(Regex("cpu\\d+"))
        }?.sortedBy { it.name.removePrefix("cpu").toIntOrNull() ?: 0 }
            ?: listOf(File("/sys/devices/system/cpu/cpu0"))

        val targetPolicies = cpuDirs.map { File(it, "cpufreq") }
            .ifEmpty { listOf(File(CPUFREQ_BASE)) }

        var directWritable = false
        for (dir in targetPolicies) {
            val govFile = File(dir, "scaling_governor")
            if (govFile.exists() && govFile.canWrite()) {
                directWritable = true
                break
            }
        }

        if (!directWritable && !isRooted) {
            return KernelApplyResult(
                success = false,
                message = "Cannot write cpufreq sysfs parameters: device does not grant root/sysfs write access."
            )
        }

        var updatedTargets = 0
        val errors = mutableListOf<String>()

        if (directWritable) {
            for (dir in targetPolicies) {
                if (!dir.exists()) continue
                val govOk = writeDirect(File(dir, "scaling_governor"), governor)
                val minOk = writeDirect(File(dir, "scaling_min_freq"), safeMin.toString())
                val maxOk = writeDirect(File(dir, "scaling_max_freq"), safeMax.toString())
                if (govOk || minOk || maxOk) updatedTargets++
            }
        } else {
            val script = buildString {
                for (dir in targetPolicies) {
                    val p = dir.absolutePath
                    append("if [ -d \"$p\" ]; then ")
                    append("echo \"$governor\" > \"$p/scaling_governor\" 2>/dev/null; ")
                    append("echo \"$safeMin\" > \"$p/scaling_min_freq\" 2>/dev/null; ")
                    append("echo \"$safeMax\" > \"$p/scaling_max_freq\" 2>/dev/null; ")
                    append("fi; ")
                }
                if (!ioScheduler.isNullOrBlank() && ioScheduler != "Unavailable") {
                    for (schedPath in IO_SCHEDULER_CANDIDATES) {
                        append("if [ -w \"$schedPath\" ] || [ -e \"$schedPath\" ]; then ")
                        append("echo \"$ioScheduler\" > \"$schedPath\" 2>/dev/null; ")
                        append("fi; ")
                    }
                }
            }
            val (exitCode, _, err) = runSuCommand(script)
            if (exitCode == 0) {
                updatedTargets = targetPolicies.size
            } else {
                errors.add(err.ifBlank { "su exited with code $exitCode" })
            }
        }

        return if (updatedTargets > 0 && errors.isEmpty()) {
            KernelApplyResult(
                success = true,
                message = "Applied $governor (${safeMin / 1000}–${safeMax / 1000} MHz) across $updatedTargets CPU policy target(s)."
            )
        } else {
            KernelApplyResult(
                success = false,
                message = "Failed to apply kernel parameters: ${errors.joinToString("; ").ifBlank { "sysfs write rejected" }}"
            )
        }
    }

    fun backupCurrentKernel(backupDir: File): KernelBackupResult {
        val isRooted = checkRootAuthorized()
        val bootPath = detectBootPartition(isRooted)
            ?: return KernelBackupResult(
                success = false,
                message = if (isRooted) {
                    "No boot or init_boot block partition was found on this device."
                } else {
                    "Boot partition block device is inaccessible without authorized root access."
                }
            )

        if (!backupDir.exists()) {
            backupDir.mkdirs()
        }

        val timestamp = System.currentTimeMillis()
        val partName = bootPath.substringAfterLast('/').ifBlank { "boot" }
        val outFile = File(backupDir, "${partName}_backup_$timestamp.img")

        val sourceFile = File(bootPath)
        val backedUp = if (sourceFile.exists() && sourceFile.canRead()) {
            try {
                sourceFile.inputStream().use { input ->
                    outFile.outputStream().use { output ->
                        input.copyTo(output, bufferSize = 65536)
                    }
                }
                true
            } catch (_: Exception) {
                false
            }
        } else if (isRooted) {
            val cmd = "dd if=\"$bootPath\" of=\"${outFile.absolutePath}\" bs=65536 && sync && chmod 644 \"${outFile.absolutePath}\""
            val (code, _, _) = runSuCommand(cmd)
            code == 0 && outFile.exists() && outFile.length() > 0L
        } else {
            false
        }

        if (!backedUp || !outFile.exists() || outFile.length() == 0L) {
            if (outFile.exists() && outFile.length() == 0L) outFile.delete()
            return KernelBackupResult(
                success = false,
                message = if (isRooted) {
                    "Failed to dump $bootPath to backup file."
                } else {
                    "Reading raw kernel partition ($bootPath) requires authorized root access."
                }
            )
        }

        val sha256 = BinaryIntegrityVerifier.computeSha256(outFile)
        if (!sha256.isNullOrBlank()) {
            RollbackManager.saveKernelBackupMetadata(outFile, bootPath, sha256)
        }
        val sizeBytes = outFile.length()
        return KernelBackupResult(
            success = true,
            backupFilePath = outFile.absolutePath,
            sizeBytes = sizeBytes,
            sha256 = sha256,
            message = "Backed up $partName (${sizeBytes / (1024 * 1024)} MB) with SHA-256 verification."
        )
    }

    private fun detectBootPartition(isRooted: Boolean): String? {
        for (candidate in BOOT_PARTITION_CANDIDATES) {
            if (File(candidate).exists()) return candidate
        }
        if (isRooted) {
            val checkCmd = BOOT_PARTITION_CANDIDATES.joinToString(" ") { "\"$it\"" }
            val (code, out, _) = runSuCommand("for p in $checkCmd; do if [ -e \"\$p\" ]; then echo \"\$p\"; break; fi; done")
            if (code == 0) {
                val found = out.trim().lineSequence().firstOrNull()?.trim()
                if (!found.isNullOrBlank()) return found
            }
        }
        return null
    }

    private fun checkRootAuthorized(): Boolean {
        val api = shizukuFsApi
        if (api != null && api.isShizukuAuthorized()) {
            val idRes = api.runShellCommand("id", "/sys", "تخصيص الكيرنال (Kernel Tuner)")
            if (idRes.success) return true
        }
        val startMs = System.currentTimeMillis()
        var exitCode = -1
        var out = ""
        var err = ""
        val authorized = try {
            val p = Runtime.getRuntime().exec(arrayOf("su", "-c", "id"))
            out = p.inputStream.bufferedReader().readText()
            err = p.errorStream.bufferedReader().readText()
            exitCode = p.waitFor()
            exitCode == 0 && out.contains("uid=0")
        } catch (e: Exception) {
            err = e.localizedMessage ?: "su unavailable"
            false
        }
        CommandAuditLogger.record(
            command = "id",
            executionPath = "/sys",
            privilege = ExecutionPrivilege.ROOT_SU,
            executorBinary = "su -c",
            sourceModule = "تخصيص الكيرنال (Kernel Tuner)",
            exitCode = exitCode,
            success = authorized,
            durationMs = System.currentTimeMillis() - startMs,
            stdout = out,
            stderr = err,
            timestampMillis = startMs
        )
        return authorized
    }

    private fun readSysFile(path: String, isRooted: Boolean): String? {
        val file = File(path)
        if (file.exists() && file.canRead()) {
            try {
                return file.readText()
            } catch (_: Exception) {}
        }
        if (isRooted) {
            val (code, out, _) = runSuCommand("cat \"$path\" 2>/dev/null")
            if (code == 0 && out.isNotBlank()) return out
        }
        return null
    }

    private fun writeDirect(file: File, value: String): Boolean {
        return try {
            if (file.exists() && file.canWrite()) {
                file.writeText(value)
                true
            } else {
                false
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun runSuCommand(command: String): Triple<Int, String, String> {
        val targetPath = CommandAuditLogger.extractTargetPaths(command, "/sys").firstOrNull() ?: "/sys"
        val api = shizukuFsApi
        if (api != null && (api.isShizukuAuthorized() || api.isSuBinaryPresent())) {
            val res = api.runShellCommand(command, targetPath, "تخصيص الكيرنال (Kernel Tuner)")
            return Triple(res.exitCode, res.output, res.error)
        }
        val startMs = System.currentTimeMillis()
        val res = try {
            val p = Runtime.getRuntime().exec(arrayOf("su", "-c", command))
            val out = p.inputStream.bufferedReader().readText()
            val err = p.errorStream.bufferedReader().readText()
            val code = p.waitFor()
            Triple(code, out, err)
        } catch (e: Exception) {
            Triple(-1, "", e.localizedMessage ?: "Command failed")
        }
        CommandAuditLogger.record(
            command = command,
            executionPath = targetPath,
            privilege = ExecutionPrivilege.ROOT_SU,
            executorBinary = "su -c",
            sourceModule = "تخصيص الكيرنال (Kernel Tuner)",
            exitCode = res.first,
            success = res.first == 0,
            durationMs = System.currentTimeMillis() - startMs,
            stdout = res.second,
            stderr = res.third,
            timestampMillis = startMs
        )
        return res
    }
}
