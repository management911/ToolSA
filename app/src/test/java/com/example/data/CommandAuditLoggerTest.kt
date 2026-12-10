package com.example.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CommandAuditLoggerTest {

    @Before
    fun resetLogs() {
        CommandAuditLogger.setVerboseEnabled(true)
        CommandAuditLogger.clearLogs()
    }

    @Test
    fun record_capturesDateTimePathPrivilegeAndAnalysisMetrics() {
        val rec1 = CommandAuditLogger.record(
            command = "chmod 755 /system/bin/custom_tool",
            executionPath = "/system/bin",
            privilege = ExecutionPrivilege.ROOT_SU,
            executorBinary = "su -c",
            sourceModule = "المستكشف (Explorer FS)",
            exitCode = 0,
            success = true,
            durationMs = 24L,
            stdout = "Permissions updated",
            stderr = ""
        )
        assertNotNull(rec1)
        assertTrue(rec1!!.dateFormatted.matches(Regex("\\d{4}-\\d{2}-\\d{2}")))
        assertTrue(rec1.timeFormatted.matches(Regex("\\d{2}:\\d{2}:\\d{2}\\.\\d{3}")))
        assertEquals("/system/bin", rec1.executionPath)
        assertEquals(ExecutionPrivilege.ROOT_SU, rec1.privilege)
        assertEquals("uid=0(root)", rec1.uidContext)
        assertEquals(CommandRiskLevel.ELEVATED, rec1.riskLevel)
        assertTrue(rec1.detectedTargetPaths.contains("/system/bin"))
        assertTrue(rec1.detectedTargetPaths.contains("/system/bin/custom_tool"))

        val rec2 = CommandAuditLogger.record(
            command = "ls -la /proc",
            executionPath = "/proc",
            privilege = ExecutionPrivilege.SHIZUKU,
            executorBinary = "shizuku:newProcess(sh -c)",
            sourceModule = "الطرفية التفاعلية (Terminal Pro)",
            exitCode = 1,
            success = false,
            durationMs = 12L,
            stdout = "",
            stderr = "Permission denied"
        )
        assertNotNull(rec2)
        assertEquals(ExecutionPrivilege.SHIZUKU, rec2!!.privilege)
        assertEquals(CommandRiskLevel.INFO, rec2.riskLevel)
        assertFalse(rec2.success)

        val summary = CommandAuditLogger.summary.value
        assertEquals(2, summary.totalCommands)
        assertEquals(1, summary.successCount)
        assertEquals(1, summary.failureCount)
        assertEquals(50, summary.successRatePercent)
        assertEquals(18L, summary.avgDurationMs)
        assertEquals(1, summary.rootCount)
        assertEquals(1, summary.shizukuCount)
        assertEquals(0, summary.standardCount)

        val report = CommandAuditLogger.formatReportText()
        assertTrue(report.contains("chmod 755 /system/bin/custom_tool"))
        assertTrue(report.contains("/system/bin"))
        assertTrue(report.contains("Root (su / UID 0)"))
        assertTrue(report.contains("ls -la /proc"))
        assertTrue(report.contains("Shizuku (ADB / UID 2000)"))
    }

    @Test
    fun setVerboseEnabledFalse_skipsRecordingUntilReEnabled() {
        CommandAuditLogger.setVerboseEnabled(false)
        val skipped = CommandAuditLogger.record(
            command = "id",
            executionPath = "/",
            privilege = ExecutionPrivilege.STANDARD_USER,
            executorBinary = "sh -c",
            sourceModule = "Test",
            exitCode = 0,
            success = true,
            durationMs = 5L
        )
        assertNull(skipped)
        assertEquals(0, CommandAuditLogger.records.value.size)

        CommandAuditLogger.setVerboseEnabled(true)
        val recorded = CommandAuditLogger.record(
            command = "rm -rf /data/local/tmp/cache",
            executionPath = "/data/local/tmp",
            privilege = ExecutionPrivilege.ROOT_SU,
            executorBinary = "su -c",
            sourceModule = "Test",
            exitCode = 0,
            success = true,
            durationMs = 10L
        )
        assertNotNull(recorded)
        assertEquals(CommandRiskLevel.CRITICAL, recorded!!.riskLevel)
        assertEquals(1, CommandAuditLogger.records.value.size)
    }
}
