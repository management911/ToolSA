package com.example.ui

import android.net.Uri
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.*
import java.io.File
import java.util.Locale

@Composable
fun MtManagerScreen(
    viewModel: RomViewModel,
    appLanguage: String
) {
    val context = LocalContext.current
    val leftPane by viewModel.mtLeftPane.collectAsStateWithLifecycle()
    val rightPane by viewModel.mtRightPane.collectAsStateWithLifecycle()
    val activePaneId by viewModel.mtActivePaneId.collectAsStateWithLifecycle()
    val diffReport by viewModel.mtDiffReport.collectAsStateWithLifecycle()
    val dexReports by viewModel.mtDexReports.collectAsStateWithLifecycle()
    val arscReport by viewModel.mtArscReport.collectAsStateWithLifecycle()
    val manifestXml by viewModel.mtManifestXml.collectAsStateWithLifecycle()
    val inspectedPath by viewModel.mtInspectedTargetPath.collectAsStateWithLifecycle()
    val hashesReport by viewModel.mtHashesReport.collectAsStateWithLifecycle()
    val searchHits by viewModel.mtSearchHits.collectAsStateWithLifecycle()
    val shellOutput by viewModel.mtShellOutput.collectAsStateWithLifecycle()
    val activeBackend by viewModel.activeFsBackend.collectAsStateWithLifecycle()
    val apkSignatureVerification by viewModel.mtApkSignatureVerification.collectAsStateWithLifecycle()
    val lastBuiltApkPath by viewModel.mtLastBuiltApkPath.collectAsStateWithLifecycle()

    var subSection by remember { mutableStateOf(0) } // 0: Dual-Pane, 1: APK/DEX/ARSC, 2: Search/Hex/Shell
    var splitViewEnabled by remember { mutableStateOf(true) }

    var showCreateDialogForPane by remember { mutableStateOf<Int?>(null) }
    var showCompressDialogForPane by remember { mutableStateOf<Int?>(null) }
    var showBatchRenameForPane by remember { mutableStateOf<Int?>(null) }
    var showChmodDialogForPane by remember { mutableStateOf<Int?>(null) }
    var textEditorTarget by remember { mutableStateOf<Pair<String, String>?>(null) } // path to content
    var pendingExportApkPath by remember { mutableStateOf<String?>(null) }

    val pickApkLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            val name = it.lastPathSegment?.substringAfterLast('/') ?: "selected.apk"
            viewModel.mtInspectExternalApkUri(it, name)
            subSection = 1
        }
    }

    val exportApkLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")
    ) { uri: Uri? ->
        val src = pendingExportApkPath
        pendingExportApkPath = null
        if (uri != null && !src.isNullOrBlank()) {
            viewModel.mtExportApkToUri(src, uri)
        }
    }

    val activePane = if (activePaneId == 0) leftPane else rightPane

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp)
            .testTag("mt_manager_screen")
    ) {
        // Header + Mode Switcher
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.CompareArrows,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column {
                            Text(
                                text = "MT Manager Suite",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "المحرك: ${activeBackend.labelAr}",
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (subSection == 0) {
                            FilterChip(
                                selected = splitViewEnabled,
                                onClick = { splitViewEnabled = !splitViewEnabled },
                                label = {
                                    Text(
                                        text = if (splitViewEnabled) "ثنائي مزدوج" else "لوحة واحدة",
                                        fontSize = 11.sp
                                    )
                                },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            )
                        }
                        FilledTonalButton(
                            onClick = { pickApkLauncher.launch(arrayOf("*/*")) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("mt_pick_apk_button")
                        ) {
                            Icon(Icons.Default.Android, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("فحص APK/DEX", fontSize = 11.sp)
                        }
                    }
                }

                // Sub-tabs
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val tabs = listOf(
                        0 to "اللوحتان (Dual-Pane)",
                        1 to "APK / DEX / التوقيع",
                        2 to "بحث Regex / Hex / طرفية"
                    )
                    tabs.forEach { (idx, label) ->
                        FilterChip(
                            selected = subSection == idx,
                            onClick = { subSection = idx },
                            label = { Text(label, fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("mt_subtab_$idx")
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        when (subSection) {
            0 -> {
                // Dual-Pane Explorer + Cross-Pane Action Toolbar
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    if (splitViewEnabled) {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            MtPaneColumn(
                                pane = leftPane,
                                isActive = activePaneId == 0,
                                appFilesDir = context.filesDir.absolutePath,
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                                onFocus = { viewModel.setMtActivePane(0) },
                                onNavigate = { path -> viewModel.loadMtPane(0, path) },
                                onNavigateUp = { viewModel.mtNavigateUp(0) },
                                onFilterChange = { q -> viewModel.setMtPaneFilter(0, q) },
                                onSortChange = { s -> viewModel.setMtPaneSort(0, s) },
                                onToggleSelect = { p -> viewModel.toggleMtSelection(0, p) },
                                onSelectAll = { viewModel.selectAllMtPane(0) },
                                onCreate = { showCreateDialogForPane = 0 },
                                onOpenFile = { rom ->
                                    when {
                                        rom.isDirectory -> viewModel.loadMtPane(0, rom.path)
                                        rom.name.endsWith(".zip", true) || rom.name.endsWith(".apk", true) -> {
                                            if (rom.path.contains("!/")) {
                                                viewModel.mtOpenInBinaryReader(rom.path)
                                            } else {
                                                viewModel.loadMtPane(0, "${rom.path}!/")
                                            }
                                        }
                                        rom.name.endsWith(".dex", true) || rom.name.endsWith(".arsc", true) -> {
                                            viewModel.mtInspectApkOrDex(rom.path)
                                            subSection = 1
                                        }
                                        else -> {
                                            viewModel.mtReadTextForEditor(rom.path) { content ->
                                                textEditorTarget = rom.path to content
                                            }
                                        }
                                    }
                                },
                                onOpenBinary = { rom -> viewModel.mtOpenInBinaryReader(rom.path) },
                                onComputeHashes = { rom -> viewModel.mtComputeFileHashes(rom.path) },
                                onInspectApk = { rom ->
                                    viewModel.mtInspectApkOrDex(rom.path)
                                    subSection = 1
                                },
                                onExtractZip = { rom -> viewModel.mtExtractZipToOtherPane(0, rom) },
                                onUnpackApk = { rom -> viewModel.mtUnpackApkToWorkspace(rom.path, openInPaneId = 0) },
                                onRepairDex = { rom -> viewModel.mtRepairDexFile(rom.path) }
                            )

                            MtPaneColumn(
                                pane = rightPane,
                                isActive = activePaneId == 1,
                                appFilesDir = context.filesDir.absolutePath,
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                                onFocus = { viewModel.setMtActivePane(1) },
                                onNavigate = { path -> viewModel.loadMtPane(1, path) },
                                onNavigateUp = { viewModel.mtNavigateUp(1) },
                                onFilterChange = { q -> viewModel.setMtPaneFilter(1, q) },
                                onSortChange = { s -> viewModel.setMtPaneSort(1, s) },
                                onToggleSelect = { p -> viewModel.toggleMtSelection(1, p) },
                                onSelectAll = { viewModel.selectAllMtPane(1) },
                                onCreate = { showCreateDialogForPane = 1 },
                                onOpenFile = { rom ->
                                    when {
                                        rom.isDirectory -> viewModel.loadMtPane(1, rom.path)
                                        rom.name.endsWith(".zip", true) || rom.name.endsWith(".apk", true) -> {
                                            if (rom.path.contains("!/")) {
                                                viewModel.mtOpenInBinaryReader(rom.path)
                                            } else {
                                                viewModel.loadMtPane(1, "${rom.path}!/")
                                            }
                                        }
                                        rom.name.endsWith(".dex", true) || rom.name.endsWith(".arsc", true) -> {
                                            viewModel.mtInspectApkOrDex(rom.path)
                                            subSection = 1
                                        }
                                        else -> {
                                            viewModel.mtReadTextForEditor(rom.path) { content ->
                                                textEditorTarget = rom.path to content
                                            }
                                        }
                                    }
                                },
                                onOpenBinary = { rom -> viewModel.mtOpenInBinaryReader(rom.path) },
                                onComputeHashes = { rom -> viewModel.mtComputeFileHashes(rom.path) },
                                onInspectApk = { rom ->
                                    viewModel.mtInspectApkOrDex(rom.path)
                                    subSection = 1
                                },
                                onExtractZip = { rom -> viewModel.mtExtractZipToOtherPane(1, rom) },
                                onUnpackApk = { rom -> viewModel.mtUnpackApkToWorkspace(rom.path, openInPaneId = 1) },
                                onRepairDex = { rom -> viewModel.mtRepairDexFile(rom.path) }
                            )
                        }
                    } else {
                        Column(modifier = Modifier.fillMaxSize()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    selected = activePaneId == 0,
                                    onClick = { viewModel.setMtActivePane(0) },
                                    label = { Text("اللوحة 1: ${leftPane.currentPath.takeLast(18)}", fontSize = 11.sp) },
                                    modifier = Modifier.weight(1f).minimumInteractiveComponentSize()
                                )
                                FilterChip(
                                    selected = activePaneId == 1,
                                    onClick = { viewModel.setMtActivePane(1) },
                                    label = { Text("اللوحة 2: ${rightPane.currentPath.takeLast(18)}", fontSize = 11.sp) },
                                    modifier = Modifier.weight(1f).minimumInteractiveComponentSize()
                                )
                            }
                            MtPaneColumn(
                                pane = activePane,
                                isActive = true,
                                appFilesDir = context.filesDir.absolutePath,
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                onFocus = {},
                                onNavigate = { path -> viewModel.loadMtPane(activePaneId, path) },
                                onNavigateUp = { viewModel.mtNavigateUp(activePaneId) },
                                onFilterChange = { q -> viewModel.setMtPaneFilter(activePaneId, q) },
                                onSortChange = { s -> viewModel.setMtPaneSort(activePaneId, s) },
                                onToggleSelect = { p -> viewModel.toggleMtSelection(activePaneId, p) },
                                onSelectAll = { viewModel.selectAllMtPane(activePaneId) },
                                onCreate = { showCreateDialogForPane = activePaneId },
                                onOpenFile = { rom ->
                                    when {
                                        rom.isDirectory -> viewModel.loadMtPane(activePaneId, rom.path)
                                        rom.name.endsWith(".zip", true) || rom.name.endsWith(".apk", true) -> {
                                            if (rom.path.contains("!/")) viewModel.mtOpenInBinaryReader(rom.path)
                                            else viewModel.loadMtPane(activePaneId, "${rom.path}!/")
                                        }
                                        else -> viewModel.mtReadTextForEditor(rom.path) { content ->
                                            textEditorTarget = rom.path to content
                                        }
                                    }
                                },
                                onOpenBinary = { rom -> viewModel.mtOpenInBinaryReader(rom.path) },
                                onComputeHashes = { rom -> viewModel.mtComputeFileHashes(rom.path) },
                                onInspectApk = { rom ->
                                    viewModel.mtInspectApkOrDex(rom.path)
                                    subSection = 1
                                },
                                onExtractZip = { rom -> viewModel.mtExtractZipToOtherPane(activePaneId, rom) },
                                onUnpackApk = { rom -> viewModel.mtUnpackApkToWorkspace(rom.path, openInPaneId = activePaneId) },
                                onRepairDex = { rom -> viewModel.mtRepairDexFile(rom.path) }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                // Cross-Pane Operations Dock
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val selCount = activePane.selectedPaths.size
                        Text(
                            text = "لوحة ${activePaneId + 1} ($selCount محدد):",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )

                        MtDockButton("نسخ للثانية", Icons.Default.FileCopy, enabled = selCount > 0) {
                            viewModel.mtCopyOrMoveToOtherPane(activePaneId, move = false)
                        }
                        MtDockButton("نقل للثانية", Icons.Default.DriveFileMove, enabled = selCount > 0) {
                            viewModel.mtCopyOrMoveToOtherPane(activePaneId, move = true)
                        }
                        MtDockButton("مقارنة Diff", Icons.Default.Difference, enabled = leftPane.selectedPaths.isNotEmpty() && rightPane.selectedPaths.isNotEmpty()) {
                            viewModel.mtCompareSelectedPanesDiff()
                        }
                        MtDockButton("ضغط ZIP", Icons.Default.FolderZip, enabled = selCount > 0) {
                            showCompressDialogForPane = activePaneId
                        }
                        MtDockButton("chmod", Icons.Default.AdminPanelSettings, enabled = selCount > 0) {
                            showChmodDialogForPane = activePaneId
                        }
                        MtDockButton("تسمية جماعية", Icons.Default.DriveFileRenameOutline, enabled = selCount > 0) {
                            showBatchRenameForPane = activePaneId
                        }
                        MtDockButton("حذف", Icons.Default.Delete, enabled = selCount > 0, isError = true) {
                            viewModel.mtDeleteSelected(activePaneId)
                        }
                    }
                }
            }

            1 -> {
                // APK / DEX / ARSC / Rebuilder & Signer Suite
                MtApkDexSection(
                    inspectedPath = inspectedPath,
                    dexReports = dexReports,
                    arscReport = arscReport,
                    manifestXml = manifestXml,
                    signatureVerification = apkSignatureVerification,
                    lastBuiltApkPath = lastBuiltApkPath,
                    activePane = activePane,
                    onPickApk = { pickApkLauncher.launch(arrayOf("*/*")) },
                    onInspectFile = { path -> viewModel.mtInspectApkOrDex(path) },
                    onUnpackApk = { path ->
                        viewModel.mtUnpackApkToWorkspace(path, openInPaneId = activePaneId)
                        subSection = 0
                    },
                    onRebuildApk = { wsDir, zipAlign, sign ->
                        viewModel.mtRebuildApkFromWorkspace(wsDir, zipAlign, sign, refreshPaneId = activePaneId)
                    },
                    onZipAlignApk = { path -> viewModel.mtZipAlignApk(path, activePaneId) },
                    onSignArchive = { path -> viewModel.mtSignApkOrZip(path, activePaneId) },
                    onStripSignatures = { path -> viewModel.mtStripApkSignatures(path, activePaneId) },
                    onVerifySignature = { path -> viewModel.mtVerifyApkSignature(path) },
                    onExportApk = { path ->
                        pendingExportApkPath = path
                        exportApkLauncher.launch(File(path).name)
                    }
                )
            }

            2 -> {
                // Regex Search, Hex Patcher & Shell Terminal
                MtSearchHexShellSection(
                    activePane = activePane,
                    searchHits = searchHits,
                    shellOutput = shellOutput,
                    onRegexSearch = { pattern, useRegex ->
                        viewModel.mtRegexSearchInPane(activePaneId, pattern, useRegex)
                    },
                    onOpenHitInEditor = { hit ->
                        viewModel.mtReadTextForEditor(hit.filePath) { txt ->
                            textEditorTarget = hit.filePath to txt
                        }
                    },
                    onPatchHex = { path, off, hex ->
                        viewModel.mtPatchHexFile(path, off, hex)
                    },
                    onRepairDex = { path ->
                        viewModel.mtRepairDexFile(path)
                    },
                    onOpenBinaryReader = { path ->
                        viewModel.mtOpenInBinaryReader(path)
                    },
                    onRunShell = { cmd ->
                        viewModel.mtRunShellInActivePane(cmd)
                    }
                )
            }
        }
    }

    // Create File/Folder Dialog
    showCreateDialogForPane?.let { paneId ->
        CreateItemDialog(
            currentPath = if (paneId == 0) leftPane.currentPath else rightPane.currentPath,
            onDismiss = { showCreateDialogForPane = null },
            onConfirm = { name, isDir ->
                viewModel.mtCreateEntry(paneId, name, isDir)
                showCreateDialogForPane = null
            }
        )
    }

    // Compress ZIP Dialog
    showCompressDialogForPane?.let { paneId ->
        var zipName by remember { mutableStateOf("mt_archive_${System.currentTimeMillis()}.zip") }
        AlertDialog(
            onDismissRequest = { showCompressDialogForPane = null },
            title = { Text("ضغط المحدد إلى ZIP في اللوحة المقابلة") },
            text = {
                OutlinedTextField(
                    value = zipName,
                    onValueChange = { zipName = it },
                    label = { Text("اسم ملف الأرشيف (.zip)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.mtCompressSelectedToOtherPane(paneId, zipName)
                    showCompressDialogForPane = null
                }) { Text("ضغط الآن") }
            },
            dismissButton = {
                TextButton(onClick = { showCompressDialogForPane = null }) { Text("إلغاء") }
            }
        )
    }

    // Quick Batch Chmod Dialog (via Shizuku)
    showChmodDialogForPane?.let { paneId ->
        var modeText by remember { mutableStateOf("755") }
        var recursive by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showChmodDialogForPane = null },
            title = { Text("تعديل صلاحيات chmod عبر Shizuku") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = modeText,
                        onValueChange = { modeText = it.filter { c -> c in '0'..'7' }.take(4) },
                        label = { Text("الوضع الثماني (مثل 755 أو 644 أو 4755)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("644", "755", "777", "4755").forEach { preset ->
                            FilterChip(
                                selected = modeText == preset,
                                onClick = { modeText = preset },
                                label = { Text(preset, fontSize = 11.sp) }
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = recursive, onCheckedChange = { recursive = it })
                        Text("تطبيق بشكل متكرر (-R) مع شريط التقدم", fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val mode = modeText.toIntOrNull() ?: 755
                    viewModel.mtChmodSelected(paneId, mode, recursive)
                    showChmodDialogForPane = null
                }) { Text("تطبيق chmod") }
            },
            dismissButton = {
                TextButton(onClick = { showChmodDialogForPane = null }) { Text("إلغاء") }
            }
        )
    }

    // Batch Rename Dialog
    showBatchRenameForPane?.let { paneId ->
        var findRegex by remember { mutableStateOf("") }
        var replaceWith by remember { mutableStateOf("") }
        var prefix by remember { mutableStateOf("") }
        var suffix by remember { mutableStateOf("") }
        var addIndex by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { showBatchRenameForPane = null },
            title = { Text("إعادة التسمية الجماعية (Batch Rename)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = prefix, onValueChange = { prefix = it }, label = { Text("بادئة (Prefix)") }, singleLine = true)
                    OutlinedTextField(value = suffix, onValueChange = { suffix = it }, label = { Text("لاحقة (Suffix)") }, singleLine = true)
                    OutlinedTextField(value = findRegex, onValueChange = { findRegex = it }, label = { Text("بحث بـ Regex") }, singleLine = true)
                    OutlinedTextField(value = replaceWith, onValueChange = { replaceWith = it }, label = { Text("استبدال بـ") }, singleLine = true)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = addIndex, onCheckedChange = { addIndex = it })
                        Text("إضافة ترقيم تلقائي (_1, _2...)", fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.mtBatchRenameSelected(paneId, findRegex, replaceWith, prefix, suffix, addIndex)
                    showBatchRenameForPane = null
                }) { Text("تطبيق") }
            },
            dismissButton = {
                TextButton(onClick = { showBatchRenameForPane = null }) { Text("إلغاء") }
            }
        )
    }

    // Hashes Dialog
    hashesReport?.let { rep ->
        AlertDialog(
            onDismissRequest = { viewModel.mtDismissHashesReport() },
            title = { Text("بصمات الملف: ${rep.fileName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("CRC32: ${rep.crc32}", fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                    Text("MD5: ${rep.md5}", fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                    Text("SHA-1: ${rep.sha1}", fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                    Text("SHA-256: ${rep.sha256}", fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                }
            },
            confirmButton = {
                Button(onClick = { viewModel.mtDismissHashesReport() }) { Text("إغلاق") }
            }
        )
    }

    // Text Diff Dialog
    diffReport?.let { diff ->
        MtDiffViewerDialog(
            report = diff,
            onDismiss = { viewModel.mtDismissDiffReport() }
        )
    }

    // Text Editor for MT Manager Files
    textEditorTarget?.let { (path, content) ->
        TextEditorDialog(
            filename = File(path).name,
            initialContent = content,
            onDismiss = { textEditorTarget = null },
            onSave = { newText ->
                viewModel.mtSaveEditedText(path, newText, activePaneId)
                textEditorTarget = null
            }
        )
    }
}

@Composable
private fun MtDockButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    enabled: Boolean,
    isError: Boolean = false,
    onClick: () -> Unit
) {
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        colors = if (isError) ButtonDefaults.filledTonalButtonColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer
        ) else ButtonDefaults.filledTonalButtonColors(),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        modifier = Modifier.minimumInteractiveComponentSize()
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(15.dp))
        Spacer(modifier = Modifier.width(4.dp))
        Text(label, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun MtPaneColumn(
    pane: MtPaneState,
    isActive: Boolean,
    appFilesDir: String,
    modifier: Modifier = Modifier,
    onFocus: () -> Unit,
    onNavigate: (String) -> Unit,
    onNavigateUp: () -> Unit,
    onFilterChange: (String) -> Unit,
    onSortChange: (MtSortMode) -> Unit,
    onToggleSelect: (String) -> Unit,
    onSelectAll: () -> Unit,
    onCreate: () -> Unit,
    onOpenFile: (RomFile) -> Unit,
    onOpenBinary: (RomFile) -> Unit,
    onComputeHashes: (RomFile) -> Unit,
    onInspectApk: (RomFile) -> Unit,
    onExtractZip: (RomFile) -> Unit,
    onUnpackApk: (RomFile) -> Unit,
    onRepairDex: (RomFile) -> Unit
) {
    val displayed = remember(pane.entries, pane.filterQuery) {
        if (pane.filterQuery.isBlank()) pane.entries
        else pane.entries.filter { it.name.contains(pane.filterQuery, ignoreCase = true) }
    }

    Card(
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(
            width = if (isActive) 1.5.dp else 1.dp,
            color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
        ),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier.clickable { onFocus() }
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
            // Path Header + Up / Refresh / SelectAll / Create
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = pane.currentPath,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { onFocus(); onNavigateUp() }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.ArrowUpward, contentDescription = "أعلى", modifier = Modifier.size(16.dp))
                }
                IconButton(onClick = { onFocus(); onNavigate(pane.currentPath) }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.Refresh, contentDescription = "تحديث", modifier = Modifier.size(16.dp))
                }
                IconButton(onClick = { onFocus(); onSelectAll() }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.SelectAll, contentDescription = "تحديد الكل", modifier = Modifier.size(16.dp))
                }
                IconButton(onClick = { onFocus(); onCreate() }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.CreateNewFolder, contentDescription = "جديد", modifier = Modifier.size(16.dp))
                }
                listOf("/" to "/", "/proc" to "proc", "/data/local/tmp" to "tmp", appFilesDir to "app").forEach { (p, lbl) ->
                    AssistChip(
                        onClick = { onFocus(); onNavigate(p) },
                        label = { Text(lbl, fontSize = 10.sp) },
                        modifier = Modifier.height(28.dp)
                    )
                }
                val nextSort = MtSortMode.entries[(pane.sortMode.ordinal + 1) % MtSortMode.entries.size]
                AssistChip(
                    onClick = { onFocus(); onSortChange(nextSort) },
                    label = { Text("فرز: ${pane.sortMode.labelAr}", fontSize = 10.sp) },
                    modifier = Modifier.height(28.dp)
                )
            }

            OutlinedTextField(
                value = pane.filterQuery,
                onValueChange = { onFocus(); onFilterChange(it) },
                placeholder = { Text("فلترة...", fontSize = 10.sp) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp)
            )

            if (!pane.errorMessage.isNullOrBlank() && displayed.isEmpty()) {
                Text(
                    text = pane.errorMessage,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(6.dp)
                )
            }

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items(displayed, key = { it.path }) { item ->
                    val isSelected = item.path in pane.selectedPaths
                    var showMenu by remember { mutableStateOf(false) }

                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                            else MaterialTheme.colorScheme.background
                        ),
                        border = BorderStroke(
                            0.7.dp,
                            if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                        ),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onFocus()
                                onOpenFile(item)
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = isSelected,
                                onCheckedChange = {
                                    onFocus()
                                    onToggleSelect(item.path)
                                },
                                modifier = Modifier.size(30.dp)
                            )
                            Icon(
                                imageVector = if (item.isDirectory) Icons.Default.Folder
                                else if (item.name.endsWith(".apk", true) || item.name.endsWith(".zip", true)) Icons.Default.FolderZip
                                else Icons.Default.Description,
                                contentDescription = null,
                                tint = if (item.isDirectory) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.name,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val perm = item.permissions.toString().padStart(3, '0')
                                Text(
                                    text = if (item.isDirectory) "dir • $perm" else "${formatMtSize(item.size)} • $perm",
                                    fontSize = 9.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (!item.isDirectory) {
                                Box {
                                    IconButton(
                                        onClick = { onFocus(); showMenu = true },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(Icons.Default.MoreVert, contentDescription = "خيارات", modifier = Modifier.size(16.dp))
                                    }
                                    DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                                        DropdownMenuItem(
                                            text = { Text("تحرير / قراءة Hex & Binary") },
                                            onClick = { showMenu = false; onOpenBinary(item) }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("حساب البصمات (CRC32/MD5/SHA)") },
                                            onClick = { showMenu = false; onComputeHashes(item) }
                                        )
                                        if (item.name.endsWith(".dex", true)) {
                                            DropdownMenuItem(
                                                text = { Text("إصلاح Checksum للـ DEX") },
                                                onClick = { showMenu = false; onRepairDex(item) }
                                            )
                                        }
                                        if (item.name.endsWith(".apk", true) || item.name.endsWith(".dex", true) || item.name.endsWith(".arsc", true)) {
                                            DropdownMenuItem(
                                                text = { Text("تحليل DEX/ARSC/Manifest") },
                                                onClick = { showMenu = false; onInspectApk(item) }
                                            )
                                        }
                                        if (item.name.endsWith(".apk", true) && !item.path.contains("!/")) {
                                            DropdownMenuItem(
                                                text = { Text("تفريغ مشروع APK للتعديل") },
                                                onClick = { showMenu = false; onUnpackApk(item) }
                                            )
                                        }
                                        if ((item.name.endsWith(".zip", true) || item.name.endsWith(".apk", true)) && !item.path.contains("!/")) {
                                            DropdownMenuItem(
                                                text = { Text("فك الضغط للوحة المقابلة") },
                                                onClick = { showMenu = false; onExtractZip(item) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MtApkDexSection(
    inspectedPath: String?,
    dexReports: List<DexInspectionReport>,
    arscReport: ArscInspectionReport?,
    manifestXml: String?,
    signatureVerification: ApkSignatureVerification?,
    lastBuiltApkPath: String?,
    activePane: MtPaneState,
    onPickApk: () -> Unit,
    onInspectFile: (String) -> Unit,
    onUnpackApk: (String) -> Unit,
    onRebuildApk: (workspaceDir: String, zipAlign: Boolean, signAfterBuild: Boolean) -> Unit,
    onZipAlignApk: (String) -> Unit,
    onSignArchive: (String) -> Unit,
    onStripSignatures: (String) -> Unit,
    onVerifySignature: (String) -> Unit,
    onExportApk: (String) -> Unit
) {
    var innerTab by remember { mutableStateOf(0) } // 0: DEX Classes, 1: Strings/Methods, 2: Manifest, 3: ARSC, 4: Verify Sig
    var classQuery by remember { mutableStateOf("") }
    var rebuildZipAlign by remember { mutableStateOf(true) }
    var rebuildAutoSign by remember { mutableStateOf(true) }

    val selectedCandidate = activePane.selectedPaths.firstOrNull {
        it.endsWith(".apk", true) || it.endsWith(".dex", true) || it.endsWith(".zip", true) || it.endsWith(".arsc", true)
    }
    val selectedFolderCandidate = activePane.selectedPaths.firstOrNull { path ->
        !path.contains("!/") && File(path).isDirectory
    } ?: activePane.currentPath.takeIf {
        !it.contains("!/") && it.contains("_unpacked") && File(it).isDirectory
    }
    val apkOrZipTarget = (selectedCandidate ?: inspectedPath ?: lastBuiltApkPath)?.takeIf {
        it.endsWith(".apk", true) || it.endsWith(".zip", true)
    }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = inspectedPath?.let { "الملف المحلل: ${File(it).name}" }
                        ?: "ورشة تعديل وتجميع وتوقيع ملفات APK و DEX",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                // Row 1: Pick, Analyze, Unpack
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Button(
                        onClick = onPickApk,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Default.FileOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("اختيار APK/DEX", fontSize = 11.sp)
                    }
                    if (selectedCandidate != null) {
                        FilledTonalButton(
                            onClick = { onInspectFile(selectedCandidate) },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Text("تحليل المحدد", fontSize = 11.sp)
                        }
                    }
                    if (apkOrZipTarget != null && apkOrZipTarget.endsWith(".apk", true) && !apkOrZipTarget.contains("!/")) {
                        FilledTonalButton(
                            onClick = { onUnpackApk(apkOrZipTarget) },
                            modifier = Modifier.minimumInteractiveComponentSize().testTag("mt_unpack_apk_button")
                        ) {
                            Icon(Icons.Default.Unarchive, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("تفريغ للتعديل", fontSize = 11.sp)
                        }
                    }
                }

                // Row 2: APK Build / Zipalign / Sign / Strip / Verify / Export
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (selectedFolderCandidate != null) {
                        Button(
                            onClick = { onRebuildApk(selectedFolderCandidate, rebuildZipAlign, rebuildAutoSign) },
                            modifier = Modifier.minimumInteractiveComponentSize().testTag("mt_rebuild_apk_button")
                        ) {
                            Icon(Icons.Default.Build, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("إعادة تجميع وبناء APK", fontSize = 11.sp)
                        }
                    }
                    if (apkOrZipTarget != null && !apkOrZipTarget.contains("!/")) {
                        FilledTonalButton(
                            onClick = { onSignArchive(apkOrZipTarget) },
                            modifier = Modifier.minimumInteractiveComponentSize().testTag("mt_sign_apk_button")
                        ) {
                            Icon(Icons.Default.VerifiedUser, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("توقيع + Zipalign", fontSize = 11.sp)
                        }
                        FilledTonalButton(
                            onClick = { onZipAlignApk(apkOrZipTarget) },
                            modifier = Modifier.minimumInteractiveComponentSize().testTag("mt_zipalign_apk_button")
                        ) {
                            Text("Zipalign فقط", fontSize = 11.sp)
                        }
                        OutlinedButton(
                            onClick = { onStripSignatures(apkOrZipTarget) },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Text("إزالة التوقيع", fontSize = 11.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                onVerifySignature(apkOrZipTarget)
                                innerTab = 4
                            },
                            modifier = Modifier.minimumInteractiveComponentSize().testTag("mt_verify_sig_button")
                        ) {
                            Text("فحص التوقيع", fontSize = 11.sp)
                        }
                        OutlinedButton(
                            onClick = { onExportApk(apkOrZipTarget) },
                            modifier = Modifier.minimumInteractiveComponentSize().testTag("mt_export_apk_button")
                        ) {
                            Icon(Icons.Default.SaveAlt, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("تصدير APK", fontSize = 11.sp)
                        }
                    }
                }

                if (selectedFolderCandidate != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = rebuildZipAlign, onCheckedChange = { rebuildZipAlign = it })
                            Text("Zipalign 4-byte", fontSize = 11.sp)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = rebuildAutoSign, onCheckedChange = { rebuildAutoSign = it })
                            Text("توقيع تلقائي + إصلاح DEX", fontSize = 11.sp)
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        0 to "DEX Classes",
                        1 to "Strings & Methods",
                        2 to "Manifest XML",
                        3 to "resources.arsc",
                        4 to "فحص التوقيع"
                    ).forEach { (i, lbl) ->
                        FilterChip(
                            selected = innerTab == i,
                            onClick = { innerTab = i },
                            label = { Text(lbl, fontSize = 11.sp) }
                        )
                    }
                }
            }
        }

        LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            when (innerTab) {
                0 -> {
                    item {
                        OutlinedTextField(
                            value = classQuery,
                            onValueChange = { classQuery = it },
                            placeholder = { Text("ابحث عن Class داخل DEX...", fontSize = 12.sp) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (dexReports.isEmpty()) {
                        item {
                            Text("لا توجد بيانات DEX محملة بعد.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else {
                        dexReports.forEach { rep ->
                            item {
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Text("${rep.sourceName} (${rep.magic})", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                        Text(
                                            "Classes: ${rep.classCount} • Methods: ${rep.methodCount} • Fields: ${rep.fieldCount} • Strings: ${rep.stringCount}",
                                            fontSize = 11.sp,
                                            fontFamily = FontFamily.Monospace
                                        )
                                        rep.error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 11.sp) }
                                    }
                                }
                            }
                            val filtered = rep.classes.filter {
                                classQuery.isBlank() || it.simpleName.contains(classQuery, true)
                            }
                            items(filtered) { cls ->
                                Card(modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(8.dp)) {
                                        Text(cls.simpleName, fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                                        Text(
                                            "extends ${cls.superClass} • methods=${cls.methodCount}, fields=${cls.fieldCount}",
                                            fontSize = 10.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                1 -> {
                    dexReports.forEach { rep ->
                        item { Text("نصوص ${rep.sourceName} (${rep.sampleStrings.size}):", fontWeight = FontWeight.Bold, fontSize = 12.sp) }
                        items(rep.sampleStrings) { s ->
                            Text(s, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                        }
                        item { Text("دوال ${rep.sourceName} (${rep.sampleMethods.size}):", fontWeight = FontWeight.Bold, fontSize = 12.sp) }
                        items(rep.sampleMethods) { m ->
                            Text(m, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.secondary)
                        }
                    }
                }
                2 -> {
                    item {
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = manifestXml ?: "اختر ملف APK لعرض AndroidManifest.xml المفكوك.",
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
                3 -> {
                    item {
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (arscReport == null) {
                                    Text("اختر APK أو resources.arsc لعرض الموارد.", fontSize = 12.sp)
                                } else {
                                    Text("Package: ${arscReport.primaryPackageName}", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    Text("Packages: ${arscReport.packageCount} • Global Strings: ${arscReport.globalStringCount}", fontSize = 11.sp)
                                    arscReport.error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 11.sp) }
                                }
                            }
                        }
                    }
                    arscReport?.sampleStrings?.let { list ->
                        items(list) { s ->
                            Text(s, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                        }
                    }
                }
                4 -> {
                    item {
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (signatureVerification == null) {
                                    Text("اضغط «فحص التوقيع» على أي APK لعرض تفاصيل الشهادة وتطابق SHA-256 و V2/V3 Block.", fontSize = 12.sp)
                                } else {
                                    Text("ملف: ${signatureVerification.apkName}", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    Text(signatureVerification.summary, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                                    Text(
                                        "توقيع JAR V1: ${if (signatureVerification.isSignedV1) "موجود" else "غير موجود"}  •  V2/V3 Sig Block: ${if (signatureVerification.hasV2V3Block) "موجود" else "غير موجود"}",
                                        fontSize = 11.sp
                                    )
                                    if (signatureVerification.tamperedOrMissing.isNotEmpty()) {
                                        Text("ملفات غير متطابقة:", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error, fontSize = 11.sp)
                                        signatureVerification.tamperedOrMissing.take(20).forEach { err ->
                                            Text("• $err", fontSize = 10.sp, color = MaterialTheme.colorScheme.error, fontFamily = FontFamily.Monospace)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MtSearchHexShellSection(
    activePane: MtPaneState,
    searchHits: List<ContentSearchHit>,
    shellOutput: String,
    onRegexSearch: (pattern: String, useRegex: Boolean) -> Unit,
    onOpenHitInEditor: (ContentSearchHit) -> Unit,
    onPatchHex: (filePath: String, offset: String, hex: String) -> Unit,
    onRepairDex: (filePath: String) -> Unit,
    onOpenBinaryReader: (filePath: String) -> Unit,
    onRunShell: (String) -> Unit
) {
    var searchPattern by remember { mutableStateOf("") }
    var useRegex by remember { mutableStateOf(true) }

    val selectedFile = activePane.selectedPaths.firstOrNull() ?: ""
    var hexTargetPath by remember(selectedFile) { mutableStateOf(selectedFile) }
    var hexOffset by remember { mutableStateOf("0x00") }
    var hexBytes by remember { mutableStateOf("00") }

    var shellCommand by remember { mutableStateOf("ls -la") }

    LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // 1. Regex Content Search
        item {
            Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("البحث داخل محتوى ملفات (${activePane.currentPath})", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    OutlinedTextField(
                        value = searchPattern,
                        onValueChange = { searchPattern = it },
                        label = { Text("نص البحث أو تعبير Regex") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = useRegex, onCheckedChange = { useRegex = it })
                            Text("تفعيل Regex", fontSize = 12.sp)
                        }
                        Button(onClick = { onRegexSearch(searchPattern, useRegex) }) {
                            Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("بحث الآن", fontSize = 12.sp)
                        }
                    }
                    searchHits.take(25).forEach { hit ->
                        Card(
                            onClick = { onOpenHitInEditor(hit) },
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(8.dp)) {
                                Text("${hit.fileName}:${hit.lineNumber}", fontWeight = FontWeight.Bold, fontSize = 11.sp)
                                Text(hit.linePreview, fontSize = 10.sp, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }

        // 2. Hex Byte Patcher & Binary Viewer
        item {
            Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("محرر وتعديل بايتات Hex (Hex Patcher)", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    OutlinedTextField(
                        value = hexTargetPath,
                        onValueChange = { hexTargetPath = it },
                        label = { Text("مسار الملف") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = hexOffset,
                            onValueChange = { hexOffset = it },
                            label = { Text("Offset (0x...)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = hexBytes,
                            onValueChange = { hexBytes = it },
                            label = { Text("Hex Bytes (مثال: 7F 45)") },
                            singleLine = true,
                            modifier = Modifier.weight(1.4f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = { onPatchHex(hexTargetPath, hexOffset, hexBytes) },
                            enabled = hexTargetPath.isNotBlank(),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("تعديل Hex", fontSize = 11.sp)
                        }
                        OutlinedButton(
                            onClick = { onOpenBinaryReader(hexTargetPath) },
                            enabled = hexTargetPath.isNotBlank(),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("محرر Hex/Binary", fontSize = 11.sp)
                        }
                        if (hexTargetPath.endsWith(".dex", true)) {
                            FilledTonalButton(
                                onClick = { onRepairDex(hexTargetPath) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("إصلاح DEX", fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }

        // 3. Built-in Terminal Shell (Shizuku/Root)
        item {
            Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("طرفية MT (تعمل داخل ${activePane.currentPath})", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = shellCommand,
                            onValueChange = { shellCommand = it },
                            label = { Text("أمر Shell") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(onClick = { onRunShell(shellCommand) }) {
                            Text("تشغيل")
                        }
                    }
                    if (shellOutput.isNotBlank()) {
                        Surface(
                            color = Color(0xFF12151C),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = shellOutput,
                                color = Color(0xFFB7F5C7),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MtDiffViewerDialog(
    report: TextDiffReport,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.95f).fillMaxHeight(0.85f),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("مقارنة الملفات (Diff): ${report.leftTitle} ↔ ${report.rightTitle}", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text("+${report.addedCount} إضافة  •  -${report.removedCount} حذف  •  ${report.equalCount} متطابق", fontSize = 11.sp)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "إغلاق")
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    items(report.lines) { line ->
                        val bg = when (line.type) {
                            DiffLineType.ADDED -> Color(0xFF1B4332).copy(alpha = 0.25f)
                            DiffLineType.REMOVED -> Color(0xFF6A1B29).copy(alpha = 0.25f)
                            DiffLineType.EQUAL -> Color.Transparent
                        }
                        val prefix = when (line.type) {
                            DiffLineType.ADDED -> "+"
                            DiffLineType.REMOVED -> "-"
                            DiffLineType.EQUAL -> " "
                        }
                        Text(
                            text = "$prefix ${line.text}",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(bg)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }
    }
}

private fun formatMtSize(bytes: Long): String {
    return when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    }
}
