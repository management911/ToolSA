package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.KernelTuner
import com.example.data.RollbackBackupEntry
import com.example.data.RollbackBackupKind
import kotlin.math.roundToLong

private val KernelAccentGreen = Color(0xFF10B981)
private val KernelAccentAmber = Color(0xFFF59E0B)
private val KernelAccentRed = Color(0xFFEF4444)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun KernelDashboardScreen(
    viewModel: RomViewModel,
    appLanguage: String
) {
    val isArabic = appLanguage == "ar"
    val info by viewModel.kernelDashboardInfo.collectAsStateWithLifecycle()
    val selectedGovernor by viewModel.selectedGovernor.collectAsStateWithLifecycle()
    val selectedMinFreqKhz by viewModel.selectedMinFreqKhz.collectAsStateWithLifecycle()
    val selectedMaxFreqKhz by viewModel.selectedMaxFreqKhz.collectAsStateWithLifecycle()
    val selectedIoScheduler by viewModel.selectedIoScheduler.collectAsStateWithLifecycle()
    val isBusy by viewModel.isKernelDashboardBusy.collectAsStateWithLifecycle()
    val applyResult by viewModel.lastKernelApplyResult.collectAsStateWithLifecycle()
    val backupResult by viewModel.lastKernelBackupResult.collectAsStateWithLifecycle()
    val rollbackBackups by viewModel.rollbackBackups.collectAsStateWithLifecycle()
    val lastRollbackResult by viewModel.lastRollbackResult.collectAsStateWithLifecycle()
    val targetBinaryPath by viewModel.targetBinaryPath.collectAsStateWithLifecycle()

    var pendingRestoreEntry by remember { mutableStateOf<RollbackBackupEntry?>(null) }

    val importRollbackFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            viewModel.createFileRollbackBackupFromUri(it, targetBinaryPath)
        }
    }

    val exportRollbackZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri: Uri? ->
        uri?.let {
            viewModel.exportRecoveryRollbackZip(it)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.refreshKernelDashboard()
        viewModel.refreshRollbackBackups()
    }

    val governorOptions = remember(info.availableGovernors) {
        if (info.availableGovernors.isNotEmpty()) info.availableGovernors
        else KernelTuner.STANDARD_GOVERNORS
    }

    fun snapFrequency(rawKhz: Float): Long {
        val target = rawKhz.roundToLong()
        val steps = info.availableFrequenciesKhz
        if (steps.isEmpty()) {
            return ((target / 50_000L) * 50_000L)
                .coerceIn(info.cpuInfoMinFreqKhz, info.cpuInfoMaxFreqKhz)
        }
        return steps.minByOrNull { kotlin.math.abs(it - target) } ?: target
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
                .padding(horizontal = 16.dp)
                .testTag("kernel_dashboard_screen"),
            contentPadding = PaddingValues(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Kernel Version & Telemetry Hero Card
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                    shape = RoundedCornerShape(18.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                                        MaterialTheme.colorScheme.surface
                                    )
                                )
                            )
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Memory,
                                        contentDescription = "Kernel Version Info",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = if (isArabic) "لوحة تخصيص الكيرنال" else "Kernel Customization",
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = info.kernelRelease,
                                        fontSize = 12.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            IconButton(
                                onClick = { viewModel.refreshKernelDashboard() },
                                enabled = !isBusy,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("kernel_refresh_button")
                            ) {
                                if (isBusy) {
                                    CircularProgressIndicator(
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(20.dp)
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.Refresh,
                                        contentDescription = if (isArabic) "تحديث معلومات الكيرنال" else "Refresh Kernel Info",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }

                        // Metric Badges Grid
                        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                            val columns = if (maxWidth >= 500.dp) 4 else 2
                            if (columns == 4) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    KernelMetricTile(
                                        label = if (isArabic) "المعمارية" else "Arch",
                                        value = info.architecture,
                                        modifier = Modifier.weight(1f)
                                    )
                                    KernelMetricTile(
                                        label = if (isArabic) "الأنوية" else "Cores",
                                        value = "${info.cpuCores} CPUs",
                                        modifier = Modifier.weight(1f)
                                    )
                                    KernelMetricTile(
                                        label = if (isArabic) "الحاكم النشط" else "Governor",
                                        value = info.activeGovernor,
                                        modifier = Modifier.weight(1f)
                                    )
                                    KernelMetricTile(
                                        label = if (isArabic) "التردد الحالي" else "Clock",
                                        value = info.currentFreqKhz?.let { "${it / 1000} MHz" } ?: "Restricted",
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        KernelMetricTile(
                                            label = if (isArabic) "المعمارية" else "Arch",
                                            value = info.architecture,
                                            modifier = Modifier.weight(1f)
                                        )
                                        KernelMetricTile(
                                            label = if (isArabic) "الأنوية" else "Cores",
                                            value = "${info.cpuCores} CPUs",
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        KernelMetricTile(
                                            label = if (isArabic) "الحاكم النشط" else "Governor",
                                            value = info.activeGovernor,
                                            modifier = Modifier.weight(1f)
                                        )
                                        KernelMetricTile(
                                            label = if (isArabic) "التردد الحالي" else "Clock",
                                            value = info.currentFreqKhz?.let { "${it / 1000} MHz" } ?: "Restricted",
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                        }

                        // Full /proc/version banner
                        Surface(
                            color = MaterialTheme.colorScheme.background.copy(alpha = 0.7f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = "/proc/version",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    text = info.fullProcVersion,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    lineHeight = 16.sp
                                )
                            }
                        }
                    }
                }
            }

            // 2. Performance Parameters Card (Governor & Clock Speed)
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Tune,
                                    contentDescription = "Performance Parameters",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (isArabic) "معاملات الأداء (Governor & Clock)" else "Performance Parameters",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }

                            Surface(
                                color = (if (info.isRootActive) KernelAccentGreen else KernelAccentAmber).copy(alpha = 0.14f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(
                                    text = if (info.isRootActive) "Root Active" else "Read-Only",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (info.isRootActive) KernelAccentGreen else KernelAccentAmber,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }

                        if (!info.isSysfsReadable) {
                            Text(
                                text = if (isArabic) {
                                    "قراءة وتعديل /sys/.../cpufreq مقيد بدون صلاحية روت مفعلة على الجهاز."
                                } else {
                                    "Live cpufreq sysfs nodes are restricted without authorized root access."
                                },
                                fontSize = 12.sp,
                                color = KernelAccentAmber
                            )
                        }

                        // CPU Governor Chips
                        Text(
                            text = if (isArabic) "حاكم المعالج (CPU Governor)" else "CPU Governor",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            governorOptions.forEach { gov ->
                                val isSelected = selectedGovernor.equals(gov, ignoreCase = true)
                                FilterChip(
                                    selected = isSelected,
                                    onClick = { viewModel.selectKernelGovernor(gov) },
                                    label = {
                                        Text(
                                            text = gov,
                                            fontSize = 12.sp,
                                            fontFamily = FontFamily.Monospace
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                                        selectedLabelColor = MaterialTheme.colorScheme.primary
                                    ),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("governor_chip_$gov")
                                )
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))

                        // Clock Speed Controls
                        val minBound = info.cpuInfoMinFreqKhz.toFloat()
                        val maxBound = info.cpuInfoMaxFreqKhz.toFloat().coerceAtLeast(minBound + 50_000f)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Speed,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (isArabic) "نطاق تردد المعالج" else "Clock Speed Limits",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Text(
                                text = "${selectedMinFreqKhz / 1000} – ${selectedMaxFreqKhz / 1000} MHz",
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        // Minimum Clock Slider
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = if (isArabic) "أدنى تردد (Min Clock)" else "Min Clock Speed",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "${selectedMinFreqKhz / 1000} MHz",
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Slider(
                                value = selectedMinFreqKhz.toFloat().coerceIn(minBound, maxBound),
                                onValueChange = { value ->
                                    val snapped = snapFrequency(value)
                                    val nextMax = maxOf(snapped, selectedMaxFreqKhz)
                                    viewModel.updateKernelFrequencyRange(snapped, nextMax)
                                },
                                valueRange = minBound..maxBound,
                                colors = SliderDefaults.colors(
                                    thumbColor = MaterialTheme.colorScheme.primary,
                                    activeTrackColor = MaterialTheme.colorScheme.primary
                                ),
                                modifier = Modifier.testTag("min_clock_slider")
                            )
                        }

                        // Maximum Clock Slider
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = if (isArabic) "أقصى تردد (Max Clock)" else "Max Clock Speed",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "${selectedMaxFreqKhz / 1000} MHz",
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Slider(
                                value = selectedMaxFreqKhz.toFloat().coerceIn(minBound, maxBound),
                                onValueChange = { value ->
                                    val snapped = snapFrequency(value)
                                    val nextMin = minOf(selectedMinFreqKhz, snapped)
                                    viewModel.updateKernelFrequencyRange(nextMin, snapped)
                                },
                                valueRange = minBound..maxBound,
                                colors = SliderDefaults.colors(
                                    thumbColor = MaterialTheme.colorScheme.primary,
                                    activeTrackColor = MaterialTheme.colorScheme.primary
                                ),
                                modifier = Modifier.testTag("max_clock_slider")
                            )
                        }

                        if (info.availableIoSchedulers.isNotEmpty()) {
                            Text(
                                text = if (isArabic) "مجدول الإدخال/الإخراج (I/O Scheduler)" else "I/O Scheduler",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                info.availableIoSchedulers.forEach { sched ->
                                    FilterChip(
                                        selected = selectedIoScheduler == sched,
                                        onClick = { viewModel.selectIoScheduler(sched) },
                                        label = {
                                            Text(sched, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                                        },
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    )
                                }
                            }
                        }

                        Button(
                            onClick = { viewModel.applyKernelPerformanceParameters() },
                            enabled = !isBusy,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("apply_kernel_params_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (isArabic) "تطبيق إعدادات الأداء" else "Apply Performance Settings",
                                fontWeight = FontWeight.Bold
                            )
                        }

                        applyResult?.let { result ->
                            KernelActionFeedbackBanner(
                                success = result.success,
                                message = result.message
                            )
                        }
                    }
                }
            }

            // 3. Backup Current Kernel Card
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Backup,
                                contentDescription = "Backup Current Kernel",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (isArabic) "نسخ الكيرنال الحالي احتياطياً" else "Kernel Backup & Recovery",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        Text(
                            text = if (isArabic) {
                                "إنشاء نسخة احتياطية لصورة الإقلاع (boot / init_boot) مع حساب بصمة SHA-256 للتحقق من سلامتها قبل أي تعديل."
                            } else {
                                "Dump the current boot / init_boot partition image and compute a SHA-256 checksum for safe recovery."
                            },
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            lineHeight = 18.sp
                        )

                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = if (isArabic) "القسم المكتشف" else "Detected Partition",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = info.bootPartitionPath
                                        ?: if (isArabic) "يتطلب صلاحية الروت للوصول إلى قسم الإقلاع" else "Requires authorized root to read block device",
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }

                        OutlinedButton(
                            onClick = { viewModel.backupCurrentKernel() },
                            enabled = !isBusy,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 50.dp)
                                .testTag("backup_current_kernel_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Backup,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Backup Current Kernel",
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        backupResult?.let { result ->
                            KernelActionFeedbackBanner(
                                success = result.success,
                                message = result.message
                            )
                        }

                        if (!info.lastBackupPath.isNullOrBlank()) {
                            Surface(
                                color = KernelAccentGreen.copy(alpha = 0.1f),
                                border = BorderStroke(1.dp, KernelAccentGreen.copy(alpha = 0.4f)),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = info.lastBackupPath.orEmpty(),
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    info.lastBackupSha256?.let { sha ->
                                        Text(
                                            text = "SHA-256: $sha",
                                            fontSize = 10.sp,
                                            fontFamily = FontFamily.Monospace,
                                            color = KernelAccentGreen,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 4. Boot-Loop Rollback & Original Backup Vault
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rollback_recovery_card")
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.History,
                                    contentDescription = "Boot-Loop Rollback",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (isArabic) "استعادة النسخ الاحتياطية (Rollback)" else "Boot-Loop Rollback Vault",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }

                            Text(
                                text = "${rollbackBackups.size}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        Text(
                            text = if (isArabic) {
                                "احفظ نسخة أصلية موثقة بالبصمة (SHA-256) لملف libbinderdebug.so أو صورة الكيرنال، واستعدها مباشرة أو صدّر حزمة ZIP للريكفري في حال تعذر الإقلاع."
                            } else {
                                "Store SHA-256 verified backups of original system libraries (e.g. libbinderdebug.so) or kernel images, and restore directly or export a recovery-flashable rollback ZIP for boot-loop recovery."
                            },
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            lineHeight = 18.sp
                        )

                        OutlinedTextField(
                            value = targetBinaryPath,
                            onValueChange = { viewModel.setTargetBinaryPath(it) },
                            singleLine = true,
                            label = {
                                Text(
                                    text = if (isArabic) "مسار الملف الأصلي للنسخ/الاستعادة" else "Target Original File Path",
                                    fontSize = 11.sp
                                )
                            },
                            textStyle = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("rollback_target_path_input")
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { viewModel.createFileRollbackBackup(targetBinaryPath) },
                                enabled = !isBusy,
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("create_file_rollback_backup_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Backup,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (isArabic) "حفظ نسخة أصلية" else "Backup Original File",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            }

                            OutlinedButton(
                                onClick = { importRollbackFileLauncher.launch(arrayOf("*/*")) },
                                enabled = !isBusy,
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("import_rollback_backup_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.FileOpen,
                                    contentDescription = if (isArabic) "استيراد نسخة احتياطية" else "Import Backup",
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                exportRollbackZipLauncher.launch("toolsSA_bootloop_rollback_${System.currentTimeMillis()}.zip")
                            },
                            enabled = !isBusy && rollbackBackups.isNotEmpty(),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(
                                1.dp,
                                if (rollbackBackups.isNotEmpty()) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                                else MaterialTheme.colorScheme.outline
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("export_recovery_rollback_zip_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Archive,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (isArabic) "تصدير حزمة استعادة للريكفري (Boot-Loop ZIP)" else "Export Recovery Rollback ZIP",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        lastRollbackResult?.let { result ->
                            KernelActionFeedbackBanner(
                                success = result.success,
                                message = result.message
                            )
                        }

                        if (rollbackBackups.isEmpty()) {
                            Text(
                                text = if (isArabic) "لا توجد نسخ احتياطية محفوظة بعد." else "No verified rollback snapshots saved yet.",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                rollbackBackups.forEach { entry ->
                                    RollbackEntryRow(
                                        entry = entry,
                                        isBusy = isBusy,
                                        isArabic = isArabic,
                                        onRestore = { pendingRestoreEntry = entry },
                                        onDelete = { viewModel.deleteRollbackBackup(entry) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingRestoreEntry?.let { entry ->
        AlertDialog(
            onDismissRequest = { pendingRestoreEntry = null },
            title = {
                Text(
                    text = if (isArabic) "تأكيد استعادة النسخة الأصلية" else "Confirm Rollback Restore",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = if (isArabic) {
                        "سيتم التحقق من بصمة SHA-256 ثم استعادة ${entry.displayName} إلى:\n${entry.originalTargetPath}"
                    } else {
                        "This will verify SHA-256 integrity and restore ${entry.displayName} to:\n${entry.originalTargetPath}"
                    },
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.restoreRollbackBackup(entry)
                        pendingRestoreEntry = null
                    },
                    modifier = Modifier.testTag("confirm_rollback_restore_button")
                ) {
                    Text(if (isArabic) "استعادة الآن" else "Restore")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRestoreEntry = null }) {
                    Text(if (isArabic) "إلغاء" else "Cancel")
                }
            }
        )
    }
}

@Composable
private fun RollbackEntryRow(
    entry: RollbackBackupEntry,
    isBusy: Boolean,
    isArabic: Boolean,
    onRestore: () -> Unit,
    onDelete: () -> Unit
) {
    val badgeColor = if (entry.isIntegrityValid) KernelAccentGreen else KernelAccentRed
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.45f)),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.displayName,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = entry.originalTargetPath,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                Surface(
                    color = badgeColor.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = if (entry.kind == RollbackBackupKind.KERNEL_IMAGE) "KERNEL" else "FILE",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = badgeColor,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
            }

            Text(
                text = "SHA-256: ${entry.sha256}",
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                color = badgeColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${entry.sizeBytes} bytes • ${if (entry.isIntegrityValid) "Verified" else "Invalid"}",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onRestore,
                        enabled = !isBusy && entry.isIntegrityValid,
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("restore_backup_${entry.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Restore,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (isArabic) "استعادة" else "Restore",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    IconButton(
                        onClick = onDelete,
                        enabled = !isBusy,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = if (isArabic) "حذف النسخة" else "Delete Backup",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun KernelMetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
        shape = RoundedCornerShape(10.dp),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                text = label,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = value,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun KernelActionFeedbackBanner(
    success: Boolean,
    message: String
) {
    val color = if (success) KernelAccentGreen else KernelAccentRed
    Surface(
        color = color.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.45f)),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (success) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                contentDescription = if (success) "Success" else "Error",
                tint = color,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = message,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
