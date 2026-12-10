package com.example.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.ApkBackupEntry
import com.example.data.AppFilterMode
import com.example.data.AppSortMode
import com.example.data.ManagedAppSummary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AppManagerScreen(
    viewModel: RomViewModel,
    appLanguage: String
) {
    val isRtl = appLanguage == "ar"
    val context = LocalContext.current

    val installedApps by viewModel.installedApps.collectAsStateWithLifecycle()
    val isLoadingApps by viewModel.isLoadingApps.collectAsStateWithLifecycle()
    val searchQuery by viewModel.appManagerSearch.collectAsStateWithLifecycle()
    val filterMode by viewModel.appFilterMode.collectAsStateWithLifecycle()
    val sortMode by viewModel.appSortMode.collectAsStateWithLifecycle()
    val selectedPackages by viewModel.selectedAppPackages.collectAsStateWithLifecycle()
    val inspectedDetail by viewModel.inspectedAppDetail.collectAsStateWithLifecycle()
    val isInspecting by viewModel.isInspectingApp.collectAsStateWithLifecycle()
    val backups by viewModel.apkBackups.collectAsStateWithLifecycle()
    val shizukuStatus by viewModel.shizukuStatus.collectAsStateWithLifecycle()
    val runningProcesses by viewModel.runningProcesses.collectAsStateWithLifecycle()
    val isLoadingProcesses by viewModel.isLoadingProcesses.collectAsStateWithLifecycle()
    val globalTrackerScan by viewModel.globalTrackerScan.collectAsStateWithLifecycle()
    val isScanningGlobalTrackers by viewModel.isScanningGlobalTrackers.collectAsStateWithLifecycle()
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current

    var activeSection by remember { mutableStateOf(0) } // 0: Apps, 1: Running, 2: Trackers, 3: Backups
    var showSortMenu by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (installedApps.isEmpty()) {
            viewModel.loadAppManagerData()
        }
        viewModel.refreshShizukuStatus()
    }

    val externalApkLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let {
            val fileName = resolveUriName(context, it) ?: "package.apk"
            viewModel.inspectExternalApkUri(it, fileName)
        }
    }

    val filteredSortedApps = remember(installedApps, searchQuery, filterMode, sortMode) {
        val q = searchQuery.trim()
        val filtered = installedApps.filter { app ->
            val matchesFilter = when (filterMode) {
                AppFilterMode.ALL -> true
                AppFilterMode.USER -> !app.isSystemApp || app.isUpdatedSystemApp
                AppFilterMode.SYSTEM -> app.isSystemApp
                AppFilterMode.UPDATED_SYSTEM -> app.isUpdatedSystemApp
                AppFilterMode.DISABLED -> !app.isEnabled
                AppFilterMode.SPLIT_APK -> app.isSplitApk
            }
            val matchesSearch = q.isEmpty() ||
                app.appName.contains(q, ignoreCase = true) ||
                app.packageName.contains(q, ignoreCase = true)
            matchesFilter && matchesSearch
        }

        when (sortMode) {
            AppSortMode.NAME -> filtered.sortedBy { it.appName.lowercase(Locale.US) }
            AppSortMode.PACKAGE_NAME -> filtered.sortedBy { it.packageName.lowercase(Locale.US) }
            AppSortMode.UPDATE_TIME -> filtered.sortedByDescending { it.lastUpdateTime }
            AppSortMode.INSTALL_TIME -> filtered.sortedByDescending { it.firstInstallTime }
            AppSortMode.APK_SIZE -> filtered.sortedByDescending { it.apkSizeBytes }
            AppSortMode.TARGET_SDK -> filtered.sortedByDescending { it.targetSdk }
        }
    }

    val userAppsCount = remember(installedApps) { installedApps.count { !it.isSystemApp } }
    val systemAppsCount = remember(installedApps) { installedApps.count { it.isSystemApp } }
    val disabledAppsCount = remember(installedApps) { installedApps.count { !it.isEnabled } }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag("app_manager_screen")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // App Manager Suite Header Card
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilledTonalIconButton(
                                onClick = { viewModel.loadAppManagerData() },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("app_manager_refresh_button")
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = "تحديث قائمة التطبيقات")
                            }
                            FilledTonalButton(
                                onClick = {
                                    externalApkLauncher.launch(
                                        arrayOf("application/vnd.android.package-archive", "application/octet-stream", "*/*")
                                    )
                                },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("inspect_external_apk_button")
                            ) {
                                Icon(Icons.Default.Android, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (isRtl) "فحص APK" else "Analyze APK",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = if (isRtl) "مدير التطبيقات المتكامل" else "App Manager",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (shizukuStatus.hasPermission) {
                                    if (isRtl) "Shizuku متصل ✓ • فحص وتحكم شامل" else "Shizuku Connected ✓"
                                } else {
                                    if (isRtl) "تحليل الحزم، المكونات، المتتبعات والشهادات" else "Packages, Components, Trackers & Certs"
                                },
                                fontSize = 11.sp,
                                color = if (shizukuStatus.hasPermission) Color(0xFF10B981) else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Live summary chips + section toggle (Apps / Running / Trackers / Backups)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = activeSection == 0,
                            onClick = { activeSection = 0 },
                            label = {
                                Text(
                                    text = if (isRtl) "التطبيقات (${installedApps.size})" else "Apps (${installedApps.size})",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("app_manager_tab_apps")
                        )
                        FilterChip(
                            selected = activeSection == 1,
                            onClick = {
                                activeSection = 1
                                viewModel.loadRunningProcesses()
                            },
                            label = {
                                Text(
                                    text = if (isRtl) "العمليات (${runningProcesses.size})" else "Running (${runningProcesses.size})",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("app_manager_tab_running")
                        )
                        FilterChip(
                            selected = activeSection == 2,
                            onClick = {
                                activeSection = 2
                                if (globalTrackerScan.isEmpty()) viewModel.runGlobalTrackerAudit()
                            },
                            label = {
                                Text(
                                    text = if (isRtl) "المتتبعات (${globalTrackerScan.size})" else "Trackers (${globalTrackerScan.size})",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("app_manager_tab_trackers")
                        )
                        FilterChip(
                            selected = activeSection == 3,
                            onClick = { activeSection = 3 },
                            label = {
                                Text(
                                    text = if (isRtl) "النسخ (${backups.size})" else "Backups (${backups.size})",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("app_manager_tab_backups")
                        )
                        AssistChip(
                            onClick = { activeSection = 0; viewModel.updateAppFilterMode(AppFilterMode.USER) },
                            label = { Text("${if (isRtl) "مستخدم" else "User"}: $userAppsCount", fontSize = 11.sp) }
                        )
                        AssistChip(
                            onClick = { activeSection = 0; viewModel.updateAppFilterMode(AppFilterMode.SYSTEM) },
                            label = { Text("${if (isRtl) "نظام" else "System"}: $systemAppsCount", fontSize = 11.sp) }
                        )
                        AssistChip(
                            onClick = { activeSection = 0; viewModel.updateAppFilterMode(AppFilterMode.DISABLED) },
                            label = { Text("${if (isRtl) "معطل" else "Disabled"}: $disabledAppsCount", fontSize = 11.sp) }
                        )
                    }
                }
            }

            if (activeSection == 0) {
                // Search + Sort row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box {
                        OutlinedButton(
                            onClick = { showSortMenu = true },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("app_manager_sort_button")
                        ) {
                            Icon(Icons.Default.Sort, contentDescription = "ترتيب", modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (isRtl) "فرز" else "Sort", fontSize = 12.sp)
                        }
                        DropdownMenu(
                            expanded = showSortMenu,
                            onDismissRequest = { showSortMenu = false }
                        ) {
                            val sortOptions = listOf(
                                AppSortMode.NAME to (if (isRtl) "الاسم (أ-ي)" else "App Name"),
                                AppSortMode.APK_SIZE to (if (isRtl) "الحجم (الأكبر)" else "APK Size"),
                                AppSortMode.UPDATE_TIME to (if (isRtl) "آخر تحديث" else "Last Updated"),
                                AppSortMode.INSTALL_TIME to (if (isRtl) "تاريخ التثبيت" else "Install Time"),
                                AppSortMode.TARGET_SDK to "Target SDK",
                                AppSortMode.PACKAGE_NAME to (if (isRtl) "اسم الحزمة" else "Package Name")
                            )
                            sortOptions.forEach { (mode, label) ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = label,
                                            fontWeight = if (sortMode == mode) FontWeight.Bold else FontWeight.Normal,
                                            color = if (sortMode == mode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                        )
                                    },
                                    onClick = {
                                        viewModel.updateAppSortMode(mode)
                                        showSortMenu = false
                                    }
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { viewModel.updateAppManagerSearch(it) },
                        singleLine = true,
                        placeholder = {
                            Text(
                                text = if (isRtl) "ابحث باسم التطبيق أو الحزمة..." else "Search app or package...",
                                fontSize = 12.sp
                            )
                        },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { viewModel.updateAppManagerSearch("") }) {
                                    Icon(Icons.Default.Clear, contentDescription = "مسح البحث")
                                }
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("app_manager_search_input")
                    )
                }

                // Filter chips row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val filters = listOf(
                        AppFilterMode.ALL to (if (isRtl) "الكل" else "All"),
                        AppFilterMode.USER to (if (isRtl) "تطبيقات المستخدم" else "User"),
                        AppFilterMode.SYSTEM to (if (isRtl) "النظام" else "System"),
                        AppFilterMode.UPDATED_SYSTEM to (if (isRtl) "محدثة" else "Updated Sys"),
                        AppFilterMode.DISABLED to (if (isRtl) "المعطلة" else "Disabled"),
                        AppFilterMode.SPLIT_APK to "Split APKs"
                    )
                    filters.forEach { (mode, label) ->
                        FilterChip(
                            selected = filterMode == mode,
                            onClick = { viewModel.updateAppFilterMode(mode) },
                            label = { Text(label, fontSize = 11.sp) },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        )
                    }
                }

                // Multi-select batch actions bar
                if (selectedPackages.isNotEmpty()) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${selectedPackages.size} محدد",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            TextButton(onClick = {
                                viewModel.selectAllFilteredApps(filteredSortedApps.map { it.packageName })
                            }) {
                                Text(if (isRtl) "تحديد الكل" else "All", fontSize = 11.sp)
                            }
                            TextButton(onClick = { viewModel.clearAppBatchSelection() }) {
                                Text(if (isRtl) "إلغاء" else "Clear", fontSize = 11.sp)
                            }
                            Button(
                                onClick = { viewModel.batchBackupSelectedApps() },
                                contentPadding = PaddingValues(horizontal = 10.dp),
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(if (isRtl) "نسخ APK" else "Backup", fontSize = 11.sp)
                            }
                            OutlinedButton(
                                onClick = { viewModel.batchForceStopSelectedApps() },
                                contentPadding = PaddingValues(horizontal = 10.dp),
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(Icons.Default.StopCircle, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(if (isRtl) "إيقاف" else "Force Stop", fontSize = 11.sp)
                            }
                            OutlinedButton(
                                onClick = { viewModel.batchFreezeSelectedApps(false) },
                                contentPadding = PaddingValues(horizontal = 10.dp),
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(Icons.Default.AcUnit, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(if (isRtl) "تجميد" else "Freeze", fontSize = 11.sp)
                            }
                            OutlinedButton(
                                onClick = { viewModel.batchFreezeSelectedApps(true) },
                                contentPadding = PaddingValues(horizontal = 10.dp),
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(if (isRtl) "تفعيل" else "Enable", fontSize = 11.sp)
                            }
                        }
                    }
                }

                // Apps List
                if (isLoadingApps) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = if (isRtl) "جاري فحص وقراءة حزم الجهاز..." else "Scanning installed packages...",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else if (filteredSortedApps.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (isRtl) "لا توجد تطبيقات مطابقة للتصفية الحالية." else "No matching packages found.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 13.sp
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(filteredSortedApps, key = { it.packageName }) { app ->
                            val isSelected = selectedPackages.contains(app.packageName)
                            ManagedAppRow(
                                app = app,
                                isSelected = isSelected,
                                isRtl = isRtl,
                                loadIcon = { viewModel.loadAppIconBitmap(app.packageName, app.sourceDir) },
                                onToggleSelect = { viewModel.toggleAppBatchSelection(app.packageName) },
                                onInspect = { viewModel.inspectInstalledApp(app.packageName) }
                            )
                        }
                    }
                }
            } else if (activeSection == 1) {
                // Running Processes Tab
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isRtl) "العمليات النشطة في الذاكرة" else "Active Running Processes",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    OutlinedButton(
                        onClick = { viewModel.loadRunningProcesses() },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (isRtl) "تحديث" else "Refresh", fontSize = 11.sp)
                    }
                }
                if (isLoadingProcesses) {
                    Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else if (runningProcesses.isEmpty()) {
                    Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        Text(
                            text = if (isRtl) "لم يتم العثور على عمليات نشطة ظاهرة." else "No visible running processes.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 13.sp
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(runningProcesses, key = { "${it.pid}_${it.processName}" }) { proc ->
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(proc.processName, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        val memText = if (proc.memoryKb > 0L) " • ${formatAppBytes(proc.memoryKb * 1024L)}" else ""
                                        Text(
                                            text = "PID ${proc.pid} • ${proc.user}$memText",
                                            fontSize = 11.sp,
                                            fontFamily = FontFamily.Monospace,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(
                                        onClick = { viewModel.inspectInstalledApp(proc.packageNameHint) },
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) {
                                        Icon(Icons.Default.Info, contentDescription = "فحص الحزمة", tint = MaterialTheme.colorScheme.primary)
                                    }
                                    IconButton(
                                        onClick = { viewModel.forceStopManagedApp(proc.packageNameHint) },
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) {
                                        Icon(Icons.Default.StopCircle, contentDescription = "إيقاف إجباري", tint = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                    }
                }
            } else if (activeSection == 2) {
                // Global Trackers Audit Tab
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isRtl) "فحص المتتبعات في تطبيقات المستخدم" else "User Apps Tracker Audit",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Button(
                        onClick = { viewModel.runGlobalTrackerAudit() },
                        enabled = !isScanningGlobalTrackers,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Default.Radar, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (isRtl) "بدء الفحص" else "Scan All", fontSize = 11.sp)
                    }
                }
                if (isScanningGlobalTrackers) {
                    Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator()
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = if (isRtl) "جاري مسح ملفات DEX للمتتبعات..." else "Scanning APK DEX entries...",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else if (globalTrackerScan.isEmpty()) {
                    Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        Text(
                            text = if (isRtl) "اضغط بدء الفحص لاكتشاف أدوات التتبع والإعلانات داخل التطبيقات." else "Tap Scan All to audit user apps for embedded trackers.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(globalTrackerScan, key = { it.packageName }) { item ->
                            Card(
                                onClick = { viewModel.inspectInstalledApp(item.packageName) },
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(
                                    1.dp,
                                    if (item.highRiskCount > 0) MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
                                    else Color(0xFFF59E0B).copy(alpha = 0.5f)
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(item.appName, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                        AppBadgeChip(
                                            text = "${item.trackersCount} Trackers",
                                            color = if (item.highRiskCount > 0) MaterialTheme.colorScheme.error else Color(0xFFF59E0B)
                                        )
                                    }
                                    Text(
                                        text = item.packageName,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = item.trackerNames.joinToString(" • "),
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                // Backups Vault List
                if (backups.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = Icons.Default.Archive,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.outline,
                                modifier = Modifier.size(56.dp)
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = if (isRtl) "لا توجد نسخ APK احتياطية محفوظة بعد." else "No APK backups saved yet.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 13.sp
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(backups, key = { it.filePath }) { backup ->
                            ApkBackupRowCard(
                                entry = backup,
                                isRtl = isRtl,
                                onInstall = { viewModel.installBackupEntry(backup) },
                                onShare = { viewModel.shareBackupEntry(backup) },
                                onOpenBinary = { viewModel.openBinaryReaderForPath(backup.filePath) },
                                onDelete = { viewModel.deleteBackupEntry(backup) }
                            )
                        }
                    }
                }
            }
        }

        if (isInspecting) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.55f))
                    .clickable(enabled = false) {},
                contentAlignment = Alignment.Center
            ) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = if (isRtl) "جاري تحليل التطبيق والمكونات والمتتبعات..." else "Inspecting package & trackers...",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        inspectedDetail?.let { detail ->
            AppDetailsDialog(
                detail = detail,
                appLanguage = appLanguage,
                loadIcon = { viewModel.loadAppIconBitmap(detail.summary.packageName, detail.summary.sourceDir) },
                onDismiss = { viewModel.closeAppInspection() },
                onLaunch = { viewModel.launchManagedApp(detail.summary.packageName) },
                onBackup = { viewModel.backupSingleApp(detail.summary) },
                onForceStop = { viewModel.forceStopManagedApp(detail.summary.packageName) },
                onToggleFreeze = { enable -> viewModel.toggleFreezeManagedApp(detail.summary.packageName, enable) },
                onClearData = { viewModel.clearManagedAppData(detail.summary.packageName) },
                onOpenSystemSettings = { viewModel.openManagedAppSettings(detail.summary.packageName) },
                onUninstall = { viewModel.uninstallManagedApp(detail.summary.packageName) },
                onOpenApkInBinaryReader = { viewModel.openBinaryReaderForPath(detail.summary.sourceDir) },
                onToggleComponent = { className, enable ->
                    viewModel.toggleAppComponent(detail.summary.packageName, className, enable)
                },
                onTogglePermission = { permName, grant ->
                    viewModel.toggleAppRuntimePermission(detail.summary.packageName, permName, grant)
                },
                onUpdateAppOp = { opName, mode ->
                    viewModel.updateAppOpMode(detail.summary.packageName, opName, mode)
                },
                onLaunchActivity = { className ->
                    viewModel.launchComponentActivity(detail.summary.packageName, className)
                },
                onLaunchComponent = { className, type ->
                    viewModel.launchComponent(detail.summary.packageName, className, type)
                },
                onCreateComponentShortcut = { comp, customLabel ->
                    viewModel.createComponentDesktopShortcut(
                        packageName = detail.summary.packageName,
                        componentClass = comp.name,
                        type = comp.type,
                        customLabel = customLabel,
                        sourceDir = detail.summary.sourceDir
                    )
                },
                onExportRules = {
                    val rulesText = viewModel.buildPackageRulesExport(detail)
                    clipboard.setText(androidx.compose.ui.text.AnnotatedString(rulesText))
                    viewModel.showToastNotice(
                        if (isRtl) "تم نسخ قواعد الحجب والتكوين للحافظة." else "Package rules copied to clipboard."
                    )
                }
            )
        }
    }
}

@Composable
private fun ManagedAppRow(
    app: ManagedAppSummary,
    isSelected: Boolean,
    isRtl: Boolean,
    loadIcon: () -> android.graphics.Bitmap?,
    onToggleSelect: () -> Unit,
    onInspect: () -> Unit
) {
    val iconBitmap = remember(app.packageName) { loadIcon() }

    Card(
        onClick = onInspect,
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
            else MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
        ),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("app_row_${app.packageName}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = isSelected,
                onCheckedChange = { onToggleSelect() },
                modifier = Modifier.minimumInteractiveComponentSize()
            )

            Spacer(modifier = Modifier.width(6.dp))

            if (iconBitmap != null) {
                Image(
                    bitmap = iconBitmap.asImageBitmap(),
                    contentDescription = app.appName,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Android,
                        contentDescription = app.appName,
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = app.appName,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (app.isEnabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = app.packageName,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AppBadgeChip(
                        text = "v${app.versionName}",
                        color = MaterialTheme.colorScheme.primary
                    )
                    AppBadgeChip(
                        text = formatAppBytes(app.apkSizeBytes),
                        color = MaterialTheme.colorScheme.secondary
                    )
                    AppBadgeChip(
                        text = "SDK ${app.targetSdk}",
                        color = Color(0xFF38BDF8)
                    )
                    if (app.isSystemApp) {
                        AppBadgeChip(
                            text = if (isRtl) "نظام" else "SYS",
                            color = Color(0xFFF59E0B)
                        )
                    }
                    if (!app.isEnabled) {
                        AppBadgeChip(
                            text = if (isRtl) "معطل" else "DISABLED",
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    if (app.isSplitApk) {
                        AppBadgeChip(
                            text = "SPLIT",
                            color = Color(0xFF10B981)
                        )
                    }
                }
            }

            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = if (isRtl) "فتح التفاصيل" else "Open Details",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun AppBadgeChip(text: String, color: Color) {
    Surface(
        color = color.copy(alpha = 0.14f),
        shape = RoundedCornerShape(5.dp)
    ) {
        Text(
            text = text,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.Monospace,
            color = color,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun ApkBackupRowCard(
    entry: ApkBackupEntry,
    isRtl: Boolean,
    onInstall: () -> Unit,
    onShare: () -> Unit,
    onOpenBinary: () -> Unit,
    onDelete: () -> Unit
) {
    val dateStr = remember(entry.createdAt) {
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(entry.createdAt))
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.fileName,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${entry.packageName} • v${entry.versionName} • ${formatAppBytes(entry.sizeBytes)}",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "$dateStr • SHA-256: ${entry.sha256.take(16)}...",
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (entry.isSplitBundle) {
                    AppBadgeChip(text = "APKS", color = Color(0xFF10B981))
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = onInstall,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(Icons.Default.InstallMobile, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(if (isRtl) "تثبيت" else "Install", fontSize = 11.sp)
                }
                OutlinedButton(
                    onClick = onShare,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(if (isRtl) "مشاركة" else "Share", fontSize = 11.sp)
                }
                OutlinedButton(
                    onClick = onOpenBinary,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(Icons.Default.Memory, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(if (isRtl) "بيناري" else "Binary", fontSize = 11.sp)
                }
                OutlinedButton(
                    onClick = onDelete,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(Icons.Default.Delete, contentDescription = if (isRtl) "حذف" else "Delete", modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

private fun resolveUriName(context: android.content.Context, uri: android.net.Uri): String? {
    var result: String? = null
    if (uri.scheme == "content") {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (idx != -1) result = cursor.getString(idx)
            }
        }
    }
    if (result == null) {
        result = uri.path?.substringAfterLast('/')
    }
    return result
}

internal fun formatAppBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.2f MB", mb)
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f GB", gb)
}
