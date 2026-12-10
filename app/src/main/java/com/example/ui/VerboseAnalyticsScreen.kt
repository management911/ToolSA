package com.example.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PersonOutline
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.CommandRiskLevel
import com.example.data.ExecutionPrivilege
import com.example.data.VerboseAuditSummary
import com.example.data.VerboseCommandRecord

private enum class VerboseFilterMode(val labelAr: String, val labelEn: String) {
    ALL("الكل", "All"),
    ROOT_SU("Root (su)", "Root (su)"),
    SHIZUKU("Shizuku", "Shizuku"),
    STANDARD("مستخدم قياسي", "Standard"),
    SUCCESS("الناجحة", "Success"),
    FAILED("الفاشلة", "Failed"),
    CRITICAL("الحرجة", "Critical")
}

@Composable
fun VerboseAnalyticsScreen(
    viewModel: RomViewModel,
    appLanguage: String
) {
    val context = LocalContext.current
    val isRtl = appLanguage == "ar"
    val records by viewModel.verboseAuditRecords.collectAsStateWithLifecycle()
    val summary by viewModel.verboseAuditSummary.collectAsStateWithLifecycle()
    val isVerboseEnabled by viewModel.isVerboseAuditEnabled.collectAsStateWithLifecycle()

    var searchQuery by remember { mutableStateOf("") }
    var filterMode by remember { mutableStateOf(VerboseFilterMode.ALL) }
    var expandedRecordIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    val filteredRecords = remember(records, searchQuery, filterMode) {
        records.filter { rec ->
            val matchesFilter = when (filterMode) {
                VerboseFilterMode.ALL -> true
                VerboseFilterMode.ROOT_SU -> rec.privilege == ExecutionPrivilege.ROOT_SU
                VerboseFilterMode.SHIZUKU -> rec.privilege == ExecutionPrivilege.SHIZUKU
                VerboseFilterMode.STANDARD -> rec.privilege == ExecutionPrivilege.STANDARD_USER
                VerboseFilterMode.SUCCESS -> rec.success
                VerboseFilterMode.FAILED -> !rec.success
                VerboseFilterMode.CRITICAL -> rec.riskLevel == CommandRiskLevel.CRITICAL
            }
            if (!matchesFilter) return@filter false
            val q = searchQuery.trim()
            if (q.isEmpty()) true else {
                rec.command.contains(q, ignoreCase = true) ||
                    rec.executionPath.contains(q, ignoreCase = true) ||
                    rec.sourceModule.contains(q, ignoreCase = true) ||
                    rec.privilege.labelAr.contains(q, ignoreCase = true) ||
                    rec.fullTimestampFormatted.contains(q, ignoreCase = true) ||
                    rec.stdoutPreview.contains(q, ignoreCase = true) ||
                    rec.stderrPreview.contains(q, ignoreCase = true)
            }
        }
    }

    val exportReportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            viewModel.exportVerboseAuditReportToUri(uri, filteredRecords)
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("verbose_analytics_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Hero Verbose Header Card
        item(key = "verbose_hero_header") {
            Card(
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.38f)),
                colors = CardDefaults.cardColors(containerColor = Color.Transparent),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    Color(0xFF0F172A),
                                    Color(0xFF1E293B),
                                    Color(0xFF0B1120)
                                )
                            )
                        )
                        .padding(16.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Analytics,
                                        contentDescription = if (isRtl) "السجل التحليلي" else "Verbose Analytics",
                                        tint = Color(0xFF38BDF8),
                                        modifier = Modifier
                                            .padding(10.dp)
                                            .size(24.dp)
                                    )
                                }
                                Column {
                                    Text(
                                        text = if (isRtl) "مراقب التنفيذ التحليلي (Verbose)" else "Verbose Execution Analytics",
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFFF8FAFC)
                                    )
                                    Text(
                                        text = if (isRtl) {
                                            "تتبّع فوري بالوقت والتاريخ، الأمر المنفّذ، المسار، وصلاحية المستخدم."
                                        } else {
                                            "Live trace of date/time, executed commands, path & user privilege."
                                        },
                                        fontSize = 11.sp,
                                        color = Color(0xFF94A3B8)
                                    )
                                }
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = if (isVerboseEnabled) "ON" else "OFF",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                    color = if (isVerboseEnabled) Color(0xFF34D399) else Color(0xFFF87171),
                                    modifier = Modifier.padding(end = 6.dp)
                                )
                                Switch(
                                    checked = isVerboseEnabled,
                                    onCheckedChange = { viewModel.setVerboseAuditEnabled(it) },
                                    modifier = Modifier.testTag("verbose_toggle_switch")
                                )
                            }
                        }

                        // 4 KPI Metrics Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            VerboseKpiTile(
                                title = if (isRtl) "الأوامر" else "Total",
                                value = summary.totalCommands.toString(),
                                accent = Color(0xFF38BDF8),
                                modifier = Modifier.weight(1f)
                            )
                            VerboseKpiTile(
                                title = if (isRtl) "نسبة النجاح" else "Success",
                                value = "${summary.successRatePercent}%",
                                accent = Color(0xFF34D399),
                                modifier = Modifier.weight(1f)
                            )
                            VerboseKpiTile(
                                title = if (isRtl) "متوسط المدة" else "Avg Time",
                                value = "${summary.avgDurationMs}ms",
                                accent = Color(0xFFFBBF24),
                                modifier = Modifier.weight(1f)
                            )
                            VerboseKpiTile(
                                title = if (isRtl) "حساسة" else "Critical",
                                value = summary.criticalCount.toString(),
                                accent = Color(0xFFF87171),
                                modifier = Modifier.weight(1f)
                            )
                        }

                        // Action Buttons Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    exportReportLauncher.launch("toolsSA_verbose_audit_${System.currentTimeMillis()}.txt")
                                },
                                enabled = filteredRecords.isNotEmpty(),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, Color(0xFF38BDF8).copy(alpha = 0.55f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("verbose_export_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Download,
                                    contentDescription = "تصدير التقرير",
                                    tint = Color(0xFF38BDF8),
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (isRtl) "تصدير التقرير" else "Export Report",
                                    fontSize = 11.sp,
                                    color = Color(0xFFE2E8F0)
                                )
                            }

                            OutlinedButton(
                                onClick = { viewModel.clearVerboseAuditLogs() },
                                enabled = records.isNotEmpty(),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, Color(0xFFF87171).copy(alpha = 0.5f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("verbose_clear_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DeleteSweep,
                                    contentDescription = "مسح السجل",
                                    tint = Color(0xFFF87171),
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (isRtl) "مسح السجل" else "Clear Logs",
                                    fontSize = 11.sp,
                                    color = Color(0xFFFECACA)
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. Privilege & Execution Path Breakdown Card
        item(key = "verbose_privilege_breakdown") {
            PrivilegeBreakdownCard(
                summary = summary,
                isRtl = isRtl,
                onPathSelected = { selectedPath -> searchQuery = selectedPath }
            )
        }

        // 3. Search & Filter Bar
        item(key = "verbose_search_and_filters") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = if (isRtl) "ابحث في الأمر أو المسار أو الصلاحية أو المخرجات..." else "Filter by command, path, privilege or output...",
                            fontSize = 12.sp
                        )
                    },
                    leadingIcon = {
                        Icon(Icons.Default.Search, contentDescription = "بحث")
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { searchQuery = "" },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "مسح البحث")
                            }
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("verbose_search_input")
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    VerboseFilterMode.entries.forEach { mode ->
                        FilterChip(
                            selected = filterMode == mode,
                            onClick = { filterMode = mode },
                            label = {
                                Text(
                                    text = if (isRtl) mode.labelAr else mode.labelEn,
                                    fontSize = 11.sp,
                                    fontWeight = if (filterMode == mode) FontWeight.Bold else FontWeight.Medium
                                )
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("verbose_filter_${mode.name.lowercase()}")
                        )
                    }
                }
            }
        }

        // 4. Empty state OR List of Verbose Command Records
        if (filteredRecords.isEmpty()) {
            item(key = "verbose_empty_state") {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    ),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("verbose_empty_state")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Terminal,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(38.dp)
                        )
                        Text(
                            text = if (isRtl) "لا توجد أوامر مسجلة مطابقة حالياً" else "No matching executed commands yet",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (isRtl) {
                                "يتم تسجيل أي أمر يُنفّذ في الطرفية أو المستكشف أو مدير MT أو الكيرنال أو مدير التطبيقات تلقائياً مع الوقت والتاريخ والمسار والصلاحية."
                            } else {
                                "Commands executed across Terminal, Explorer, MT Manager, Kernel Tuner, and App Manager appear here automatically."
                            },
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(filteredRecords, key = { it.id }) { record ->
                val isExpanded = expandedRecordIds.contains(record.id)
                VerboseRecordCard(
                    record = record,
                    isExpanded = isExpanded,
                    isRtl = isRtl,
                    onToggleExpand = {
                        expandedRecordIds = if (isExpanded) {
                            expandedRecordIds - record.id
                        } else {
                            expandedRecordIds + record.id
                        }
                    },
                    onCopyRecord = {
                        copyTextToClipboard(
                            context = context,
                            label = "Verbose Command Trace",
                            text = buildSingleRecordClipboardText(record)
                        )
                    }
                )
            }
        }
    }
}

@Composable
private fun VerboseKpiTile(
    title: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Color(0xFF020617).copy(alpha = 0.68f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                color = accent,
                maxLines = 1
            )
            Text(
                text = title,
                fontSize = 10.sp,
                color = Color(0xFFCBD5E1),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PrivilegeBreakdownCard(
    summary: VerboseAuditSummary,
    isRtl: Boolean,
    onPathSelected: (String) -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = if (isRtl) "توزيع الصلاحيات ومسارات التنفيذ الأكثر نشاطاً" else "Privilege Distribution & Active Execution Paths",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )

            // Proportional Privilege Bar
            val total = summary.totalCommands.coerceAtLeast(1)
            val rootW = (summary.rootCount.toFloat() / total).coerceAtLeast(if (summary.rootCount > 0) 0.05f else 0f)
            val shizukuW = (summary.shizukuCount.toFloat() / total).coerceAtLeast(if (summary.shizukuCount > 0) 0.05f else 0f)
            val stdW = (summary.standardCount.toFloat() / total).coerceAtLeast(if (summary.standardCount > 0) 0.05f else 0f)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
            ) {
                if (summary.rootCount > 0) {
                    Box(modifier = Modifier.weight(rootW).height(10.dp).background(Color(0xFFEF4444)))
                }
                if (summary.shizukuCount > 0) {
                    Box(modifier = Modifier.weight(shizukuW).height(10.dp).background(Color(0xFF0EA5E9)))
                }
                if (summary.standardCount > 0) {
                    Box(modifier = Modifier.weight(stdW).height(10.dp).background(Color(0xFF10B981)))
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                PrivilegeCountLegend("Root (su)", summary.rootCount, Color(0xFFEF4444))
                PrivilegeCountLegend("Shizuku", summary.shizukuCount, Color(0xFF0EA5E9))
                PrivilegeCountLegend(if (isRtl) "مستخدم عادي" else "Standard", summary.standardCount, Color(0xFF10B981))
            }

            if (summary.topPaths.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.FolderOpen,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    summary.topPaths.forEach { (path, count) ->
                        AssistChip(
                            onClick = { onPathSelected(path) },
                            label = {
                                Text(
                                    text = "$path ($count)",
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PrivilegeCountLegend(label: String, count: Int, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(modifier = Modifier.size(9.dp).clip(CircleShape).background(color))
        Text(
            text = "$label: $count",
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun VerboseRecordCard(
    record: VerboseCommandRecord,
    isExpanded: Boolean,
    isRtl: Boolean,
    onToggleExpand: () -> Unit,
    onCopyRecord: () -> Unit
) {
    val privColor = when (record.privilege) {
        ExecutionPrivilege.ROOT_SU -> Color(0xFFEF4444)
        ExecutionPrivilege.SHIZUKU -> Color(0xFF0EA5E9)
        ExecutionPrivilege.STANDARD_USER -> Color(0xFF10B981)
    }
    val privIcon = when (record.privilege) {
        ExecutionPrivilege.ROOT_SU -> Icons.Default.Security
        ExecutionPrivilege.SHIZUKU -> Icons.Default.AdminPanelSettings
        ExecutionPrivilege.STANDARD_USER -> Icons.Default.PersonOutline
    }
    val statusColor = if (record.success) Color(0xFF10B981) else Color(0xFFEF4444)
    val riskColor = when (record.riskLevel) {
        CommandRiskLevel.CRITICAL -> Color(0xFFDC2626)
        CommandRiskLevel.ELEVATED -> Color(0xFFF59E0B)
        CommandRiskLevel.INFO -> Color(0xFF38BDF8)
    }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = 1.dp,
            color = if (isExpanded) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggleExpand)
            .testTag("verbose_record_card")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Top Row: Date + Exact Time + Duration + Expand Icon
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.Schedule,
                        contentDescription = "الوقت والتاريخ",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "${record.dateFormatted}  ${record.timeFormatted}",
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = statusColor.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.4f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = if (record.success) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                                contentDescription = null,
                                tint = statusColor,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = "Exit ${record.exitCode}",
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = statusColor
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = "${record.durationMs}ms",
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }

                    Icon(
                        imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (isExpanded) "طي التفاصيل" else "توسيع التفاصيل",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            // Privilege + Source Module + Risk Badge Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = privColor.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, privColor.copy(alpha = 0.45f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(privIcon, contentDescription = null, tint = privColor, modifier = Modifier.size(13.dp))
                        Text(
                            text = "${if (isRtl) record.privilege.labelAr else record.privilege.labelEn} (${record.executorBinary})",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = privColor
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = riskColor.copy(alpha = 0.13f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        if (record.riskLevel == CommandRiskLevel.CRITICAL) {
                            Icon(Icons.Default.WarningAmber, contentDescription = null, tint = riskColor, modifier = Modifier.size(12.dp))
                        }
                        Text(
                            text = record.categoryAr,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = riskColor
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
                ) {
                    Text(
                        text = record.sourceModule,
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
            }

            // Execution Path Line
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Default.FolderOpen,
                    contentDescription = "مسار التنفيذ",
                    tint = Color(0xFFFBBF24),
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = if (isRtl) "مسار التنفيذ:" else "Path:",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = record.executionPath,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = if (isExpanded) 4 else 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }

            // Executed Command Code Box
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Color(0xFF0B1120),
                border = BorderStroke(1.dp, Color(0xFF1E293B)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "$ ${record.command}",
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = Color(0xFFE2E8F0),
                    maxLines = if (isExpanded) 12 else 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(10.dp)
                )
            }

            // Expandable Deep Verbose Analysis Details
            AnimatedVisibility(
                visible = isExpanded,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = record.analysisNotesAr,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "UID Context: ${record.uidContext} | Thread: ${record.threadName}",
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (record.detectedTargetPaths.isNotEmpty()) {
                                Text(
                                    text = "المسارات المكتشفة بالأمر: ${record.detectedTargetPaths.joinToString(" ، ")}",
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    if (record.stdoutPreview.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xFF052E16).copy(alpha = 0.85f),
                            border = BorderStroke(1.dp, Color(0xFF10B981).copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = "STDOUT:",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                    color = Color(0xFF34D399)
                                )
                                Text(
                                    text = record.stdoutPreview,
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = Color(0xFFECFDF5)
                                )
                            }
                        }
                    }

                    if (record.stderrPreview.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xFF450A0A).copy(alpha = 0.85f),
                            border = BorderStroke(1.dp, Color(0xFFEF4444).copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = "STDERR:",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                    color = Color(0xFFFCA5A5)
                                )
                                Text(
                                    text = record.stderrPreview,
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = Color(0xFFFEF2F2)
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        OutlinedButton(
                            onClick = onCopyRecord,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("verbose_copy_record_button")
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = "نسخ تفاصيل الأمر", modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (isRtl) "نسخ التحليل الكامل للأمر" else "Copy Full Trace", fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }
}

private fun buildSingleRecordClipboardText(record: VerboseCommandRecord): String {
    return buildString {
        appendLine("Timestamp: ${record.fullTimestampFormatted}")
        appendLine("Privilege: ${record.privilege.labelEn} (${record.uidContext}) via ${record.executorBinary}")
        appendLine("Module: ${record.sourceModule} | Risk: ${record.riskLevel.name}")
        appendLine("Execution Path: ${record.executionPath}")
        appendLine("Command: ${record.command}")
        appendLine("Exit Code: ${record.exitCode} (${if (record.success) "SUCCESS" else "FAILED"}) | Duration: ${record.durationMs} ms")
        if (record.detectedTargetPaths.isNotEmpty()) {
            appendLine("Target Paths: ${record.detectedTargetPaths.joinToString(", ")}")
        }
        if (record.stdoutPreview.isNotBlank()) {
            appendLine("--- STDOUT ---")
            appendLine(record.stdoutPreview)
        }
        if (record.stderrPreview.isNotBlank()) {
            appendLine("--- STDERR ---")
            appendLine(record.stderrPreview)
        }
    }
}

private fun copyTextToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "تم نسخ التفاصيل التحليلية للأمر.", Toast.LENGTH_SHORT).show()
}
