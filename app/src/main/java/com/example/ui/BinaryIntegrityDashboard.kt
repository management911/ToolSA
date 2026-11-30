package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.BinaryComparisonReport
import com.example.data.BinaryVerificationReport

private val StatusSuccessGreen = Color(0xFF10B981)
private val StatusFailedRed = Color(0xFFEF4444)
private val StatusPendingAmber = Color(0xFFF59E0B)

enum class VerificationDashboardStatus {
    PENDING,
    SUCCESS,
    FAILED
}

@Composable
fun BinaryIntegrityDashboard(
    targetPath: String,
    beforeReport: BinaryVerificationReport?,
    afterReport: BinaryVerificationReport?,
    comparisonReport: BinaryComparisonReport?,
    isVerifying: Boolean,
    appLanguage: String,
    onTargetPathChanged: (String) -> Unit,
    onJumpToVendorLib64: () -> Unit,
    onScanBefore: () -> Unit,
    onVerifyAfter: () -> Unit,
    onPickBeforeFile: () -> Unit,
    onPickAfterFile: () -> Unit,
    onReset: () -> Unit,
    onOpenBinaryReader: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var expanded by rememberSaveable { mutableStateOf(true) }
    val isArabic = appLanguage == "ar"
    val clipboard = LocalClipboardManager.current

    val dashboardStatus = remember(beforeReport, afterReport, comparisonReport) {
        when {
            comparisonReport != null -> {
                if (comparisonReport.isSuccess) VerificationDashboardStatus.SUCCESS
                else VerificationDashboardStatus.FAILED
            }
            beforeReport != null && (!beforeReport.exists || !beforeReport.isReadable || !beforeReport.isValidElf) ->
                VerificationDashboardStatus.FAILED
            afterReport != null && (!afterReport.exists || !afterReport.isReadable || !afterReport.isValidElf) ->
                VerificationDashboardStatus.FAILED
            else -> VerificationDashboardStatus.PENDING
        }
    }

    val (statusLabel, statusColor, statusIcon) = when (dashboardStatus) {
        VerificationDashboardStatus.SUCCESS -> Triple(
            if (isArabic) "Status: Success (ناجح)" else "Status: Success",
            StatusSuccessGreen,
            Icons.Default.CheckCircle
        )
        VerificationDashboardStatus.FAILED -> Triple(
            if (isArabic) "Status: Failed (فشل)" else "Status: Failed",
            StatusFailedRed,
            Icons.Default.Error
        )
        VerificationDashboardStatus.PENDING -> Triple(
            if (isArabic) "Status: Pending (بانتظار الفحص)" else "Status: Pending",
            StatusPendingAmber,
            Icons.Default.Schedule
        )
    }

    val targetFileName = remember(targetPath) {
        targetPath.trimEnd('/').substringAfterLast('/', "libbinderdebug.so").ifBlank { "libbinderdebug.so" }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = 1.dp,
            color = statusColor.copy(alpha = if (dashboardStatus == VerificationDashboardStatus.PENDING) 0.35f else 0.65f)
        ),
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("binary_dashboard_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            statusColor.copy(alpha = 0.08f),
                            MaterialTheme.colorScheme.surface
                        )
                    )
                )
        ) {
            // Compact Header + Status Indicator (Always visible)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .minimumInteractiveComponentSize()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(statusColor.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.VerifiedUser,
                            contentDescription = "Binary Integrity Dashboard",
                            tint = statusColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(10.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isArabic) "فحص سلامة $targetFileName" else "$targetFileName Integrity",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "MD5 / SHA-256 • ELF Verification",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                Surface(
                    color = statusColor.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, statusColor.copy(alpha = 0.55f)),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.testTag("binary_status_badge")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Icon(
                            imageVector = statusIcon,
                            contentDescription = statusLabel,
                            tint = statusColor,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = when (dashboardStatus) {
                                VerificationDashboardStatus.SUCCESS -> "Success"
                                VerificationDashboardStatus.FAILED -> "Failed"
                                VerificationDashboardStatus.PENDING -> "Pending"
                            },
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = statusColor
                        )
                    }
                }

                Spacer(modifier = Modifier.width(4.dp))

                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "Collapse Dashboard" else "Expand Dashboard",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(spring(stiffness = Spring.StiffnessMediumLow)) + fadeIn(),
                exit = shrinkVertically(spring(stiffness = Spring.StiffnessMediumLow)) + fadeOut()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

                    // Target binary path & /vendor/lib64 shortcut
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedTextField(
                            value = targetPath,
                            onValueChange = onTargetPathChanged,
                            singleLine = true,
                            label = {
                                Text(
                                    text = if (isArabic) "مسار الملف الهدف" else "Target Binary Path",
                                    fontSize = 11.sp
                                )
                            },
                            textStyle = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp
                            ),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outline
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("binary_target_path_input")
                        )

                        if (onOpenBinaryReader != null) {
                            FilledTonalIconButton(
                                onClick = onOpenBinaryReader,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("dashboard_open_binary_reader_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Memory,
                                    contentDescription = if (isArabic) "قراءة بالبيناري" else "Read Binary",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        OutlinedButton(
                            onClick = onJumpToVendorLib64,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("jump_vendor_lib64_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.FolderSpecial,
                                contentDescription = "Open /vendor/lib64",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "lib64",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    // Before & After Hash Cards (adaptive side-by-side on wide screens, stacked on narrow)
                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val useSideBySide = maxWidth >= 520.dp
                        if (useSideBySide) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                SnapshotHashCard(
                                    title = if (isArabic) "قبل التعديل (Before)" else "Before Patching",
                                    report = beforeReport,
                                    accentColor = MaterialTheme.colorScheme.primary,
                                    actionLabel = if (isArabic) "فحص قبل" else "Scan Before",
                                    actionTag = "scan_before_button",
                                    pickTag = "pick_before_button",
                                    isBusy = isVerifying,
                                    isArabic = isArabic,
                                    onScan = onScanBefore,
                                    onPickFile = onPickBeforeFile,
                                    onCopyHash = { hash -> clipboard.setText(AnnotatedString(hash)) },
                                    modifier = Modifier.weight(1f)
                                )
                                SnapshotHashCard(
                                    title = if (isArabic) "بعد التعديل (After)" else "After Patching",
                                    report = afterReport,
                                    accentColor = statusColor,
                                    actionLabel = if (isArabic) "تحقق بعد" else "Verify After",
                                    actionTag = "verify_after_button",
                                    pickTag = "pick_after_button",
                                    isBusy = isVerifying,
                                    isArabic = isArabic,
                                    onScan = onVerifyAfter,
                                    onPickFile = onPickAfterFile,
                                    onCopyHash = { hash -> clipboard.setText(AnnotatedString(hash)) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        } else {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                SnapshotHashCard(
                                    title = if (isArabic) "قبل التعديل (Before)" else "Before Patching",
                                    report = beforeReport,
                                    accentColor = MaterialTheme.colorScheme.primary,
                                    actionLabel = if (isArabic) "فحص قبل" else "Scan Before",
                                    actionTag = "scan_before_button",
                                    pickTag = "pick_before_button",
                                    isBusy = isVerifying,
                                    isArabic = isArabic,
                                    onScan = onScanBefore,
                                    onPickFile = onPickBeforeFile,
                                    onCopyHash = { hash -> clipboard.setText(AnnotatedString(hash)) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                SnapshotHashCard(
                                    title = if (isArabic) "بعد التعديل (After)" else "After Patching",
                                    report = afterReport,
                                    accentColor = statusColor,
                                    actionLabel = if (isArabic) "تحقق بعد" else "Verify After",
                                    actionTag = "verify_after_button",
                                    pickTag = "pick_after_button",
                                    isBusy = isVerifying,
                                    isArabic = isArabic,
                                    onScan = onVerifyAfter,
                                    onPickFile = onPickAfterFile,
                                    onCopyHash = { hash -> clipboard.setText(AnnotatedString(hash)) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }

                    // Verification Status Summary Banner
                    Surface(
                        color = statusColor.copy(alpha = 0.11f),
                        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.45f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (isVerifying) {
                                        CircularProgressIndicator(
                                            strokeWidth = 2.dp,
                                            color = statusColor,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    } else {
                                        Icon(
                                            imageVector = statusIcon,
                                            contentDescription = statusLabel,
                                            tint = statusColor,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = statusLabel,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = statusColor
                                    )
                                }

                                IconButton(
                                    onClick = onReset,
                                    modifier = Modifier
                                        .size(36.dp)
                                        .minimumInteractiveComponentSize()
                                        .testTag("reset_verification_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Refresh,
                                        contentDescription = if (isArabic) "إعادة تعيين الفحص" else "Reset Verification",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            if (comparisonReport != null) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    VerificationCheckChip(
                                        label = "ELF",
                                        passed = comparisonReport.bothValidElf,
                                        modifier = Modifier.weight(1f)
                                    )
                                    VerificationCheckChip(
                                        label = "Arch",
                                        passed = comparisonReport.architectureConsistent,
                                        modifier = Modifier.weight(1f)
                                    )
                                    VerificationCheckChip(
                                        label = "Hash Δ",
                                        passed = comparisonReport.hashChanged,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Text(
                                    text = comparisonReport.details,
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            } else {
                                val pendingMessage = when {
                                    beforeReport != null -> beforeReport.summaryMessage
                                    afterReport != null -> afterReport.summaryMessage
                                    isArabic -> "اختر أو افحص نسخة قبل التعديل وبعده للتحقق من بصمة MD5 و SHA-256 وسلامة ELF."
                                    else -> "Scan Before and After snapshots (read-only) to verify MD5/SHA-256 digests and ELF validity."
                                }
                                Text(
                                    text = pendingMessage,
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SnapshotHashCard(
    title: String,
    report: BinaryVerificationReport?,
    accentColor: Color,
    actionLabel: String,
    actionTag: String,
    pickTag: String,
    isBusy: Boolean,
    isArabic: Boolean,
    onScan: () -> Unit,
    onPickFile: () -> Unit,
    onCopyHash: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    report == null -> StatusPendingAmber
                                    report.isValidElf && report.isReadable -> StatusSuccessGreen
                                    else -> StatusFailedRed
                                }
                            )
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = title,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                if (report != null) {
                    Text(
                        text = if (report.isValidElf) "${report.elfClass} • ${report.architecture}" else report.elfType,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (report.isValidElf) StatusSuccessGreen else StatusFailedRed,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            HashValueRow(
                label = "MD5",
                hash = report?.md5,
                onCopy = onCopyHash
            )
            HashValueRow(
                label = "SHA-256",
                hash = report?.sha256,
                onCopy = onCopyHash
            )

            if (report != null && (!report.exists || !report.isReadable || !report.isValidElf)) {
                Text(
                    text = report.summaryMessage,
                    fontSize = 11.sp,
                    color = StatusFailedRed,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            } else if (report != null) {
                Text(
                    text = "${report.elfType} • ${report.sizeBytes} bytes",
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Button(
                    onClick = onScan,
                    enabled = !isBusy,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accentColor.copy(alpha = 0.2f),
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.55f)),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag(actionTag)
                ) {
                    Icon(
                        imageVector = Icons.Default.Shield,
                        contentDescription = actionLabel,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = actionLabel,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }

                OutlinedButton(
                    onClick = onPickFile,
                    enabled = !isBusy,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag(pickTag)
                ) {
                    Icon(
                        imageVector = Icons.Default.FileOpen,
                        contentDescription = if (isArabic) "اختيار ملف" else "Pick File",
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun HashValueRow(
    label: String,
    hash: String?,
    onCopy: (String) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.65f))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = hash ?: "—",
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                color = if (hash != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (hash != null) {
            IconButton(
                onClick = { onCopy(hash) },
                modifier = Modifier
                    .size(32.dp)
                    .minimumInteractiveComponentSize()
            ) {
                Icon(
                    imageVector = Icons.Default.ContentCopy,
                    contentDescription = "Copy $label",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}

@Composable
private fun VerificationCheckChip(
    label: String,
    passed: Boolean,
    modifier: Modifier = Modifier
) {
    val color = if (passed) StatusSuccessGreen else StatusFailedRed
    Surface(
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.45f)),
        shape = RoundedCornerShape(8.dp),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = if (passed) Icons.Default.CheckCircle else Icons.Default.Error,
                contentDescription = "$label ${if (passed) "Passed" else "Failed"}",
                tint = color,
                modifier = Modifier.size(12.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = label,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = color,
                maxLines = 1
            )
        }
    }
}
