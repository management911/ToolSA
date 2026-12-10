package com.example.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.AppLocationCategory
import com.example.data.RomMigratorAppItem
import com.example.data.RomPartitionStats
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun RomStorageReclaimScreen(
    viewModel: RomViewModel,
    appLanguage: String = "ar"
) {
    val context = LocalContext.current
    val shizukuStatus by viewModel.shizukuStatus.collectAsStateWithLifecycle()
    val overview by viewModel.romStorageOverview.collectAsStateWithLifecycle()
    val migratorApps by viewModel.romMigratorApps.collectAsStateWithLifecycle()
    val reclaimLogs by viewModel.romReclaimLogs.collectAsStateWithLifecycle()
    val generatedScript by viewModel.romGeneratedShrinkScript.collectAsStateWithLifecycle()
    val isBusy by viewModel.isRomReclaimBusy.collectAsStateWithLifecycle()

    val isArabic = appLanguage == "ar"

    var activeSubTab by remember { mutableIntStateOf(0) } // 0: ROM Shrink -> Storage, 1: Move Apps <-> ROM
    var selectedSourcePartition by remember { mutableStateOf("/system") }
    var requestedMbSlider by remember { mutableFloatStateOf(256f) }
    var createLoopImage by remember { mutableStateOf(true) }
    var generateRecoveryScript by remember { mutableStateOf(true) }
    var showScriptPreview by remember { mutableStateOf(false) }

    var appSearchQuery by remember { mutableStateOf("") }
    var appCategoryFilter by remember { mutableIntStateOf(0) } // 0: All, 1: User (/data), 2: ROM (/system)
    var targetRomDir by remember { mutableStateOf("/system/priv-app") }
    var preferMagiskSystemless by remember { mutableStateOf(false) }
    var removeRomCopyOnMigrate by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        viewModel.refreshRomStorageOverview()
    }

    val filteredApps = remember(migratorApps, appSearchQuery, appCategoryFilter) {
        val q = appSearchQuery.trim().lowercase(Locale.US)
        migratorApps.filter { app ->
            val matchesFilter = when (appCategoryFilter) {
                1 -> app.category == AppLocationCategory.USER_DATA
                2 -> app.category != AppLocationCategory.USER_DATA
                else -> true
            }
            val matchesQuery = q.isEmpty() ||
                app.appName.lowercase(Locale.US).contains(q) ||
                app.packageName.lowercase(Locale.US).contains(q)
            matchesFilter && matchesQuery
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        // Shizuku Bridge & Privilege Status Header
        Card(
            colors = CardDefaults.cardColors(
                containerColor = if (shizukuStatus.hasPermission) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                } else {
                    MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                }
            ),
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(
                1.dp,
                if (shizukuStatus.hasPermission) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = if (shizukuStatus.hasPermission) Icons.Default.CheckCircle else Icons.Default.Security,
                            contentDescription = if (isArabic) "حالة Shizuku" else "Shizuku Status",
                            tint = if (shizukuStatus.hasPermission) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = if (isArabic) "مدير ذاكرة الروم ونقل التطبيقات (Shizuku)" else "ROM Space & App Migrator (Shizuku)",
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${overview.privilegeMode.labelAr} • ${shizukuStatus.statusText}",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    IconButton(
                        onClick = { viewModel.refreshRomStorageOverview() },
                        enabled = !isBusy,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("rom_reclaim_refresh_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = if (isArabic) "تحديث الفحص" else "Refresh Scan",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                if (!shizukuStatus.hasPermission) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { viewModel.requestShizukuPermission() },
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("rom_reclaim_request_shizuku_btn"),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.Security, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (shizukuStatus.isBinderAlive) {
                                    if (isArabic) "منح صلاحية Shizuku" else "Grant Shizuku"
                                } else {
                                    if (isArabic) "فتح تطبيق Shizuku" else "Open Shizuku"
                                },
                                fontSize = 12.sp
                            )
                        }
                        if (shizukuStatus.isBinderAlive) {
                            OutlinedButton(
                                onClick = { viewModel.openShizukuManager() },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("rom_reclaim_open_shizuku_btn"),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(if (isArabic) "إدارة Shizuku" else "Manage", fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (isBusy) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
            )
        }

        // Sub-Tabs: Storage Shrink vs App Migrator
        TabRow(
            selectedTabIndex = activeSubTab,
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
            contentColor = MaterialTheme.colorScheme.primary,
            modifier = Modifier.fillMaxWidth()
        ) {
            Tab(
                selected = activeSubTab == 0,
                onClick = { activeSubTab = 0 },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("rom_reclaim_subtab_storage"),
                text = {
                    Text(
                        text = if (isArabic) "تقليص الروم للتخزين" else "Shrink ROM -> Storage",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                },
                icon = {
                    Icon(Icons.Default.SdStorage, contentDescription = null, modifier = Modifier.size(18.dp))
                }
            )
            Tab(
                selected = activeSubTab == 1,
                onClick = { activeSubTab = 1 },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("rom_reclaim_subtab_apps"),
                text = {
                    Text(
                        text = if (isArabic) "نقل التطبيقات للروم والعكس" else "Move Apps <-> ROM",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                },
                icon = {
                    Icon(Icons.AutoMirrored.Filled.DriveFileMove, contentDescription = null, modifier = Modifier.size(18.dp))
                }
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (activeSubTab == 0) {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 12.dp)
            ) {
                // Overview KPI row
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StorageKpiCard(
                            title = if (isArabic) "فائض الروم القابل للسحب" else "Reclaimable ROM",
                            value = formatStorageMb(overview.romReclaimableBytes),
                            subtitle = if (isArabic) "من إجمالي ${formatStorageMb(overview.romTotalBytes)}" else "of ${formatStorageMb(overview.romTotalBytes)}",
                            modifier = Modifier.weight(1f)
                        )
                        StorageKpiCard(
                            title = if (isArabic) "ذاكرة التخزين (/data)" else "User Storage (/data)",
                            value = formatStorageMb(overview.userDataFreeBytes),
                            subtitle = if (isArabic) "متاح من ${formatStorageMb(overview.userDataTotalBytes)}" else "free of ${formatStorageMb(overview.userDataTotalBytes)}",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // Active bridge status banner
                item {
                    Surface(
                        color = if (overview.activeBridgeMounted) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                        },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Storage,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (overview.activeBridgeMounted) {
                                        if (isArabic) "جسر تخزين الروم نشط: ${overview.activeBridgePath}" else "Active ROM Storage Bridge"
                                    } else {
                                        if (isArabic) "حالة الجسر: غير مفعّل بعد (${overview.activeBridgePath})" else "Bridge Inactive"
                                    },
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 12.sp
                                )
                                Text(
                                    text = overview.notes,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                // Partition Shrink & Reclaim Control Panel
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                text = if (isArabic) "إعداد تقليص قسم الروم وتحويله للتخزين" else "Configure ROM Shrink & Storage Reclaim",
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.height(8.dp))

                            Text(
                                text = if (isArabic) "اختر قسم الروم المصدر:" else "Select source ROM partition:",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf("/system", "/product", "/vendor", "/cache", "/").forEach { part ->
                                    FilterChip(
                                        selected = selectedSourcePartition == part,
                                        onClick = { selectedSourcePartition = part },
                                        label = { Text(part, fontSize = 12.sp) },
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("rom_partition_chip_${part.trim('/').ifBlank { "root" }}")
                                    )
                                }
                            }

                            Text(
                                text = if (isArabic) {
                                    "حجم المساحة المراد اقتطاعها للتخزين: ${requestedMbSlider.roundToInt()} MB"
                                } else {
                                    "Requested Storage Reclaim Size: ${requestedMbSlider.roundToInt()} MB"
                                },
                                fontWeight = FontWeight.Medium,
                                fontSize = 13.sp
                            )
                            Slider(
                                value = requestedMbSlider,
                                onValueChange = { requestedMbSlider = it },
                                valueRange = 32f..1024f,
                                steps = 14,
                                modifier = Modifier.testTag("rom_reclaim_size_slider")
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(64, 128, 256, 512).forEach { mb ->
                                    OutlinedButton(
                                        onClick = { requestedMbSlider = mb.toFloat() },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .minimumInteractiveComponentSize()
                                    ) {
                                        Text("${mb}M", fontSize = 11.sp)
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = if (isArabic) "إنشاء قرص تخزين (.img) وربطه في /sdcard" else "Create Loop EXT4 Pool in /sdcard",
                                    fontSize = 12.sp,
                                    modifier = Modifier.weight(1f)
                                )
                                Switch(
                                    checked = createLoopImage,
                                    onCheckedChange = { createLoopImage = it },
                                    modifier = Modifier.testTag("rom_reclaim_loop_switch")
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = if (isArabic) "توليد سكريبت تقليص دائم (resize2fs للريكفري)" else "Generate TWRP resize2fs shrink script",
                                    fontSize = 12.sp,
                                    modifier = Modifier.weight(1f)
                                )
                                Switch(
                                    checked = generateRecoveryScript,
                                    onCheckedChange = { generateRecoveryScript = it },
                                    modifier = Modifier.testTag("rom_reclaim_script_switch")
                                )
                            }

                            Spacer(modifier = Modifier.height(10.dp))
                            Button(
                                onClick = {
                                    viewModel.reclaimRomSpaceToStorage(
                                        sourcePartition = selectedSourcePartition,
                                        requestedSizeMb = requestedMbSlider.roundToInt(),
                                        createLoopImage = createLoopImage,
                                        generateRecoveryScript = generateRecoveryScript
                                    )
                                },
                                enabled = !isBusy,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .testTag("rom_reclaim_execute_btn")
                            ) {
                                Icon(Icons.Default.CleaningServices, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (isArabic) "تقليص الروم وتحويل المساحة للتخزين عبر Shizuku" else "Shrink ROM & Mount Storage",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { viewModel.releaseRomReclaimedStorage(selectedSourcePartition) },
                                    enabled = !isBusy,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .minimumInteractiveComponentSize()
                                        .testTag("rom_reclaim_release_btn")
                                ) {
                                    Icon(Icons.Default.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(if (isArabic) "فك الربط وإرجاع المساحة" else "Release Pool", fontSize = 11.sp)
                                }

                                if (!generatedScript.isNullOrBlank()) {
                                    OutlinedButton(
                                        onClick = { showScriptPreview = !showScriptPreview },
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .minimumInteractiveComponentSize()
                                            .testTag("rom_reclaim_toggle_script_btn")
                                    ) {
                                        Icon(Icons.Default.Terminal, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            if (showScriptPreview) (if (isArabic) "إخفاء السكريبت" else "Hide Script")
                                            else (if (isArabic) "سكريبت الريكفري" else "Shrink Script"),
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                            }

                            AnimatedVisibility(visible = showScriptPreview && !generatedScript.isNullOrBlank()) {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 8.dp)
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                text = "shrink_rom_to_userdata.sh",
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 11.sp
                                            )
                                            IconButton(
                                                onClick = {
                                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                                    cm?.setPrimaryClip(ClipData.newPlainText("ShrinkScript", generatedScript ?: ""))
                                                    Toast.makeText(context, if (isArabic) "تم نسخ السكريبت" else "Script copied", Toast.LENGTH_SHORT).show()
                                                },
                                                modifier = Modifier
                                                    .minimumInteractiveComponentSize()
                                                    .testTag("rom_reclaim_copy_script_btn")
                                            ) {
                                                Icon(Icons.Default.ContentCopy, contentDescription = if (isArabic) "نسخ السكريبت" else "Copy Script")
                                            }
                                        }
                                        Text(
                                            text = generatedScript.orEmpty(),
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 10.sp,
                                            lineHeight = 14.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Live Partitions Breakdown
                items(overview.partitions, key = { it.mountPoint }) { part ->
                    PartitionBreakdownCard(part = part, isArabic = isArabic)
                }

                if (reclaimLogs.isNotEmpty()) {
                    item {
                        ExecutionLogsCard(logs = reclaimLogs, isArabic = isArabic)
                    }
                }
            }
        } else {
            // Sub-tab 1: App Migration (User <-> ROM)
            Column(modifier = Modifier.weight(1f)) {
                OutlinedTextField(
                    value = appSearchQuery,
                    onValueChange = { appSearchQuery = it },
                    placeholder = { Text(if (isArabic) "ابحث عن تطبيق بالاسم أو الحزمة..." else "Search apps...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rom_migrator_search_input")
                )

                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = appCategoryFilter == 0,
                        onClick = { appCategoryFilter = 0 },
                        label = { Text(if (isArabic) "الكل (${migratorApps.size})" else "All", fontSize = 11.sp) },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    )
                    FilterChip(
                        selected = appCategoryFilter == 1,
                        onClick = { appCategoryFilter = 1 },
                        label = {
                            val cnt = migratorApps.count { it.category == AppLocationCategory.USER_DATA }
                            Text(if (isArabic) "تطبيقات المستخدم /data ($cnt)" else "User ($cnt)", fontSize = 11.sp)
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("rom_migrator_filter_user")
                    )
                    FilterChip(
                        selected = appCategoryFilter == 2,
                        onClick = { appCategoryFilter = 2 },
                        label = {
                            val cnt = migratorApps.count { it.category != AppLocationCategory.USER_DATA }
                            Text(if (isArabic) "تطبيقات الروم /system ($cnt)" else "ROM ($cnt)", fontSize = 11.sp)
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("rom_migrator_filter_rom")
                    )
                }

                // Target ROM partition & migration options
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(if (isArabic) "وجهة الروم:" else "ROM Dir:", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            listOf("/system/priv-app", "/system/app", "/product/priv-app").forEach { dir ->
                                FilterChip(
                                    selected = targetRomDir == dir,
                                    onClick = { targetRomDir = dir },
                                    label = { Text(dir, fontSize = 10.sp) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                )
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (isArabic) "استخدام Magisk Systemless عند حماية /system" else "Use Magisk Systemless overlay",
                                fontSize = 11.sp,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(
                                checked = preferMagiskSystemless,
                                onCheckedChange = { preferMagiskSystemless = it },
                                modifier = Modifier.testTag("rom_migrator_magisk_switch")
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (isArabic) "حذف نسخة الروم تلقائياً بعد النقل للتخزين (/data)" else "Remove ROM copy after moving to /data",
                                fontSize = 11.sp,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(
                                checked = removeRomCopyOnMigrate,
                                onCheckedChange = { removeRomCopyOnMigrate = it },
                                modifier = Modifier.testTag("rom_migrator_remove_rom_switch")
                            )
                        }
                    }
                }

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(vertical = 6.dp)
                ) {
                    if (filteredApps.isEmpty()) {
                        item {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.padding(24.dp)
                                ) {
                                    Icon(Icons.Default.SystemUpdateAlt, contentDescription = null, modifier = Modifier.size(36.dp), tint = MaterialTheme.colorScheme.primary)
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = if (isArabic) "لا توجد تطبيقات مطابقة — اضغط تحديث الفحص بالأعلى" else "No matching apps found",
                                        fontSize = 13.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    } else {
                        items(filteredApps, key = { it.packageName }) { app ->
                            MigratorAppCard(
                                app = app,
                                isArabic = isArabic,
                                isBusy = isBusy,
                                onMoveToRom = {
                                    viewModel.moveAppToRom(
                                        app = app,
                                        targetRomDir = targetRomDir,
                                        preferMagiskSystemless = preferMagiskSystemless
                                    )
                                },
                                onMoveToUserStorage = {
                                    viewModel.moveAppToUserStorage(
                                        app = app,
                                        removeRomCopyIfRw = removeRomCopyOnMigrate
                                    )
                                }
                            )
                        }
                    }

                    if (reclaimLogs.isNotEmpty()) {
                        item {
                            ExecutionLogsCard(logs = reclaimLogs, isArabic = isArabic)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StorageKpiCard(
    title: String,
    value: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(text = title, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(modifier = Modifier.height(4.dp))
            Text(text = value, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            Text(text = subtitle, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

@Composable
private fun PartitionBreakdownCard(
    part: RomPartitionStats,
    isArabic: Boolean
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = part.mountPoint,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Surface(
                    color = if (part.isReadOnly) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = "${part.fsType.uppercase(Locale.US)} • ${if (part.isReadOnly) "RO" else "RW"}",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (part.isReadOnly) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { part.usedFraction },
                modifier = Modifier.fillMaxWidth(),
                color = if (part.isUserData) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (isArabic) "المستخدم: ${formatStorageMb(part.usedBytes)} / ${formatStorageMb(part.totalBytes)}"
                    else "Used: ${formatStorageMb(part.usedBytes)} / ${formatStorageMb(part.totalBytes)}",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = if (part.isUserData) {
                        if (isArabic) "حر: ${formatStorageMb(part.freeBytes)}" else "Free: ${formatStorageMb(part.freeBytes)}"
                    } else {
                        if (isArabic) "قابل للسحب: ${formatStorageMb(part.reclaimableBytes)}" else "Reclaimable: ${formatStorageMb(part.reclaimableBytes)}"
                    },
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun MigratorAppCard(
    app: RomMigratorAppItem,
    isArabic: Boolean,
    isBusy: Boolean,
    onMoveToRom: () -> Unit,
    onMoveToUserStorage: () -> Unit
) {
    val isUserApp = app.category == AppLocationCategory.USER_DATA
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = app.appName.ifBlank { app.packageName },
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = app.packageName,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = if (isUserApp) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.tertiaryContainer,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = if (isArabic) app.category.labelAr else app.category.labelEn,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Text(
                        text = formatStorageMb(app.apkSizeBytes),
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            if (isUserApp) {
                Button(
                    onClick = onMoveToRom,
                    enabled = !isBusy,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("move_to_rom_btn_${app.packageName}")
                ) {
                    Text(if (isArabic) "نقل للروم" else "To ROM", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            } else {
                OutlinedButton(
                    onClick = onMoveToUserStorage,
                    enabled = !isBusy,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("move_to_user_btn_${app.packageName}")
                ) {
                    Text(if (isArabic) "نقل للتخزين" else "To /data", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun ExecutionLogsCard(logs: List<String>, isArabic: Boolean) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("rom_reclaim_console_card")
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(
                text = if (isArabic) "سجل تنفيذ Shizuku المباشر" else "Shizuku Execution Log",
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(4.dp))
            logs.takeLast(12).forEach { line ->
                Text(
                    text = line,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    lineHeight = 14.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

private fun formatStorageMb(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024.0) {
        String.format(Locale.US, "%.2f GB", mb / 1024.0)
    } else {
        String.format(Locale.US, "%.1f MB", mb)
    }
}
