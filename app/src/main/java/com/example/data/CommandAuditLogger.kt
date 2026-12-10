package com.example.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

enum class ExecutionPrivilege(
    val code: String,
    val labelAr: String,
    val labelEn: String
) {
    ROOT_SU("ROOT_SU", "Root (su / UID 0)", "Root (su / UID 0)"),
    SHIZUKU("SHIZUKU", "Shizuku (ADB / UID 2000)", "Shizuku (ADB / UID 2000)"),
    STANDARD_USER("STANDARD_USER", "المستخدم القياسي (User Shell)", "Standard User Shell")
}

enum class CommandRiskLevel(
    val labelAr: String,
    val labelEn: String
) {
    INFO("قراءة واستعلام", "Read / Info"),
    ELEVATED("تعديل متوسط", "Elevated"),
    CRITICAL("تعديل جذري / حساس", "Critical")
}

data class VerboseCommandRecord(
    val id: String = UUID.randomUUID().toString(),
    val timestampMillis: Long = System.currentTimeMillis(),
    val dateFormatted: String,
    val timeFormatted: String,
    val fullTimestampFormatted: String,
    val command: String,
    val executionPath: String,
    val privilege: ExecutionPrivilege,
    val executorBinary: String,
    val sourceModule: String,
    val categoryAr: String,
    val riskLevel: CommandRiskLevel,
    val exitCode: Int,
    val success: Boolean,
    val durationMs: Long,
    val threadName: String,
    val uidContext: String,
    val detectedTargetPaths: List<String>,
    val analysisNotesAr: String,
    val stdoutPreview: String = "",
    val stderrPreview: String = ""
)

data class VerboseAuditSummary(
    val totalCommands: Int = 0,
    val successCount: Int = 0,
    val failureCount: Int = 0,
    val successRatePercent: Int = 0,
    val avgDurationMs: Long = 0L,
    val totalDurationMs: Long = 0L,
    val rootCount: Int = 0,
    val shizukuCount: Int = 0,
    val standardCount: Int = 0,
    val criticalCount: Int = 0,
    val elevatedCount: Int = 0,
    val topPaths: List<Pair<String, Int>> = emptyList(),
    val topModules: List<Pair<String, Int>> = emptyList()
)

/**
 * Thread-safe Verbose Analytical Audit Logger capturing every executed command
 * with exact date & timestamp, execution path, user privilege, duration, exit code,
 * and stdout/stderr diagnostics.
 */
object CommandAuditLogger {

    private const val MAX_RECORDS = 600
    private const val MAX_OUTPUT_CHARS = 3072
    private const val LOG_FILE_NAME = "verbose_command_audit.json"

    private val lock = Any()
    private val _records = MutableStateFlow<List<VerboseCommandRecord>>(emptyList())
    val records: StateFlow<List<VerboseCommandRecord>> = _records.asStateFlow()

    private val _summary = MutableStateFlow(VerboseAuditSummary())
    val summary: StateFlow<VerboseAuditSummary> = _summary.asStateFlow()

    private val _isVerboseEnabled = MutableStateFlow(true)
    val isVerboseEnabled: StateFlow<Boolean> = _isVerboseEnabled.asStateFlow()

    @Volatile
    private var storageFile: File? = null

    private val dateFormatter = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val timeFormatter = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private val fullFormatter = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    private val pathRegex = Regex("""(?<!\S)(/[A-Za-z0-9_.\-/+*?]+)""")

    fun init(context: Context) {
        synchronized(lock) {
            if (storageFile != null) return
            val targetCtx = runCatching { context.applicationContext }.getOrNull() ?: context
            val baseFilesDir = runCatching { targetCtx.filesDir }.getOrNull() ?: return
            val dir = File(baseFilesDir, "audit_logs").apply { mkdirs() }
            val file = File(dir, LOG_FILE_NAME)
            storageFile = file
            loadFromDiskLocked(file)
        }
    }

    fun setVerboseEnabled(enabled: Boolean) {
        _isVerboseEnabled.value = enabled
    }

    fun clearLogs() {
        synchronized(lock) {
            _records.value = emptyList()
            _summary.value = VerboseAuditSummary()
            storageFile?.let { file ->
                runCatching { file.writeText("[]") }
            }
        }
    }

    fun privilegeFromBackend(backend: FsExecutionBackend): ExecutionPrivilege {
        return when (backend) {
            FsExecutionBackend.ROOT_SU -> ExecutionPrivilege.ROOT_SU
            FsExecutionBackend.SHIZUKU -> ExecutionPrivilege.SHIZUKU
            FsExecutionBackend.STANDARD_IO -> ExecutionPrivilege.STANDARD_USER
        }
    }

    fun inferPrivilegeFromCommand(executorHint: String, backend: FsExecutionBackend? = null): ExecutionPrivilege {
        if (backend != null) return privilegeFromBackend(backend)
        val normalized = executorHint.lowercase()
        return when {
            normalized.contains("shizuku") -> ExecutionPrivilege.SHIZUKU
            normalized.startsWith("su") || normalized.contains("root") -> ExecutionPrivilege.ROOT_SU
            else -> ExecutionPrivilege.STANDARD_USER
        }
    }

    fun record(
        command: String,
        executionPath: String,
        privilege: ExecutionPrivilege,
        executorBinary: String,
        sourceModule: String,
        exitCode: Int,
        success: Boolean,
        durationMs: Long,
        stdout: String = "",
        stderr: String = "",
        timestampMillis: Long = System.currentTimeMillis()
    ): VerboseCommandRecord? {
        if (!_isVerboseEnabled.value) return null

        val cleanCommand = command.trim().ifEmpty { "<empty>" }
        val cleanPath = executionPath.trim().ifEmpty { "/" }
        val (dateStr, timeStr, fullStr) = synchronized(lock) {
            val d = Date(timestampMillis)
            Triple(dateFormatter.format(d), timeFormatter.format(d), fullFormatter.format(d))
        }

        val detectedPaths = extractTargetPaths(cleanCommand, cleanPath)
        val (categoryAr, riskLevel) = classifyCommand(cleanCommand)
        val uidContext = when (privilege) {
            ExecutionPrivilege.ROOT_SU -> "uid=0(root)"
            ExecutionPrivilege.SHIZUKU -> "uid=2000(shell/shizuku)"
            ExecutionPrivilege.STANDARD_USER -> "uid=app(untrusted_app)"
        }
        val statusText = if (success) "نجح التنفيذ (Exit 0)" else "فشل أو مقيّد (Exit $exitCode)"
        val notesAr = buildString {
            append("$statusText • ")
            append("الصلاحية: ${privilege.labelAr} ($uidContext) • ")
            append("المسار: $cleanPath • ")
            append("الأداة: $executorBinary • ")
            append("المدة: ${durationMs.coerceAtLeast(0L)} ms")
        }

        val record = VerboseCommandRecord(
            timestampMillis = timestampMillis,
            dateFormatted = dateStr,
            timeFormatted = timeStr,
            fullTimestampFormatted = fullStr,
            command = cleanCommand,
            executionPath = cleanPath,
            privilege = privilege,
            executorBinary = executorBinary,
            sourceModule = sourceModule,
            categoryAr = categoryAr,
            riskLevel = riskLevel,
            exitCode = exitCode,
            success = success,
            durationMs = durationMs.coerceAtLeast(0L),
            threadName = Thread.currentThread().name,
            uidContext = uidContext,
            detectedTargetPaths = detectedPaths,
            analysisNotesAr = notesAr,
            stdoutPreview = truncatePreview(stdout),
            stderrPreview = truncatePreview(stderr)
        )

        synchronized(lock) {
            val updated = (listOf(record) + _records.value).take(MAX_RECORDS)
            _records.value = updated
            _summary.value = computeSummary(updated)
            storageFile?.let { file ->
                saveToDiskLocked(file, updated)
            }
        }
        return record
    }

    fun extractTargetPaths(command: String, fallbackPath: String): List<String> {
        val found = linkedSetOf<String>()
        if (fallbackPath.startsWith("/")) {
            found.add(fallbackPath)
        }
        pathRegex.findAll(command).forEach { m ->
            val candidate = m.groupValues[1].trimEnd('\'', '"', ';', ')', ',')
            if (candidate.startsWith("/") && !candidate.startsWith("//") && candidate.length <= 260) {
                found.add(candidate)
            }
        }
        return found.take(8)
    }

    fun classifyCommand(command: String): Pair<String, CommandRiskLevel> {
        val lower = command.lowercase()
        return when {
            lower.contains("rm -") || lower.contains("dd ") || lower.contains("mount ") ||
                lower.contains("setenforce") || lower.contains("reboot") || lower.contains("mkfs") ->
                "عملية نظام خطرة / تعديل جذري" to CommandRiskLevel.CRITICAL

            lower.contains("chmod") || lower.contains("chown") ->
                "تعديل الأذونات والملكية" to if (lower.contains("777") || lower.contains("4755")) CommandRiskLevel.CRITICAL else CommandRiskLevel.ELEVATED

            lower.contains("pm ") || lower.contains("am ") || lower.contains("appops") ||
                lower.contains("dumpsys") || lower.contains("cmd ") ->
                "إدارة الحزم والخدمات" to if (lower.contains("uninstall") || lower.contains("disable") || lower.contains("install")) CommandRiskLevel.ELEVATED else CommandRiskLevel.INFO

            lower.contains("/sys/") || lower.contains("/proc/sys") ->
                "ضبط معاملات الكيرنال (sysfs/procfs)" to CommandRiskLevel.ELEVATED

            lower.contains("cp ") || lower.contains("mv ") || lower.contains("mkdir") ||
                lower.contains("touch ") || lower.contains("echo ") || lower.contains("> ") ->
                "تعديل أو إنشاء ملفات" to CommandRiskLevel.ELEVATED

            lower.contains("ls ") || lower.startsWith("ls") || lower.contains("cat ") ||
                lower.contains("head ") || lower.contains("find ") || lower.contains("id") ||
                lower.contains("uname") || lower.contains("stat ") || lower.contains("ps ") ->
                "استعراض وقراءة وتحليل" to CommandRiskLevel.INFO

            else ->
                "أمر طرفية مخصص" to CommandRiskLevel.ELEVATED
        }
    }

    fun formatReportText(recordsToExport: List<VerboseCommandRecord> = _records.value): String {
        val currentSummary = computeSummary(recordsToExport)
        val sb = StringBuilder()
        sb.appendLine("======================================================================")
        sb.appendLine("  toolsSA - Detailed Verbose Command Execution Analytics Report")
        sb.appendLine("  Generated At: ${synchronized(lock) { fullFormatter.format(Date()) }}")
        sb.appendLine("======================================================================")
        sb.appendLine("Total Commands : ${currentSummary.totalCommands}")
        sb.appendLine("Success / Fail : ${currentSummary.successCount} / ${currentSummary.failureCount} (${currentSummary.successRatePercent}%)")
        sb.appendLine("Avg Duration   : ${currentSummary.avgDurationMs} ms (Total: ${currentSummary.totalDurationMs} ms)")
        sb.appendLine("Privileges     : Root(su)=${currentSummary.rootCount}, Shizuku=${currentSummary.shizukuCount}, Standard=${currentSummary.standardCount}")
        sb.appendLine("Risk Breakdown : Critical=${currentSummary.criticalCount}, Elevated=${currentSummary.elevatedCount}")
        sb.appendLine("----------------------------------------------------------------------")
        recordsToExport.forEachIndexed { idx, rec ->
            sb.appendLine("#${idx + 1} [${rec.fullTimestampFormatted}] (${rec.durationMs} ms)")
            sb.appendLine("  Privilege   : ${rec.privilege.labelEn} (${rec.uidContext}) via ${rec.executorBinary}")
            sb.appendLine("  Exec Path   : ${rec.executionPath}")
            sb.appendLine("  Module      : ${rec.sourceModule} | Category: ${rec.categoryAr} | Risk: ${rec.riskLevel.name}")
            sb.appendLine("  Exit Status : ${if (rec.success) "SUCCESS" else "FAILED"} (exit=${rec.exitCode}) | Thread: ${rec.threadName}")
            sb.appendLine("  Command     : ${rec.command}")
            if (rec.detectedTargetPaths.isNotEmpty()) {
                sb.appendLine("  Paths Ref   : ${rec.detectedTargetPaths.joinToString(", ")}")
            }
            if (rec.stdoutPreview.isNotBlank()) {
                sb.appendLine("  Stdout      : ${rec.stdoutPreview.replace("\n", " | ")}")
            }
            if (rec.stderrPreview.isNotBlank()) {
                sb.appendLine("  Stderr      : ${rec.stderrPreview.replace("\n", " | ")}")
            }
            sb.appendLine("----------------------------------------------------------------------")
        }
        return sb.toString()
    }

    private fun truncatePreview(text: String): String {
        val clean = text.trim()
        if (clean.length <= MAX_OUTPUT_CHARS) return clean
        return clean.take(MAX_OUTPUT_CHARS) + "\n... [تم الاقتطاع عند $MAX_OUTPUT_CHARS حرف]"
    }

    private fun computeSummary(list: List<VerboseCommandRecord>): VerboseAuditSummary {
        if (list.isEmpty()) return VerboseAuditSummary()
        val total = list.size
        val successCount = list.count { it.success }
        val failureCount = total - successCount
        val totalDur = list.sumOf { it.durationMs }
        val avgDur = totalDur / total
        val pathCounts = list.groupingBy { it.executionPath }.eachCount()
            .entries.sortedByDescending { it.value }.take(6).map { it.key to it.value }
        val moduleCounts = list.groupingBy { it.sourceModule }.eachCount()
            .entries.sortedByDescending { it.value }.take(6).map { it.key to it.value }

        return VerboseAuditSummary(
            totalCommands = total,
            successCount = successCount,
            failureCount = failureCount,
            successRatePercent = ((successCount * 100.0) / total).toInt(),
            avgDurationMs = avgDur,
            totalDurationMs = totalDur,
            rootCount = list.count { it.privilege == ExecutionPrivilege.ROOT_SU },
            shizukuCount = list.count { it.privilege == ExecutionPrivilege.SHIZUKU },
            standardCount = list.count { it.privilege == ExecutionPrivilege.STANDARD_USER },
            criticalCount = list.count { it.riskLevel == CommandRiskLevel.CRITICAL },
            elevatedCount = list.count { it.riskLevel == CommandRiskLevel.ELEVATED },
            topPaths = pathCounts,
            topModules = moduleCounts
        )
    }

    private fun saveToDiskLocked(file: File, items: List<VerboseCommandRecord>) {
        runCatching {
            val arr = JSONArray()
            items.take(MAX_RECORDS).forEach { rec ->
                val obj = JSONObject()
                obj.put("id", rec.id)
                obj.put("timestampMillis", rec.timestampMillis)
                obj.put("dateFormatted", rec.dateFormatted)
                obj.put("timeFormatted", rec.timeFormatted)
                obj.put("fullTimestampFormatted", rec.fullTimestampFormatted)
                obj.put("command", rec.command)
                obj.put("executionPath", rec.executionPath)
                obj.put("privilege", rec.privilege.code)
                obj.put("executorBinary", rec.executorBinary)
                obj.put("sourceModule", rec.sourceModule)
                obj.put("categoryAr", rec.categoryAr)
                obj.put("riskLevel", rec.riskLevel.name)
                obj.put("exitCode", rec.exitCode)
                obj.put("success", rec.success)
                obj.put("durationMs", rec.durationMs)
                obj.put("threadName", rec.threadName)
                obj.put("uidContext", rec.uidContext)
                obj.put("detectedTargetPaths", JSONArray(rec.detectedTargetPaths))
                obj.put("analysisNotesAr", rec.analysisNotesAr)
                obj.put("stdoutPreview", rec.stdoutPreview)
                obj.put("stderrPreview", rec.stderrPreview)
                arr.put(obj)
            }
            file.writeText(arr.toString())
        }
    }

    private fun loadFromDiskLocked(file: File) {
        if (!file.exists()) return
        runCatching {
            val raw = file.readText()
            if (raw.isBlank()) return
            val arr = JSONArray(raw)
            val parsed = mutableListOf<VerboseCommandRecord>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val privCode = obj.optString("privilege", ExecutionPrivilege.STANDARD_USER.code)
                val priv = ExecutionPrivilege.entries.firstOrNull { it.code == privCode }
                    ?: ExecutionPrivilege.STANDARD_USER
                val riskName = obj.optString("riskLevel", CommandRiskLevel.INFO.name)
                val risk = CommandRiskLevel.entries.firstOrNull { it.name == riskName }
                    ?: CommandRiskLevel.INFO
                val pathsJson = obj.optJSONArray("detectedTargetPaths")
                val targetPaths = buildList {
                    if (pathsJson != null) {
                        for (j in 0 until pathsJson.length()) {
                            add(pathsJson.optString(j))
                        }
                    }
                }
                parsed.add(
                    VerboseCommandRecord(
                        id = obj.optString("id", UUID.randomUUID().toString()),
                        timestampMillis = obj.optLong("timestampMillis", System.currentTimeMillis()),
                        dateFormatted = obj.optString("dateFormatted", ""),
                        timeFormatted = obj.optString("timeFormatted", ""),
                        fullTimestampFormatted = obj.optString("fullTimestampFormatted", ""),
                        command = obj.optString("command", ""),
                        executionPath = obj.optString("executionPath", "/"),
                        privilege = priv,
                        executorBinary = obj.optString("executorBinary", "sh -c"),
                        sourceModule = obj.optString("sourceModule", "System"),
                        categoryAr = obj.optString("categoryAr", "أمر"),
                        riskLevel = risk,
                        exitCode = obj.optInt("exitCode", -1),
                        success = obj.optBoolean("success", false),
                        durationMs = obj.optLong("durationMs", 0L),
                        threadName = obj.optString("threadName", "main"),
                        uidContext = obj.optString("uidContext", ""),
                        detectedTargetPaths = targetPaths,
                        analysisNotesAr = obj.optString("analysisNotesAr", ""),
                        stdoutPreview = obj.optString("stdoutPreview", ""),
                        stderrPreview = obj.optString("stderrPreview", "")
                    )
                )
            }
            _records.value = parsed
            _summary.value = computeSummary(parsed)
        }
    }
}
