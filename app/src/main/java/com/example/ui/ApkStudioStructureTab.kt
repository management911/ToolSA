package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.ApkArchiveEntryItem
import com.example.data.ApkExtractedEndpoint
import com.example.data.ApkSavedProjectItem
import com.example.data.ApkSecurityAuditReport
import com.example.data.ApkSignatureVerification
import com.example.data.ApkSnapshotInfo
import com.example.data.ApkStructureBreakdown
import com.example.data.ZipAlignmentReport
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ZipAlignVerificationCard(
    report: ZipAlignmentReport,
    isRtl: Boolean,
    onRunZipAlign: () -> Unit
) {
    val okColor = if (report.isFullyAligned) Color(0xFF10B981) else Color(0xFFF59E0B)
    Card(
        colors = CardDefaults.cardColors(containerColor = okColor.copy(alpha = 0.09f)),
        border = BorderStroke(1.dp, okColor.copy(alpha = 0.45f)),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().testTag("zipalign_verification_card")
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(
                    imageVector = if (report.isFullyAligned) Icons.Default.Verified else Icons.Default.Warning,
                    contentDescription = null,
                    tint = okColor,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = if (isRtl) "فحص محاذاة Zipalign (Android 11+)" else "Zipalign Binary Verification",
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    color = okColor,
                    modifier = Modifier.weight(1f)
                )
                if (!report.isFullyAligned) {
                    TextButton(
                        onClick = onRunZipAlign,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Text(if (isRtl) "إصلاح الآن" else "Fix Now", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Text(report.summary, fontSize = 11.sp)
            Text(
                text = "ARSC 4B-Aligned: ${if (report.arscIsStoredAndAligned) "✓" else "✗"}  •  .so 4KB-Aligned: ${if (report.nativeLibs4KbAligned) "✓" else "✗"}  •  Stored: ${report.alignedCount}/${report.storedEntries}",
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (report.unalignedEntries.isNotEmpty()) {
                Text(
                    text = report.unalignedEntries.take(3).joinToString(" • "),
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = Color(0xFFD97706)
                )
            }
        }
    }
}

@Composable
fun ApkSafetySnapshotsCard(
    snapshots: List<ApkSnapshotInfo>,
    isRtl: Boolean,
    onCreateSnapshot: () -> Unit,
    onRestoreSnapshot: (ApkSnapshotInfo) -> Unit
) {
    val timeFmt = remember { SimpleDateFormat("MM-dd HH:mm:ss", Locale.US) }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f)),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().testTag("apk_safety_snapshots_card")
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.History, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isRtl) "نقاط الأمان والتراجع التلقائية (${snapshots.size})" else "Safety Snapshots & Rollback (${snapshots.size})",
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                    Text(
                        text = if (isRtl) "يتم حفظ نسخة تلقائياً قبل أي تعديل DEX/ARSC/Manifest أو حذف." else "Auto-saved before destructive edits.",
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                FilledTonalButton(
                    onClick = onCreateSnapshot,
                    modifier = Modifier.minimumInteractiveComponentSize().testTag("studio_create_snapshot_btn")
                ) {
                    Icon(Icons.Default.Backup, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(if (isRtl) "نسخة الآن" else "Snapshot", fontSize = 11.sp)
                }
            }

            if (snapshots.isEmpty()) {
                Text(
                    text = if (isRtl) "لا توجد لقطات محفوظة لهذه الحزمة بعد." else "No snapshots saved yet.",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                snapshots.take(6).forEach { snap ->
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(snap.reason, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                text = "${timeFmt.format(Date(snap.createdAt))} • ${formatBytesCompact(snap.sizeBytes)}",
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedButton(
                            onClick = { onRestoreSnapshot(snap) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.minimumInteractiveComponentSize().testTag("restore_snapshot_${snap.id}")
                        ) {
                            Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (isRtl) "استعادة" else "Restore", fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ApkInstallReadinessBannerCard(
    sigVerif: ApkSignatureVerification?,
    alignment: ZipAlignmentReport?,
    isRtl: Boolean,
    onSignAndAlignNow: () -> Unit
) {
    val sigHealthy = sigVerif != null && sigVerif.isSignedV1 && sigVerif.hasV2V3Block && sigVerif.tamperedOrMissing.isEmpty()
    val alignHealthy = alignment?.isFullyAligned != false
    if (sigHealthy && alignHealthy) return

    val issueText = buildList {
        if (sigVerif == null || !sigVerif.isSignedV1) {
            add(if (isRtl) "الحزمة غير موقعة" else "APK is unsigned")
        } else if (!sigVerif.hasV2V3Block) {
            add(if (isRtl) "ينقص توقيع V2 لأندرويد 11+" else "Missing V2 signature (Android 11+)")
        } else if (sigVerif.tamperedOrMissing.isNotEmpty()) {
            add(if (isRtl) "تم تعديل ${sigVerif.tamperedOrMissing.size} ملفات وتحتاج إعادة توقيع" else "${sigVerif.tamperedOrMissing.size} modified entries need re-signing")
        }
        if (!alignHealthy) {
            add(if (isRtl) "تحتاج محاذاة Zipalign" else "Zipalign needed")
        }
    }.joinToString(" • ")

    val warnColor = Color(0xFFEF4444)
    Card(
        colors = CardDefaults.cardColors(containerColor = warnColor.copy(alpha = 0.11f)),
        border = BorderStroke(1.dp, warnColor.copy(alpha = 0.55f)),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().testTag("apk_readiness_warning_card")
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Default.SecurityUpdateWarning, contentDescription = null, tint = warnColor)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isRtl) "الحزمة غير جاهزة للتثبيت بعد التعديل!" else "APK Not Ready for Install Yet!",
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    color = warnColor
                )
                Text(issueText, fontSize = 11.sp)
            }
            Button(
                onClick = onSignAndAlignNow,
                modifier = Modifier.minimumInteractiveComponentSize().testTag("studio_fix_sign_align_now_btn")
            ) {
                Text(if (isRtl) "توقيع ومحاذاة" else "Sign & Align", fontSize = 11.sp)
            }
        }
    }
}

@Composable
fun ApkSavedProjectsVaultCard(
    savedApks: List<ApkSavedProjectItem>,
    activePath: String?,
    isRtl: Boolean,
    onRefresh: () -> Unit,
    onOpenApk: (String) -> Unit,
    onSaveToDownloads: (String) -> Unit,
    onInstallApk: (String) -> Unit,
    onDeleteApk: (String) -> Unit
) {
    val timeFmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.US) }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f)),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().testTag("apk_saved_vault_card")
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.FolderSpecial, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (isRtl) "خزنة ملفات APK المحفوظة (${savedApks.size})" else "Saved APK Projects (${savedApks.size})",
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onRefresh, modifier = Modifier.minimumInteractiveComponentSize()) {
                    Icon(Icons.Default.Refresh, contentDescription = if (isRtl) "تحديث" else "Refresh", modifier = Modifier.size(18.dp))
                }
            }
            if (savedApks.isEmpty()) {
                Text(
                    text = if (isRtl) "ستظهر هنا الحزم التي قمت بفتحها أو تعديلها أو توقيعها للوصول السريع." else "Opened, modified, or signed APKs appear here for quick access.",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                savedApks.take(10).forEach { item ->
                    val isActive = activePath == item.filePath
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenApk(item.filePath) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.fileName + if (isActive) (if (isRtl) " (مفتوح)" else " (Active)") else "",
                                fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
                                fontSize = 11.sp,
                                color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${formatBytesCompact(item.sizeBytes)} • ${timeFmt.format(Date(item.lastModified))}" + if (item.isSignedNameHint) " • Signed" else "",
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { onSaveToDownloads(item.filePath) }, modifier = Modifier.minimumInteractiveComponentSize()) {
                            Icon(Icons.Default.SaveAlt, contentDescription = if (isRtl) "حفظ بالتنزيلات" else "Save", modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { onInstallApk(item.filePath) }, modifier = Modifier.minimumInteractiveComponentSize()) {
                            Icon(Icons.Default.InstallMobile, contentDescription = if (isRtl) "تثبيت" else "Install", modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { onDeleteApk(item.filePath) }, modifier = Modifier.minimumInteractiveComponentSize()) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = if (isRtl) "حذف" else "Delete", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ApkStructureSafetyTab(
    targetPath: String?,
    structure: ApkStructureBreakdown?,
    securityAudit: ApkSecurityAuditReport?,
    archiveEntries: List<ApkArchiveEntryItem>,
    endpoints: List<ApkExtractedEndpoint>,
    isRtl: Boolean,
    onCopyAnalysisReport: () -> Unit,
    onExportAnalysisReport: () -> Unit,
    onTrimAbisAndSign: (Set<String>) -> Unit,
    onPreviewEntry: (String) -> Unit,
    onRequestInjectEntry: (initialPath: String) -> Unit,
    onDeleteEntry: (String) -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var entryFilter by remember { mutableStateOf("") }
    var selectedAbisToRemove by remember(structure) { mutableStateOf<Set<String>>(emptySet()) }
    var showAllEndpoints by remember { mutableStateOf(false) }

    if (targetPath == null || structure == null) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text(
                text = if (isRtl) "افتح ملف APK لاستعراض البنية، المعماريات، الروابط، ومدير الأرشيف." else "Open an APK file to inspect structure, ABIs, endpoints, and entries.",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    val filteredEntries = remember(archiveEntries, entryFilter) {
        if (entryFilter.isBlank()) archiveEntries.take(150)
        else archiveEntries.filter { it.path.contains(entryFilter, ignoreCase = true) }.take(150)
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 0. Security & Manifest Audit Summary + Report Export
        securityAudit?.let { audit ->
            val healthy = audit.isSignatureHealthy && audit.isZipAligned && !audit.isDebuggable
            val accent = if (healthy) Color(0xFF10B981) else Color(0xFFF59E0B)
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f)),
                border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().testTag("apk_security_audit_card")
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Default.Shield, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                        Text(
                            text = if (isRtl) "فحص الأمان والصلاحيات" else "Security & Manifest Audit",
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Text(audit.summaryBadgeAr, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = accent)
                    Text(
                        text = if (isRtl) {
                            "الصلاحيات: ${audit.permissions.size} (حساسة: ${audit.sensitivePermissions.size}) • مكونات مصدرة: ${audit.exportedComponentsCount} • debuggable=${audit.isDebuggable} • allowBackup=${audit.allowsBackup}"
                        } else {
                            "Permissions: ${audit.permissions.size} (sensitive: ${audit.sensitivePermissions.size}) • exported=${audit.exportedComponentsCount} • debuggable=${audit.isDebuggable}"
                        },
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    audit.recommendationsAr.forEach { rec ->
                        Text("• $rec", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurface)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = onCopyAnalysisReport,
                            modifier = Modifier.weight(1f).minimumInteractiveComponentSize().testTag("studio_copy_report_btn")
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (isRtl) "نسخ التقرير" else "Copy Report", fontSize = 11.sp)
                        }
                        FilledTonalButton(
                            onClick = onExportAnalysisReport,
                            modifier = Modifier.weight(1f).minimumInteractiveComponentSize().testTag("studio_export_report_btn")
                        ) {
                            Icon(Icons.Default.SaveAlt, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (isRtl) "حفظ التقرير (.txt)" else "Save Report", fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        // 1. Structure Breakdown
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f)),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().testTag("apk_structure_breakdown_card")
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = if (isRtl) "تفصيل حجم ومكونات APK (${structure.totalFiles} ملف • ${formatBytesCompact(structure.totalCompressedBytes)})" else "APK Size Breakdown (${structure.totalFiles} files)",
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
                val total = structure.totalCompressedBytes.coerceAtLeast(1L).toFloat()
                val segments = listOf(
                    Triple("DEX Bytecode", structure.dexBytes, Color(0xFF3B82F6)),
                    Triple("Native (.so)", structure.nativeBytes, Color(0xFF10B981)),
                    Triple("res/ Resources", structure.resBytes, Color(0xFF8B5CF6)),
                    Triple("assets/", structure.assetsBytes, Color(0xFFF59E0B)),
                    Triple("resources.arsc", structure.arscBytes, Color(0xFFEC4899)),
                    Triple("META-INF / Other", structure.metaInfBytes + structure.otherBytes, Color(0xFF6B7280))
                ).filter { it.second > 0L }

                segments.forEach { (label, bytes, color) ->
                    val frac = (bytes / total).coerceIn(0f, 1f)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(label, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                            Text("${formatBytesCompact(bytes)} (${(frac * 100).toInt()}%)", fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                        }
                        LinearProgressIndicator(
                            progress = { frac },
                            color = color,
                            trackColor = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth().height(6.dp)
                        )
                    }
                }
            }
        }

        // 2. Safe ABI / Native .so Trimmer
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f)),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().testTag("apk_abi_trimmer_card")
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = if (isRtl) "تقليص معماريات المعالج الآمن (ABI Trimmer):" else "Safe ABI / Native Library Trimmer:",
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
                if (structure.abis.isEmpty()) {
                    Text(
                        text = if (isRtl) "هذا التطبيق نقي Java/Kotlin ولا يحتوي مكتبات أصلية (lib/*.so)." else "No native lib/*.so directories found.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        text = if (isRtl) "حدد المعماريات غير المطلوبة لتقليل حجم APK مع إعادة التوقيع والمحاذاة تلقائياً:" else "Select unused ABIs to remove cleanly + re-sign:",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    structure.abis.forEach { abi ->
                        val checked = abi.abiName in selectedAbisToRemove
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedAbisToRemove = if (checked) selectedAbisToRemove - abi.abiName else selectedAbisToRemove + abi.abiName
                                },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { on ->
                                    selectedAbisToRemove = if (on) selectedAbisToRemove + abi.abiName else selectedAbisToRemove - abi.abiName
                                },
                                modifier = Modifier.testTag("abi_checkbox_${abi.abiName}")
                            )
                            Text(abi.abiName, fontWeight = FontWeight.Bold, fontSize = 12.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
                            Text("${abi.libCount} .so • ${formatBytesCompact(abi.totalBytes)}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    val keepOneWarning = structure.abis.size > 1 && selectedAbisToRemove.size >= structure.abis.size
                    if (keepOneWarning) {
                        Text(
                            text = if (isRtl) "تحذير: يُفضل إبقاء معمارية واحدة على الأقل مثل arm64-v8a." else "Warning: Keep at least one ABI such as arm64-v8a.",
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    Button(
                        onClick = { onTrimAbisAndSign(selectedAbisToRemove) },
                        enabled = selectedAbisToRemove.isNotEmpty() && !keepOneWarning,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("trim_abis_sign_btn")
                    ) {
                        Icon(Icons.Default.ContentCut, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (isRtl) "حذف المعماريات المحددة + توقيع آمن" else "Trim Selected ABIs & Re-Sign", fontSize = 12.sp)
                    }
                }
            }
        }

        // 3. Extracted URLs / Deep-Links / Content URIs
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f)),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().testTag("apk_endpoints_card")
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (isRtl) "الروابط و Deep-Links المستخرجة (${endpoints.size})" else "Extracted URLs & Deep-Links (${endpoints.size})",
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        modifier = Modifier.weight(1f)
                    )
                    if (endpoints.size > 8) {
                        TextButton(onClick = { showAllEndpoints = !showAllEndpoints }) {
                            Text(if (showAllEndpoints) (if (isRtl) "أقل" else "Less") else (if (isRtl) "الكل" else "All"), fontSize = 11.sp)
                        }
                    }
                }
                if (endpoints.isEmpty()) {
                    Text(
                        text = if (isRtl) "لم يتم رصد روابط في المصادر المحللة." else "No endpoints detected.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    val shown = if (showAllEndpoints) endpoints.take(80) else endpoints.take(8)
                    shown.forEach { ep ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { clipboard.setText(AnnotatedString(ep.value)) }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Surface(color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f), shape = RoundedCornerShape(4.dp)) {
                                Text(ep.category, fontSize = 9.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(ep.value, fontSize = 11.sp, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(ep.source, fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Icon(Icons.Default.ContentCopy, contentDescription = if (isRtl) "نسخ" else "Copy", modifier = Modifier.size(14.dp))
                        }
                    }
                }
            }
        }

        // 4. Internal APK Archive Explorer (Preview, Inject/Replace, Safe Delete)
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f)),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().testTag("apk_internal_entries_card")
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (isRtl) "مستعرض ملفات الحزمة (${archiveEntries.size})" else "APK Archive Entries (${archiveEntries.size})",
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        modifier = Modifier.weight(1f)
                    )
                    FilledTonalButton(
                        onClick = { onRequestInjectEntry("assets/custom_file.txt") },
                        modifier = Modifier.minimumInteractiveComponentSize().testTag("studio_inject_new_entry_btn")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (isRtl) "حقن ملف" else "Inject", fontSize = 11.sp)
                    }
                }

                OutlinedTextField(
                    value = entryFilter,
                    onValueChange = { entryFilter = it },
                    label = { Text(if (isRtl) "فلترة الملفات داخل APK (مثلاً assets/ أو .xml)" else "Filter entries (e.g. assets/ or .xml)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("studio_entries_filter_input")
                )

                filteredEntries.forEach { item ->
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPreviewEntry(item.path) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.path, fontSize = 11.sp, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                text = "${formatBytesCompact(item.sizeBytes)} • ${if (item.isStored) "STORED" else "DEFLATED"}",
                                fontSize = 9.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = { onRequestInjectEntry(item.path) },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.Default.SwapHoriz, contentDescription = if (isRtl) "استبدال" else "Replace", modifier = Modifier.size(18.dp))
                        }
                        IconButton(
                            onClick = { onDeleteEntry(item.path) },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = if (isRtl) "حذف" else "Delete", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

private fun formatBytesCompact(bytes: Long): String {
    return when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024f)
        else -> String.format(Locale.US, "%.2f MB", bytes / (1024f * 1024f))
    }
}
