package com.example.ui

import android.graphics.Bitmap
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
import androidx.compose.material.icons.automirrored.filled.AddToHomeScreen
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.AppComponentEntry
import com.example.data.AppComponentType
import com.example.data.AppDetailInspection
import com.example.data.AppDetailTab
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AppDetailsDialog(
    detail: AppDetailInspection,
    appLanguage: String,
    loadIcon: () -> Bitmap?,
    onDismiss: () -> Unit,
    onLaunch: () -> Unit,
    onBackup: () -> Unit,
    onForceStop: () -> Unit,
    onToggleFreeze: (Boolean) -> Unit,
    onClearData: () -> Unit,
    onOpenSystemSettings: () -> Unit,
    onUninstall: () -> Unit,
    onOpenApkInBinaryReader: () -> Unit,
    onToggleComponent: (className: String, enable: Boolean) -> Unit,
    onTogglePermission: (permName: String, grant: Boolean) -> Unit,
    onUpdateAppOp: (opName: String, mode: String) -> Unit,
    onLaunchActivity: (className: String) -> Unit = {},
    onLaunchComponent: (className: String, type: AppComponentType) -> Unit = { className, _ -> onLaunchActivity(className) },
    onCreateComponentShortcut: (comp: AppComponentEntry, customLabel: String) -> Unit = { _, _ -> },
    onExportRules: () -> Unit = {}
) {
    val isRtl = appLanguage == "ar"
    val summary = detail.summary
    val iconBitmap = remember(summary.packageName, summary.sourceDir) { loadIcon() }
    val clipboard = LocalClipboardManager.current

    var selectedTab by remember { mutableStateOf(AppDetailTab.OVERVIEW) }
    var componentFilter by remember { mutableStateOf(AppComponentType.ACTIVITY) }
    var searchInTab by remember { mutableStateOf("") }
    var selectedComponentForAction by remember { mutableStateOf<AppComponentEntry?>(null) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.97f)
                .fillMaxHeight(0.93f)
                .testTag("app_details_dialog"),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Default.Close, contentDescription = if (isRtl) "إغلاق" else "Close")
                    }

                    Spacer(modifier = Modifier.width(6.dp))

                    if (iconBitmap != null) {
                        Image(
                            bitmap = iconBitmap.asImageBitmap(),
                            contentDescription = summary.appName,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(12.dp))
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Android, contentDescription = summary.appName, tint = MaterialTheme.colorScheme.primary)
                        }
                    }

                    Spacer(modifier = Modifier.width(10.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = summary.appName,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = summary.packageName,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "v${summary.versionName} (${summary.versionCode}) • ${formatAppBytes(summary.apkSizeBytes)} • ${detail.detectedTrackers.size} Trackers",
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Quick Action Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (!summary.isExternalArchive && summary.hasLauncher) {
                        FilledTonalButton(
                            onClick = onLaunch,
                            contentPadding = PaddingValues(horizontal = 10.dp),
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (isRtl) "تشغيل" else "Launch", fontSize = 11.sp)
                        }
                    }
                    FilledTonalButton(
                        onClick = onBackup,
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (isRtl) "نسخ APK" else "Backup APK", fontSize = 11.sp)
                    }
                    FilledTonalButton(
                        onClick = onOpenApkInBinaryReader,
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Default.Memory, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (isRtl) "قراءة بالبيناري" else "Binary", fontSize = 11.sp)
                    }
                    OutlinedButton(
                        onClick = onExportRules,
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Default.Rule, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (isRtl) "تصدير القواعد" else "Rules", fontSize = 11.sp)
                    }
                    if (!summary.isExternalArchive) {
                        OutlinedButton(
                            onClick = onForceStop,
                            contentPadding = PaddingValues(horizontal = 10.dp),
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.Default.StopCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (isRtl) "إيقاف" else "Force Stop", fontSize = 11.sp)
                        }
                        OutlinedButton(
                            onClick = { onToggleFreeze(!summary.isEnabled) },
                            contentPadding = PaddingValues(horizontal = 10.dp),
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.Default.AcUnit, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (summary.isEnabled) (if (isRtl) "تجميد" else "Freeze") else (if (isRtl) "تفعيل" else "Enable"),
                                fontSize = 11.sp
                            )
                        }
                        OutlinedButton(
                            onClick = onOpenSystemSettings,
                            contentPadding = PaddingValues(horizontal = 10.dp),
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (isRtl) "الإعدادات" else "App Info", fontSize = 11.sp)
                        }
                        OutlinedButton(
                            onClick = onClearData,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFF59E0B)),
                            contentPadding = PaddingValues(horizontal = 10.dp),
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.Default.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (isRtl) "مسح البيانات" else "Clear Data", fontSize = 11.sp)
                        }
                        OutlinedButton(
                            onClick = onUninstall,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            contentPadding = PaddingValues(horizontal = 10.dp),
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (isRtl) "إلغاء التثبيت" else "Uninstall", fontSize = 11.sp)
                        }
                    }
                }

                // Detail Sections Tab Row
                val tabs = listOf(
                    AppDetailTab.OVERVIEW to (if (isRtl) "معلومات" else "Info"),
                    AppDetailTab.COMPONENTS to (if (isRtl) "المكونات" else "Components"),
                    AppDetailTab.PERMISSIONS to (if (isRtl) "الأذونات (${detail.permissions.size})" else "Perms (${detail.permissions.size})"),
                    AppDetailTab.APP_OPS to "AppOps (${detail.appOps.size})",
                    AppDetailTab.TRACKERS to (if (isRtl) "المتتبعات (${detail.detectedTrackers.size})" else "Trackers (${detail.detectedTrackers.size})"),
                    AppDetailTab.SIGNATURES to (if (isRtl) "الشهادات" else "Signatures"),
                    AppDetailTab.MANIFEST to "Manifest",
                    AppDetailTab.LIBRARIES to (if (isRtl) "المكتبات" else "Libs")
                )
                ScrollableTabRow(
                    selectedTabIndex = tabs.indexOfFirst { it.first == selectedTab }.coerceAtLeast(0),
                    edgePadding = 2.dp
                ) {
                    tabs.forEach { (tab, label) ->
                        Tab(
                            selected = selectedTab == tab,
                            onClick = {
                                selectedTab = tab
                                searchInTab = ""
                            },
                            text = { Text(label, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                        )
                    }
                }

                if (selectedTab == AppDetailTab.COMPONENTS || selectedTab == AppDetailTab.PERMISSIONS || selectedTab == AppDetailTab.APP_OPS) {
                    OutlinedTextField(
                        value = searchInTab,
                        onValueChange = { searchInTab = it },
                        singleLine = true,
                        placeholder = {
                            Text(if (isRtl) "تصفية..." else "Filter...", fontSize = 12.sp)
                        },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // Tab Content Area
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    when (selectedTab) {
                        AppDetailTab.OVERVIEW -> {
                            val dateFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
                            val infoRows = listOf(
                                (if (isRtl) "اسم الحزمة" else "Package") to summary.packageName,
                                (if (isRtl) "الإصدار" else "Version") to "${summary.versionName} (${summary.versionCode})",
                                "Target / Min SDK" to "API ${summary.targetSdk} / Min ${summary.minSdk}",
                                "UID" to if (summary.uid >= 0) summary.uid.toString() else "Archive",
                                (if (isRtl) "المثبت" else "Installer") to (summary.installerPackage ?: "Unknown / Sideloaded"),
                                (if (isRtl) "أول تثبيت" else "First Install") to dateFmt.format(Date(summary.firstInstallTime)),
                                (if (isRtl) "آخر تحديث" else "Last Update") to dateFmt.format(Date(summary.lastUpdateTime)),
                                (if (isRtl) "ملف APK الأساسي" else "Source APK") to summary.sourceDir,
                                (if (isRtl) "مجلد البيانات" else "Data Dir") to summary.dataDir.ifBlank { "-" },
                                "Split APKs" to if (summary.isSplitApk) "${summary.splitPaths.size} splits (${summary.splitNames.joinToString()})" else "None",
                                "APK SHA-256" to (detail.apkSha256 ?: "Unavailable"),
                                "DEX Count" to detail.dexCount.toString()
                            )
                            items(infoRows) { (k, v) ->
                                KeyValueRowCard(
                                    label = k,
                                    value = v,
                                    onCopy = { clipboard.setText(AnnotatedString(v)) }
                                )
                            }
                        }

                        AppDetailTab.COMPONENTS -> {
                            item {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    val compTabs = listOf(
                                        AppComponentType.ACTIVITY to "Activities (${detail.activities.size})",
                                        AppComponentType.SERVICE to "Services (${detail.services.size})",
                                        AppComponentType.RECEIVER to "Receivers (${detail.receivers.size})",
                                        AppComponentType.PROVIDER to "Providers (${detail.providers.size})"
                                    )
                                    compTabs.forEach { (type, title) ->
                                        FilterChip(
                                            selected = componentFilter == type,
                                            onClick = { componentFilter = type },
                                            label = { Text(title, fontSize = 11.sp) }
                                        )
                                    }
                                }
                            }
                            val list: List<AppComponentEntry> = when (componentFilter) {
                                AppComponentType.ACTIVITY -> detail.activities
                                AppComponentType.SERVICE -> detail.services
                                AppComponentType.RECEIVER -> detail.receivers
                                AppComponentType.PROVIDER -> detail.providers
                            }.filter {
                                searchInTab.isBlank() || it.name.contains(searchInTab, ignoreCase = true)
                            }
                            if (list.isEmpty()) {
                                item { EmptyTabMessage(if (isRtl) "لا توجد مكونات مطابقة." else "No matching components.") }
                            } else {
                                if (!summary.isExternalArchive) {
                                    item {
                                        Text(
                                            text = if (isRtl) {
                                                "اضغط على أي مكون لتشغيله أو إنشاء اختصار له على سطح المكتب"
                                            } else {
                                                "Tap any component to launch it or create a home screen shortcut"
                                            },
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                items(list) { comp ->
                                    val isRunnable = !summary.isExternalArchive &&
                                        comp.type != AppComponentType.PROVIDER &&
                                        comp.isEnabled
                                    Card(
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { selectedComponentForAction = comp }
                                            .testTag("component_card_${comp.shortName}")
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = comp.shortName,
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                                Text(
                                                    text = comp.name,
                                                    fontSize = 10.sp,
                                                    fontFamily = FontFamily.Monospace,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                Row(
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    modifier = Modifier.padding(top = 4.dp)
                                                ) {
                                                    if (comp.isExported) {
                                                        SmallTag("EXPORTED", Color(0xFFF59E0B))
                                                    }
                                                    if (!comp.permission.isNullOrBlank()) {
                                                        SmallTag(comp.permission.substringAfterLast('.'), MaterialTheme.colorScheme.primary)
                                                    }
                                                }
                                            }
                                            if (isRunnable) {
                                                IconButton(
                                                    onClick = { selectedComponentForAction = comp },
                                                    modifier = Modifier
                                                        .minimumInteractiveComponentSize()
                                                        .testTag("component_shortcut_btn_${comp.shortName}")
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.AutoMirrored.Filled.AddToHomeScreen,
                                                        contentDescription = if (isRtl) "إنشاء اختصار على سطح المكتب" else "Create Desktop Shortcut",
                                                        tint = MaterialTheme.colorScheme.secondary
                                                    )
                                                }
                                                if (comp.type == AppComponentType.ACTIVITY && comp.isExported) {
                                                    IconButton(
                                                        onClick = { onLaunchComponent(comp.name, comp.type) },
                                                        modifier = Modifier
                                                            .minimumInteractiveComponentSize()
                                                            .testTag("component_launch_btn_${comp.shortName}")
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Default.PlayArrow,
                                                            contentDescription = if (isRtl) "تشغيل المكون" else "Launch Component",
                                                            tint = MaterialTheme.colorScheme.primary
                                                        )
                                                    }
                                                }
                                            }
                                            if (!summary.isExternalArchive) {
                                                Switch(
                                                    checked = comp.isEnabled,
                                                    onCheckedChange = { newState ->
                                                        onToggleComponent(comp.name, newState)
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        AppDetailTab.PERMISSIONS -> {
                            val filteredPerms = detail.permissions.filter {
                                searchInTab.isBlank() || it.name.contains(searchInTab, ignoreCase = true)
                            }
                            if (filteredPerms.isEmpty()) {
                                item { EmptyTabMessage(if (isRtl) "لا توجد أذونات مطلوبة." else "No requested permissions.") }
                            } else {
                                items(filteredPerms) { perm ->
                                    Card(
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(perm.shortName, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                                Text(
                                                    text = perm.name,
                                                    fontSize = 10.sp,
                                                    fontFamily = FontFamily.Monospace,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                Row(
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    modifier = Modifier.padding(top = 4.dp)
                                                ) {
                                                    SmallTag(
                                                        text = perm.protectionLevel,
                                                        color = if (perm.isRuntime) Color(0xFFF59E0B) else MaterialTheme.colorScheme.secondary
                                                    )
                                                    SmallTag(
                                                        text = if (perm.isGranted) "GRANTED" else "DENIED",
                                                        color = if (perm.isGranted) Color(0xFF10B981) else MaterialTheme.colorScheme.error
                                                    )
                                                }
                                            }
                                            if (!summary.isExternalArchive && perm.isRuntime) {
                                                Switch(
                                                    checked = perm.isGranted,
                                                    onCheckedChange = { grant ->
                                                        onTogglePermission(perm.name, grant)
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        AppDetailTab.APP_OPS -> {
                            val filteredOps = detail.appOps.filter {
                                searchInTab.isBlank() || it.opName.contains(searchInTab, ignoreCase = true)
                            }
                            if (filteredOps.isEmpty()) {
                                item {
                                    EmptyTabMessage(
                                        if (isRtl) "قراءة قواعد AppOps الكاملة تتطلب صلاحية Root أو تنفيذ عبر ADB."
                                        else "Reading AppOps rules requires Root or ADB shell privileges."
                                    )
                                }
                            } else {
                                items(filteredOps) { op ->
                                    Card(
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(op.opName, fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                                                SmallTag(
                                                    text = op.mode.uppercase(Locale.US),
                                                    color = if (op.mode == "allow") Color(0xFF10B981) else MaterialTheme.colorScheme.error
                                                )
                                            }
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                listOf("allow", "ignore", "deny", "default").forEach { mode ->
                                                    FilterChip(
                                                        selected = op.mode == mode,
                                                        onClick = { onUpdateAppOp(op.opName, mode) },
                                                        label = { Text(mode, fontSize = 10.sp) }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        AppDetailTab.TRACKERS -> {
                            if (detail.detectedTrackers.isEmpty()) {
                                item {
                                    EmptyTabMessage(
                                        if (isRtl) "لم يتم العثور على أي متتبعات معروفة داخل حزمة APK ✓"
                                        else "No known trackers detected inside this APK ✓"
                                    )
                                }
                            } else {
                                items(detail.detectedTrackers) { tracker ->
                                    val riskColor = when (tracker.riskLevel) {
                                        "High" -> MaterialTheme.colorScheme.error
                                        "Medium" -> Color(0xFFF59E0B)
                                        else -> Color(0xFF10B981)
                                    }
                                    Card(
                                        colors = CardDefaults.cardColors(containerColor = riskColor.copy(alpha = 0.1f)),
                                        border = BorderStroke(1.dp, riskColor.copy(alpha = 0.4f)),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(tracker.name, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                                SmallTag("${tracker.riskLevel} • ${tracker.category}", riskColor)
                                            }
                                            Text(
                                                text = "Signature: ${tracker.matchedSignature}",
                                                fontSize = 11.sp,
                                                fontFamily = FontFamily.Monospace,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        AppDetailTab.SIGNATURES -> {
                            if (detail.signingCerts.isEmpty()) {
                                item { EmptyTabMessage(if (isRtl) "لم يتم العثور على شهادات توقيع." else "No signing certificates found.") }
                            } else {
                                items(detail.signingCerts) { cert ->
                                    val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
                                    Card(
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text("Subject: ${cert.subject}", fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                                            Text("Issuer: ${cert.issuer}", fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                                            Text("Algorithm: ${cert.sigAlgName} • Serial: ${cert.serialNumber}", fontSize = 11.sp)
                                            Text(
                                                text = "Valid: ${dateFmt.format(Date(cert.validFrom))} → ${dateFmt.format(Date(cert.validUntil))}",
                                                fontSize = 11.sp
                                            )
                                            HorizontalDivider()
                                            KeyValueRowCard("SHA-256", cert.sha256) { clipboard.setText(AnnotatedString(cert.sha256)) }
                                            KeyValueRowCard("SHA-1", cert.sha1) { clipboard.setText(AnnotatedString(cert.sha1)) }
                                            KeyValueRowCard("MD5", cert.md5) { clipboard.setText(AnnotatedString(cert.md5)) }
                                        }
                                    }
                                }
                            }
                        }

                        AppDetailTab.MANIFEST -> {
                            item {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "AndroidManifest.xml (Decoded AXML)",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    OutlinedButton(
                                        onClick = { clipboard.setText(AnnotatedString(detail.decodedManifestXml)) },
                                        enabled = detail.decodedManifestXml.isNotBlank(),
                                        contentPadding = PaddingValues(horizontal = 10.dp),
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) {
                                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(if (isRtl) "نسخ XML" else "Copy XML", fontSize = 11.sp)
                                    }
                                }
                            }
                            item {
                                Surface(
                                    color = Color(0xFF020617),
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = detail.decodedManifestXml.ifBlank { "<!-- AndroidManifest.xml unavailable -->" },
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = Color(0xFFA7F3D0),
                                        modifier = Modifier
                                            .horizontalScroll(rememberScrollState())
                                            .padding(12.dp)
                                    )
                                }
                            }
                        }

                        AppDetailTab.LIBRARIES -> {
                            item {
                                Text(
                                    text = if (isRtl) "المكتبات الأصيلة (${detail.nativeLibraries.size}) • عدد DEX: ${detail.dexCount}" else "Native Libs (${detail.nativeLibraries.size}) • DEX: ${detail.dexCount}",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (detail.nativeLibraries.isEmpty() && detail.sharedLibraries.isEmpty() && detail.requestedFeatures.isEmpty()) {
                                item { EmptyTabMessage(if (isRtl) "لا توجد مكتبات أو ميزات مسجلة." else "No native/shared libraries found.") }
                            } else {
                                items(detail.nativeLibraries) { soLib ->
                                    KeyValueRowCard("Native .so", soLib) { clipboard.setText(AnnotatedString(soLib)) }
                                }
                                items(detail.sharedLibraries) { shLib ->
                                    KeyValueRowCard("Shared Lib", shLib) { clipboard.setText(AnnotatedString(shLib)) }
                                }
                                items(detail.requestedFeatures) { feat ->
                                    KeyValueRowCard("Feature", feat) { clipboard.setText(AnnotatedString(feat)) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    selectedComponentForAction?.let { comp ->
        var shortcutLabel by remember(comp.name) {
            mutableStateOf(comp.shortName.ifBlank { comp.name.substringAfterLast('.') })
        }
        val canPinOrRun = !summary.isExternalArchive && comp.type != AppComponentType.PROVIDER
        AlertDialog(
            onDismissRequest = { selectedComponentForAction = null },
            modifier = Modifier.testTag("component_action_dialog"),
            title = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = comp.shortName,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = comp.name,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        SmallTag(comp.type.name, MaterialTheme.colorScheme.primary)
                        SmallTag(
                            text = if (comp.isExported) "EXPORTED" else "PRIVATE",
                            color = if (comp.isExported) Color(0xFFF59E0B) else MaterialTheme.colorScheme.secondary
                        )
                        SmallTag(
                            text = if (comp.isEnabled) "ENABLED" else "DISABLED",
                            color = if (comp.isEnabled) Color(0xFF10B981) else MaterialTheme.colorScheme.error
                        )
                    }

                    if (canPinOrRun) {
                        OutlinedTextField(
                            value = shortcutLabel,
                            onValueChange = { shortcutLabel = it.take(64) },
                            label = {
                                Text(if (isRtl) "اسم الاختصار على سطح المكتب" else "Home Screen Shortcut Label")
                            },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("shortcut_label_input")
                        )

                        Button(
                            onClick = {
                                onCreateComponentShortcut(comp, shortcutLabel)
                                selectedComponentForAction = null
                            },
                            enabled = comp.isEnabled,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("create_component_shortcut_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.AddToHomeScreen,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (isRtl) "إنشاء اختصار على سطح المكتب" else "Create Desktop Shortcut"
                            )
                        }

                        FilledTonalButton(
                            onClick = {
                                onLaunchComponent(comp.name, comp.type)
                                selectedComponentForAction = null
                            },
                            enabled = comp.isEnabled,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("launch_component_now_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (isRtl) "تشغيل المكون الآن" else "Launch Component Now"
                            )
                        }

                        if (!comp.isEnabled) {
                            Text(
                                text = if (isRtl) {
                                    "المكون معطل حالياً. قم بتفعيله أولاً لتشغيله أو إنشاء اختصار له."
                                } else {
                                    "Component is disabled. Enable it first to run or pin a shortcut."
                                },
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.error
                            )
                        } else if (!comp.isExported) {
                            Text(
                                text = if (isRtl) {
                                    "ملاحظة: هذا المكون خاص (غير مصدّر)، لذا يتطلب تشغيله من الاختصار تفعيل Shizuku أو صلاحية Root."
                                } else {
                                    "Note: This component is not exported; launching via shortcut requires Shizuku or Root."
                                },
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else if (comp.type == AppComponentType.PROVIDER) {
                        Text(
                            text = if (isRtl) {
                                "مزودات المحتوى (Providers) لا يمكن تشغيلها كشاشات أو تثبيتها كاختصار مباشر."
                            } else {
                                "Content Providers cannot be directly launched or pinned as shortcuts."
                            },
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (!summary.isExternalArchive) {
                        OutlinedButton(
                            onClick = {
                                onToggleComponent(comp.name, !comp.isEnabled)
                                selectedComponentForAction = null
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("toggle_component_state_button")
                        ) {
                            Icon(
                                imageVector = if (comp.isEnabled) Icons.Default.ToggleOff else Icons.Default.ToggleOn,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (comp.isEnabled) {
                                    if (isRtl) "تعطيل المكون" else "Disable Component"
                                } else {
                                    if (isRtl) "تفعيل المكون" else "Enable Component"
                                }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(comp.name))
                        selectedComponentForAction = null
                    },
                    modifier = Modifier.testTag("copy_component_name_button")
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(if (isRtl) "نسخ الاسم" else "Copy Name")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { selectedComponentForAction = null },
                    modifier = Modifier.testTag("close_component_dialog_button")
                ) {
                    Text(if (isRtl) "إغلاق" else "Close")
                }
            }
        )
    }
}

@Composable
private fun KeyValueRowCard(
    label: String,
    value: String,
    onCopy: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onCopy)
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                text = label,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = value,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun SmallTag(text: String, color: Color) {
    Surface(
        color = color.copy(alpha = 0.14f),
        shape = RoundedCornerShape(5.dp)
    ) {
        Text(
            text = text,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            color = color,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun EmptyTabMessage(message: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 28.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = message,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
