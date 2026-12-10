package com.example.ui

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.DexMethodDetail
import com.example.data.DexStringItem
import com.example.data.DiffLineType
import com.example.data.StringPoolEntry
import java.io.File

@Composable
fun ApkStudioScreen(
    viewModel: RomViewModel,
    appLanguage: String
) {
    val isRtl = appLanguage == "ar"
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    val targetPath by viewModel.mtInspectedTargetPath.collectAsStateWithLifecycle()
    val workspacePath by viewModel.apkStudioWorkspacePath.collectAsStateWithLifecycle()
    val lastBuiltApkPath by viewModel.mtLastBuiltApkPath.collectAsStateWithLifecycle()
    val dexEntries by viewModel.apkStudioDexEntries.collectAsStateWithLifecycle()
    val selectedDex by viewModel.apkStudioSelectedDex.collectAsStateWithLifecycle()
    val dexMethods by viewModel.apkStudioDexMethods.collectAsStateWithLifecycle()
    val dexStrings by viewModel.apkStudioDexStrings.collectAsStateWithLifecycle()
    val dexReports by viewModel.mtDexReports.collectAsStateWithLifecycle()
    val arscReport by viewModel.mtArscReport.collectAsStateWithLifecycle()
    val arscStrings by viewModel.apkStudioArscStrings.collectAsStateWithLifecycle()
    val manifestXml by viewModel.mtManifestXml.collectAsStateWithLifecycle()
    val axmlMeta by viewModel.apkStudioAxmlMeta.collectAsStateWithLifecycle()
    val axmlStrings by viewModel.apkStudioAxmlStrings.collectAsStateWithLifecycle()
    val sigVerif by viewModel.mtApkSignatureVerification.collectAsStateWithLifecycle()
    val certs by viewModel.apkStudioCertificates.collectAsStateWithLifecycle()
    val activeKeystoreCert by viewModel.apkStudioActiveKeystoreCert.collectAsStateWithLifecycle()
    val diffReport by viewModel.apkStudioDiffReport.collectAsStateWithLifecycle()
    val regexHits by viewModel.apkStudioRegexHits.collectAsStateWithLifecycle()
    val snapshots by viewModel.apkStudioSnapshots.collectAsStateWithLifecycle()
    val alignmentReport by viewModel.apkStudioAlignmentReport.collectAsStateWithLifecycle()
    val structure by viewModel.apkStudioStructure.collectAsStateWithLifecycle()
    val archiveEntries by viewModel.apkStudioArchiveEntries.collectAsStateWithLifecycle()
    val endpoints by viewModel.apkStudioEndpoints.collectAsStateWithLifecycle()
    val securityAudit by viewModel.apkStudioSecurityAudit.collectAsStateWithLifecycle()
    val savedApks by viewModel.apkStudioSavedApks.collectAsStateWithLifecycle()
    val installedApps by viewModel.installedApps.collectAsStateWithLifecycle()
    val isLoadingApps by viewModel.isLoadingApps.collectAsStateWithLifecycle()

    // 0: APK & Build | 1: Assembly & DEX | 2: ARSC | 3: Manifest | 4: Sign & Certs | 5: Diff/Regex/Hex | 6: Structure & Safety
    var subTab by remember { mutableIntStateOf(0) }
    var dexMode by remember { mutableIntStateOf(0) } // 0: Assembly Methods, 1: DEX Strings
    var dexFilter by remember { mutableStateOf("") }
    var arscFilter by remember { mutableStateOf("") }
    var manifestMode by remember { mutableIntStateOf(0) } // 0: Flags & Strings, 1: Decoded XML
    var manifestFilter by remember { mutableStateOf("") }
    var versionCodeEdit by remember(axmlMeta.versionCode) { mutableStateOf(axmlMeta.versionCode?.toString() ?: "") }

    // Diff / Regex / Hex states
    var leftDiffText by remember { mutableStateOf("") }
    var rightDiffText by remember { mutableStateOf("") }
    var regexPattern by remember { mutableStateOf("") }
    var regexEnabled by remember { mutableStateOf(true) }
    var hexEntryInput by remember(targetPath) { mutableStateOf(targetPath?.let { "$it!/classes.dex" } ?: "") }
    var hexOffsetInput by remember { mutableStateOf("0x00") }
    var hexBytesInput by remember { mutableStateOf("") }

    // Dialog states
    var editingMethod by remember { mutableStateOf<DexMethodDetail?>(null) }
    var editingDexString by remember { mutableStateOf<DexStringItem?>(null) }
    var editingArscString by remember { mutableStateOf<StringPoolEntry?>(null) }
    var editingAxmlString by remember { mutableStateOf<StringPoolEntry?>(null) }
    var showCustomCertDialog by remember { mutableStateOf(false) }
    var showCustomKeystoreDialog by remember { mutableStateOf(false) }
    var showCloneApkDialog by remember { mutableStateOf(false) }
    var showPickInstalledAppDialog by remember { mutableStateOf(false) }
    var previewingEntry by remember { mutableStateOf<Pair<String, String>?>(null) }
    var injectingEntryPath by remember { mutableStateOf<String?>(null) }

    val pickApkLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            var name = "target.apk"
            context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && c.moveToFirst()) name = c.getString(idx) ?: name
            }
            viewModel.apkStudioOpenExternalUri(uri, name)
        }
    }

    val exportApkLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")
    ) { uri ->
        val src = lastBuiltApkPath ?: targetPath
        if (uri != null && !src.isNullOrBlank()) {
            viewModel.mtExportApkToUri(src, uri)
        }
    }

    val exportReportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            viewModel.apkStudioExportAnalysisReport(uri)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Header Bar
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Android, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isRtl) "استوديو تعديل APK والاسمبلي" else "APK & Assembly Studio",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                        Text(
                            text = targetPath?.let { File(it).name }
                                ?: if (isRtl) "اختر ملف APK أو DEX أو ARSC للبدء" else "Pick an APK, DEX, or ARSC file to start",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    FilledTonalButton(
                        onClick = {
                            if (installedApps.isEmpty()) viewModel.loadAppManagerData()
                            showPickInstalledAppDialog = true
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier
                            .heightIn(min = 42.dp)
                            .testTag("apk_studio_pick_installed_app_button")
                    ) {
                        Icon(Icons.Default.Apps, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (isRtl) "تطبيق مثبت" else "Apps", fontSize = 11.sp)
                    }
                    Button(
                        onClick = { pickApkLauncher.launch(arrayOf("*/*")) },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier
                            .heightIn(min = 42.dp)
                            .testTag("apk_studio_pick_file_button")
                    ) {
                        Icon(Icons.Default.FileOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (isRtl) "فتح ملف" else "Open", fontSize = 12.sp)
                    }
                }

                // 7 Feature Sub-Tabs
                val tabItems = listOf(
                    0 to (if (isRtl) "APK والتجميع" else "APK & Build"),
                    1 to (if (isRtl) "اسمبلي و DEX" else "Assembly/DEX"),
                    2 to "ARSC",
                    3 to "Manifest",
                    4 to (if (isRtl) "التوقيع والشهادات" else "Sign & Certs"),
                    5 to (if (isRtl) "مقارنة / Regex / Hex" else "Diff/Regex/Hex"),
                    6 to (if (isRtl) "البنية والأمان" else "Structure & Safety")
                )
                ScrollableTabRow(
                    selectedTabIndex = subTab,
                    containerColor = Color.Transparent,
                    edgePadding = 0.dp,
                    divider = {}
                ) {
                    tabItems.forEach { (idx, label) ->
                        Tab(
                            selected = subTab == idx,
                            onClick = { subTab = idx },
                            modifier = Modifier.testTag("apk_studio_subtab_$idx"),
                            text = {
                                Text(
                                    text = label,
                                    fontSize = 12.sp,
                                    fontWeight = if (subTab == idx) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        )
                    }
                }
            }
        }

        // Main Workspace Area
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (subTab) {
                // ---------------- TAB 0: APK UNPACK / REBUILD / ZIPALIGN / EXPORT ----------------
                0 -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (targetPath == null) {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = if (isRtl) {
                                        "اضغط «فتح ملف» أو «تطبيق مثبت» لتحليل وتعديل أي APK بأمان، أو اختر من ملفاتك المحفوظة أدناه."
                                    } else {
                                        "Tap Open or Apps to safely analyze and edit an APK, or pick from your saved vault below."
                                    },
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(14.dp)
                                )
                            }
                            ApkSavedProjectsVaultCard(
                                savedApks = savedApks,
                                activePath = targetPath,
                                isRtl = isRtl,
                                onRefresh = { viewModel.apkStudioRefreshSavedFiles() },
                                onOpenApk = { viewModel.apkStudioOpenFile(it) },
                                onSaveToDownloads = { viewModel.apkStudioFinalizeAndSaveToDownloads(it) },
                                onInstallApk = { viewModel.apkStudioInstallApk(it) },
                                onDeleteApk = { viewModel.apkStudioDeleteSavedApk(it) }
                            )
                        } else {
                            val activeFile = File(targetPath!!)
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(activeFile.name, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                    Text(activeFile.absolutePath, fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    if (axmlMeta.packageName.isNotBlank()) {
                                        Text(
                                            "Package: ${axmlMeta.packageName} • v${axmlMeta.versionName} (${axmlMeta.versionCode ?: "?"})",
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    sigVerif?.let {
                                        Text(it.summary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                    if (!workspacePath.isNullOrBlank()) {
                                        Text(
                                            text = (if (isRtl) "مساحة العمل: " else "Workspace: ") + workspacePath!!,
                                            fontSize = 10.sp,
                                            fontFamily = FontFamily.Monospace,
                                            color = Color(0xFF10B981)
                                        )
                                    }
                                }
                            }

                            if (activeFile.name.endsWith(".apk", ignoreCase = true)) {
                                ApkInstallReadinessBannerCard(
                                    sigVerif = sigVerif,
                                    alignment = alignmentReport,
                                    isRtl = isRtl,
                                    onSignAndAlignNow = { viewModel.apkStudioSignWithActiveCert(zipAlign = true) }
                                )
                            }

                            // Primary Build & Packaging Actions
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                Button(
                                    onClick = { viewModel.apkStudioUnpackWorkspace() },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("studio_unpack_btn")
                                ) {
                                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (isRtl) "تفريغ APK للتعديل" else "Unpack APK", fontSize = 12.sp)
                                }
                                Button(
                                    onClick = { viewModel.apkStudioRebuildWorkspace(zipAlign = true, signWithCert = true) },
                                    enabled = !workspacePath.isNullOrBlank(),
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("studio_rebuild_sign_btn")
                                ) {
                                    Icon(Icons.Default.Build, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (isRtl) "تجميع + توقيع + Zipalign" else "Rebuild & Sign", fontSize = 12.sp)
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                FilledTonalButton(
                                    onClick = { viewModel.apkStudioSignWithActiveCert(zipAlign = true) },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("studio_sign_btn")
                                ) {
                                    Icon(Icons.Default.VerifiedUser, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (isRtl) "توقيع مباشر" else "Sign APK", fontSize = 12.sp)
                                }
                                OutlinedButton(
                                    onClick = { viewModel.mtZipAlignApk(targetPath!!) },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("studio_zipalign_btn")
                                ) {
                                    Text(if (isRtl) "Zipalign فقط" else "Zipalign", fontSize = 12.sp)
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedButton(
                                    onClick = { viewModel.mtStripApkSignatures(targetPath!!) },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                ) {
                                    Text(if (isRtl) "إزالة التوقيع" else "Strip Sig", fontSize = 12.sp)
                                }
                                OutlinedButton(
                                    onClick = {
                                        val suggested = File(lastBuiltApkPath ?: targetPath!!).name
                                        exportApkLauncher.launch(suggested)
                                    },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("studio_export_btn")
                                ) {
                                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (isRtl) "تصدير APK" else "Export APK", fontSize = 12.sp)
                                }
                            }

                            Button(
                                onClick = { viewModel.apkStudioFinalizeAndSaveToDownloads(lastBuiltApkPath ?: targetPath!!) },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).testTag("studio_finalize_save_downloads_btn")
                            ) {
                                Icon(Icons.Default.SaveAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (isRtl) "حفظ نهائي للاستخدام (توقيع + محاذاة + تنزيلات)" else "Finalize & Save Ready APK to Downloads",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                FilledTonalButton(
                                    onClick = { viewModel.apkStudioInstallApk(lastBuiltApkPath ?: targetPath!!) },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("studio_install_apk_btn")
                                ) {
                                    Icon(Icons.Default.InstallMobile, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (isRtl) "تثبيت APK" else "Install APK", fontSize = 12.sp)
                                }
                                OutlinedButton(
                                    onClick = { viewModel.apkStudioShareApk(lastBuiltApkPath ?: targetPath!!) },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("studio_share_apk_btn")
                                ) {
                                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (isRtl) "مشاركة APK" else "Share APK", fontSize = 12.sp)
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                FilledTonalButton(
                                    onClick = { showCloneApkDialog = true },
                                    enabled = axmlMeta.packageName.isNotBlank() || activeFile.name.endsWith(".apk", true),
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("studio_clone_apk_btn")
                                ) {
                                    Icon(Icons.Default.FileCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (isRtl) "استنساخ وتغيير المعرف" else "Clone APK", fontSize = 12.sp)
                                }
                                OutlinedButton(
                                    onClick = { viewModel.mtOpenInBinaryReader(targetPath!!) },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                ) {
                                    Icon(Icons.Default.Memory, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (isRtl) "معدل Hex & 0/1" else "Hex/Binary", fontSize = 12.sp)
                                }
                            }

                            alignmentReport?.let { rep ->
                                ZipAlignVerificationCard(
                                    report = rep,
                                    isRtl = isRtl,
                                    onRunZipAlign = { viewModel.mtZipAlignApk(targetPath!!) }
                                )
                            }

                            ApkSafetySnapshotsCard(
                                snapshots = snapshots,
                                isRtl = isRtl,
                                onCreateSnapshot = { viewModel.apkStudioCreateManualSnapshot("manual_backup") },
                                onRestoreSnapshot = { snap -> viewModel.apkStudioRestoreSnapshot(snap) }
                            )

                            ApkSavedProjectsVaultCard(
                                savedApks = savedApks,
                                activePath = targetPath,
                                isRtl = isRtl,
                                onRefresh = { viewModel.apkStudioRefreshSavedFiles() },
                                onOpenApk = { viewModel.apkStudioOpenFile(it) },
                                onSaveToDownloads = { viewModel.apkStudioFinalizeAndSaveToDownloads(it) },
                                onInstallApk = { viewModel.apkStudioInstallApk(it) },
                                onDeleteApk = { viewModel.apkStudioDeleteSavedApk(it) }
                            )
                        }
                    }
                }

                // ---------------- TAB 1: ASSEMBLY / SMALI & DEX EDITOR ----------------
                1 -> {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (dexEntries.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                dexEntries.forEach { entry ->
                                    FilterChip(
                                        selected = selectedDex == entry,
                                        onClick = { viewModel.apkStudioLoadDex(entry, dexFilter) },
                                        label = { Text(entry, fontSize = 11.sp) }
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = dexMode == 0,
                                onClick = { dexMode = 0 },
                                label = { Text(if (isRtl) "تعديل اسمبلي (${dexMethods.size})" else "Assembly (${dexMethods.size})", fontSize = 11.sp) }
                            )
                            FilterChip(
                                selected = dexMode == 1,
                                onClick = { dexMode = 1 },
                                label = { Text(if (isRtl) "نصوص DEX (${dexStrings.size})" else "DEX Strings (${dexStrings.size})", fontSize = 11.sp) }
                            )
                            Spacer(modifier = Modifier.weight(1f))
                            targetPath?.let { p ->
                                TextButton(
                                    onClick = {
                                        val dexTarget = if (p.endsWith(".dex", true)) p else "$p!/$selectedDex"
                                        viewModel.mtRepairDexFile(dexTarget)
                                    }
                                ) {
                                    Text(if (isRtl) "إصلاح DEX" else "Repair DEX", fontSize = 11.sp)
                                }
                            }
                        }

                        OutlinedTextField(
                            value = dexFilter,
                            onValueChange = {
                                dexFilter = it
                                viewModel.apkStudioLoadDex(selectedDex, it)
                            },
                            placeholder = { Text(if (isRtl) "بحث عن Class أو دالة أو نص DEX..." else "Filter class, method, or DEX string...", fontSize = 12.sp) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("studio_dex_filter_input")
                        )

                        if (dexMode == 0) {
                            if (dexMethods.isEmpty()) {
                                EmptyStudioNotice(
                                    message = if (dexReports.isEmpty()) {
                                        if (isRtl) "افتح APK أو ملف DEX لعرض الدوال وتعديل الاسمبلي." else "Open an APK or DEX file to inspect Dalvik methods."
                                    } else {
                                        if (isRtl) "لا توجد دوال مطابقة للبحث." else "No matching methods."
                                    }
                                )
                            } else {
                                LazyColumn(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    items(dexMethods) { method ->
                                        Card(
                                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { editingMethod = method }
                                                .testTag("dex_method_card_${method.methodIdx}")
                                        ) {
                                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text(
                                                    text = "${method.methodName}${method.signature}",
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 13.sp,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                                Text(
                                                    text = method.className,
                                                    fontSize = 10.sp,
                                                    fontFamily = FontFamily.Monospace,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                Text(
                                                    text = method.disassemblyLines.take(2).joinToString("  |  "),
                                                    fontSize = 10.sp,
                                                    fontFamily = FontFamily.Monospace,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            if (dexStrings.isEmpty()) {
                                EmptyStudioNotice(if (isRtl) "لا توجد نصوص DEX محملة." else "No DEX strings loaded.")
                            } else {
                                LazyColumn(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    items(dexStrings) { item ->
                                        Card(
                                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { editingDexString = item }
                                                .testTag("dex_string_card_${item.index}")
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(10.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "#${item.index}",
                                                    fontSize = 10.sp,
                                                    fontFamily = FontFamily.Monospace,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text(
                                                    text = item.value,
                                                    fontSize = 12.sp,
                                                    fontFamily = FontFamily.Monospace,
                                                    modifier = Modifier.weight(1f),
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Icon(Icons.Default.Edit, contentDescription = if (isRtl) "تعديل" else "Edit", modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // ---------------- TAB 2: ARSC EDITOR ----------------
                2 -> {
                    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        arscReport?.let { rep ->
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text("Package: ${rep.primaryPackageName.ifBlank { "-" }}", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    Text("Packages: ${rep.packageCount} • Global Strings: ${rep.globalStringCount}", fontSize = 11.sp)
                                }
                            }
                        }
                        OutlinedTextField(
                            value = arscFilter,
                            onValueChange = { arscFilter = it },
                            placeholder = { Text(if (isRtl) "بحث في نصوص resources.arsc..." else "Search ARSC string pool...", fontSize = 12.sp) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        val filteredArsc = remember(arscStrings, arscFilter) {
                            if (arscFilter.isBlank()) arscStrings
                            else arscStrings.filter { it.value.contains(arscFilter, ignoreCase = true) }
                        }
                        if (filteredArsc.isEmpty()) {
                            EmptyStudioNotice(if (isRtl) "افتح APK أو resources.arsc لعرض وتعديل الموارد." else "Open an APK or resources.arsc file.")
                        } else {
                            LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(filteredArsc) { entry ->
                                    Card(
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { editingArscString = entry }
                                            .testTag("arsc_string_card_${entry.index}")
                                    ) {
                                        Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text("#${entry.index}", fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.primary)
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(entry.value, fontSize = 12.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            Icon(Icons.Default.Edit, contentDescription = if (isRtl) "تعديل" else "Edit", modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // ---------------- TAB 3: MANIFEST AXML EDITOR ----------------
                3 -> {
                    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = manifestMode == 0,
                                onClick = { manifestMode = 0 },
                                label = { Text(if (isRtl) "تعديل الخصائص و AXML (${axmlStrings.size})" else "AXML Editor (${axmlStrings.size})", fontSize = 11.sp) }
                            )
                            FilterChip(
                                selected = manifestMode == 1,
                                onClick = { manifestMode = 1 },
                                label = { Text(if (isRtl) "عرض XML المفكوك" else "Decoded XML", fontSize = 11.sp) }
                            )
                        }

                        if (manifestMode == 0) {
                            if (axmlStrings.isEmpty()) {
                                EmptyStudioNotice(if (isRtl) "افتح APK أو AndroidManifest.xml ثنائي للتعديل." else "Open an APK or binary AndroidManifest.xml.")
                            } else {
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(
                                            text = "Package: ${axmlMeta.packageName} • v${axmlMeta.versionName} (${axmlMeta.versionCode ?: "-"})",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                                            AssistChip(
                                                onClick = {
                                                    val next = if (axmlMeta.debuggable == true) 0 else -1
                                                    viewModel.apkStudioPatchAxmlAttribute("application", "debuggable", next)
                                                },
                                                label = { Text("debuggable=${axmlMeta.debuggable ?: "unset"}", fontSize = 10.sp) }
                                            )
                                            AssistChip(
                                                onClick = {
                                                    val next = if (axmlMeta.allowBackup == true) 0 else -1
                                                    viewModel.apkStudioPatchAxmlAttribute("application", "allowBackup", next)
                                                },
                                                label = { Text("allowBackup=${axmlMeta.allowBackup ?: "unset"}", fontSize = 10.sp) }
                                            )
                                            AssistChip(
                                                onClick = {
                                                    val next = if (axmlMeta.usesCleartextTraffic == true) 0 else -1
                                                    viewModel.apkStudioPatchAxmlAttribute("application", "usesCleartextTraffic", next)
                                                },
                                                label = { Text("cleartext=${axmlMeta.usesCleartextTraffic ?: "unset"}", fontSize = 10.sp) }
                                            )
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                            OutlinedTextField(
                                                value = versionCodeEdit,
                                                onValueChange = { versionCodeEdit = it.filter { ch -> ch.isDigit() } },
                                                label = { Text("versionCode", fontSize = 11.sp) },
                                                singleLine = true,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Button(
                                                onClick = {
                                                    val code = versionCodeEdit.toIntOrNull() ?: return@Button
                                                    viewModel.apkStudioPatchAxmlAttribute("manifest", "versionCode", code)
                                                },
                                                modifier = Modifier.heightIn(min = 48.dp)
                                            ) {
                                                Text(if (isRtl) "تحديث" else "Set", fontSize = 11.sp)
                                            }
                                        }
                                    }
                                }
                                OutlinedTextField(
                                    value = manifestFilter,
                                    onValueChange = { manifestFilter = it },
                                    placeholder = { Text(if (isRtl) "بحث في نصوص Manifest (اسم الحزمة، الأذونات، المكونات)..." else "Filter Manifest AXML strings...", fontSize = 12.sp) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                val filteredAxml = remember(axmlStrings, manifestFilter) {
                                    if (manifestFilter.isBlank()) axmlStrings
                                    else axmlStrings.filter { it.value.contains(manifestFilter, ignoreCase = true) }
                                }
                                LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(filteredAxml) { entry ->
                                        Card(
                                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { editingAxmlString = entry }
                                                .testTag("axml_string_card_${entry.index}")
                                        ) {
                                            Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Text("#${entry.index}", fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.primary)
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text(entry.value, fontSize = 12.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                                Icon(Icons.Default.Edit, contentDescription = if (isRtl) "تعديل" else "Edit", modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            if (manifestXml.isNullOrBlank()) {
                                EmptyStudioNotice(if (isRtl) "لا يوجد AndroidManifest.xml مفتوح." else "No AndroidManifest.xml loaded.")
                            } else {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = { clipboard.setText(AnnotatedString(manifestXml!!)) }
                                    ) {
                                        Text(if (isRtl) "نسخ XML" else "Copy XML", fontSize = 11.sp)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            leftDiffText = manifestXml!!
                                            subTab = 5
                                        }
                                    ) {
                                        Text(if (isRtl) "إرسال لمقارنة النصوص" else "Send to Diff", fontSize = 11.sp)
                                    }
                                }
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
                                    modifier = Modifier.weight(1f).fillMaxWidth()
                                ) {
                                    Text(
                                        text = manifestXml!!,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .verticalScroll(rememberScrollState())
                                            .horizontalScroll(rememberScrollState())
                                            .padding(10.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // ---------------- TAB 4: SIGNING & CERTIFICATES ----------------
                4 -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Active KeyStore Certificate Card
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = if (isRtl) "شهادة التوقيع النشطة (X.509 RSA-2048):" else "Active Signing Certificate:",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                activeKeystoreCert?.let { c ->
                                    Text("Subject: ${c.subject}", fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                                    Text("Valid: ${c.validFrom} → ${c.validTo} • Serial: ${c.serialHex}", fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                                    Text("SHA-256: ${c.sha256}", fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                                } ?: Text(
                                    text = if (isRtl) "سيتم توليد شهادة RSA-2048 تلقائياً عند أول توقيع." else "An RSA-2048 certificate will be auto-generated.",
                                    fontSize = 11.sp
                                )

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    Button(
                                        onClick = { viewModel.apkStudioSignWithActiveCert(zipAlign = true) },
                                        enabled = targetPath != null,
                                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("sign_with_active_cert_btn")
                                    ) {
                                        Text(if (isRtl) "توقيع APK بالشهادة النشطة" else "Sign APK Now", fontSize = 12.sp)
                                    }
                                    OutlinedButton(
                                        onClick = { showCustomCertDialog = true },
                                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("open_custom_cert_dialog_btn")
                                    ) {
                                        Text(if (isRtl) "توليد شهادة جديدة" else "New X.509 Cert", fontSize = 12.sp)
                                    }
                                }
                                OutlinedButton(
                                    onClick = { showCustomKeystoreDialog = true },
                                    enabled = targetPath != null,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("open_custom_keystore_btn")
                                ) {
                                    Icon(Icons.Default.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (isRtl) "التوقيع بملف KeyStore خارجي (.p12 / .jks)" else "Sign with Custom KeyStore", fontSize = 12.sp)
                                }
                            }
                        }

                        // Target APK Signature Verification + Embedded X.509 Certs
                        sigVerif?.let { sv ->
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(if (isRtl) "حالة توقيع الحزمة المفتوحة:" else "Target APK Verification:", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    Text(sv.summary, fontSize = 12.sp)
                                    sv.tamperedOrMissing.take(10).forEach { err ->
                                        Text("• $err", fontSize = 10.sp, color = MaterialTheme.colorScheme.error, fontFamily = FontFamily.Monospace)
                                    }
                                }
                            }
                        }

                        if (certs.isEmpty()) {
                            Text(
                                text = if (isRtl) "لا توجد شهادات X.509 مقروءة داخل الملف المفتوح." else "No X.509 certificates parsed in the active APK.",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            certs.forEach { cert ->
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(cert.entryName, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                                        Text("Subject: ${cert.subject}", fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                                        Text("Issuer: ${cert.issuer}", fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                                        Text("Alg: ${cert.sigAlg} • Valid: ${cert.validFrom} .. ${cert.validTo}", fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                                        Text("SHA-1: ${cert.sha1}", fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                                        Text("SHA-256: ${cert.sha256}", fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                                    }
                                }
                            }
                        }
                    }
                }

                // ---------------- TAB 5: TEXT DIFF, REGEX SEARCH & HEX/BINARY EDITOR ----------------
                5 -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Regex Search
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = if (isRtl) "البحث بـ Regex داخل APK و DEX و ARSC و Manifest:" else "Regex Search (APK / DEX / ARSC / Manifest):",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                                OutlinedTextField(
                                    value = regexPattern,
                                    onValueChange = { regexPattern = it },
                                    label = { Text(if (isRtl) "تعبير Regex أو نص البحث" else "Regex Pattern or Query") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth().testTag("studio_regex_input")
                                )
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Checkbox(checked = regexEnabled, onCheckedChange = { regexEnabled = it })
                                    Text("Regex", fontSize = 12.sp)
                                    Spacer(modifier = Modifier.weight(1f))
                                    Button(
                                        onClick = { viewModel.apkStudioRegexSearch(regexPattern, regexEnabled) },
                                        modifier = Modifier.heightIn(min = 44.dp).testTag("studio_regex_search_btn")
                                    ) {
                                        Text(if (isRtl) "بحث الآن" else "Search", fontSize = 12.sp)
                                    }
                                }
                                regexHits.take(30).forEach { hit ->
                                    Text(
                                        text = "${hit.fileName}:${hit.lineNumber} → ${hit.linePreview}",
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace,
                                        modifier = Modifier.padding(vertical = 1.dp)
                                    )
                                }
                            }
                        }

                        // Hex & Binary Editor (المعدل)
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = if (isRtl) "المعدل الثنائي والهيكس (Hex & Binary Editor):" else "Hex & Binary Editor:",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                                OutlinedTextField(
                                    value = hexEntryInput,
                                    onValueChange = { hexEntryInput = it },
                                    label = { Text(if (isRtl) "مسار الملف أو APK!/entry" else "File path or APK!/entry") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    OutlinedTextField(
                                        value = hexOffsetInput,
                                        onValueChange = { hexOffsetInput = it },
                                        label = { Text("Offset") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    OutlinedTextField(
                                        value = hexBytesInput,
                                        onValueChange = { hexBytesInput = it },
                                        label = { Text("Hex (e.g. 12 01 0F 00)") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1.8f)
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    Button(
                                        onClick = { viewModel.mtOpenInBinaryReader(hexEntryInput.ifBlank { targetPath ?: "" }) },
                                        enabled = hexEntryInput.isNotBlank() || !targetPath.isNullOrBlank(),
                                        modifier = Modifier.weight(1f).heightIn(min = 46.dp).testTag("studio_open_hex_editor_btn")
                                    ) {
                                        Text(if (isRtl) "فتح المعدل الكامل Hex/0-1" else "Open Hex/Bin Editor", fontSize = 11.sp)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            viewModel.mtPatchHexFile(
                                                hexEntryInput.ifBlank { targetPath ?: "" },
                                                hexOffsetInput,
                                                hexBytesInput
                                            )
                                        },
                                        enabled = hexBytesInput.isNotBlank(),
                                        modifier = Modifier.weight(1f).heightIn(min = 46.dp)
                                    ) {
                                        Text(if (isRtl) "تعديل Offset مباشر" else "Patch Offset", fontSize = 11.sp)
                                    }
                                }
                            }
                        }

                        // Text Diff (مقارنة النصوص)
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = if (isRtl) "مقارنة النصوص والشيفرات (Text Diff):" else "Text & Code Diff:",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                                OutlinedTextField(
                                    value = leftDiffText,
                                    onValueChange = { leftDiffText = it },
                                    label = { Text(if (isRtl) "النص الأصلي (Left)" else "Original Text (Left)") },
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 90.dp, max = 140.dp).testTag("studio_diff_left_input")
                                )
                                OutlinedTextField(
                                    value = rightDiffText,
                                    onValueChange = { rightDiffText = it },
                                    label = { Text(if (isRtl) "النص المعدّل (Right)" else "Modified Text (Right)") },
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 90.dp, max = 140.dp).testTag("studio_diff_right_input")
                                )
                                Button(
                                    onClick = {
                                        viewModel.apkStudioCompareTexts(
                                            leftText = leftDiffText,
                                            rightText = rightDiffText,
                                            leftTitle = if (isRtl) "الأصلي" else "Original",
                                            rightTitle = if (isRtl) "المعدّل" else "Modified"
                                        )
                                    },
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp).testTag("studio_run_diff_btn")
                                ) {
                                    Text(if (isRtl) "تشغيل مقارنة النصوص" else "Compare Texts", fontSize = 12.sp)
                                }
                                diffReport?.let { rep ->
                                    Text(
                                        text = "+${rep.addedCount}  •  -${rep.removedCount}  •  =${rep.equalCount}",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 11.sp
                                    )
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(8.dp))
                                            .padding(8.dp)
                                    ) {
                                        rep.lines.take(80).forEach { dl ->
                                            val bg = when (dl.type) {
                                                DiffLineType.ADDED -> Color(0xFF10B981).copy(alpha = 0.16f)
                                                DiffLineType.REMOVED -> Color(0xFFEF4444).copy(alpha = 0.16f)
                                                DiffLineType.EQUAL -> Color.Transparent
                                            }
                                            val prefix = when (dl.type) {
                                                DiffLineType.ADDED -> "+ "
                                                DiffLineType.REMOVED -> "- "
                                                DiffLineType.EQUAL -> "  "
                                            }
                                            Text(
                                                text = "$prefix${dl.text}",
                                                fontSize = 10.sp,
                                                fontFamily = FontFamily.Monospace,
                                                modifier = Modifier.fillMaxWidth().background(bg)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // ---------------- TAB 6: STRUCTURE, ABI TRIMMER, ENDPOINTS & ARCHIVE EXPLORER ----------------
                6 -> {
                    ApkStructureSafetyTab(
                        targetPath = targetPath,
                        structure = structure,
                        securityAudit = securityAudit,
                        archiveEntries = archiveEntries,
                        endpoints = endpoints,
                        isRtl = isRtl,
                        onCopyAnalysisReport = {
                            val txt = viewModel.apkStudioBuildAnalysisReportText()
                            if (txt.isNotBlank()) clipboard.setText(AnnotatedString(txt))
                        },
                        onExportAnalysisReport = {
                            val base = targetPath?.let { File(it).nameWithoutExtension } ?: "apk"
                            exportReportLauncher.launch("${base}_analysis_report.txt")
                        },
                        onTrimAbisAndSign = { abis -> viewModel.apkStudioTrimAbisAndSign(abis) },
                        onPreviewEntry = { entryPath ->
                            viewModel.apkStudioPreviewArchiveEntry(entryPath) { content ->
                                previewingEntry = entryPath to content
                            }
                        },
                        onRequestInjectEntry = { initialPath -> injectingEntryPath = initialPath },
                        onDeleteEntry = { entryPath -> viewModel.apkStudioDeleteEntry(entryPath) }
                    )
                }
            }
        }
    }

    // Dialogs
    editingMethod?.let { method ->
        DalvikAssemblyEditorDialog(
            method = method,
            isRtl = isRtl,
            onDismiss = { editingMethod = null },
            onApplyPreset = { preset ->
                viewModel.apkStudioApplyMethodPreset(method, preset)
                editingMethod = null
            },
            onAssembleAndPatch = { source ->
                viewModel.apkStudioAssembleMethod(method, source)
                editingMethod = null
            },
            onCompareWithOriginal = { edited ->
                leftDiffText = method.disassemblyLines.joinToString("\n")
                rightDiffText = edited
                viewModel.apkStudioCompareTexts(leftDiffText, rightDiffText, "Original Smali", "Edited Smali")
                editingMethod = null
                subTab = 5
            }
        )
    }

    editingDexString?.let { item ->
        StringPoolEditDialog(
            title = "DEX String",
            index = item.index,
            originalValue = item.value,
            note = if (isRtl) "ملاحظة: تعديل نصوص DEX يحافظ على العناوين عندما يكون النص الجديد بنفس الطول أو أقصر، مع إصلاح SHA-1 تلقائياً." else "Keep string length <= original for safe in-place DEX patching.",
            isRtl = isRtl,
            onDismiss = { editingDexString = null },
            onSave = { newVal ->
                viewModel.apkStudioPatchDexString(item.index, newVal)
                editingDexString = null
            }
        )
    }

    editingArscString?.let { item ->
        StringPoolEditDialog(
            title = "ARSC Resource String",
            index = item.index,
            originalValue = item.value,
            note = if (isRtl) "سيتم تحديث جدول نصوص resources.arsc وإعادة حساب أحجام الكتل تلقائياً." else "Updates resources.arsc string pool and chunk sizes automatically.",
            isRtl = isRtl,
            onDismiss = { editingArscString = null },
            onSave = { newVal ->
                viewModel.apkStudioEditArscString(item.index, newVal)
                editingArscString = null
            }
        )
    }

    editingAxmlString?.let { item ->
        StringPoolEditDialog(
            title = "Manifest AXML String",
            index = item.index,
            originalValue = item.value,
            note = if (isRtl) "سيتم إعادة بناء StringPool داخل AndroidManifest.xml الثنائي تلقائياً." else "Rebuilds binary AndroidManifest.xml string pool automatically.",
            isRtl = isRtl,
            onDismiss = { editingAxmlString = null },
            onSave = { newVal ->
                viewModel.apkStudioEditAxmlString(item.index, newVal)
                editingAxmlString = null
            }
        )
    }

    if (showCustomCertDialog) {
        CustomCertificateDialog(
            isRtl = isRtl,
            onDismiss = { showCustomCertDialog = false },
            onGenerate = { cn, org, ou, country, years ->
                viewModel.apkStudioGenerateCustomCert(cn, org, ou, country, years)
                showCustomCertDialog = false
            }
        )
    }

    if (showCustomKeystoreDialog) {
        CustomKeystoreSignDialog(
            isRtl = isRtl,
            onDismiss = { showCustomKeystoreDialog = false },
            onSign = { uri, storePass, alias, keyPass ->
                viewModel.apkStudioSignWithKeystoreUri(uri, storePass, alias, keyPass)
                showCustomKeystoreDialog = false
            }
        )
    }

    if (showCloneApkDialog) {
        CloneApkDialog(
            currentPackage = axmlMeta.packageName,
            currentVersionName = axmlMeta.versionName,
            currentVersionCode = axmlMeta.versionCode,
            isRtl = isRtl,
            onDismiss = { showCloneApkDialog = false },
            onCloneAndSign = { newPkg, newVerName, newVerCode ->
                viewModel.apkStudioCloneApk(newPkg, newVerName, newVerCode)
                showCloneApkDialog = false
            }
        )
    }

    if (showPickInstalledAppDialog) {
        PickInstalledAppForStudioDialog(
            apps = installedApps,
            isLoading = isLoadingApps,
            isRtl = isRtl,
            onRefresh = { viewModel.loadAppManagerData() },
            onDismiss = { showPickInstalledAppDialog = false },
            onSelectApp = { app ->
                viewModel.apkStudioOpenInstalledApp(app)
                showPickInstalledAppDialog = false
            }
        )
    }

    previewingEntry?.let { (entryPath, content) ->
        ArchiveEntryPreviewDialog(
            entryPath = entryPath,
            content = content,
            isRtl = isRtl,
            onDismiss = { previewingEntry = null }
        )
    }

    injectingEntryPath?.let { initPath ->
        InjectArchiveEntryDialog(
            initialEntryPath = initPath,
            isRtl = isRtl,
            onDismiss = { injectingEntryPath = null },
            onInject = { path, uri ->
                viewModel.apkStudioInjectEntry(path, uri)
                injectingEntryPath = null
            }
        )
    }
}

@Composable
private fun EmptyStudioNotice(message: String) {
    Box(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = message,
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
