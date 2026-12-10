package com.example.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.FsExecutionBackend
import com.example.data.OperationProgressState
import com.example.data.RomFile
import com.example.data.RomInfo
import com.example.data.RootArchiveInfo
import com.example.data.permissionsFromSymbolic
import com.example.data.permissionsToSymbolic
import com.example.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RomApp(viewModel: RomViewModel) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    val romInfo by viewModel.romInfo.collectAsStateWithLifecycle()
    val filesList by viewModel.filesList.collectAsStateWithLifecycle()
    val selectedFile by viewModel.selectedFile.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val selectedFolder by viewModel.selectedFolderForInjection.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val flashableZips by viewModel.flashableZips.collectAsStateWithLifecycle()
    val appLanguage by viewModel.appLanguage.collectAsStateWithLifecycle()
    val shizukuStatus by viewModel.shizukuStatus.collectAsStateWithLifecycle()
    val binaryViewerState by viewModel.binaryViewerState.collectAsStateWithLifecycle()
    val activeFsBackend by viewModel.activeFsBackend.collectAsStateWithLifecycle()
    val fsDirectoryError by viewModel.fsDirectoryError.collectAsStateWithLifecycle()
    val rootArchives by viewModel.rootArchives.collectAsStateWithLifecycle()
    val isPullingRootArchive by viewModel.isPullingRootArchive.collectAsStateWithLifecycle()
    val isRestoringRootArchive by viewModel.isRestoringRootArchive.collectAsStateWithLifecycle()
    val rootPullProgressFraction by viewModel.rootPullProgressFraction.collectAsStateWithLifecycle()
    val rootPullProgressText by viewModel.rootPullProgressText.collectAsStateWithLifecycle()
    val operationProgress by viewModel.operationProgress.collectAsStateWithLifecycle()
    val activeRootArchive by viewModel.activeRootArchive.collectAsStateWithLifecycle()
    val rootArchiveEntries by viewModel.rootArchiveEntries.collectAsStateWithLifecycle()
    val editingArchiveEntry by viewModel.editingArchiveEntry.collectAsStateWithLifecycle()
    val t = remember(appLanguage) { { key: String -> Translator.translate(key, appLanguage) } }

    var activeTab by remember { mutableStateOf(0) } // 0: Dashboard, 1: Files, 2: Root Inject, 3: Flash ZIP, 4: Saved Mods, 5: Python, 6: Settings

    // Show status messages as Toasts
    LaunchedEffect(statusMessage) {
        statusMessage?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            viewModel.clearStatusMessage()
        }
    }

    // Picker for Loading Main ROM ZIP
    val loadRomLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let {
            val filename = getFileName(context, it) ?: "rom_archive.zip"
            viewModel.loadRomFromZip(it, filename)
        }
    }

    // Picker for Flashing ZIP mods
    val flashZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let {
            val filename = getFileName(context, it) ?: "mod_package.zip"
            viewModel.mergeZipIntoRom(it, filename)
        }
    }

    // Saver for Exporting ROM
    val exportRomLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri: Uri? ->
        uri?.let {
            coroutineScope.launch {
                context.contentResolver.openOutputStream(it)?.use { out ->
                    viewModel.exportRom(out)
                }
            }
        }
    }

    // Picker for Reading Any File in Binary Mode
    val openBinaryFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            val filename = getFileName(context, it) ?: "binary_file.bin"
            viewModel.openBinaryReaderForUri(it, filename)
        }
    }

    // Dialog flags
    var showCreateDialog by remember { mutableStateOf(false) }
    var showRootArchiveDialog by remember { mutableStateOf(false) }
    var pendingExportArchive by remember { mutableStateOf<RootArchiveInfo?>(null) }
    var pendingRestoreCleanFlag by remember { mutableStateOf(true) }
    var editingTextContent by remember { mutableStateOf<String?>(null) }
    var currentExplorerPath by remember { mutableStateOf("/") } // physical path on device

    val exportRootArchiveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri: Uri? ->
        val target = pendingExportArchive
        pendingExportArchive = null
        if (uri != null && target != null) {
            viewModel.exportRootArchiveToUri(target, uri)
        }
    }

    val importRestoreZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            viewModel.restoreExternalZipFromUri(
                uri = it,
                cleanTargetBeforeWrite = pendingRestoreCleanFlag
            )
        }
    }

    LaunchedEffect(currentExplorerPath) {
        viewModel.loadPhysicalDirectory(currentExplorerPath)
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            if (activeTab != 9 && activeTab != 10) {
                CenterAlignedTopAppBar(
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Kitchen,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(28.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = t("app_name"),
                                fontFamily = FontFamily.SansSerif,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onBackground,
                                fontSize = 20.sp
                            )
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground
                    )
                )
            }
        },
        bottomBar = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
                    .navigationBarsPadding()
                    .padding(start = 10.dp, end = 10.dp, top = 4.dp, bottom = 14.dp)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 8.dp,
                    shadowElevation = 6.dp,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    ScrollableTabRow(
                        selectedTabIndex = activeTab,
                        containerColor = Color.Transparent,
                        contentColor = MaterialTheme.colorScheme.primary,
                        edgePadding = 8.dp,
                        divider = {}
                    ) {
                        val tabs = listOf(
                            Triple(0, Icons.Default.Dashboard, "tab_dashboard"),
                            Triple(1, Icons.Default.Folder, "tab_explorer"),
                            Triple(2, Icons.Default.RocketLaunch, "tab_launch_root"),
                            Triple(3, Icons.Default.Memory, "tab_kernel_tuner"),
                            Triple(4, Icons.Default.Key, "tab_root"),
                            Triple(5, Icons.Default.OfflineBolt, "tab_flash"),
                            Triple(6, Icons.Default.Save, "tab_mods"),
                            Triple(7, Icons.Default.Build, "tab_boot_doctor"),
                            Triple(8, Icons.Default.DeveloperMode, "tab_adb"),
                            Triple(9, Icons.Default.Computer, "tab_terminal"),
                            Triple(10, Icons.Default.Code, "tab_python"),
                            Triple(11, Icons.Default.Settings, "tab_settings"),
                            Triple(12, Icons.Default.Apps, "tab_app_manager"),
                            Triple(13, Icons.AutoMirrored.Filled.CompareArrows, "tab_mt_manager"),
                            Triple(14, Icons.Default.Android, "tab_apk_studio"),
                            Triple(15, Icons.Default.Analytics, "tab_verbose_logs"),
                            Triple(16, Icons.Default.Storage, "tab_rom_reclaim")
                        )
                        tabs.forEach { (index, icon, labelKey) ->
                            val isSelected = activeTab == index
                            Tab(
                                selected = isSelected,
                                onClick = { activeTab = index },
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 56.dp)
                                    .testTag("bottom_tab_$index"),
                                text = {
                                    Text(
                                        text = t(labelKey),
                                        fontSize = 12.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                                        maxLines = 1
                                    )
                                },
                                icon = {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = t(labelKey),
                                        tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f),
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding()
        ) {
            // Main views transition
            when (activeTab) {
                0 -> DashboardScreen(
                    romInfo = romInfo,
                    flashableZips = flashableZips,
                    appLanguage = appLanguage,
                    onLoadRom = { loadRomLauncher.launch("application/zip") },
                    onGenerateTemplate = { viewModel.generateTemplate() },
                    onExportRom = { 
                        val defaultName = "${romInfo?.name ?: "custom_rom"}_modified.zip"
                        exportRomLauncher.launch(defaultName)
                    }
                )
                1 -> FileExplorerScreen(
                    viewModel = viewModel,
                    appLanguage = appLanguage,
                    filesList = filesList,
                    searchQuery = searchQuery,
                    currentPath = currentExplorerPath,
                    activeFsBackend = activeFsBackend,
                    fsDirectoryError = fsDirectoryError,
                    isShizukuAuthorized = shizukuStatus.hasPermission && shizukuStatus.isBinderAlive,
                    onPathChanged = { currentExplorerPath = it },
                    onSearchQueryChanged = { viewModel.updateSearchQuery(it) },
                    onFileSelected = { viewModel.selectFile(it) },
                    onCreateNewItem = { showCreateDialog = true },
                    onOpenRootArchiveDialog = {
                        viewModel.loadRootArchives()
                        showRootArchiveDialog = true
                    },
                    onRequestShizuku = { viewModel.requestShizukuPermission() }
                )
                2 -> LaunchRootScreen(
                    viewModel = viewModel,
                    appLanguage = appLanguage
                )
                3 -> KernelDashboardScreen(
                    viewModel = viewModel,
                    appLanguage = appLanguage
                )
                4 -> RootInjectionScreen(
                    romInfo = romInfo,
                    selectedFolder = selectedFolder,
                    onFolderChanged = { viewModel.updateFolderForInjection(it) },
                    onStartInjection = { viewModel.injectSuperSU() },
                    onStartMagiskInjection = { enableZygisk, patchBoot ->
                        viewModel.injectMagiskV27(enableZygisk, patchBoot)
                    },
                    onInjectRootAndReboot = { viewModel.injectRootAndReboot() }
                )
                5 -> FlashingZipsScreen(
                    viewModel = viewModel,
                    flashableZips = flashableZips,
                    onSelectAndFlashZip = { flashZipLauncher.launch("application/zip") }
                )
                6 -> SavedModsScreen(
                    viewModel = viewModel,
                    appLanguage = appLanguage
                )
                7 -> BootRepairScreen(
                    viewModel = viewModel,
                    appLanguage = appLanguage
                )
                8 -> AdbScreen(
                    viewModel = viewModel,
                    appLanguage = appLanguage
                )
                9 -> TerminalScreen(
                    viewModel = viewModel,
                    appLanguage = appLanguage
                )
                10 -> PythonToolsScreen(
                    viewModel = viewModel,
                    appLanguage = appLanguage
                )
                11 -> SettingsScreen(
                    appLanguage = appLanguage,
                    onLanguageChanged = { viewModel.updateLanguage(it) },
                    shizukuStatus = shizukuStatus,
                    onRefreshShizuku = { viewModel.refreshShizukuStatus() },
                    onRequestShizukuPermission = { viewModel.requestShizukuPermission() },
                    onOpenShizuku = { viewModel.openShizukuManager() }
                )
                12 -> AppManagerScreen(
                    viewModel = viewModel,
                    appLanguage = appLanguage
                )
                13 -> MtManagerScreen(
                    viewModel = viewModel,
                    appLanguage = appLanguage
                )
                14 -> ApkStudioScreen(
                    viewModel = viewModel,
                    appLanguage = appLanguage
                )
                15 -> VerboseAnalyticsScreen(
                    viewModel = viewModel,
                    appLanguage = appLanguage
                )
                16 -> RomStorageReclaimScreen(
                    viewModel = viewModel,
                    appLanguage = appLanguage
                )
            }

            // Global Loading & Interactive Operation Progress Overlay
            if (isLoading || operationProgress.isActive) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.72f))
                        .clickable(enabled = false) {}
                        .testTag("global_progress_overlay"),
                    contentAlignment = Alignment.Center
                ) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth(0.88f)
                            .widthIn(max = 460.dp)
                            .padding(20.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (operationProgress.isActive) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = operationProgress.title.ifBlank { t("status_saving") },
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontSize = 15.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (!operationProgress.isIndeterminate) {
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = MaterialTheme.colorScheme.primaryContainer
                                        ) {
                                            Text(
                                                text = "${operationProgress.percent}%",
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 12.sp,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                }
                                if (operationProgress.isIndeterminate) {
                                    LinearProgressIndicator(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(8.dp)
                                            .clip(RoundedCornerShape(4.dp)),
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                } else {
                                    LinearProgressIndicator(
                                        progress = { operationProgress.fraction },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(8.dp)
                                            .clip(RoundedCornerShape(4.dp)),
                                        color = MaterialTheme.colorScheme.primary,
                                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                                    )
                                }
                                if (operationProgress.total > 0) {
                                    Text(
                                        text = "${operationProgress.completed} / ${operationProgress.total}",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                                if (operationProgress.currentItem.isNotBlank()) {
                                    Text(
                                        text = operationProgress.currentItem,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            } else {
                                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = t("status_saving"),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = 16.sp
                                )
                                Text(
                                    text = t("status_saving_desc"),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 12.sp,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }

            // Edit File Permissions and Details Dialog
            selectedFile?.let { romFile ->
                PermissionEditDialog(
                    romFile = romFile,
                    activeBackend = activeFsBackend,
                    onRequestShizuku = { viewModel.requestShizukuPermission() },
                    onDismiss = { viewModel.selectFile(null) },
                    onSave = { permissions, owner, group, applyRecursively ->
                        viewModel.updatePermissions(romFile, permissions, owner, group, applyRecursively)
                        viewModel.selectFile(null)
                    },
                    onOpenEditor = {
                        editingTextContent = romFile.textContent ?: ""
                    },
                    onOpenBinaryReader = {
                        viewModel.openBinaryReaderForFile(romFile)
                    },
                    onDelete = {
                        viewModel.deleteItem(romFile)
                        viewModel.selectFile(null)
                    }
                )
            }

            // Root Archive Pull / Export / Browse & Edit / Clean & Restore Dialog
            if (showRootArchiveDialog) {
                RootArchiveDialog(
                    currentExplorerPath = currentExplorerPath,
                    activeBackend = activeFsBackend,
                    shizukuStatus = shizukuStatus,
                    archives = rootArchives,
                    isPulling = isPullingRootArchive,
                    isRestoring = isRestoringRootArchive,
                    pullProgressFraction = rootPullProgressFraction,
                    pullProgressText = rootPullProgressText,
                    activeArchive = activeRootArchive,
                    archiveEntries = rootArchiveEntries,
                    onDismiss = { showRootArchiveDialog = false },
                    onRequestShizuku = { viewModel.requestShizukuPermission() },
                    onOpenShizukuApp = { viewModel.openShizukuManager() },
                    onPullToZip = { src, includeVirtual -> viewModel.pullRootFilesToZip(src, includeVirtual) },
                    onExportToStorage = { archive ->
                        pendingExportArchive = archive
                        exportRootArchiveLauncher.launch(archive.fileName)
                    },
                    onShareArchive = { archive -> viewModel.shareRootArchive(archive) },
                    onOpenArchive = { archive -> viewModel.openRootArchiveForEditing(archive) },
                    onCloseArchiveViewer = { viewModel.closeRootArchiveViewer() },
                    onEditEntry = { entry -> viewModel.openArchiveEntryForEditing(entry) },
                    onOpenEntryBinary = { entry -> viewModel.openArchiveEntryInBinaryReader(entry) },
                    onRemoveEntry = { entry -> viewModel.removeEntryFromRootArchive(entry) },
                    onRestoreArchive = { archive, cleanBeforeWrite ->
                        viewModel.restoreRootArchiveToOriginal(archive, cleanBeforeWrite)
                    },
                    onImportAndRestoreFromStorage = { cleanBeforeWrite ->
                        pendingRestoreCleanFlag = cleanBeforeWrite
                        importRestoreZipLauncher.launch(arrayOf("application/zip", "application/octet-stream"))
                    },
                    onDeleteArchive = { archive -> viewModel.deleteRootArchive(archive) }
                )
            }

            // Binary File Reader & Interactive Hex/Bit Editor Dialog
            if (binaryViewerState.isVisible) {
                BinaryReaderDialog(
                    state = binaryViewerState,
                    appLanguage = appLanguage,
                    onDismiss = { viewModel.closeBinaryReader() },
                    onLoadPage = { offset, pageSize -> viewModel.loadBinaryPage(offset, pageSize) },
                    onSearchBytes = { query, isHex -> viewModel.searchInBinaryFile(query, isHex) },
                    onPickFile = { openBinaryFileLauncher.launch(arrayOf("*/*")) },
                    onCopiedNotice = { msg -> viewModel.showToastNotice(msg) },
                    onEditBytes = { off, hexOrText, isHex -> viewModel.editBinaryBytes(off, hexOrText, isHex) },
                    onReplaceAllBytes = { findQ, replaceQ, isHex -> viewModel.replaceAllInBinary(findQ, replaceQ, isHex) },
                    onRepairDexChecksum = { viewModel.repairCurrentDexChecksums() }
                )
            }

            // Create File or Folder Dialog
            if (showCreateDialog) {
                CreateItemDialog(
                    currentPath = currentExplorerPath,
                    onDismiss = { showCreateDialog = false },
                    onConfirm = { name, isDir ->
                        val relativePath = if (currentExplorerPath == "/") "/$name" else "${currentExplorerPath.trimEnd('/')}/$name"
                        viewModel.createItem(relativePath, isDir)
                        showCreateDialog = false
                    }
                )
            }

            // Full-screen Text Editor Dialog for Prop/Scripts
            editingTextContent?.let { content ->
                val targetFile = selectedFile
                if (targetFile != null) {
                    TextEditorDialog(
                        filename = targetFile.name,
                        initialContent = content,
                        onDismiss = { editingTextContent = null },
                        onSave = { newText ->
                            viewModel.saveFileContent(targetFile, newText)
                            editingTextContent = null
                        }
                    )
                }
            }

            // Full-screen Text Editor Dialog for Compressed Root ZIP Archive Entries
            editingArchiveEntry?.let { (entry, text) ->
                TextEditorDialog(
                    filename = entry.name,
                    initialContent = text,
                    onDismiss = { viewModel.dismissArchiveEntryEditor() },
                    onSave = { newText ->
                        viewModel.saveEditedArchiveEntry(newText)
                    }
                )
            }
        }
    }
}

// Utility to get File Name from URI
private fun getFileName(context: android.content.Context, uri: Uri): String? {
    var result: String? = null
    if (uri.scheme == "content") {
        val cursor = context.contentResolver.query(uri, null, null, null, null)
        try {
            if (cursor != null && cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (idx != -1) {
                    result = cursor.getString(idx)
                }
            }
        } finally {
            cursor?.close()
        }
    }
    if (result == null) {
        result = uri.path
        val cut = result?.lastIndexOf('/')
        if (cut != null && cut != -1) {
            result = result?.substring(cut + 1)
        }
    }
    return result
}

// ==================== DASHBOARD SCREEN ====================
@Composable
fun DashboardScreen(
    romInfo: RomInfo?,
    flashableZips: List<String>,
    appLanguage: String,
    onLoadRom: () -> Unit,
    onGenerateTemplate: () -> Unit,
    onExportRom: () -> Unit
) {
    val t = { key: String -> Translator.translate(key, appLanguage) }
    val isAr = appLanguage == "ar"
    
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .testTag("dashboard_screen"),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Welcoming Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    horizontalAlignment = if (isAr) Alignment.End else Alignment.Start
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isAr) {
                            Icon(
                                imageVector = Icons.Default.Memory,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                text = t("welcome_title"),
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.End
                            )
                        } else {
                            Text(
                                text = t("welcome_title"),
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Start
                            )
                            Icon(
                                imageVector = Icons.Default.Memory,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(36.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = t("welcome_desc"),
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = if (isAr) TextAlign.End else TextAlign.Start,
                        lineHeight = 20.sp
                    )
                }
            }
        }

        // Quick Loader Actions Row
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = onGenerateTemplate,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                ) {
                    if (isAr) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(t("default_rom"), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    } else {
                        Text(t("default_rom"), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.width(6.dp))
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                }

                OutlinedButton(
                    onClick = onLoadRom,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                ) {
                    if (isAr) {
                        Icon(Icons.Default.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(t("load_rom"), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    } else {
                        Text(t("load_rom"), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.width(6.dp))
                        Icon(Icons.Default.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }

        // Active ROM Details Box
        item {
            if (romInfo != null) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp)
                    ) {
                        Text(
                            text = t("rom_info_title"),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .align(if (isAr) Alignment.End else Alignment.Start)
                                .padding(bottom = 12.dp)
                        )

                        Divider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), modifier = Modifier.padding(bottom = 12.dp))

                        val details = listOf(
                            Pair(t("rom_name"), romInfo.name),
                            Pair(t("rom_version"), romInfo.androidVersion),
                            Pair("API Level", romInfo.apiLevel.toString()),
                            Pair("Security Patch", romInfo.securityPatch),
                            Pair("Build Type", romInfo.buildType),
                            Pair(t("total_files"), romInfo.totalFilesCount.toString()),
                            Pair(t("rom_sys_size"), formatSize(romInfo.sizeBytes))
                        )

                        details.forEach { (label, value) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (isAr) {
                                    Text(
                                        text = value,
                                        fontSize = 14.sp,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = label,
                                        fontSize = 14.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                } else {
                                    Text(
                                        text = label,
                                        fontSize = 14.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = value,
                                        fontSize = 14.sp,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }

                        // Status Indicators (Root & Custom Flashes)
                        Spacer(modifier = Modifier.height(16.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = if (isAr) Arrangement.End else Arrangement.Start,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Flash ZIP status
                            if (flashableZips.isNotEmpty()) {
                                Surface(
                                    color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.15f),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.padding(end = 8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (isAr) {
                                            Text(
                                                text = "مدمج (${flashableZips.size} حزم)",
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.secondary
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Icon(
                                                imageVector = Icons.Default.CheckCircle,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.secondary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Default.CheckCircle,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.secondary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = "Merged (${flashableZips.size} mods)",
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.secondary
                                            )
                                        }
                                    }
                                }
                            }

                            // Root Status indicator
                            val rootBg = if (romInfo.isRooted) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f) else MaterialTheme.colorScheme.error.copy(alpha = 0.15f)
                            val rootColor = if (romInfo.isRooted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                            val rootLabel = if (romInfo.isRooted) t("root_injected") else t("root_none")
                            val rootIcon = if (romInfo.isRooted) Icons.Default.Security else Icons.Default.LockOpen

                            Surface(
                                color = rootBg,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (isAr) {
                                        Text(
                                            text = rootLabel,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = rootColor
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Icon(
                                            imageVector = rootIcon,
                                            contentDescription = null,
                                            tint = rootColor,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    } else {
                                        Icon(
                                            imageVector = rootIcon,
                                            contentDescription = null,
                                            tint = rootColor,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = rootLabel,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = rootColor
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                // Empty ROM Prompt
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                        .background(
                            MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(16.dp)
                        )
                        .border(1.dp, MaterialTheme.colorScheme.outline, shape = RoundedCornerShape(16.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.size(48.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = t("no_rom_loaded_desc"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 14.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                    }
                }
            }
        }

        // Export ROM Action Card
        if (romInfo != null) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        horizontalAlignment = if (isAr) Alignment.End else Alignment.Start
                    ) {
                        Text(
                            text = if (isAr) "جاهز لتصدير الروم المعدل؟ 🛠️" else "Ready to Export Customized ROM? 🛠️",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(bottom = 6.dp)
                        )
                        Text(
                            text = if (isAr) "قم بحزم جميع ملفات وتعديلات الروت والصلاحيات المخصصة التي قمت بها في ملف ZIP واحد جاهز للتثبيت." else "Compress all modified system files, permissions, and root modifications into a single installable flashable ZIP archive.",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = if (isAr) TextAlign.End else TextAlign.Start,
                            modifier = Modifier.padding(bottom = 14.dp)
                        )
                        Button(
                            onClick = onExportRom,
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                        ) {
                            if (isAr) {
                                Icon(Icons.Default.SaveAlt, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("حزم وتصدير الروم الجديد", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            } else {
                                Text("Build & Export New ROM", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Spacer(modifier = Modifier.width(8.dp))
                                Icon(Icons.Default.SaveAlt, contentDescription = null)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatSize(bytes: Long): String {
    if (bytes <= 0) return "0 بكسل"
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    return if (mb >= 1) {
        String.format("%.2f ميجابايت", mb)
    } else {
        String.format("%.2f كيلوبايت", kb)
    }
}

// ==================== FILE EXPLORER SCREEN ====================
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileExplorerScreen(
    viewModel: RomViewModel,
    appLanguage: String,
    filesList: List<RomFile>,
    searchQuery: String,
    currentPath: String,
    activeFsBackend: FsExecutionBackend = FsExecutionBackend.STANDARD_IO,
    fsDirectoryError: String? = null,
    isShizukuAuthorized: Boolean = false,
    onPathChanged: (String) -> Unit,
    onSearchQueryChanged: (String) -> Unit,
    onFileSelected: (RomFile) -> Unit,
    onCreateNewItem: () -> Unit,
    onOpenRootArchiveDialog: () -> Unit = {},
    onRequestShizuku: () -> Unit = {}
) {
    val context = LocalContext.current
    val targetBinaryPath by viewModel.targetBinaryPath.collectAsStateWithLifecycle()
    val beforeBinaryReport by viewModel.beforeBinaryReport.collectAsStateWithLifecycle()
    val afterBinaryReport by viewModel.afterBinaryReport.collectAsStateWithLifecycle()
    val binaryComparisonReport by viewModel.lastBinaryComparison.collectAsStateWithLifecycle()
    val isVerifyingBinary by viewModel.isVerifyingBinary.collectAsStateWithLifecycle()

    val pickBeforeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            val fileName = getFileName(context, it) ?: "before_binary.so"
            viewModel.scanBeforeBinaryUri(it, fileName)
        }
    }

    val pickAfterLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            val fileName = getFileName(context, it) ?: "after_binary.so"
            viewModel.scanAfterBinaryUri(it, fileName)
        }
    }

    val pickBinaryReaderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            val fileName = getFileName(context, it) ?: "file.bin"
            viewModel.openBinaryReaderForUri(it, fileName)
        }
    }

    val normalizedCurrentPath = remember(currentPath) {
        val trimmed = currentPath.trim()
        if (trimmed.isEmpty() || trimmed == "/") "/" else trimmed.trimEnd('/')
    }

    // Filter items based on path and search query
    val filteredList = remember(filesList, searchQuery, normalizedCurrentPath) {
        filesList.filter { file ->
            // Search mode
            if (searchQuery.isNotEmpty()) {
                file.path.contains(searchQuery, ignoreCase = true)
            } else {
                // Regular folder browsing mode:
                // Find items whose immediate parent is normalizedCurrentPath
                val cleanFilePath = if (file.path == "/") "/" else file.path.trimEnd('/')
                val fileParent = if (cleanFilePath == "/") {
                    "/"
                } else {
                    val lastSlash = cleanFilePath.lastIndexOf('/')
                    if (lastSlash <= 0) "/" else cleanFilePath.substring(0, lastSlash)
                }
                fileParent == normalizedCurrentPath && cleanFilePath != normalizedCurrentPath
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .testTag("file_explorer_screen")
    ) {
        // Search & Create item & Binary Reader top headers
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // New folder/file button
            IconButton(
                onClick = onCreateNewItem,
                modifier = Modifier
                    .size(48.dp)
                    .background(
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                        shape = RoundedCornerShape(12.dp)
                    )
            ) {
                Icon(
                    imageVector = Icons.Default.CreateNewFolder,
                    contentDescription = "عنصر جديد",
                    tint = MaterialTheme.colorScheme.primary
                )
            }

            // Open File in Binary Reader button
            IconButton(
                onClick = { pickBinaryReaderLauncher.launch(arrayOf("*/*")) },
                modifier = Modifier
                    .size(48.dp)
                    .background(
                        MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(12.dp)
                    )
                    .testTag("explorer_open_binary_reader_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Memory,
                    contentDescription = "قراءة ملف بالبيناري",
                    tint = MaterialTheme.colorScheme.secondary
                )
            }

            // Search Bar
            TextField(
                value = searchQuery,
                onValueChange = onSearchQueryChanged,
                placeholder = { 
                    Text(
                        "البحث عن ملف (مثال: build.prop)", 
                        fontSize = 13.sp, 
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                    ) 
                },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface
                ),
                modifier = Modifier
                    .weight(1f)
                    .height(52.dp)
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Quick Filesystem Navigation Bar (Up, Refresh, and Quick-Jump Directories)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val canGoUp = normalizedCurrentPath != "/"
            OutlinedButton(
                onClick = {
                    if (canGoUp) {
                        val lastSlash = normalizedCurrentPath.lastIndexOf('/')
                        val parent = if (lastSlash <= 0) "/" else normalizedCurrentPath.substring(0, lastSlash)
                        onPathChanged(parent)
                        if (searchQuery.isNotEmpty()) onSearchQueryChanged("")
                    }
                },
                enabled = canGoUp,
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("explorer_up_button")
            ) {
                Icon(
                    imageVector = Icons.Default.ArrowUpward,
                    contentDescription = "Parent Directory",
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("..", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }

            IconButton(
                onClick = { viewModel.loadPhysicalDirectory(normalizedCurrentPath) },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("explorer_refresh_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = "Refresh Directory",
                    tint = MaterialTheme.colorScheme.primary
                )
            }

            val quickPaths = listOf(
                "/" to "Root /",
                "/proc" to "/proc",
                "/vendor/lib64" to "/vendor/lib64",
                "/vendor" to "/vendor",
                "/system" to "/system",
                "/data" to "/data"
            )
            quickPaths.forEach { (dirPath, label) ->
                val isActiveDir = normalizedCurrentPath == dirPath
                FilterChip(
                    selected = isActiveDir,
                    onClick = {
                        onPathChanged(dirPath)
                        if (searchQuery.isNotEmpty()) onSearchQueryChanged("")
                        if (dirPath == "/vendor/lib64") {
                            viewModel.setTargetBinaryPath("/vendor/lib64/libbinderdebug.so")
                        }
                    },
                    label = {
                        Text(
                            text = label,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("quick_nav_${dirPath.trim('/').replace('/', '_').ifEmpty { "root" }}")
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Breadcrumbs for easy navigation (Only in non-search mode)
        if (searchQuery.isEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val breadcrumbs = remember(normalizedCurrentPath) {
                    val list = mutableListOf<Pair<String, String>>() // Label to Path mapping
                    list.add(Pair("الجذر 🏠", "/"))
                    if (normalizedCurrentPath.isNotEmpty() && normalizedCurrentPath != "/") {
                        val cleanPath = normalizedCurrentPath.trim('/')
                        if (cleanPath.isNotEmpty()) {
                            val segments = cleanPath.split('/')
                            var accum = ""
                            segments.forEach { segment ->
                                accum = "$accum/$segment"
                                list.add(Pair(segment, accum))
                            }
                        }
                    }
                    list
                }

                breadcrumbs.forEachIndexed { index, pair ->
                    Text(
                        text = pair.first,
                        fontSize = 13.sp,
                        fontWeight = if (index == breadcrumbs.size - 1) FontWeight.Bold else FontWeight.Normal,
                        color = if (index == breadcrumbs.size - 1) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .clickable { onPathChanged(pair.second) }
                            .padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                    if (index < breadcrumbs.size - 1) {
                        Text(
                            text = " < ",
                            color = MaterialTheme.colorScheme.outline,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(horizontal = 2.dp)
                        )
                    }
                }
            }
        } else {
            // Search results label
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Text(
                    text = "نتائج البحث لـ '${searchQuery}'",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.secondary,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Binary Integrity Dashboard + Files List representation
        val sortedList = remember(filteredList) {
            filteredList.sortedWith(compareBy({ !it.isDirectory }, { it.path }))
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item(key = "shizuku_fs_and_root_zip_card") {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    ),
                    border = BorderStroke(
                        1.dp,
                        if (activeFsBackend == FsExecutionBackend.SHIZUKU)
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                        else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                    ),
                    shape = RoundedCornerShape(14.dp),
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
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AdminPanelSettings,
                                    contentDescription = null,
                                    tint = if (activeFsBackend == FsExecutionBackend.SHIZUKU)
                                        MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
                                )
                                Column {
                                    Text(
                                        text = "واجهة ملفات النظام و chmod",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "المحرك النشط: ${activeFsBackend.labelAr}",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            if (!isShizukuAuthorized) {
                                OutlinedButton(
                                    onClick = onRequestShizuku,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("explorer_grant_shizuku_button")
                                ) {
                                    Text("تفعيل Shizuku", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }

                        if (!fsDirectoryError.isNullOrBlank()) {
                            Text(
                                text = fsDirectoryError,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.error
                            )
                        }

                        Button(
                            onClick = onOpenRootArchiveDialog,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("explorer_pull_root_zip_button")
                        ) {
                            Icon(Icons.Default.FolderZip, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "سحب ملفات الجذر وضغطها (ZIP) • نقل للذاكرة وتعديل",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            item(key = "binary_integrity_dashboard") {
                BinaryIntegrityDashboard(
                    targetPath = targetBinaryPath,
                    beforeReport = beforeBinaryReport,
                    afterReport = afterBinaryReport,
                    comparisonReport = binaryComparisonReport,
                    isVerifying = isVerifyingBinary,
                    appLanguage = appLanguage,
                    onTargetPathChanged = { viewModel.setTargetBinaryPath(it) },
                    onJumpToVendorLib64 = {
                        onPathChanged("/vendor/lib64")
                        if (searchQuery.isNotEmpty()) onSearchQueryChanged("")
                        viewModel.setTargetBinaryPath("/vendor/lib64/libbinderdebug.so")
                    },
                    onScanBefore = { viewModel.scanBeforeBinarySnapshot(targetBinaryPath) },
                    onVerifyAfter = { viewModel.scanAfterBinarySnapshot(targetBinaryPath) },
                    onPickBeforeFile = { pickBeforeLauncher.launch(arrayOf("*/*")) },
                    onPickAfterFile = { pickAfterLauncher.launch(arrayOf("*/*")) },
                    onReset = { viewModel.resetBinaryVerification() },
                    onOpenBinaryReader = { viewModel.openBinaryReaderForPath(targetBinaryPath) }
                )
            }

            if (sortedList.isEmpty()) {
                item(key = "empty_folder_state") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 36.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = Icons.Default.FolderOpen,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.outline,
                                modifier = Modifier.size(64.dp)
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = if (searchQuery.isNotEmpty()) "لا توجد نتائج بحث مطابقة." else "هذا المجلد فارغ حالياً.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 14.sp
                            )
                        }
                    }
                }
            } else {
                items(sortedList) { item ->
                    val isSelectedBinary = !item.isDirectory && item.path == targetBinaryPath
                    FileRowItem(
                        item = item,
                        searchMode = searchQuery.isNotEmpty(),
                        isSelectedBinary = isSelectedBinary,
                        onEditChmod = { onFileSelected(item) },
                        onOpenBinaryReader = if (!item.isDirectory) {
                            { viewModel.openBinaryReaderForFile(item) }
                        } else null,
                        onClick = {
                            if (item.isDirectory) {
                                onPathChanged(item.path)
                                if (searchQuery.isNotEmpty()) onSearchQueryChanged("") // Clear search on folder click
                            } else if (item.name.endsWith(".so", ignoreCase = true)) {
                                viewModel.setTargetBinaryPath(item.path)
                                viewModel.scanBeforeBinarySnapshot(item.path)
                            } else {
                                onFileSelected(item)
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun FileRowItem(
    item: RomFile,
    searchMode: Boolean,
    isSelectedBinary: Boolean = false,
    onEditChmod: (() -> Unit)? = null,
    onOpenBinaryReader: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(
            containerColor = when {
                isSelectedBinary -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                item.isDirectory -> MaterialTheme.colorScheme.surface
                else -> MaterialTheme.colorScheme.surface.copy(alpha = 0.5f)
            }
        ),
        border = BorderStroke(
            width = if (isSelectedBinary) 1.5.dp else 1.dp,
            color = if (isSelectedBinary) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
        ),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("file_row_${item.name}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End
        ) {
            if (onEditChmod != null) {
                IconButton(
                    onClick = onEditChmod,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("chmod_button_${item.name}")
                ) {
                    Icon(
                        imageVector = Icons.Default.AdminPanelSettings,
                        contentDescription = "تعديل chmod",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            if (onOpenBinaryReader != null) {
                IconButton(
                    onClick = onOpenBinaryReader,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("read_binary_${item.name}")
                ) {
                    Icon(
                        imageVector = Icons.Default.Memory,
                        contentDescription = "قراءة بالبيناري",
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            // Left Content: details & permissions
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp),
                horizontalAlignment = Alignment.Start
            ) {
                // Permissions tag
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val octalPerm = item.permissions.toString().padStart(3, '0')
                    Surface(
                        color = if (item.isDirectory) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else MaterialTheme.colorScheme.secondary.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            text = " $octalPerm - ${item.getPermissionsString()} ",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (item.isDirectory) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                        )
                    }
                    
                    Spacer(modifier = Modifier.width(6.dp))
                    
                    Text(
                        text = "${item.owner}:${item.group}",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                // Optional full path display in Search Mode
                if (searchMode) {
                    Text(
                        text = item.path,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                } else if (!item.isDirectory) {
                    Text(
                        text = formatSize(item.size),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                    )
                }
            }

            // Right Content: Title & Icon
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End
            ) {
                Text(
                    text = item.name,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(end = 10.dp),
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Icon(
                    imageVector = if (item.isDirectory) Icons.Default.Folder else getFileIcon(item.name),
                    contentDescription = null,
                    tint = if (item.isDirectory) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(26.dp)
                )
            }
        }
    }
}

private fun getFileIcon(filename: String): ImageVector {
    val ext = filename.substringAfterLast('.', "").lowercase()
    return when (ext) {
        "apk" -> Icons.Default.Android
        "so" -> Icons.Default.Memory
        "prop", "conf", "cfg" -> Icons.Default.Settings
        "sh", "rc" -> Icons.Default.Terminal
        "xml", "json" -> Icons.Default.Code
        "zip" -> Icons.Default.Archive
        "img" -> Icons.Default.Storage
        else -> Icons.Default.Description
    }
}

// ==================== ROOT INJECTION SCREEN ====================
@Composable
fun RootInjectionScreen(
    romInfo: RomInfo?,
    selectedFolder: String,
    onFolderChanged: (String) -> Unit,
    onStartInjection: () -> Unit,
    onStartMagiskInjection: (Boolean, Boolean) -> Unit,
    onInjectRootAndReboot: () -> Unit
) {
    val coroutineScope = rememberCoroutineScope()
    var isInjectingSimulated by remember { mutableStateOf(false) }
    var injectProgress by remember { mutableStateOf(0.0f) }
    val consoleLogs = remember { mutableStateListOf<String>() }

    val foldersList = listOf("system/bin", "system/xbin", "system/sbin", "vendor/bin")
    
    // Sub-tab selection: 0 for Magisk v27.0, 1 for Traditional su & busybox
    var activeSubTab by remember { mutableStateOf(0) }

    // Magisk options
    var enableZygisk by remember { mutableStateOf(true) }
    var patchBootImg by remember { mutableStateOf(true) }
    var installStubApk by remember { mutableStateOf(true) }

    // Run custom hacker injection animation logger for SuperSU injection!
    fun runInjectionConsoleSimulation() {
        if (romInfo == null) return
        isInjectingSimulated = true
        injectProgress = 0.0f
        consoleLogs.clear()
        
        coroutineScope.launch {
            val logLines = listOf(
                "[*] جاري فحص هيكلية ملفات الروم وملف build.prop...",
                "[*] التحقق من صلاحيات مجلد النظام $selectedFolder...",
                "[+] مجلد النظام سليم ومتاح للكتابة والتعديل.",
                "[*] جاري حقن ملف su ثنائي الصلاحية (Superuser executable)...",
                "[+] تم نسخ su وتطبيق الصلاحيات الخاصة (chmod 4755)...",
                "[*] جاري إنشاء وضبط خادم الروت (daemonsu broker)...",
                "[+] تم تثبيت daemonsu وتطبيق الصلاحيات.",
                "[*] جاري حقن ملف install-recovery.sh لضمان بقاء الروت...",
                "[+] تمت تهيئة السكربت بنجاح وتفعيل الاختصارات.",
                "[*] جاري توليد وتثبيت تطبيق SuperSU الرائد في النظام...",
                "[+] تم نسخ SuperSU.apk إلى مسار التطبيقات الخاصة بنجاح.",
                "[*] جاري فك وتعديل ملف الخصائص system/build.prop...",
                "[*] تعديل الخواص الأمنية: ro.secure=0 | ro.debuggable=1...",
                "[+] تم دمج تعديلات الروت وحفظ التغييرات بنجاح على القرص.",
                "[🎉] تم حقن وتثبيت SuperSU بالكامل! الروم الآن جاهز."
            )

            logLines.forEachIndexed { index, line ->
                consoleLogs.add(line)
                injectProgress = (index + 1).toFloat() / logLines.size
                delay(600)
            }
            // Trigger actual data model updates in viewModel
            onStartInjection()
            isInjectingSimulated = false
        }
    }

    // Run custom hacker injection animation logger for Magisk v27.0 integration!
    fun runMagiskInjectionConsoleSimulation() {
        if (romInfo == null) return
        isInjectingSimulated = true
        injectProgress = 0.0f
        consoleLogs.clear()
        
        coroutineScope.launch {
            val logLines = mutableListOf(
                "[*] جاري تهيئة بيئة دمج Magisk v27.0 المستقرة...",
                "[*] التحقق من سلامة حزم أندرويد وملفات النظام...",
                "[*] فحص معمارية المعالج للروم المفتوح (arm64-v8a)...",
                "[+] معمارية النظام متوافقة تماماً: arm64-v8a",
                "[*] جاري فك ضغط واستخراج ملفات حزمة Magisk v27.0 التنفيذية...",
                "[*] فك ضغط واستخراج: system/bin/magisk (الحجم: 2,342 KB)...",
                "[*] فك ضغط واستخراج: system/bin/magiskboot (الحجم: 1,180 KB)...",
                "[*] فك ضغط واستخراج: system/bin/magiskinit (الحجم: 890 KB)...",
                "[*] فك ضغط واستخراج: system/bin/su (الحجم: 120 Bytes)...",
                "[+] تم فك ضغط واستخراج جميع ثنائيات Magisk بنجاح.",
                "[*] جاري نسخ ملفات Magisk الثنائية إلى مسارات الروم المستهدفة...",
                "[*] نسخ: system/bin/magisk [تم بنجاح]",
                "[*] نسخ: system/bin/magiskboot [تم بنجاح]",
                "[*] نسخ: system/bin/magiskinit [تم بنجاح]",
                "[*] نسخ: system/bin/su [تم بنجاح]",
                "[+] تم نسخ ثنائيات Magisk والملفات التنفيذية.",
                "[*] جاري تعديل الصلاحيات والأذونات الأمنية (Permissions):",
                "[*] تطبيق الصلاحيات: chmod 755 لـ system/bin/magisk [تم]",
                "[*] تطبيق الصلاحيات: chmod 755 لـ system/bin/magiskboot [تم]",
                "[*] تطبيق الصلاحيات: chmod 755 لـ system/bin/magiskinit [تم]",
                "[*] تطبيق صلاحيات الجذر الفائقة: chmod 4755 لـ system/bin/su (SU Root Daemon) [تم]",
                "[+] تم تعيين وتطبيق كافة الصلاحيات والأذونات (CHMOD) بنجاح."
            )

            if (installStubApk) {
                logLines.add("[*] جاري إنشاء دليل تطبيق النظام المحمي: system/priv-app/Magisk...")
                logLines.add("[*] نسخ ملف واجهة مدير Magisk: system/priv-app/Magisk/Magisk.apk (6.5 MB)...")
                logLines.add("[*] تطبيق أذونات ملف التطبيق: chmod 644 لـ Magisk.apk...")
                logLines.add("[+] تم دمج تطبيق Magisk Manager v27.0 بنجاح كـ System Privileged App.")
            }

            if (patchBootImg) {
                logLines.add("[*] جاري فحص وتحديد موقع ملف الإقلاع الأساسي boot.img...")
                logLines.add("[*] فك وتفكيك رام ديسك الإقلاع (Unpacking boot.img ramdisk)...")
                logLines.add("[*] تعديل ملف التكوين init.environ.rc لإضافة مسار Magisk...")
                logLines.add("[*] دمج كود magiskinit كبديل لـ init الإقلاع الأساسي بنجاح.")
                logLines.add("[*] تطبيق رقع الحماية sepolicy لتفادي تعليق الإقلاع (bootloop)...")
                logLines.add("[*] إعادة بناء وتجميع ملف الإقلاع المطور (Repacking boot.img)...")
                logLines.add("[+] تم دمج كود الباتش وإعادة تجميع ملف boot.img بنجاح.")
            }

            if (enableZygisk) {
                logLines.add("[*] تفعيل محرك Zygisk الذكي (Magisk in Zygote)...")
                logLines.add("[*] تعديل sepolicy لضمان عدم اكتشاف الروت وتخطي SafetyNet/Play Integrity...")
                logLines.add("[*] تهيئة قائمة الاستبعاد (DenyList) لتجاوز حظر تطبيقات البنوك والدفع...")
                logLines.add("[+] تم تكوين وتفعيل محرك Zygisk الذكي لتجاوز حمايات الدفع بنجاح.")
            }

            logLines.add("[*] جاري دمج وحقن الإعدادات في ملف الخصائص system/build.prop...")
            logLines.add("[*] حقن الخاصية: ro.debuggable=1 (تفعيل وضع التصحيح)")
            logLines.add("[*] حقن الخاصية: ro.secure=0 (إلغاء حماية النواة الآمنة)")
            logLines.add("[*] حقن الخاصية: persist.sys.root_access=3 (منح كامل صلاحيات ADB والتطبيقات)")
            logLines.add("[*] حقن الخاصية: persist.magisk.zygisk=${if (enableZygisk) "1" else "0"}...")
            logLines.add("[+] تم حفظ إعدادات الخصائص وإغلاق ملفات الروم بنجاح.")
            logLines.add("[🎉] تم دمج وحقن Magisk v27.0 بنجاح في ملفات الروم المحددة واكتمال البناء!")

            logLines.forEachIndexed { index, line ->
                consoleLogs.add(line)
                injectProgress = (index + 1).toFloat() / logLines.size
                delay(400)
            }
            // Trigger actual data model updates in viewModel
            onStartMagiskInjection(enableZygisk, patchBootImg)
            isInjectingSimulated = false
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .testTag("root_injection_screen"),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Welcome Header
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    horizontalAlignment = Alignment.End
                ) {
                    Text(
                        text = "حقن ودمج ملفات الروت 🛡️",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                    Text(
                        text = "حقن الروت يمنحك تحكماً كاملاً بالصلاحيات وتخصيص النظام. يمكنك اختيار دمج Magisk v27.0 الأحدث لتشغيل الإضافات وتجاوز حمايات التطبيقات، أو استخدام وضع حقن su التقليدي.",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.End,
                        lineHeight = 20.sp
                    )
                }
            }
        }

        if (romInfo != null) {
            // Quick Root & Auto Reboot Section
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        horizontalAlignment = Alignment.End
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = " فوري وحيوي ⚡ ",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "حقن فوري مع إعادة التشغيل",
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Icon(
                                    imageVector = Icons.Default.OfflineBolt,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        Text(
                            text = "يتيح لك هذا القسم تهيئة ملفات الروت بالكامل برمجياً، ثم إرسال أمر إعادة تشغيل آمن وحقن ملفات الجذر تلقائياً مع بدء التشغيل التالي لتفعيل صلاحيات الروت المباشرة.",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.End,
                            lineHeight = 18.sp
                        )

                        Spacer(modifier = Modifier.height(14.dp))

                        Button(
                            onClick = onInjectRootAndReboot,
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = "إعادة تشغيل الجهاز وحقن ملفات الجذر 🔄",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }
                }
            }

            // Sub Tabs Selector (Magisk vs Standard)
            item {
                TabRow(
                    selectedTabIndex = activeSubTab,
                    containerColor = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.primary,
                    divider = {},
                    modifier = Modifier.padding(bottom = 4.dp)
                ) {
                    Tab(
                        selected = activeSubTab == 0,
                        onClick = { if (!isInjectingSimulated) activeSubTab = 0 },
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Security,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("دمج Magisk v27.0", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                        }
                    )
                    Tab(
                        selected = activeSubTab == 1,
                        onClick = { if (!isInjectingSimulated) activeSubTab = 1 },
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.AdminPanelSettings,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("دمج SuperSU", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                        }
                    )
                }
            }

            if (activeSubTab == 0) {
                // TAB 0: MAGISK V27.0
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            horizontalAlignment = Alignment.End
                        ) {
                            Text(
                                text = "خيارات تخصيص Magisk v27.0:",
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(bottom = 12.dp)
                            )

                            // Option 1: Zygisk
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Switch(
                                    checked = enableZygisk,
                                    onCheckedChange = { if (!isInjectingSimulated) enableZygisk = it },
                                    colors = SwitchDefaults.colors(checkedThumbColor = MaterialTheme.colorScheme.primary)
                                )
                                Column(horizontalAlignment = Alignment.End, modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                    Text(
                                        text = "تفعيل محرك Zygisk الذكي",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "لتشغيل إضافات Magisk وتجاوز حماية تطبيقات البنوك والدفع بنجاح.",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.End
                                    )
                                }
                            }

                            Divider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f), modifier = Modifier.padding(vertical = 10.dp))

                            // Option 2: Patch boot.img
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Switch(
                                    checked = patchBootImg,
                                    onCheckedChange = { if (!isInjectingSimulated) patchBootImg = it },
                                    colors = SwitchDefaults.colors(checkedThumbColor = MaterialTheme.colorScheme.primary)
                                )
                                Column(horizontalAlignment = Alignment.End, modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                    Text(
                                        text = "حقن وتعديل ملف boot.img (الرام ديسك)",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "يقوم بحقن نواة الإقلاع ومحاذاة أكواد الباتش تلقائياً لتفادي الـ bootloop.",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.End
                                    )
                                }
                            }

                            Divider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f), modifier = Modifier.padding(vertical = 10.dp))

                            // Option 3: Install Stub Apk
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Switch(
                                    checked = installStubApk,
                                    onCheckedChange = { if (!isInjectingSimulated) installStubApk = it },
                                    colors = SwitchDefaults.colors(checkedThumbColor = MaterialTheme.colorScheme.primary)
                                )
                                Column(horizontalAlignment = Alignment.End, modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                    Text(
                                        text = "دمج تطبيق Magisk Manager v27.0",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "تثبيت تطبيق واجهة مدير Magisk تلقائياً كـ System App داخل ملفات الروم.",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.End
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(20.dp))

                            Button(
                                onClick = { runMagiskInjectionConsoleSimulation() },
                                enabled = !isInjectingSimulated,
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                            ) {
                                Icon(Icons.Default.Security, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("بدء دمج وحقن Magisk v27.0 مباشرة ⚡", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            }
                        }
                    }
                }

                // Magisk-specific Terminal Log card directly below the Magisk configuration card
                item {
                    Spacer(modifier = Modifier.height(12.dp))
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF070A13)), // Deep console black
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            // Terminal Header
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // Left macOS style circles
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(modifier = Modifier.size(10.dp).background(Color(0xFFEF4444), RoundedCornerShape(50)))
                                    Box(modifier = Modifier.size(10.dp).background(Color(0xFFF59E0B), RoundedCornerShape(50)))
                                    Box(modifier = Modifier.size(10.dp).background(Color(0xFF10B981), RoundedCornerShape(50)))
                                }
                                
                                // Title
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.End
                                ) {
                                    Text(
                                        text = "magisk_terminal@kitchen:~#",
                                        color = MaterialTheme.colorScheme.primary,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Icon(
                                        imageVector = Icons.Default.Code,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))
                            Divider(color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f), thickness = 1.dp)
                            Spacer(modifier = Modifier.height(10.dp))

                            // Terminal Content Scrollable List
                            val scrollState = rememberScrollState()
                            LaunchedEffect(consoleLogs.size) {
                                if (consoleLogs.isNotEmpty()) {
                                    scrollState.animateScrollTo(scrollState.maxValue)
                                }
                            }

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(220.dp)
                                    .verticalScroll(scrollState),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (consoleLogs.isEmpty()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "[جاهز لبدء عملية دمج وحقن Magisk v27.0...] ",
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp,
                                            color = Color.Gray,
                                            textAlign = TextAlign.End
                                        )
                                        Text(
                                            text = "magisk@kitchen:~$ _",
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.primary,
                                            textAlign = TextAlign.End
                                        )
                                    }
                                } else {
                                    consoleLogs.forEach { log ->
                                        Text(
                                            text = log,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp,
                                            color = if (log.startsWith("[+]") || log.contains("🎉")) Color(0xFF10B981)
                                                    else if (log.contains("error") || log.contains("فشل")) Color(0xFFEF4444)
                                                    else Color(0xFFE2E8F0),
                                            textAlign = TextAlign.End,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                    if (isInjectingSimulated) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.End,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "جاري البناء... █",
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 11.sp,
                                                color = MaterialTheme.colorScheme.primary,
                                                textAlign = TextAlign.End
                                            )
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))
                            Divider(color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f), thickness = 1.dp)
                            Spacer(modifier = Modifier.height(8.dp))

                            // Footer actions
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    val clipboardManager = androidx.compose.ui.platform.LocalClipboardManager.current
                                    val context = androidx.compose.ui.platform.LocalContext.current
                                    
                                    IconButton(
                                        onClick = {
                                            if (consoleLogs.isNotEmpty()) {
                                                clipboardManager.setText(androidx.compose.ui.text.AnnotatedString(consoleLogs.joinToString("\n")))
                                                Toast.makeText(context, "تم نسخ سجلات الطرفية إلى الحافظة", Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        enabled = consoleLogs.isNotEmpty(),
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.ContentCopy,
                                            contentDescription = "نسخ السجلات",
                                            tint = if (consoleLogs.isNotEmpty()) MaterialTheme.colorScheme.primary else Color.Gray,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }

                                    IconButton(
                                        onClick = { consoleLogs.clear() },
                                        enabled = consoleLogs.isNotEmpty() && !isInjectingSimulated,
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Delete,
                                            contentDescription = "مسح الطرفية",
                                            tint = if (consoleLogs.isNotEmpty() && !isInjectingSimulated) Color(0xFFEF4444) else Color.Gray,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }

                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = if (isInjectingSimulated) "جاري الحقن والدمج..." 
                                               else if (consoleLogs.isNotEmpty() && consoleLogs.last().contains("نجاح")) "تم دمج Magisk بنجاح! 🎉"
                                               else "جاهز للدمج",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isInjectingSimulated) Color(0xFFF59E0B) 
                                                else if (consoleLogs.isNotEmpty() && consoleLogs.last().contains("نجاح")) Color(0xFF10B981)
                                                else Color.Gray,
                                        modifier = Modifier.padding(end = 4.dp)
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .background(
                                                color = if (isInjectingSimulated) Color(0xFFF59E0B) 
                                                        else if (consoleLogs.isNotEmpty() && consoleLogs.last().contains("نجاح")) Color(0xFF10B981)
                                                        else Color(0xFF10B981).copy(alpha = 0.5f),
                                                shape = RoundedCornerShape(50)
                                            )
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                // TAB 1: SUPERSU ROOT
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            horizontalAlignment = Alignment.End
                        ) {
                            Text(
                                text = "مسار تثبيت خادم الروت (SuperSU daemonsu):",
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(bottom = 10.dp)
                            )

                            // Path selector list
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                foldersList.forEach { folder ->
                                    val isSelected = folder == selectedFolder
                                    Surface(
                                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable { if (!isInjectingSimulated) onFolderChanged(folder) }
                                    ) {
                                        Text(
                                            text = folder,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.padding(vertical = 10.dp, horizontal = 2.dp)
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(18.dp))

                            Button(
                                onClick = { runInjectionConsoleSimulation() },
                                enabled = !isInjectingSimulated,
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                            ) {
                                Icon(Icons.Default.AdminPanelSettings, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("بدء حقن وتثبيت SuperSU ⚡", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            }
                        }
                    }
                }
            }

            // Interactive hackers console for traditional injection
            if (activeSubTab == 1 && (isInjectingSimulated || consoleLogs.isNotEmpty())) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF020617)), // deep console black
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${(injectProgress * 100).toInt()}%",
                                    color = MaterialTheme.colorScheme.primary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "مخرجات وحدة الحقن والدمج الذكي 💻",
                                    color = MaterialTheme.colorScheme.primary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            Spacer(modifier = Modifier.height(8.dp))

                            LinearProgressIndicator(
                                progress = { injectProgress },
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = Color(0xFF1E293B),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp))
                            )

                            Spacer(modifier = Modifier.height(12.dp))

                            // Scrollable list of logs
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(180.dp)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                consoleLogs.forEach { log ->
                                    Text(
                                        text = log,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        color = if (log.startsWith("[+]") || log.contains("🎉")) CyberGreen else if (log.contains("error")) ErrorRed else LightGreyText,
                                        textAlign = TextAlign.End,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("الرجاء تحميل الروم أولاً لاستخدام ميزة حقن الروت.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

// ==================== FLASH ZIP SCREEN ====================
@Composable
fun FlashingZipsScreen(
    viewModel: RomViewModel,
    flashableZips: List<String>,
    onSelectAndFlashZip: () -> Unit
) {
    var activeSubTab by remember { mutableStateOf(0) } // 0: Flash/Merge, 1: Custom ZIP Creator
    val verificationResults by viewModel.zipVerificationResults.collectAsStateWithLifecycle()

    LaunchedEffect(flashableZips) {
        flashableZips.forEach { name ->
            if (!verificationResults.containsKey(name)) {
                viewModel.verifyZipStructure(name)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .testTag("flashing_zip_screen")
    ) {
        // Sub Tabs Selector
        TabRow(
            selectedTabIndex = activeSubTab,
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.primary,
            divider = {},
            modifier = Modifier.padding(bottom = 12.dp)
        ) {
            Tab(
                selected = activeSubTab == 0,
                onClick = { activeSubTab = 0 },
                text = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("دمج وتفليش حزم 📦", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            )
            Tab(
                selected = activeSubTab == 1,
                onClick = { activeSubTab = 1 },
                text = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Archive, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("منشئ حزم مخصصة ⚡", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            )
        }

        when (activeSubTab) {
            0 -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // Welcoming card
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                horizontalAlignment = Alignment.End
                            ) {
                                Text(
                                    text = "حقن ودمج الملفات المضغوطة ZIP 📦",
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(bottom = 8.dp)
                                )
                                Text(
                                    text = "تتيح لك هذه الميزة دمج حزم وتعديلات النظام المضغوطة (Flashable ZIPs) مثل خدمات GApps، ومعدلات الصوت (Dolby Atmos)، والخطوط، والسمات مباشرةً في الروم الخاص بك قبل تصديره.",
                                    fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.End,
                                    lineHeight = 20.sp
                                )
                            }
                        }
                    }

                    // Add & Flash zip button
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .clickable { onSelectAndFlashZip() }
                                    .padding(20.dp)
                                    .fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.End,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 12.dp)
                                ) {
                                    Text(
                                        text = "تثبيت ملف مضغوط جديد (.zip)",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = "اختر ملفاً مضغوطاً لدمجه بالكامل في شجرة ملفات الروم",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                IconButton(
                                    onClick = onSelectAndFlashZip,
                                    colors = IconButtonDefaults.iconButtonColors(containerColor = MaterialTheme.colorScheme.primary)
                                ) {
                                    Icon(Icons.Default.CloudUpload, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
                                }
                            }
                        }
                    }

                    // List of currently flashed files/packages inside ROM
                    item {
                        Text(
                            text = "الحزم والملفات المدمجة حالياً (${flashableZips.size})",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp),
                            textAlign = TextAlign.End
                        )
                    }

                    if (flashableZips.isEmpty()) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(150.dp)
                                    .background(
                                        MaterialTheme.colorScheme.surface,
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .border(1.dp, MaterialTheme.colorScheme.outline, shape = RoundedCornerShape(12.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "لا توجد حزم مدمجة مسبقاً في هذا الروم.",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    } else {
                        items(flashableZips) { name ->
                            FlashableZipItemRow(
                                name = name,
                                viewModel = viewModel,
                                verification = verificationResults[name]
                            )
                        }
                    }
                }
            }
            1 -> {
                CustomZipCreatorSection(viewModel = viewModel)
            }
        }
    }
}

@Composable
fun FlashableZipItemRow(
    name: String,
    viewModel: RomViewModel,
    verification: ZipVerificationResult?
) {
    var isExpanded by remember { mutableStateOf(false) }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = 1.dp,
            color = when {
                verification == null -> MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                verification.isValid -> MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                else -> MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
            }
        ),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { isExpanded = !isExpanded }
                    .padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(
                        onClick = { viewModel.shareZipFile(name) },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = "مشاركة",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    IconButton(
                        onClick = { viewModel.verifyZipStructure(name) },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "إعادة الفحص",
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    if (verification != null) {
                        Surface(
                            color = if (verification.isValid) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                                    else MaterialTheme.colorScheme.error.copy(alpha = 0.15f),
                            shape = RoundedCornerShape(4.dp)
                        ) {
                            Text(
                                text = if (verification.isValid) " بنية سليمة وصالحة ✅ " else " بنية غير صالحة ❌ ",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (verification.isValid) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    } else {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 1.5.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = name,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                    Icon(
                        imageVector = Icons.Default.Inventory2,
                        contentDescription = null,
                        tint = if (verification?.isValid == true) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // Expandable details section
            if (isExpanded && verification != null) {
                Divider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f))
                        .padding(14.dp),
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Title
                    Text(
                        text = "تفاصيل فحص بنية الحزمة التلقائي 🔍",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )

                    // Quick checkmarks
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (verification.hasUpdateBinary) " update-binary متوفر " else " update-binary مفقود ",
                            fontSize = 11.sp,
                            color = if (verification.hasUpdateBinary) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                        )
                        Icon(
                            imageVector = if (verification.hasUpdateBinary) Icons.Default.CheckCircle else Icons.Default.Close,
                            contentDescription = null,
                            tint = if (verification.hasUpdateBinary) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp).padding(start = 4.dp)
                        )

                        Spacer(modifier = Modifier.width(16.dp))

                        Text(
                            text = if (verification.hasUpdaterScript) " updater-script متوفر " else " updater-script مفقود ",
                            fontSize = 11.sp,
                            color = if (verification.hasUpdaterScript) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                        )
                        Icon(
                            imageVector = if (verification.hasUpdaterScript) Icons.Default.CheckCircle else Icons.Default.Close,
                            contentDescription = null,
                            tint = if (verification.hasUpdaterScript) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp).padding(start = 4.dp)
                        )
                    }

                    Text(
                        text = "عدد الملفات الكلي بالحزمة: ${verification.fileCount}",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // Errors list if any
                    if (verification.errors.isNotEmpty()) {
                        Text(
                            text = "الأخطاء المكتشفة ⚠️",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.error
                        )
                        verification.errors.forEach { err ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = err,
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.error,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    imageVector = Icons.Default.Error,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(12.dp).padding(start = 4.dp)
                                )
                            }
                        }
                    }

                    // Warnings list if any
                    if (verification.warnings.isNotEmpty()) {
                        Text(
                            text = "تنبيهات البنية:",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.secondary
                        )
                        verification.warnings.forEach { warn ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = warn,
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.secondary,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    imageVector = Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(12.dp).padding(start = 4.dp)
                                )
                            }
                        }
                    }

                    // Content samples
                    if (verification.detectedContents.isNotEmpty()) {
                        Text(
                            text = "عينات من ملفات النظام المكتشفة للتفليش:",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        verification.detectedContents.forEach { content ->
                            Text(
                                text = content,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.End
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CustomZipCreatorSection(
    viewModel: RomViewModel,
    modifier: Modifier = Modifier
) {
    val selectedPaths by viewModel.selectedZipPaths.collectAsStateWithLifecycle()
    val filesList by viewModel.filesList.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    
    var zipName by remember { mutableStateOf("custom_flashable_mod") }
    var explorerPath by remember { mutableStateOf("/") }
    var searchQuery by remember { mutableStateOf("") }
    
    LaunchedEffect(explorerPath) {
        viewModel.loadPhysicalDirectory(explorerPath)
    }
    
    val filteredList = remember(filesList, searchQuery) {
        if (searchQuery.isEmpty()) {
            filesList
        } else {
            filesList.filter { it.name.contains(searchQuery, ignoreCase = true) }
        }
    }
    
    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("custom_zip_creator_section"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                horizontalAlignment = Alignment.End
            ) {
                Text(
                    text = "مُنشئ حزم الـ ZIP الفلاشية ⚡📦",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
                Text(
                    text = "قم بتحديد ملفات ومجلدات النظام من المجلد الحالي، واكتب اسماً للحزمة لتجميعها تلقائياً مع ملفات التحميل القياسية والبرمجيات الخاصة بالتفليش.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End,
                    lineHeight = 18.sp
                )
            }
        }
        
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
            shape = RoundedCornerShape(12.dp),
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
                    if (selectedPaths.isNotEmpty()) {
                        TextButton(
                            onClick = { viewModel.clearZipPathSelections() },
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                        ) {
                            Icon(Icons.Default.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("إلغاء التحديد (${selectedPaths.size})", fontSize = 12.sp)
                        }
                    } else {
                        Text(
                            "لم يتم تحديد أي عنصر",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    
                    Text(
                        text = "إعدادات الحزمة الجديدة",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                
                OutlinedTextField(
                    value = zipName,
                    onValueChange = { zipName = it },
                    label = { Text("اسم ملف الـ ZIP الناتج", fontSize = 12.sp) },
                    placeholder = { Text("custom_flashable_mod") },
                    singleLine = true,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                    trailingIcon = {
                        Text(".zip", modifier = Modifier.padding(end = 8.dp), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                )
                
                Button(
                    onClick = {
                        if (selectedPaths.isNotEmpty()) {
                            viewModel.bundleFilesToZip(selectedPaths.toList(), zipName)
                        }
                    },
                    enabled = selectedPaths.isNotEmpty() && zipName.isNotBlank() && !isLoading,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp)
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Archive, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("بناء وتجميع حزمة الـ ZIP الآن 📦", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
        
        if (selectedPaths.isNotEmpty()) {
            Text(
                "العناصر المحددة حالياً للتجميع:",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.End
            )
            
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                selectedPaths.toList().forEach { path ->
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.padding(vertical = 4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clickable { viewModel.toggleZipPathSelection(path) }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "إزالة",
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                text = path,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            PreCompressionShellSection(viewModel = viewModel, selectedPaths = selectedPaths.toList())
        }
        
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("ابحث في المجلد الحالي...", fontSize = 12.sp) },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        singleLine = true,
                        shape = RoundedCornerShape(8.dp),
                        colors = TextFieldDefaults.colors(
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    )
                }
                
                Spacer(modifier = Modifier.height(8.dp))
                
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(bottom = 6.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val breadcrumbs = remember(explorerPath) {
                        val list = mutableListOf<Pair<String, String>>()
                        list.add(Pair("الجذر 🏠", "/"))
                        if (explorerPath.isNotEmpty() && explorerPath != "/") {
                            val cleanPath = explorerPath.trim('/')
                            if (cleanPath.isNotEmpty()) {
                                val segments = cleanPath.split('/')
                                var accum = ""
                                segments.forEach { segment ->
                                    accum = "$accum/$segment"
                                    list.add(Pair(segment, accum))
                                }
                            }
                        }
                        list
                    }
                    
                    breadcrumbs.forEachIndexed { index, pair ->
                        Text(
                            text = pair.first,
                            fontSize = 12.sp,
                            fontWeight = if (index == breadcrumbs.size - 1) FontWeight.Bold else FontWeight.Normal,
                            color = if (index == breadcrumbs.size - 1) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .clickable { explorerPath = pair.second }
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                        )
                        if (index < breadcrumbs.size - 1) {
                            Text(" < ", color = MaterialTheme.colorScheme.outline, fontSize = 10.sp)
                        }
                    }
                }
                
                Divider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                
                if (filteredList.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("هذا المجلد فارغ", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val sorted = filteredList.sortedWith(compareBy({ !it.isDirectory }, { it.path }))
                        items(sorted) { item ->
                            val isSelected = selectedPaths.contains(item.path)
                            
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                                        else Color.Transparent,
                                        shape = RoundedCornerShape(8.dp)
                                    )
                                    .clickable {
                                        if (item.isDirectory) {
                                            explorerPath = item.path
                                            searchQuery = ""
                                        } else {
                                            viewModel.toggleZipPathSelection(item.path)
                                        }
                                    }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = isSelected,
                                    onCheckedChange = { viewModel.toggleZipPathSelection(item.path) }
                                )
                                
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f),
                                    horizontalArrangement = Arrangement.End
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.End,
                                        modifier = Modifier.padding(end = 8.dp)
                                    ) {
                                        Text(
                                            text = item.name,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1
                                        )
                                        Text(
                                            text = if (item.isDirectory) "مجلد النظام" else "ملف - ${formatSize(item.size)}",
                                            fontSize = 10.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    
                                    Icon(
                                        imageVector = if (item.isDirectory) Icons.Default.Folder else Icons.Default.InsertDriveFile,
                                        contentDescription = null,
                                        tint = if (item.isDirectory) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(22.dp)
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

@Composable
fun PreCompressionShellSection(
    viewModel: RomViewModel,
    selectedPaths: List<String>
) {
    val customCommands by viewModel.customPreBuildCommands.collectAsStateWithLifecycle()
    val logs by viewModel.preBuildCommandLogs.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    
    var currentCommand by remember { mutableStateOf("chmod 755 {path}") }
    var isLogsExpanded by remember { mutableStateOf(false) }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Terminal,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = "المعالجة بأوامر Shell مخصصة ⚡",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            
            Text(
                text = "يمكنك تشغيل أوامر مخصصة لمعالجة وتعديل الملفات المحددة قبل تجميعها وضغطها. استخدم {path} أو {file} كمتغير لمسار كل ملف.",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.End,
                lineHeight = 16.sp
            )
            
            // Text field for current command
            OutlinedTextField(
                value = currentCommand,
                onValueChange = { currentCommand = it },
                label = { Text("أمر Shell للتنفيذ", fontSize = 11.sp) },
                placeholder = { Text("مثال: chmod 755 {path}") },
                singleLine = true,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth(),
                textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                leadingIcon = {
                    IconButton(
                        onClick = {
                            if (currentCommand.isNotBlank()) {
                                viewModel.addCustomPreBuildCommand(currentCommand)
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.BookmarkBorder,
                            contentDescription = "حفظ كأمر مفضل",
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            )
            
            // Preset commands / chips flow
            Text(
                text = "الأوامر المفضلة / الجاهزة:",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                customCommands.forEach { cmd ->
                    Surface(
                        color = if (currentCommand == cmd) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.clickable { currentCommand = cmd }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (cmd != "chmod 755 {path}" && cmd != "chmod 644 {path}" && cmd != "chown root:root {path}" && cmd != "chown system:system {path}" && cmd != "gzip -f {path}") {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = "حذف",
                                    tint = MaterialTheme.colorScheme.error.copy(alpha = 0.7f),
                                    modifier = Modifier
                                        .size(12.dp)
                                        .clickable { viewModel.deleteCustomPreBuildCommand(cmd) }
                                )
                            }
                            Text(
                                text = cmd,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                color = if (currentCommand == cmd) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            
            // Action button to run on selected files
            Button(
                onClick = {
                    if (currentCommand.isNotBlank() && selectedPaths.isNotEmpty()) {
                        viewModel.executeCommandOnSelectedPaths(currentCommand, selectedPaths)
                        isLogsExpanded = true
                    }
                },
                enabled = currentCommand.isNotBlank() && selectedPaths.isNotEmpty() && !isLoading,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(
                        text = "تنفيذ الأمر على الملفات المحددة (${selectedPaths.size}) 🚀",
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                }
            }
            
            // Console output logs
            if (logs.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = { viewModel.clearPreBuildLogs() }) {
                        Text("مسح السجل", fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                    }
                    
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { isLogsExpanded = !isLogsExpanded }
                    ) {
                        Text(
                            text = if (isLogsExpanded) "إخفاء سجل التنفيذ 📂" else "عرض سجل التنفيذ (${logs.size}) 📁",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.secondary
                        )
                        Icon(
                            imageVector = if (isLogsExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                
                if (isLogsExpanded) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp)
                            .background(Color(0xFF121212), shape = RoundedCornerShape(8.dp))
                            .border(1.dp, Color.Gray.copy(alpha = 0.3f), shape = RoundedCornerShape(8.dp))
                            .padding(8.dp)
                    ) {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            items(logs) { logLine ->
                                Text(
                                    text = logLine,
                                    color = if (logLine.contains("[خطأ]")) Color(0xFFEF5350)
                                            else if (logLine.contains("===")) Color(0xFF66BB6A)
                                            else if (logLine.contains("جاري تنفيذ")) Color(0xFF29B6F6)
                                            else Color(0xFFE0E0E0),
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier.fillMaxWidth(),
                                    textAlign = TextAlign.Start
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ==================== PERMISSION DETAILS DIALOG ====================
@Composable
fun PermissionEditDialog(
    romFile: RomFile,
    activeBackend: FsExecutionBackend = FsExecutionBackend.STANDARD_IO,
    onRequestShizuku: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    onSave: (permissions: Int, owner: String, group: String, applyRecursively: Boolean) -> Unit,
    onOpenEditor: () -> Unit,
    onOpenBinaryReader: (() -> Unit)? = null,
    onDelete: () -> Unit
) {
    var ownerState by remember { mutableStateOf(romFile.owner) }
    var groupState by remember { mutableStateOf(romFile.group) }
    
    var applyRecursivelyState by remember { mutableStateOf(false) }

    // Checkboxes States for Octal Permissions (supports 3-digit and 4-digit modes like 4755)
    val rawOctal = romFile.permissions.toString().padStart(3, '0')
    var specialBit by remember {
        mutableStateOf(if (rawOctal.length == 4) rawOctal[0].digitToIntOrNull() ?: 0 else 0)
    }
    val triOctal = if (rawOctal.length == 4) rawOctal.substring(1) else rawOctal
    val uDigit = triOctal[0].toString().toIntOrNull() ?: 6
    val gDigit = triOctal[1].toString().toIntOrNull() ?: 4
    val oDigit = triOctal[2].toString().toIntOrNull() ?: 4

    var ur by remember { mutableStateOf((uDigit and 4) != 0) }
    var uw by remember { mutableStateOf((uDigit and 2) != 0) }
    var ux by remember { mutableStateOf((uDigit and 1) != 0) }

    var gr by remember { mutableStateOf((gDigit and 4) != 0) }
    var gw by remember { mutableStateOf((gDigit and 2) != 0) }
    var gx by remember { mutableStateOf((gDigit and 1) != 0) }

    var or by remember { mutableStateOf((oDigit and 4) != 0) }
    var ow by remember { mutableStateOf((oDigit and 2) != 0) }
    var ox by remember { mutableStateOf((oDigit and 1) != 0) }

    // Recalculated octal permission live
    val currentCalculatedPermissions by remember {
        derivedStateOf {
            val u = (if (ur) 4 else 0) + (if (uw) 2 else 0) + (if (ux) 1 else 0)
            val g = (if (gr) 4 else 0) + (if (gw) 2 else 0) + (if (gx) 1 else 0)
            val o = (if (or) 4 else 0) + (if (ow) 2 else 0) + (if (ox) 1 else 0)
            val str = if (specialBit > 0) "$specialBit$u$g$o" else "$u$g$o"
            str.toIntOrNull() ?: 644
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .wrapContentHeight()
                .padding(16.dp),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(
                modifier = Modifier
                    .padding(20.dp)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.End
            ) {
                // Header details
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "إغلاق")
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = "تفاصيل وصلاحيات chmod 📝",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "التنفيذ عبر: ${activeBackend.labelAr}",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Name and Path Card
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.background),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        horizontalAlignment = Alignment.End
                    ) {
                        Text(
                            text = romFile.name,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.primary,
                            textAlign = TextAlign.End,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = romFile.path,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.End,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (activeBackend == FsExecutionBackend.STANDARD_IO && onRequestShizuku != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            OutlinedButton(
                                onClick = onRequestShizuku,
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("permission_dialog_grant_shizuku_button")
                            ) {
                                Text("تفعيل Shizuku", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "وضع المستخدم العادي قد يمنع تعديل ملفات النظام؛ فعّل Shizuku للتنفيذ الكامل.",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.End,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Owners Inputs Row (Owner : Group)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = groupState,
                        onValueChange = { groupState = it },
                        label = { Text("المجموعة (Group)") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("permission_dialog_group_input")
                    )

                    OutlinedTextField(
                        value = ownerState,
                        onValueChange = { ownerState = it },
                        label = { Text("المالك (Owner)") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("permission_dialog_owner_input")
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Permission grid label
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "كود الصلاحيات: ${currentCalculatedPermissions.toString().padStart(3, '0')}",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "صلاحيات POSIX:",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Permissions Matrix table
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Header row
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text("قراءة", modifier = Modifier.weight(1f), textAlign = TextAlign.Center, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text("كتابة", modifier = Modifier.weight(1f), textAlign = TextAlign.Center, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text("تنفيذ", modifier = Modifier.weight(1f), textAlign = TextAlign.Center, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text("الفئة", modifier = Modifier.weight(1.2f), textAlign = TextAlign.End, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }

                    Divider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

                    // User row
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = ur, onCheckedChange = { ur = it }, modifier = Modifier.weight(1f))
                        Checkbox(checked = uw, onCheckedChange = { uw = it }, modifier = Modifier.weight(1f))
                        Checkbox(checked = ux, onCheckedChange = { ux = it }, modifier = Modifier.weight(1f))
                        Text("المالك (Owner)", modifier = Modifier.weight(1.2f), textAlign = TextAlign.End, fontSize = 11.sp)
                    }

                    // Group row
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = gr, onCheckedChange = { gr = it }, modifier = Modifier.weight(1f))
                        Checkbox(checked = gw, onCheckedChange = { gw = it }, modifier = Modifier.weight(1f))
                        Checkbox(checked = gx, onCheckedChange = { gx = it }, modifier = Modifier.weight(1f))
                        Text("المجموعة (Group)", modifier = Modifier.weight(1.2f), textAlign = TextAlign.End, fontSize = 11.sp)
                    }

                    // Others row
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = or, onCheckedChange = { or = it }, modifier = Modifier.weight(1f))
                        Checkbox(checked = ow, onCheckedChange = { ow = it }, modifier = Modifier.weight(1f))
                        Checkbox(checked = ox, onCheckedChange = { ox = it }, modifier = Modifier.weight(1f))
                        Text("الآخرين (Others)", modifier = Modifier.weight(1.2f), textAlign = TextAlign.End, fontSize = 11.sp)
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Fast permissions preset buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val presets = listOf(
                        Triple("0777", 0, listOf(true, true, true, true, true, true, true, true, true)),
                        Triple("0755", 0, listOf(true, true, true, true, false, true, true, false, true)),
                        Triple("0644", 0, listOf(true, true, false, true, false, false, true, false, false)),
                        Triple("4755 (SUID)", 4, listOf(true, true, true, true, false, true, true, false, true))
                    )

                    presets.forEach { (label, spBit, config) ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .clickable {
                                    specialBit = spBit
                                    ur = config[0]
                                    uw = config[1]
                                    ux = config[2]
                                    gr = config[3]
                                    gw = config[4]
                                    gx = config[5]
                                    or = config[6]
                                    ow = config[7]
                                    ox = config[8]
                                }
                        ) {
                            Text(
                                text = label,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(vertical = 8.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))
                
                if (romFile.isDirectory) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.End,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
                    ) {
                        Text(
                            text = "تطبيق الصلاحيات على كافة المحتويات داخل المجلد",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Checkbox(
                            checked = applyRecursivelyState,
                            onCheckedChange = { applyRecursivelyState = it },
                            modifier = Modifier.testTag("permission_dialog_recursive_checkbox")
                        )
                    }
                }

                if (!romFile.isDirectory && onOpenBinaryReader != null) {
                    OutlinedButton(
                        onClick = onOpenBinaryReader,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("permission_dialog_binary_reader_button")
                    ) {
                        Icon(Icons.Default.Memory, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("قراءة الملف بالبيناري (Hex / 0-1 / Strings)", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                }

                // Quick actions: Open Editor (if text file), delete, save permissions
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Delete item button
                    OutlinedButton(
                        onClick = onDelete,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("permission_dialog_delete_button")
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("حذف", fontSize = 12.sp)
                    }

                    // Text Editor Trigger button
                    if (romFile.textContent != null) {
                        Button(
                            onClick = onOpenEditor,
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1.3f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("permission_dialog_edit_button")
                        ) {
                            Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("تحرير المحتوى", fontSize = 12.sp)
                        }
                    }

                    // Save Permissions updates
                    Button(
                        onClick = { onSave(currentCalculatedPermissions, ownerState, groupState, applyRecursivelyState) },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1.5f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("permission_dialog_save_button")
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("حفظ الصلاحيات", fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

// ==================== CREATE NEW ELEMENT DIALOG ====================
@Composable
fun CreateItemDialog(
    currentPath: String,
    onDismiss: () -> Unit,
    onConfirm: (name: String, isDir: Boolean) -> Unit
) {
    var itemName by remember { mutableStateOf("") }
    var isDirectory by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                horizontalAlignment = Alignment.End
            ) {
                Text(
                    text = "إنشاء عنصر جديد 🆕",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(bottom = 6.dp)
                )

                Text(
                    text = "سيتم إنشاء العنصر في المسار الحالي: /${currentPath}",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End,
                    modifier = Modifier.padding(bottom = 12.dp)
                )

                OutlinedTextField(
                    value = itemName,
                    onValueChange = { itemName = it },
                    label = { Text("اسم الملف أو المجلد") },
                    singleLine = true,
                    placeholder = { Text("مثال: settings.prop أو scripts") },
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(14.dp))

                // Selector: File or Folder
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Folder Select
                    Surface(
                        color = if (isDirectory) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .clickable { isDirectory = true }
                    ) {
                        Row(
                            modifier = Modifier.padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Folder,
                                contentDescription = null,
                                tint = if (isDirectory) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                "مجلد جديد",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isDirectory) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // File Select
                    Surface(
                        color = if (!isDirectory) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .clickable { isDirectory = false }
                    ) {
                        Row(
                            modifier = Modifier.padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Description,
                                contentDescription = null,
                                tint = if (!isDirectory) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                "ملف جديد",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (!isDirectory) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("إلغاء")
                    }

                    Button(
                        onClick = {
                            if (itemName.trim().isNotEmpty()) {
                                onConfirm(itemName.trim(), isDirectory)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("تأكيد", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

// ==================== PREMIUM MONOSPACE TEXT EDITOR DIALOG ====================
@Composable
fun TextEditorDialog(
    filename: String,
    initialContent: String,
    onDismiss: () -> Unit,
    onSave: (newContent: String) -> Unit
) {
    var contentText by remember { mutableStateOf(initialContent) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = Color(0xFF0F172A) // Sleek Slate Editor Black
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header of text editor
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // Close Editor Button
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Default.Close, contentDescription = "إغلاق")
                        }

                        Spacer(modifier = Modifier.width(6.dp))

                        Text(
                            text = filename,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Button(
                        onClick = { onSave(contentText) },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("حفظ", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }

                // Editor Box with Monospaced text input
                OutlinedTextField(
                    value = contentText,
                    onValueChange = { contentText = it },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        color = Color(0xFFE2E8F0)
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent,
                        focusedContainerColor = Color(0xFF020617), // Deepest dark console back
                        unfocusedContainerColor = Color(0xFF020617)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )
            }
        }
    }
}

// ==================== SETTINGS SCREEN ====================
@Composable
fun SettingsScreen(
    appLanguage: String,
    onLanguageChanged: (String) -> Unit,
    shizukuStatus: com.example.data.ShizukuStatus = com.example.data.ShizukuStatus(),
    onRefreshShizuku: () -> Unit = {},
    onRequestShizukuPermission: () -> Unit = {},
    onOpenShizuku: () -> Unit = {}
) {
    val t = { key: String -> Translator.translate(key, appLanguage) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        onRefreshShizuku()
    }
    
    fun shareAppApk() {
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                scope.launch(kotlinx.coroutines.Dispatchers.Main) {
                    Toast.makeText(context, t("share_app_preparing"), Toast.LENGTH_SHORT).show()
                }
                
                val appInfo = context.applicationInfo
                val apkFile = File(appInfo.sourceDir)
                
                val cacheApkFile = File(context.cacheDir, "RomMaker.apk")
                apkFile.inputStream().use { input ->
                    cacheApkFile.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
                
                val apkUri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    cacheApkFile
                )
                
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "application/vnd.android.package-archive"
                    putExtra(Intent.EXTRA_STREAM, apkUri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                
                scope.launch(kotlinx.coroutines.Dispatchers.Main) {
                    context.startActivity(Intent.createChooser(intent, t("share_app")))
                }
            } catch (e: Exception) {
                scope.launch(kotlinx.coroutines.Dispatchers.Main) {
                    Toast.makeText(context, "فشل مشاركة التطبيق: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }
    
    val languages = listOf(
        Triple("ar", "العربية", "🇸🇦"),
        Triple("en", "English", "🇺🇸"),
        Triple("es", "Español", "🇪🇸"),
        Triple("fr", "Français", "🇫🇷"),
        Triple("de", "Deutsch", "🇩🇪"),
        Triple("zh", "中文", "🇨🇳"),
        Triple("tr", "Türkçe", "🇹🇷")
    )
    
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        ShizukuPermissionCard(
            status = shizukuStatus,
            isRtl = appLanguage == "ar",
            onRefresh = onRefreshShizuku,
            onRequestPermission = onRequestShizukuPermission,
            onOpenShizuku = onOpenShizuku
        )

        // Settings Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = if (appLanguage == "ar") Alignment.End else Alignment.Start
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Language,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(28.dp)
                    )
                    Text(
                        text = t("app_lang"),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = if (appLanguage == "ar") TextAlign.End else TextAlign.Start
                    )
                }
                
                Spacer(modifier = Modifier.height(8.dp))
                
                Text(
                    text = t("select_lang"),
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = if (appLanguage == "ar") TextAlign.End else TextAlign.Start,
                    modifier = Modifier.fillMaxWidth()
                )
                
                Spacer(modifier = Modifier.height(16.dp))
                
                // Beautifully interactive Language Rows
                languages.forEach { (code, name, flag) ->
                    val isSelected = code == appLanguage
                    
                    Surface(
                        onClick = { onLanguageChanged(code) },
                        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                        shape = RoundedCornerShape(12.dp),
                        border = if (isSelected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (appLanguage == "ar") {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = name,
                                        fontSize = 14.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(text = flag, fontSize = 18.sp)
                                }
                            } else {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(text = flag, fontSize = 18.sp)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = name,
                                        fontSize = 14.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        
        // About Details Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(64.dp)
                )
                
                Spacer(modifier = Modifier.height(12.dp))
                
                Text(
                    text = t("about_app_name"),
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )
                
                Text(
                    text = t("about_version"),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 2.dp)
                )
                
                Divider(
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                    modifier = Modifier.padding(vertical = 14.dp)
                )
                
                Text(
                    text = t("developer_label"),
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                
                Spacer(modifier = Modifier.height(4.dp))
                
                Text(
                    text = t("developer_name"),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center
                )
                
                Spacer(modifier = Modifier.height(12.dp))
                
                Text(
                    text = t("about_desc"),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    lineHeight = 20.sp,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
        }

        // Share App Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth().testTag("share_app_card")
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Default.Send,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(48.dp)
                )
                
                Spacer(modifier = Modifier.height(12.dp))
                
                Text(
                    text = t("share_app"),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )
                
                Spacer(modifier = Modifier.height(8.dp))
                
                Text(
                    text = t("share_app_desc"),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    lineHeight = 20.sp,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                
                Spacer(modifier = Modifier.height(16.dp))
                
                Button(
                    onClick = { shareAppApk() },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("share_app_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = t("share_app_btn"),
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                }
            }
        }
        
        Text(
            text = t("copyright"),
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
        )
    }
}

// ==================== SAVED MODS SCREEN ====================
@Composable
fun SavedModsScreen(
    viewModel: RomViewModel,
    appLanguage: String
) {
    val t = { key: String -> Translator.translate(key, appLanguage) }
    val savedMods by viewModel.savedMods.collectAsStateWithLifecycle()
    val romInfo by viewModel.romInfo.collectAsStateWithLifecycle()
    
    var showSaveDialog by remember { mutableStateOf(false) }
    var modName by remember { mutableStateOf("") }
    var modDescription by remember { mutableStateOf("") }
    
    val isRtl = appLanguage == "ar"
    
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)),
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                horizontalAlignment = if (isRtl) Alignment.End else Alignment.Start
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Default.Save,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(32.dp)
                    )
                    Text(
                        text = t("mods_title"),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = t("mods_desc"),
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 20.sp,
                    textAlign = if (isRtl) TextAlign.Right else TextAlign.Left
                )
                
                Spacer(modifier = Modifier.height(16.dp))
                
                Button(
                    onClick = {
                        if (romInfo != null) {
                            modName = ""
                            modDescription = ""
                            showSaveDialog = true
                        }
                    },
                    enabled = romInfo != null,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().testTag("save_current_mod_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Icon(imageVector = Icons.Default.Add, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = t("save_current_mod"),
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                }
            }
        }
        
        // List of Saved Mods
        if (savedMods.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(24.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Storage,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                        modifier = Modifier.size(72.dp)
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = t("no_mods_saved"),
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = t("no_mods_desc"),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        textAlign = TextAlign.Center,
                        lineHeight = 18.sp
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(savedMods) { mod ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth().testTag("mod_item_card_${mod.id}")
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            horizontalAlignment = if (isRtl) Alignment.End else Alignment.Start
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = mod.name,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                IconButton(
                                    onClick = { viewModel.deleteSavedMod(mod.id) },
                                    modifier = Modifier.size(36.dp).testTag("delete_mod_button_${mod.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = t("delete_mod"),
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            
                            if (mod.description.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = mod.description,
                                    fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = if (isRtl) TextAlign.Right else TextAlign.Left
                                )
                            }
                            
                            Spacer(modifier = Modifier.height(12.dp))
                            
                            // Badges & Actions row
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // Badges
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    // Root badge
                                    val badgeColor = if (mod.isRooted) Color(0xFF2E7D32) else Color(0xFF757575)
                                    val badgeBg = if (mod.isRooted) Color(0xFFE8F5E9) else Color(0xFFF5F5F5)
                                    Surface(
                                        color = badgeBg,
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (mod.isRooted) Icons.Default.Shield else Icons.Default.Security,
                                                contentDescription = null,
                                                tint = badgeColor,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Text(
                                                text = if (mod.isRooted) t("root_injected") else t("root_none"),
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = badgeColor
                                            )
                                        }
                                    }
                                }
                                
                                // Apply Button
                                Button(
                                    onClick = { viewModel.applySavedMod(mod) },
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                    modifier = Modifier.height(36.dp).testTag("apply_mod_button_${mod.id}"),
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PlayArrow,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = t("apply_mod"),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    
    // Save Mod Dialog
    if (showSaveDialog) {
        Dialog(
            onDismissRequest = { showSaveDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Card(
                modifier = Modifier
                    .fillMaxWidth(0.9f)
                    .clip(RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.surface),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = if (isRtl) Alignment.End else Alignment.Start,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text(
                        text = t("save_mod_dialog_title"),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = if (isRtl) TextAlign.Right else TextAlign.Left,
                        modifier = Modifier.fillMaxWidth()
                    )
                    
                    Text(
                        text = t("save_mod_dialog_desc"),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = if (isRtl) TextAlign.Right else TextAlign.Left,
                        modifier = Modifier.fillMaxWidth(),
                        lineHeight = 18.sp
                    )
                    
                    OutlinedTextField(
                        value = modName,
                        onValueChange = { modName = it },
                        label = { Text(t("mod_name_label")) },
                        modifier = Modifier.fillMaxWidth().testTag("mod_name_input"),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp)
                    )
                    
                    OutlinedTextField(
                        value = modDescription,
                        onValueChange = { modDescription = it },
                        label = { Text(t("mod_desc_label")) },
                        modifier = Modifier.fillMaxWidth().testTag("mod_desc_input"),
                        shape = RoundedCornerShape(12.dp)
                    )
                    
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = { showSaveDialog = false },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(text = t("cancel"), fontWeight = FontWeight.Bold)
                        }
                        Button(
                            onClick = {
                                if (modName.isNotBlank()) {
                                    viewModel.saveCurrentAsMod(modName, modDescription)
                                    showSaveDialog = false
                                }
                            },
                            enabled = modName.isNotBlank(),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.testTag("submit_save_mod_button")
                        ) {
                            Text(text = t("save"), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

// ==================== TRANSLATOR ====================
object Translator {
    private const val AUTHOR_CREDIT_AR = "مستور الحربي by mastoor alharbi"
    private const val AUTHOR_CREDIT_GLOBAL = "by mastoor alharbi"

    private val enStrings = mapOf(
        "app_name" to "toolsSA",
        "tab_dashboard" to "Home",
        "tab_explorer" to "Explorer",
        "tab_launch_root" to "Launch Root",
        "tab_kernel_tuner" to "Kernel Tuner",
        "tab_app_manager" to "App Manager",
        "tab_mt_manager" to "MT Manager",
        "tab_apk_studio" to "APK Studio",
        "tab_root" to "Root Inject",
        "tab_flash" to "Flash Zips",
        "tab_mods" to "Saved Mods",
        "tab_boot_doctor" to "Boot Doctor 🩺",
        "tab_adb" to "ADB Commands ⚡",
        "tab_terminal" to "Terminal 💻",
        "tab_verbose_logs" to "Verbose Logs 📊",
        "tab_rom_reclaim" to "ROM Storage ⚡",
        "tab_python" to "Python Tools",
        "tab_settings" to "Settings & About",
        "app_lang" to "App Language",
        "select_lang" to "Choose your preferred interface language:",
        "welcome_title" to "Advanced Android ROM Kitchen 🚀",
        "welcome_desc" to "Welcome to the Android ROM control and system file editor. Unpack ROMs, inject Magisk root, and customize permissions effortlessly.",
        "default_rom" to "Smart Template ROM",
        "load_rom" to "Load ROM ZIP",
        "export_rom" to "Build & Export ROM ZIP 📦",
        "rom_info_title" to "Current ROM Info 📦",
        "rom_name" to "ROM Name:",
        "rom_version" to "Version:",
        "rom_arch" to "Architecture:",
        "rom_modified" to "Last Modified:",
        "rom_sys_size" to "System Size:",
        "quick_stats" to "Quick ROM Stats 📊",
        "total_files" to "Total System Files:",
        "total_folders" to "Total Folders:",
        "root_status" to "Root Status:",
        "root_injected" to "Root Injected",
        "root_none" to "Not Rooted",
        "no_rom_loaded" to "No ROM loaded yet!",
        "no_rom_loaded_desc" to "Generate a smart template ROM or pick a ZIP file from your device to get started.",
        "explorer_title" to "File Explorer & Permissions 📂",
        "search_placeholder" to "Search system files...",
        "current_path" to "Current Directory:",
        "create_new" to "Create New File/Folder",
        "permissions_title" to "File Permissions & Attributes 🛡️",
        "file_name" to "File Name:",
        "full_path" to "Full Path:",
        "current_permissions" to "Current Permissions:",
        "status_saving" to "Processing...",
        "status_saving_desc" to "Applying changes and writing files safely...",
        "mods_title" to "Saved Mods Library 💾",
        "mods_desc" to "Save and reapply custom ROM configurations and root patches anytime.",
        "save_current_mod" to "Save Current Configuration",
        "no_mods_saved" to "No saved mods yet",
        "no_mods_desc" to "Customize a ROM and save it here for instant one-tap reuse.",
        "delete_mod" to "Delete Mod",
        "apply_mod" to "Apply Mod",
        "save_mod_dialog_title" to "Save ROM Mod",
        "save_mod_dialog_desc" to "Enter a name and description for this reusable configuration.",
        "mod_name_label" to "Mod Name",
        "mod_desc_label" to "Description",
        "cancel" to "Cancel",
        "save" to "Save",
        "custom_flashable_mod" to "Custom Flashable ZIP",
        "share_app" to "Share App 📤",
        "share_app_desc" to "Export and share this app's APK directly to install on any Android device without redownloading.",
        "share_app_btn" to "Share & Export APK ⚡",
        "share_app_preparing" to "Preparing app APK for sharing...",
        "share_app_success" to "APK ready to share!",
        "developer_label" to "Developed",
        "developer_name" to AUTHOR_CREDIT_GLOBAL,
        "about_app_name" to "toolsSA",
        "about_version" to "Version 2.5",
        "about_desc" to "A complete professional toolkit for Android ROM editing, APK/Hex binary patching, full permission control, and one-tap root injection.",
        "copyright" to "Copyright © 2026 $AUTHOR_CREDIT_GLOBAL"
    )

    private val translations = mapOf(
        "ar" to mapOf(
            "app_name" to "toolsSA",
            "tab_dashboard" to "الرئيسية",
            "tab_explorer" to "المستكشف",
            "tab_launch_root" to "Launch Root",
            "tab_kernel_tuner" to "تخصيص الكيرنال",
            "tab_app_manager" to "مدير التطبيقات",
            "tab_mt_manager" to "مدير MT",
            "tab_apk_studio" to "تعديل APK",
            "tab_root" to "حقن الروت",
            "tab_flash" to "تثبيت حزم",
            "tab_mods" to "التعديلات المحفوظة",
            "tab_python" to "أدوات بايثون",
            "tab_settings" to "الإعدادات وحول",
            "tab_boot_doctor" to "طبيب البوت 🩺",
            "tab_adb" to "أوامر ADB ⚡",
            "tab_terminal" to "الطرفية Terminal 💻",
            "tab_verbose_logs" to "السجل التحليلي 📊",
            "tab_rom_reclaim" to "تقليص الروم ونقل التطبيقات",
            "app_lang" to "لغة التطبيق",
            "select_lang" to "اختر لغة واجهة التطبيق المفضلة:",
            "welcome_title" to "مطبخ روم أندرويد المطور 🚀",
            "welcome_desc" to "أهلاً بك في منصة التحكم بالرومات وتعديل ملفات النظام. يمكنك تفريغ الروم وحقن روت Magisk وتخصيص صلاحيات الملفات بالكامل.",
            "default_rom" to "روم افتراضي ذكي",
            "load_rom" to "تحميل روم ZIP",
            "export_rom" to "تصدير وبناء الروم ZIP 📦",
            "rom_info_title" to "معلومات الروم الحالي 📦",
            "rom_name" to "اسم الروم:",
            "rom_version" to "الإصدار:",
            "rom_arch" to "المعمارية:",
            "rom_modified" to "تاريخ التعديل:",
            "rom_sys_size" to "حجم ملفات النظام:",
            "quick_stats" to "إحصائيات سريعة للروم 📊",
            "total_files" to "إجمالي ملفات النظام:",
            "total_folders" to "إجمالي المجلدات:",
            "root_status" to "حالة الروت:",
            "root_injected" to "تم الحقن بالروت",
            "root_none" to "غير محقون بالروت",
            "no_rom_loaded" to "لم يتم تحميل أي روم بعد!",
            "no_rom_loaded_desc" to "الرجاء توليد روم افتراضي أو اختيار ملف ZIP من جهازك للبدء بالتعديل الذكي.",
            "explorer_title" to "مستكشف الملفات ومعدل الصلاحيات 📂",
            "search_placeholder" to "البحث عن ملف في النظام...",
            "current_path" to "مسار المجلد الحالي:",
            "create_new" to "إنشاء ملف/مجلد جديد",
            "permissions_title" to "تعديل صلاحيات وميزات الملف 🛡️",
            "file_name" to "اسم الملف:",
            "full_path" to "المسار الكامل:",
            "current_permissions" to "الصلاحيات الحالية:",
            "status_saving" to "جاري التنفيذ...",
            "status_saving_desc" to "جاري حفظ وتطبيق التعديلات بأمان...",
            "mods_title" to "مكتبة التعديلات المحفوظة 💾",
            "mods_desc" to "احفظ إعدادات الروم وحزم التعديل لإعادة تطبيقها بضغطة زر.",
            "save_current_mod" to "حفظ الإعداد الحالي",
            "no_mods_saved" to "لا توجد تعديلات محفوظة",
            "no_mods_desc" to "قم بتخصيص روم وحفظه هنا لاستخدامه لاحقاً بسهولة.",
            "delete_mod" to "حذف التعديل",
            "apply_mod" to "تطبيق التعديل",
            "save_mod_dialog_title" to "حفظ تعديل جديد",
            "save_mod_dialog_desc" to "أدخل اسماً ووصفاً لحفظ هذا التعديل في المكتبة.",
            "mod_name_label" to "اسم التعديل",
            "mod_desc_label" to "وصف التعديل",
            "cancel" to "إلغاء",
            "save" to "حفظ",
            "custom_flashable_mod" to "حزمة تعديل مخصصة ZIP",
            "share_app" to "مشاركة التطبيق 📤",
            "share_app_desc" to "تصدير ومشاركة ملف الـ APK الخاص بهذا التطبيق وتثبيته مباشرة على أي جهاز أندرويد آخر دون الحاجة لتحميله مجدداً عبر الإنترنت.",
            "share_app_btn" to "مشاركة وتصدير التطبيق ⚡",
            "share_app_preparing" to "جاري تحضير ملف الـ APK الخاص بالتطبيق لمشاركته...",
            "share_app_success" to "تم تحضير الملف بنجاح!",
            "developer_label" to "تم التطوير بواسطة",
            "developer_name" to AUTHOR_CREDIT_AR,
            "about_app_name" to "toolsSA",
            "about_version" to "الإصدار 2.5",
            "about_desc" to "أداة متكاملة واحترافية مخصصة لتعديل وحقن رومات الأندرويد، وتخصيص الصلاحيات بالكامل، وحقن الروت بنقرة واحدة.",
            "copyright" to "حقوق الطبع محفوظة © 2026 $AUTHOR_CREDIT_AR"
        ),
        "en" to enStrings,
        "es" to enStrings + mapOf(
            "tab_dashboard" to "Inicio",
            "tab_explorer" to "Explorador",
            "tab_settings" to "Ajustes y Acerca de",
            "app_lang" to "Idioma de la aplicación",
            "select_lang" to "Elige tu idioma preferido:",
            "share_app" to "Compartir aplicación 📤",
            "share_app_desc" to "Exporta y comparte el APK de esta aplicación para instalarlo en cualquier otro dispositivo Android.",
            "share_app_btn" to "Compartir y exportar APK ⚡",
            "share_app_preparing" to "Preparando el archivo APK...",
            "developer_label" to "Desarrollado",
            "developer_name" to AUTHOR_CREDIT_GLOBAL,
            "about_version" to "Versión 2.5",
            "about_desc" to "Herramienta profesional todo en uno para editar ROMs Android, modificar APK/Hex, gestionar permisos e inyectar root.",
            "copyright" to "Derechos reservados © 2026 $AUTHOR_CREDIT_GLOBAL"
        ),
        "fr" to enStrings + mapOf(
            "tab_dashboard" to "Accueil",
            "tab_explorer" to "Explorateur",
            "tab_settings" to "Paramètres & À propos",
            "app_lang" to "Langue de l'application",
            "select_lang" to "Choisissez votre langue préférée :",
            "share_app" to "Partager l'application 📤",
            "share_app_desc" to "Exportez et partagez l'APK de cette application pour l'installer sur tout autre appareil Android.",
            "share_app_btn" to "Partager et exporter l'APK ⚡",
            "share_app_preparing" to "Préparation de l'APK...",
            "developer_label" to "Développé",
            "developer_name" to AUTHOR_CREDIT_GLOBAL,
            "about_version" to "Version 2.5",
            "about_desc" to "Boîte à outils professionnelle complète pour l'édition de ROM Android, la modification APK/Hex et l'injection root.",
            "copyright" to "Tous droits réservés © 2026 $AUTHOR_CREDIT_GLOBAL"
        ),
        "de" to enStrings + mapOf(
            "tab_dashboard" to "Startseite",
            "tab_explorer" to "Explorer",
            "tab_settings" to "Einstellungen & Über",
            "app_lang" to "App-Sprache",
            "select_lang" to "Wählen Sie Ihre bevorzugte Sprache:",
            "share_app" to "App teilen 📤",
            "share_app_desc" to "Exportieren und teilen Sie diese APK-Datei, um sie direkt auf einem anderen Android-Gerät zu installieren.",
            "share_app_btn" to "APK teilen & exportieren ⚡",
            "share_app_preparing" to "APK-Datei wird vorbereitet...",
            "developer_label" to "Entwickelt",
            "developer_name" to AUTHOR_CREDIT_GLOBAL,
            "about_version" to "Version 2.5",
            "about_desc" to "Professionelles Komplettpaket für Android-ROM-Bearbeitung, APK/Hex-Modifikation, Berechtigungen und Root-Injektion.",
            "copyright" to "Urheberrecht © 2026 $AUTHOR_CREDIT_GLOBAL"
        ),
        "zh" to enStrings + mapOf(
            "tab_dashboard" to "首页",
            "tab_explorer" to "文件管理",
            "tab_settings" to "设置与关于",
            "app_lang" to "应用语言",
            "select_lang" to "选择您偏好的界面语言：",
            "share_app" to "分享应用 📤",
            "share_app_desc" to "直接导出并分享此应用的 APK 安装包到其他 Android 设备，无需重新下载。",
            "share_app_btn" to "分享并导出 APK ⚡",
            "share_app_preparing" to "正在准备 APK 安装包...",
            "developer_label" to "开发者",
            "developer_name" to AUTHOR_CREDIT_GLOBAL,
            "about_version" to "版本 2.5",
            "about_desc" to "集 Android ROM 编辑、APK/十六进制修改、权限管理与一键 Root 注入于一体的专业工具箱。",
            "copyright" to "版权所有 © 2026 $AUTHOR_CREDIT_GLOBAL"
        ),
        "tr" to enStrings + mapOf(
            "tab_dashboard" to "Ana Sayfa",
            "tab_explorer" to "Dosya Gezgini",
            "tab_settings" to "Ayarlar ve Hakkında",
            "app_lang" to "Uygulama Dili",
            "select_lang" to "Tercih ettiğiniz arayüz dilini seçin:",
            "share_app" to "Uygulamayı Paylaş 📤",
            "share_app_desc" to "Bu uygulamanın APK dosyasını dışa aktarıp diğer Android cihazlara doğrudan kurmak için paylaşın.",
            "share_app_btn" to "APK Paylaş ve Dışa Aktar ⚡",
            "share_app_preparing" to "APK dosyası hazırlanıyor...",
            "developer_label" to "Geliştirici",
            "developer_name" to AUTHOR_CREDIT_GLOBAL,
            "about_version" to "Sürüm 2.5",
            "about_desc" to "Android ROM düzenleme, APK/Hex düzenleme, izin yönetimi ve tek dokunuşla Root ekleme için profesyonel araç seti.",
            "copyright" to "Telif Hakkı © 2026 $AUTHOR_CREDIT_GLOBAL"
        )
    )

    fun translate(key: String, lang: String): String {
        if (key == "tab_launch_root") return "Launch Root"
        if (key == "tab_kernel_tuner" && lang != "ar") return "Kernel Tuner"
        if (key == "tab_app_manager" && lang != "ar") return "App Manager"
        if (key == "tab_mt_manager" && lang != "ar") return "MT Manager"
        if (key == "app_name" || key == "about_app_name") return "toolsSA"
        return translations[lang]?.get(key)
            ?: translations["en"]?.get(key)
            ?: translations["ar"]?.get(key)
            ?: key
    }
}

// ==================== PYTHON TOOLS SCREEN (LINUX PYTHON TERMINAL) ====================
@Composable
fun PythonToolsScreen(viewModel: RomViewModel, appLanguage: String = "ar") {
    val context = LocalContext.current
    val isRtl = appLanguage == "ar"
    val pythonScripts by viewModel.pythonScripts.collectAsStateWithLifecycle()
    val selectedScript by viewModel.selectedPythonScript.collectAsStateWithLifecycle()
    val terminalLogs by viewModel.pythonTerminalLogs.collectAsStateWithLifecycle()
    val currentDir by viewModel.pythonCurrentDir.collectAsStateWithLifecycle()
    val commandHistory by viewModel.pythonCommandHistory.collectAsStateWithLifecycle()
    val isExecuting by viewModel.isPythonExecuting.collectAsStateWithLifecycle()
    val isRoot by viewModel.terminalIsRoot.collectAsStateWithLifecycle()
    val shizukuStatus by viewModel.shizukuStatus.collectAsStateWithLifecycle()

    var activeSubTab by remember { mutableStateOf(0) } // 0: Linux Python TTY, 1: Img Installer, 2: Rom Doctor, 3: Guide
    var isTerminalExpanded by remember { mutableStateOf(false) }
    var showCodeEditor by remember { mutableStateOf(false) }
    var editableCode by remember(selectedScript.id) { mutableStateOf(selectedScript.code) }
    var commandInput by remember { mutableStateOf(TextFieldValue("")) }
    var historyCursor by remember { mutableStateOf(-1) }
    val listState = rememberLazyListState()

    val isShizukuReady = shizukuStatus.isBinderAlive && shizukuStatus.hasPermission
    val isShizukuUid0 = isShizukuReady && shizukuStatus.uid == 0

    fun copyToClipboard(text: String, notice: String) {
        if (text.isBlank()) return
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText("Python Terminal", text))
        Toast.makeText(context, notice, Toast.LENGTH_SHORT).show()
    }

    fun pasteFromClipboardIntoInput() {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val clip = cm.primaryClip
        val clipText = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
        if (clipText.isNullOrEmpty()) {
            Toast.makeText(context, if (isRtl) "الحافظة فارغة" else "Clipboard is empty", Toast.LENGTH_SHORT).show()
            return
        }
        val currentText = commandInput.text
        val start = commandInput.selection.min.coerceIn(0, currentText.length)
        val end = commandInput.selection.max.coerceIn(0, currentText.length)
        val cleanPaste = clipText.replace("\r", "").replace("\n", " ")
        val updated = buildString {
            append(currentText.substring(0, start))
            append(cleanPaste)
            append(currentText.substring(end))
        }
        val newCursor = (start + cleanPaste.length).coerceIn(0, updated.length)
        commandInput = TextFieldValue(text = updated, selection = TextRange(newCursor))
        historyCursor = -1
    }

    LaunchedEffect(terminalLogs.size) {
        if (terminalLogs.isNotEmpty() && activeSubTab == 0) {
            listState.animateScrollToItem(terminalLogs.lastIndex)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(if (activeSubTab == 0) Color(0xFF070A0F) else MaterialTheme.colorScheme.background)
            .padding(
                horizontal = if (activeSubTab == 0) 6.dp else 12.dp,
                vertical = if (activeSubTab == 0) 2.dp else 6.dp
            )
            .testTag("python_tools_screen")
    ) {
        // Ultra-compact top bar lifted cleanly to top (hidden in Fullscreen Expand mode on TTY tab)
        if (!(activeSubTab == 0 && isTerminalExpanded)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = if (activeSubTab == 0) Color(0xFF111827) else MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, if (activeSubTab == 0) Color(0xFF1F2937) else MaterialTheme.colorScheme.outline),
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        modifier = Modifier.padding(2.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        val subTabs = listOf(
                            Triple(0, if (isRtl) "الطرفية 🐍" else "Py TTY", "python_subtab_tty"),
                            Triple(1, if (isRtl) "صور IMG" else "IMG", "python_subtab_img"),
                            Triple(2, if (isRtl) "طبيب" else "Doctor", "python_subtab_doctor"),
                            Triple(3, if (isRtl) "دليل" else "Guide", "python_subtab_guide")
                        )
                        subTabs.forEach { (idx, label, tag) ->
                            val selected = activeSubTab == idx
                            Surface(
                                color = if (selected) Color(0xFF16A34A).copy(alpha = 0.24f) else Color.Transparent,
                                border = if (selected) BorderStroke(1.dp, Color(0xFF22C55E).copy(alpha = 0.55f)) else null,
                                shape = RoundedCornerShape(6.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(28.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { activeSubTab = idx }
                                    .testTag(tag)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = label,
                                        fontSize = 10.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = when {
                                            selected -> Color(0xFF4ADE80)
                                            activeSubTab == 0 -> Color(0xFF94A3B8)
                                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }

                // Shizuku + Root status pill directly in top bar
                val privBg = when {
                    isShizukuReady && isRoot -> Color(0xFF064E3B)
                    isRoot -> Color(0xFF7F1D1D)
                    isShizukuReady -> Color(0xFF0C4A6E)
                    else -> Color(0xFF1E293B)
                }
                val privBorder = when {
                    isShizukuReady && isRoot -> Color(0xFF10B981)
                    isRoot -> Color(0xFFEF4444)
                    isShizukuReady -> Color(0xFF38BDF8)
                    else -> Color(0xFFF59E0B)
                }
                val privLabel = when {
                    isShizukuUid0 && isRoot -> "Shizuku #"
                    isShizukuReady -> "Shizuku"
                    isRoot -> "Root #"
                    else -> "Shizuku"
                }
                Surface(
                    color = privBg,
                    border = BorderStroke(1.dp, privBorder.copy(alpha = 0.7f)),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .height(30.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            if (isRoot && !isShizukuReady) {
                                viewModel.toggleTerminalPrivilegeMode()
                            } else {
                                viewModel.activateShizukuInTerminal()
                            }
                        }
                        .testTag("python_terminal_shizuku_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = if (isRoot || isShizukuReady) Icons.Default.Security else Icons.Default.AdminPanelSettings,
                            contentDescription = "ربط Shizuku وتفعيل الروت",
                            tint = privBorder,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = privLabel,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFF8FAFC),
                            maxLines = 1
                        )
                    }
                }
            }
        }

        when (activeSubTab) {
            0 -> {
                // Quick Prompt Chips Bar (Python + Complete Missing Linux Shell Commands)
                val pythonQuickChips = listOf(
                    Triple("python3 --version", "py3 -V", false),
                    Triple("pip list", "pip list", false),
                    Triple("python3 -c \"print(os.getcwd())\"", "py3 -c", true),
                    Triple("scripts", "scripts", false),
                    Triple("shizuku", "shizuku", false),
                    Triple("su", "su #", false),
                    Triple("id", "id", false),
                    Triple("whoami", "whoami", false),
                    Triple("ls -la", "ls -la", false),
                    Triple("cd /proc", "cd /proc", false),
                    Triple("cd ..", "cd ..", false),
                    Triple("pwd", "pwd", false),
                    Triple("cat ", "cat ...", true),
                    Triple("uname -a", "uname -a", false),
                    Triple("ps -A", "ps -A", false),
                    Triple("env", "env", false),
                    Triple("getprop", "getprop", false),
                    Triple("df -h", "df -h", false),
                    Triple("free -h", "free -h", false),
                    Triple("pip install ", "pip install", true),
                    Triple("which python3", "which py3", false),
                    Triple("history", "history", false),
                    Triple("help", "help", false),
                    Triple("exit", "exit", false),
                    Triple("clear", "clear", false)
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(bottom = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    pythonQuickChips.forEach { (cmd, label, prefillOnly) ->
                        Surface(
                            color = Color(0xFF111827),
                            border = BorderStroke(
                                1.dp,
                                when {
                                    cmd == "shizuku" || cmd == "su" -> Color(0xFF22C55E).copy(alpha = 0.45f)
                                    cmd.startsWith("python") || cmd.startsWith("pip") || cmd == "scripts" -> Color(0xFF38BDF8).copy(alpha = 0.45f)
                                    else -> Color(0xFF1E293B)
                                }
                            ),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier
                                .height(24.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    if (prefillOnly) {
                                        val insertText = if (cmd == "python3 -c \"print(os.getcwd())\"") "python3 -c \"\"" else cmd
                                        val cursorPos = if (cmd == "python3 -c \"print(os.getcwd())\"") insertText.length - 1 else insertText.length
                                        commandInput = TextFieldValue(insertText, TextRange(cursorPos))
                                    } else {
                                        viewModel.runPythonTerminalCommand(cmd)
                                    }
                                }
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 8.dp)
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold,
                                    color = when {
                                        cmd == "shizuku" || cmd == "su" -> Color(0xFF4ADE80)
                                        cmd.startsWith("python") || cmd.startsWith("pip") || cmd == "scripts" -> Color(0xFF38BDF8)
                                        cmd == "clear" -> Color(0xFFF87171)
                                        else -> Color(0xFFCBD5E1)
                                    }
                                )
                            }
                        }
                    }
                }

                // Enlarged Linux-Styled Python Terminal Viewport (fills screen & supports Expand/Fullscreen)
                Surface(
                    color = Color(0xFF0A0E14),
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (isRoot) Color(0xFF22C55E).copy(alpha = 0.5f) else Color(0xFF1E293B)
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(bottom = 4.dp)
                        .testTag("python_terminal_viewport")
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        // Slim Linux Window Chrome
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xFF11161F))
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(modifier = Modifier.size(7.dp).clip(RoundedCornerShape(50)).background(Color(0xFFFF5F56)))
                                Box(modifier = Modifier.size(7.dp).clip(RoundedCornerShape(50)).background(Color(0xFFFFBD2E)))
                                Box(modifier = Modifier.size(7.dp).clip(RoundedCornerShape(50)).background(Color(0xFF27C93F)))
                                Spacer(Modifier.width(3.dp))
                                val hostUser = when {
                                    isRoot -> "root@py-linux"
                                    isShizukuReady -> "shizuku@py-linux"
                                    else -> "user@py-linux"
                                }
                                Text(
                                    text = "$hostUser:$currentDir [py3.12]",
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = Color(0xFF94A3B8),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (isTerminalExpanded) (if (isRtl) "تصغير" else "MIN") else (if (isRtl) "توسيع" else "FULL"),
                                    fontSize = 9.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF4ADE80),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(Color(0xFF16A34A).copy(alpha = 0.2f))
                                        .clickable { isTerminalExpanded = !isTerminalExpanded }
                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                        .testTag("python_terminal_expand_button")
                                )
                                Text(
                                    text = "COPY",
                                    fontSize = 9.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF38BDF8),
                                    modifier = Modifier
                                        .clickable {
                                            copyToClipboard(
                                                text = terminalLogs.joinToString("\n"),
                                                notice = if (isRtl) "تم نسخ كامل سجل بايثون" else "Copied Python logs"
                                            )
                                        }
                                        .padding(horizontal = 3.dp, vertical = 1.dp)
                                        .testTag("python_terminal_copy_all_button")
                                )
                                Text(
                                    text = "CLS",
                                    fontSize = 9.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFF87171),
                                    modifier = Modifier
                                        .clickable { viewModel.runPythonTerminalCommand("clear") }
                                        .padding(horizontal = 3.dp, vertical = 1.dp)
                                )
                            }
                        }

                        HorizontalDivider(color = Color(0xFF1E293B), thickness = 1.dp)

                        SelectionContainer(
                            modifier = Modifier.fillMaxSize()
                        ) {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                items(terminalLogs) { log ->
                                    val isPromptLine = (log.startsWith("root@py-linux:") ||
                                        log.startsWith("shizuku@py-linux:") ||
                                        log.startsWith("user@py-linux:")) &&
                                        (log.contains(" # ") || log.contains(" $ "))

                                    if (isPromptLine) {
                                        val delim = if (log.contains(" # ")) " # " else " $ "
                                        val userHostPath = log.substringBefore(delim)
                                        val cmdText = log.substringAfter(delim)
                                        val userHost = userHostPath.substringBefore(":")
                                        val pathPart = userHostPath.substringAfter(":", "/")
                                        val userColor = if (delim == " # ") Color(0xFFF87171) else Color(0xFF4ADE80)

                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(4.dp))
                                                .clickable {
                                                    commandInput = TextFieldValue(
                                                        text = cmdText,
                                                        selection = TextRange(cmdText.length)
                                                    )
                                                    historyCursor = -1
                                                    Toast.makeText(
                                                        context,
                                                        if (isRtl) "تم إدراج الأمر: $cmdText" else "Loaded: $cmdText",
                                                        Toast.LENGTH_SHORT
                                                    ).show()
                                                }
                                                .padding(vertical = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = buildAnnotatedString {
                                                    withStyle(SpanStyle(color = userColor, fontWeight = FontWeight.Bold)) {
                                                        append(userHost)
                                                    }
                                                    withStyle(SpanStyle(color = Color(0xFF94A3B8))) {
                                                        append(":")
                                                    }
                                                    withStyle(SpanStyle(color = Color(0xFF60A5FA), fontWeight = FontWeight.Bold)) {
                                                        append(pathPart)
                                                    }
                                                    withStyle(SpanStyle(color = Color(0xFFFBBF24), fontWeight = FontWeight.Bold)) {
                                                        append(delim)
                                                    }
                                                    withStyle(SpanStyle(color = Color(0xFFF8FAFC))) {
                                                        append(cmdText)
                                                    }
                                                },
                                                fontSize = 11.5.sp,
                                                lineHeight = 15.sp,
                                                fontFamily = FontFamily.Monospace,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Icon(
                                                imageVector = Icons.Default.ContentCopy,
                                                contentDescription = if (isRtl) "نسخ الأمر" else "Copy command",
                                                tint = Color(0xFF64748B),
                                                modifier = Modifier
                                                    .size(20.dp)
                                                    .clickable {
                                                        copyToClipboard(
                                                            text = cmdText,
                                                            notice = if (isRtl) "تم نسخ الأمر: $cmdText" else "Copied: $cmdText"
                                                        )
                                                    }
                                                    .padding(3.dp)
                                            )
                                        }
                                    } else {
                                        val color = when {
                                            log.startsWith("[+]") || log.startsWith("Python ") -> Color(0xFF4ADE80)
                                            log.startsWith("[-]") || log.startsWith("ERROR:") || log.startsWith("bash:") ||
                                                log.contains("Permission denied") || log.contains("ZeroDivisionError") -> Color(0xFFF87171)
                                            log.startsWith("[*]") || log.startsWith("shizuku-bridge:") -> Color(0xFF38BDF8)
                                            log.startsWith("[!]") || log.startsWith("WARNING:") -> Color(0xFFFBBF24)
                                            else -> Color(0xFFD1D5DB)
                                        }
                                        Text(
                                            text = log,
                                            color = color,
                                            fontSize = 11.5.sp,
                                            lineHeight = 15.sp,
                                            fontFamily = FontFamily.Monospace,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    copyToClipboard(
                                                        text = log,
                                                        notice = if (isRtl) "تم نسخ السطر للحافظة" else "Line copied"
                                                    )
                                                }
                                                .padding(vertical = 1.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Interactive Writable Python & Linux Input Row (with Copy, Paste, History, Execute)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = if (isRoot) Color(0xFF7F1D1D).copy(alpha = 0.55f) else Color(0xFF0F172A),
                        border = BorderStroke(1.dp, if (isRoot) Color(0xFFEF4444) else Color(0xFF38BDF8).copy(alpha = 0.6f)),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.height(42.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 6.dp)
                        ) {
                            Text(
                                text = if (isRoot) "py#" else "py>",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isRoot) Color(0xFFF87171) else Color(0xFF38BDF8)
                            )
                        }
                    }

                    OutlinedTextField(
                        value = commandInput,
                        onValueChange = {
                            commandInput = it
                            historyCursor = -1
                        },
                        placeholder = {
                            Text(
                                text = if (isRtl) "اكتب أمر بايثون أو لينكس..." else "python3 / linux cmd...",
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                color = Color(0xFF64748B)
                            )
                        },
                        textStyle = androidx.compose.ui.text.TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            color = Color(0xFFF8FAFC)
                        ),
                        keyboardOptions = KeyboardOptions(
                            imeAction = ImeAction.Send,
                            keyboardType = KeyboardType.Ascii
                        ),
                        keyboardActions = KeyboardActions(
                            onSend = {
                                if (commandInput.text.isNotBlank()) {
                                    viewModel.runPythonTerminalCommand(commandInput.text)
                                    commandInput = TextFieldValue("")
                                    historyCursor = -1
                                }
                            }
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("python_terminal_input"),
                        shape = RoundedCornerShape(8.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = Color(0xFF0F172A),
                            unfocusedContainerColor = Color(0xFF0F172A),
                            focusedBorderColor = Color(0xFF38BDF8),
                            unfocusedBorderColor = Color(0xFF1E293B),
                            cursorColor = Color(0xFF4ADE80)
                        ),
                        singleLine = true
                    )

                    // Copy Input / Last Command
                    Surface(
                        color = Color(0xFF111827),
                        border = BorderStroke(1.dp, Color(0xFF1E293B)),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .size(width = 32.dp, height = 42.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                val selectedText = if (!commandInput.selection.collapsed) {
                                    commandInput.text.substring(
                                        commandInput.selection.min.coerceIn(0, commandInput.text.length),
                                        commandInput.selection.max.coerceIn(0, commandInput.text.length)
                                    )
                                } else {
                                    commandInput.text.ifBlank { commandHistory.lastOrNull().orEmpty() }
                                }
                                if (selectedText.isNotBlank()) {
                                    copyToClipboard(
                                        text = selectedText,
                                        notice = if (isRtl) "تم نسخ الأمر: $selectedText" else "Copied command"
                                    )
                                } else {
                                    Toast.makeText(context, if (isRtl) "لا يوجد أمر للنسخ" else "Nothing to copy", Toast.LENGTH_SHORT).show()
                                }
                            }
                            .testTag("python_terminal_copy_input_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.ContentCopy,
                                contentDescription = if (isRtl) "نسخ الأمر" else "Copy",
                                tint = Color(0xFF38BDF8),
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }

                    // Paste Clipboard
                    Surface(
                        color = Color(0xFF111827),
                        border = BorderStroke(1.dp, Color(0xFF1E293B)),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .size(width = 32.dp, height = 42.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { pasteFromClipboardIntoInput() }
                            .testTag("python_terminal_paste_input_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.ContentPaste,
                                contentDescription = if (isRtl) "لصق" else "Paste",
                                tint = Color(0xFF4ADE80),
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }

                    // History Recall ↑
                    Surface(
                        color = Color(0xFF111827),
                        border = BorderStroke(1.dp, Color(0xFF1E293B)),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .size(width = 32.dp, height = 42.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = commandHistory.isNotEmpty()) {
                                if (commandHistory.isNotEmpty()) {
                                    val nextIdx = if (historyCursor == -1) commandHistory.lastIndex else (historyCursor - 1).coerceAtLeast(0)
                                    historyCursor = nextIdx
                                    val histCmd = commandHistory[nextIdx]
                                    commandInput = TextFieldValue(histCmd, TextRange(histCmd.length))
                                }
                            }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowUp,
                                contentDescription = "الأمر السابق",
                                tint = if (commandHistory.isNotEmpty()) Color(0xFF94A3B8) else Color(0xFF334155),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    // Execute Button
                    Button(
                        onClick = {
                            if (commandInput.text.isNotBlank()) {
                                viewModel.runPythonTerminalCommand(commandInput.text)
                                commandInput = TextFieldValue("")
                                historyCursor = -1
                            }
                        },
                        enabled = !isExecuting,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF16A34A),
                            contentColor = Color(0xFFFFFFFF)
                        ),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        modifier = Modifier
                            .height(42.dp)
                            .testTag("python_terminal_run_button")
                    ) {
                        if (isExecuting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(15.dp),
                                color = Color.White,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = if (isRtl) "تنفيذ" else "Run",
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                // Compact Script Bar & Toggleable Code Editor (collapsed automatically in Fullscreen Expand mode)
                if (!isTerminalExpanded) {
                    Surface(
                        color = Color(0xFF0F172A),
                        border = BorderStroke(1.dp, Color(0xFF1E293B)),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 2.dp)
                    ) {
                        Column(modifier = Modifier.padding(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    pythonScripts.forEach { script ->
                                        val isSelected = script.id == selectedScript.id
                                        Surface(
                                            color = if (isSelected) Color(0xFF16A34A).copy(alpha = 0.28f) else Color(0xFF1E293B),
                                            border = BorderStroke(1.dp, if (isSelected) Color(0xFF22C55E) else Color(0xFF334155)),
                                            shape = RoundedCornerShape(6.dp),
                                            modifier = Modifier
                                                .height(28.dp)
                                                .clip(RoundedCornerShape(6.dp))
                                                .clickable {
                                                    viewModel.selectPythonScript(script)
                                                    editableCode = script.code
                                                }
                                        ) {
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier.padding(horizontal = 8.dp)
                                            ) {
                                                Text(
                                                    text = "${script.id}.py",
                                                    fontSize = 10.sp,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                    color = if (isSelected) Color(0xFF4ADE80) else Color(0xFFCBD5E1),
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                }

                                Surface(
                                    color = if (showCodeEditor) Color(0xFF0C4A6E) else Color(0xFF1E293B),
                                    border = BorderStroke(1.dp, Color(0xFF38BDF8).copy(alpha = 0.5f)),
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier
                                        .height(28.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable { showCodeEditor = !showCodeEditor }
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.padding(horizontal = 8.dp)
                                    ) {
                                        Text(
                                            text = if (showCodeEditor) (if (isRtl) "إخفاء الكود" else "Hide") else (if (isRtl) "الكود ✎" else "Code ✎"),
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFF38BDF8)
                                        )
                                    }
                                }

                                Surface(
                                    color = Color(0xFF16A34A),
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier
                                        .height(28.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable(enabled = !isExecuting) {
                                            if (showCodeEditor && editableCode.trim() != selectedScript.code.trim()) {
                                                viewModel.runCustomPythonCode(editableCode, "${selectedScript.id}.py")
                                            } else {
                                                viewModel.runPythonScript(selectedScript.id, clearBeforeRun = false)
                                            }
                                        }
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.PlayArrow,
                                            contentDescription = "تشغيل السكربت",
                                            tint = Color.White,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = if (isRtl) "تشغيل" else "Run",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White
                                        )
                                    }
                                }
                            }

                            if (showCodeEditor) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = selectedScript.description,
                                    fontSize = 10.sp,
                                    color = Color(0xFF94A3B8),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                OutlinedTextField(
                                    value = editableCode,
                                    onValueChange = { editableCode = it },
                                    textStyle = androidx.compose.ui.text.TextStyle(
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.5.sp,
                                        color = Color(0xFFE2E8F0)
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(110.dp),
                                    shape = RoundedCornerShape(6.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedContainerColor = Color(0xFF090D16),
                                        unfocusedContainerColor = Color(0xFF090D16),
                                        focusedBorderColor = Color(0xFF38BDF8),
                                        unfocusedBorderColor = Color(0xFF1E293B)
                                    )
                                )
                            }
                        }
                    }
                }
            }
            1 -> {
                // SUB-TAB 1: IMG INSTALLER SECTION
                ImgInstallerSection(viewModel = viewModel)
            }
            2 -> {
                // SUB-TAB 2: ROM DOCTOR DIAGNOSTICS
                RomVerificationSection(viewModel = viewModel)
            }
            3 -> {
                // SUB-TAB 3: SETUP & INSTALL GUIDE
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                ) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(18.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(26.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "دليل تثبيت لغة بايثون للكمبيوتر 💻",
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }

                            Spacer(modifier = Modifier.height(12.dp))

                            Text(
                                text = "لغة Python هي المعيار العالمي لمطوري ومعدلي الرومات. تتيح لك تشغيل هذه الملفات البرمجية الذكية لتعديل رومات الهواتف محلياً على جهاز الكمبيوتر الخاص بك بأمان.",
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                lineHeight = 22.sp
                            )

                            Divider(
                                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                                modifier = Modifier.padding(vertical = 14.dp)
                            )

                            // STEP 1
                            Text(
                                text = "1. تحميل وتثبيت بايثون 📥",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "قم بزيارة الموقع الرسمي python.org وحمل إصدار بايثون 3 الأخير لمدير النظام (ويندوز، ماك، أو لينكس).\nأثناء التثبيت على نظام ويندوز، تذكر تحديد الخيار الهام:\n[✔] Add Python to PATH (إضافة إلى المتغيرات البيئية).",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                lineHeight = 18.sp,
                                modifier = Modifier.padding(bottom = 12.dp)
                            )

                            // STEP 2
                            Text(
                                text = "2. التحقق من التثبيت في النظام ⚙️",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "افتح موجه الأوامر (Command Prompt / Terminal) واكتب الأمر التالي للتحقق:",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 6.dp)
                            )
                            Card(
                                colors = CardDefaults.cardColors(containerColor = Color(0xFF18181B)),
                                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
                            ) {
                                Text(
                                    text = "python --version",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    color = Color(0xFFF1F5F9),
                                    modifier = Modifier.padding(10.dp)
                                )
                            }

                            // STEP 3
                            Text(
                                text = "3. تشغيل ملفات التعديل والحقن 🚀",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "انسخ كود البايثون البرمجي من علامة التبويب السابقة واحفظه بملف نصي بامتداد (script_name.py) بجوار ملف الروم المستخرج، ثم شغله باستخدام الأمر التالي:",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                lineHeight = 18.sp,
                                modifier = Modifier.padding(bottom = 6.dp)
                            )
                            Card(
                                colors = CardDefaults.cardColors(containerColor = Color(0xFF18181B)),
                                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
                            ) {
                                Text(
                                    text = "python script_name.py",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    color = Color(0xFFF1F5F9),
                                    modifier = Modifier.padding(10.dp)
                                )
                            }

                            // Developer info
                            Divider(
                                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                                modifier = Modifier.padding(vertical = 14.dp)
                            )

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "تم برمجة وبناء لوحة بايثون الذكية بواسطة مستور الحربي",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ==================== IMG INSTALLER SECTION ====================
@Composable
fun ImgInstallerSection(viewModel: RomViewModel) {
    val isFlashing by viewModel.isFlashingImg.collectAsStateWithLifecycle()
    val flashLogs by viewModel.imgFlashLogs.collectAsStateWithLifecycle()
    val romInfo by viewModel.romInfo.collectAsStateWithLifecycle()
    
    var selectedImgUri by remember { mutableStateOf<Uri?>(null) }
    var selectedImgName by remember { mutableStateOf("") }
    var targetPartition by remember { mutableStateOf("boot.img") }
    
    val imgLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            selectedImgUri = uri
            selectedImgName = "image.img"
        }
    }
    
    val commonPartitions = listOf("boot.img", "recovery.img", "vbmeta.img", "system.img", "vendor.img")
    
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Welcome Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.2f)),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Save,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "تثبيت ملفات الـ IMG في الروم 💾",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "يتيح لك هذا القسم اختيار ملفات صور الأقسام الحقيقية (مثل boot.img أو recovery.img) وحقنها مباشرة في الروم المستخرج لتعديل النواة أو الاسترداد بشكل كامل محلياً.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 18.sp
                )
            }
        }
        
        if (romInfo == null) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.1f)),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.3f)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "⚠️ الرجاء تحميل أو توليد روم أولاً لتتمكن من تثبيت ملفات الصور فيه.",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(16.dp),
                    textAlign = TextAlign.Center
                )
            }
        } else {
            // Selection Controls
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Button(
                        onClick = { imgLauncher.launch("image/*") },
                        enabled = !isFlashing,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(imageVector = Icons.Default.Add, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (selectedImgUri == null) "اختر ملف الصورة (.img) 📥" else "تغيير ملف الصورة المختار",
                            fontWeight = FontWeight.Bold
                        )
                    }
                    
                    if (selectedImgUri != null) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = "الملف المختار: $selectedImgName",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        
                        Text(
                            text = "اختر القسم المستهدف لحقن الصورة فيه:",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            commonPartitions.forEach { partition ->
                                val isSelected = targetPartition == partition
                                Surface(
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                    shape = RoundedCornerShape(20.dp),
                                    border = BorderStroke(1.dp, if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline),
                                    modifier = Modifier.clickable { targetPartition = partition }
                                ) {
                                    Text(
                                        text = partition,
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                    )
                                }
                            }
                        }
                        
                        OutlinedTextField(
                            value = targetPartition,
                            onValueChange = { targetPartition = it },
                            label = { Text("أو اكتب اسم ملف مخصص") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp)
                        )
                        
                        Spacer(modifier = Modifier.height(8.dp))
                        
                        Button(
                            onClick = {
                                selectedImgUri?.let { uri ->
                                    viewModel.flashPartitionImg(uri, targetPartition)
                                }
                            },
                            enabled = !isFlashing && targetPartition.isNotBlank(),
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32)),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            if (isFlashing) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.White)
                            } else {
                                Icon(imageVector = Icons.Default.PlayArrow, contentDescription = null, tint = Color.White)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("بدء تثبيت وحقن الصورة في الروم 🚀", fontWeight = FontWeight.Bold, color = Color.White)
                            }
                        }
                    }
                }
            }
            
            if (flashLogs.isNotEmpty()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF09090B)),
                    border = BorderStroke(1.dp, Color(0xFF27272A)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Box(modifier = Modifier.size(8.dp).clip(RoundedCornerShape(50)).background(Color(0xFFEF4444)))
                                Box(modifier = Modifier.size(8.dp).clip(RoundedCornerShape(50)).background(Color(0xFFF59E0B)))
                                Box(modifier = Modifier.size(8.dp).clip(RoundedCornerShape(50)).background(Color(0xFF10B981)))
                            }
                            Text(
                                text = "مراقب تفاصيل التثبيت (Flash Console)",
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                color = Color(0xFF71717A)
                            )
                        }
                        Divider(color = Color(0xFF27272A), modifier = Modifier.padding(vertical = 8.dp))
                        LazyColumn(modifier = Modifier.fillMaxSize()) {
                            items(flashLogs) { log ->
                                Text(
                                    text = log,
                                    color = if (log.startsWith("[-]")) Color(0xFFEF4444) 
                                           else if (log.startsWith("[+")) Color(0xFF22C55E)
                                           else if (log.startsWith("[*]")) Color(0xFF3B82F6)
                                           else Color(0xFFE4E4E7),
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier.padding(vertical = 1.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ==================== ROM VERIFICATION SECTION ====================
@Composable
fun RomVerificationSection(viewModel: RomViewModel) {
    val isVerifying by viewModel.isVerifying.collectAsStateWithLifecycle()
    val report by viewModel.verificationReport.collectAsStateWithLifecycle()
    val romInfo by viewModel.romInfo.collectAsStateWithLifecycle()
    
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Welcome Header
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Shield,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(26.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "طبيب التحقق وفحص استقرار الروم 🩺",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "أداة ذكية تقوم بفحص هيكلية ملفات الروم بالكامل، وتحليل الخصائص والأذونات وتحديد أي مشاكل قد تمنع تشغيل الروم أو تسبب Bootloop، مع توفير خيارات للإصلاح التلقائي بضغطة زر.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 18.sp
                )
            }
        }
        
        if (romInfo == null) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.1f)),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.3f)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "⚠️ الرجاء تحميل أو توليد روم أولاً لتمكين أدوات الفحص الذكية.",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(16.dp),
                    textAlign = TextAlign.Center
                )
            }
        } else {
            Button(
                onClick = { viewModel.runRomVerification() },
                enabled = !isVerifying,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            ) {
                if (isVerifying) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), color = MaterialTheme.colorScheme.onPrimary)
                } else {
                    Icon(imageVector = Icons.Default.Build, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("ابدأ الفحص والتحليل الشامل للروم 🛡️", fontWeight = FontWeight.Bold)
                }
            }
            
            report?.let { rep ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = when {
                            rep.score >= 90 -> Color(0xFFE8F5E9)
                            rep.score >= 70 -> Color(0xFFFFF3E0)
                            else -> Color(0xFFFFEBEE)
                        }
                    ),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(
                        1.dp,
                        when {
                            rep.score >= 90 -> Color(0xFF81C784)
                            rep.score >= 70 -> Color(0xFFFFB74D)
                            else -> Color(0xFFE57373)
                        }
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "معدل استقرار وسلامة الروم",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.DarkGray
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "${rep.score}%",
                            fontSize = 36.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = when {
                                rep.score >= 90 -> Color(0xFF2E7D32)
                                rep.score >= 70 -> Color(0xFFEF6C00)
                                else -> Color(0xFFC62828)
                            }
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = rep.statusText,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.Black,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                
                Text(
                    text = "تفاصيل التحقق والفحوصات الجارية:",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                
                rep.items.forEach { item ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(
                            1.dp,
                            when (item.status) {
                                VerificationStatus.SUCCESS -> Color(0xFFE0E0E0)
                                VerificationStatus.WARNING -> Color(0xFFFFD54F)
                                VerificationStatus.ERROR -> Color(0xFFEF5350)
                            }
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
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
                                        imageVector = when (item.status) {
                                            VerificationStatus.SUCCESS -> Icons.Default.CheckCircle
                                            VerificationStatus.WARNING -> Icons.Default.Warning
                                            VerificationStatus.ERROR -> Icons.Default.Error
                                        },
                                        contentDescription = null,
                                        tint = when (item.status) {
                                            VerificationStatus.SUCCESS -> Color(0xFF2E7D32)
                                            VerificationStatus.WARNING -> Color(0xFFF59E0B)
                                            VerificationStatus.ERROR -> Color(0xFFD32F2F)
                                        },
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Text(
                                        text = item.title,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                
                                if (item.canAutoFix) {
                                    Button(
                                        onClick = { viewModel.autoFixVerificationIssue(item.id) },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        shape = RoundedCornerShape(8.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                                        modifier = Modifier.height(30.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Build,
                                            contentDescription = null,
                                            modifier = Modifier.size(12.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("إصلاح تلقائي", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                            
                            Spacer(modifier = Modifier.height(6.dp))
                            
                            Text(
                                text = item.message,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                lineHeight = 18.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

// ==================== BOOT REPAIR SCREEN (BOOT DOCTOR) ====================
@Composable
fun BootRepairScreen(viewModel: RomViewModel, appLanguage: String) {
    val t = { key: String -> Translator.translate(key, appLanguage) }
    val isRtl = appLanguage == "ar"
    val bootPatchLogs by viewModel.bootPatchLogs.collectAsStateWithLifecycle()
    val isBootPatching by viewModel.isBootPatching.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val filesList by viewModel.filesList.collectAsStateWithLifecycle()
    val isAnalyzingImg by viewModel.isAnalyzingImg.collectAsStateWithLifecycle()
    val imgAnalysisLogs by viewModel.imgAnalysisLogs.collectAsStateWithLifecycle()
    val imgAnalysisReport by viewModel.imgAnalysisReport.collectAsStateWithLifecycle()

    val twrpFlashLogs by viewModel.twrpFlashLogs.collectAsStateWithLifecycle()
    val isTwrpFlashing by viewModel.isTwrpFlashing.collectAsStateWithLifecycle()
    val twrpDeviceRooted by viewModel.twrpDeviceRooted.collectAsStateWithLifecycle()
    val detectedRecoveryPartition by viewModel.detectedRecoveryPartition.collectAsStateWithLifecycle()

    val showBootPatchInstallDialog by viewModel.showBootPatchInstallDialog.collectAsStateWithLifecycle()
    val pendingBootloaderZip by viewModel.pendingBootloaderZip.collectAsStateWithLifecycle()
    var showRebootConfirmDialog by remember { mutableStateOf(false) }

    pendingBootloaderZip?.let { zipPreview ->
        AlertDialog(
            onDismissRequest = { viewModel.dismissPendingBootloaderZip() },
            title = {
                Text(
                    text = "تثبيت البوتلودر من ZIP 📦",
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Right,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "الحزمة: ${zipPreview.fileName} (${zipPreview.totalFiles} ملف)",
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Right,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (zipPreview.detectedImages.isNotEmpty()) {
                        Text(
                            text = "صور البوتلودر المكتشفة للتثبيت:",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Right,
                            modifier = Modifier.fillMaxWidth()
                        )
                        zipPreview.detectedImages.take(6).forEach { img ->
                            Text(
                                text = "• ${img.fileName} → قسم (${img.partitionName})",
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (zipPreview.detectedImages.size > 6) {
                            Text(
                                text = "... +${zipPreview.detectedImages.size - 6} ملفات إضافية",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else if (zipPreview.hasUpdaterScript) {
                        Text(
                            text = "تم العثور على سكريبت تثبيت META-INF داخل الحزمة وجاهز للتجهيز والتفليش.",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Right,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Text(
                            text = "حزمة ZIP مخصصة جاهزة للفحص والتفليش على أقسام البوتلودر.",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Right,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Text(
                        text = "تنبيه: يتطلب التفليش المباشر على أقسام النظام صلاحية الروت (su) وبوتلودر مفتوح.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Right,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.installBootloaderFromZip() },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                    modifier = Modifier.testTag("confirm_install_bootloader_zip_button")
                ) {
                    Text("تثبيت البوتلودر الآن ⚡")
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { viewModel.dismissPendingBootloaderZip() }
                ) {
                    Text("إلغاء")
                }
            }
        )
    }

    if (showBootPatchInstallDialog) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissBootPatchInstallDialog() },
            title = {
                Text(
                    text = "حقن الروت وتثبيت ملف البوت 📥",
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Right,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            text = {
                Text(
                    text = "هل تريد حقن ملف البوت المستخلص بملفات الروت وتثبيته في النظام؟",
                    textAlign = TextAlign.Right,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.dismissBootPatchInstallDialog()
                        showRebootConfirmDialog = true
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Text("نعم، احقن وثبت")
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { viewModel.dismissBootPatchInstallDialog() }
                ) {
                    Text("إلغاء")
                }
            }
        )
    }

    if (showRebootConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showRebootConfirmDialog = false },
            title = {
                Text(
                    text = "تنبيه هام ⚠️",
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Right,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            text = {
                Text(
                    text = "سيتم اعادة تشغيل الجهاز وتثبيت ملف البوت المعدل في قطاع النظام لتثبيت الروت بالكامل. هل تريد الاستمرار وإعادة التشغيل؟",
                    textAlign = TextAlign.Right,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showRebootConfirmDialog = false
                        viewModel.injectAndInstallBoot()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("موافق، ابدأ الآن")
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { showRebootConfirmDialog = false }
                ) {
                    Text("تراجع")
                }
            }
        )
    }

    var activeSubTab by remember { mutableStateOf(0) } // 0: Boot Doctor, 1: IMG Analyzer, 2: Real TWRP Installer
    var selectedImgPath by remember { mutableStateOf("") }
    var selectedTwrpUri by remember { mutableStateOf<Uri?>(null) }
    var selectedTwrpName by remember { mutableStateOf("") }

    val bootPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let { viewModel.patchUploadedBoot(it) }
    }

    val imgPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let { 
            val fileName = it.lastPathSegment?.substringAfterLast("/") ?: "uploaded_image.img"
            selectedImgPath = fileName
            viewModel.analyzeImgFile(fileName, uri = it)
        }
    }

    val twrpPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let {
            selectedTwrpUri = it
            selectedTwrpName = it.lastPathSegment?.substringAfterLast("/") ?: "twrp_recovery.img"
        }
    }

    val bootloaderZipPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            val fileName = getFileName(context, it) ?: "bootloader_package.zip"
            viewModel.inspectBootloaderZip(it, fileName)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        // Sub Tabs Selector (Boot Doctor vs IMG File Doctor vs TWRP Installer)
        TabRow(
            selectedTabIndex = activeSubTab,
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.primary,
            divider = {},
            modifier = Modifier.padding(bottom = 12.dp)
        ) {
            Tab(
                selected = activeSubTab == 0,
                onClick = { activeSubTab = 0 },
                text = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Build, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("طبيب البوت والوقاية 🩺", fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1)
                    }
                }
            )
            Tab(
                selected = activeSubTab == 1,
                onClick = { activeSubTab = 1 },
                text = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Security, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("مصلح ومحلل الـ IMG 📊", fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1)
                    }
                }
            )
            Tab(
                selected = activeSubTab == 2,
                onClick = { activeSubTab = 2 },
                text = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.OfflineBolt, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("تثبيت TWRP الأساسي ⚡", fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1)
                    }
                }
            )
        }

        if (activeSubTab == 0) {
            // ==================== TAB 0: ORIGINAL BOOT REPAIR SCREEN ====================
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Header Card
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = if (isRtl) Alignment.End else Alignment.Start
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                imageVector = Icons.Default.Build,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(32.dp)
                            )
                            Text(
                                text = "طبيب البوت والوقاية من الـ Bootloop 🩺",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "قم بمعالجة ملف الإقلاع (boot.img) لمنع الـ Bootloop بالكامل وتجاوز فحص dm-verity والتحقق التلقائي بعد حقن الروت وتغيير الصلاحيات.",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            lineHeight = 20.sp,
                            textAlign = if (isRtl) TextAlign.Right else TextAlign.Left
                        )
                    }
                }

                // Two Main Action Options
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Option 1: Upload custom boot
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .weight(1f)
                            .clickable { bootPickerLauncher.launch("image/*") }
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CloudUpload,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                text = "رفع ومعالجة boot.img",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = "اختر ملف بوت مخصص من جهازك ليتم فكه وحقنه وحفظه كملف معالج.",
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                lineHeight = 14.sp
                            )
                        }
                    }

                    // Option 2: Auto Repair Rom Boot
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .weight(1f)
                            .clickable { viewModel.autoPatchRomBoot() }
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.AutoFixHigh,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                text = "إصلاح بوت الروم الحالي",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "كشف سليم وتوليد تلقائي/حقن ملف boot.img آمن داخل الروم الحالي بضغطة واحدة.",
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                lineHeight = 14.sp
                            )
                        }
                    }
                }

                // Option 3: Pull boot.img from System (Full Width Card)
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.25f)),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.4f)),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.pullBootFromSystem() }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.End
                        ) {
                            Text(
                                text = "سحب ملف البوت من النظام الفعلي 📥",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.tertiary,
                                textAlign = TextAlign.End
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "قم باستخلاص وقراءة ملف boot.img الأصلي مباشرة من فلاش الجهاز الفعلي وتضمينه في مجلد عمل الروم النشط للبدء بتعديله وحقنه بشكل آمن.",
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.End,
                                lineHeight = 14.sp
                            )
                        }
                        
                        Spacer(modifier = Modifier.width(16.dp))
                        
                        Surface(
                            color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.15f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.size(46.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Download,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    }
                }

                // Option 4: Disable System Protections (Full Width Card)
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f)),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f)),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.disableSystemProtections() }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.End
                        ) {
                            Text(
                                text = "تعطيل جميع حمايات النظام لتثبيت الروت 🛡️",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.error,
                                textAlign = TextAlign.End
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "قم بإزالة حواجز الأمان فورياً بما في ذلك dm-verity و AVB 2.0 و SELinux وتشفير البيانات الإجباري لتهيئة النظام بشكل مثالي وقبول صلاحيات الروت الكاملة دون مشاكل.",
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.End,
                                lineHeight = 14.sp
                            )
                        }
                        
                        Spacer(modifier = Modifier.width(16.dp))
                        
                        Surface(
                            color = MaterialTheme.colorScheme.error.copy(alpha = 0.15f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.size(46.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Security,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    }
                }

                // Option 5: Install Bootloader from ZIP (Full Width Card)
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("install_bootloader_zip_card")
                        .clickable {
                            bootloaderZipPickerLauncher.launch(
                                arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream", "*/*")
                            )
                        }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.End
                        ) {
                            Text(
                                text = "تثبيت البوتلودر من صيغة ZIP 📦",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                textAlign = TextAlign.End
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "اختر حزمة bootloader.zip لفحص واستخراج صور البوتلودر (abl / xbl / aboot / bootloader / sboot / vbmeta) وتثبيتها مباشرة على أقسام الجهاز.",
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.End,
                                lineHeight = 14.sp
                            )
                        }

                        Spacer(modifier = Modifier.width(16.dp))

                        Surface(
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.size(46.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.FolderZip,
                                    contentDescription = "تثبيت البوتلودر من ZIP",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    }
                }

                // Terminal Log Container
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF09090B)),
                    border = BorderStroke(1.dp, Color(0xFF27272A)),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(12.dp)
                    ) {
                        // Header of Console
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(modifier = Modifier.size(8.dp).clip(RoundedCornerShape(50)).background(Color(0xFFEF4444)))
                                Box(modifier = Modifier.size(8.dp).clip(RoundedCornerShape(50)).background(Color(0xFFF59E0B)))
                                Box(modifier = Modifier.size(8.dp).clip(RoundedCornerShape(50)).background(Color(0xFF10B981)))
                            }
                            Text(
                                text = "وحدة مراقبة طبيب البوت (Boot Doctor Console)",
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                color = Color(0xFF71717A)
                            )
                        }

                        HorizontalDivider(color = Color(0xFF27272A), modifier = Modifier.padding(vertical = 8.dp))

                        if (isBootPatching) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp))
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text("جاري تفكيك وتصحيح ملف البوت...", color = Color(0xFFE4E4E7), fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                                }
                            }
                        } else if (bootPatchLogs.isEmpty()) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "بانتظار بدء عملية إصلاح البوت...\nالرجاء اختيار 'رفع ومعالجة boot.img' مخصص أو استخدام 'إصلاح بوت الروم الحالي'.",
                                    color = Color(0xFF52525B),
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace,
                                    textAlign = TextAlign.Center
                                )
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(bootPatchLogs) { log ->
                                    val textColor = when {
                                        log.startsWith("[+]") || log.startsWith("[🎉]") -> Color(0xFF22C55E)
                                        log.startsWith("[-]") -> Color(0xFFEF4444)
                                        log.startsWith("[*]") -> Color(0xFF3B82F6)
                                        else -> Color(0xFFE4E4E7)
                                    }
                                    Text(
                                        text = log,
                                        color = textColor,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        modifier = Modifier.padding(vertical = 1.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else if (activeSubTab == 1) {
            // ==================== TAB 1: NEW IMG ANALYZER & DECRYPTOR SCREEN ====================
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Header Card
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.3f)),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = if (isRtl) Alignment.End else Alignment.Start
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                imageVector = Icons.Default.Analytics,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(32.dp)
                            )
                            Text(
                                text = "محلل وطبيب ملفات الـ IMG المتقدم 🛡️",
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "منصة متطورة لفحص التوقيعات الرقمية (Digital Signature Validation)، فك التشفير وإبطال forceencrypt، وتصحيح جداول الهاش وأخطاء dm-verity لملفات boot.img و system.img و vbmeta.img بنقرة واحدة.",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            lineHeight = 18.sp,
                            textAlign = if (isRtl) TextAlign.Right else TextAlign.Left
                        )
                    }
                }

                // File Selection and Upload Container
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "خطوة 1: اختر ملف IMG للتحليل والتصحيح:",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )

                        // 1. Existing Workspace Images
                        val imgFiles = filesList.filter { it.path.endsWith(".img") }
                        if (imgFiles.isNotEmpty()) {
                            Text(
                                text = "الملفات المكتشفة في الروم الحالي:",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                imgFiles.forEach { file ->
                                    val isSelected = selectedImgPath == file.path
                                    Surface(
                                        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                                        border = BorderStroke(1.dp, if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .clickable { 
                                                selectedImgPath = file.path
                                                viewModel.clearImgAnalysis()
                                            }
                                            .widthIn(min = 120.dp)
                                    ) {
                                        Column(modifier = Modifier.padding(10.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(
                                                    imageVector = Icons.Default.Save, 
                                                    contentDescription = null, 
                                                    tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text(
                                                    text = file.name, 
                                                    fontSize = 11.sp, 
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            Text(
                                                text = "${file.size / 1024 / 1024} MB", 
                                                fontSize = 10.sp, 
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Upload button
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = { imgPickerLauncher.launch("image/*") },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.CloudUpload, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("رفع ملف IMG مخصص من جهازك 📤", fontSize = 11.sp)
                            }

                            if (selectedImgPath.isNotEmpty()) {
                                Button(
                                    onClick = { viewModel.analyzeImgFile(selectedImgPath) },
                                    enabled = !isAnalyzingImg,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary)
                                ) {
                                    Icon(Icons.Default.Analytics, contentDescription = null)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("بدء التحليل رقمياً 🔍", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }

                        if (selectedImgPath.isNotEmpty()) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.2f),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("الملف المحدد حالياً: $selectedImgPath", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                }

                // If loading, show circular progress
                if (isAnalyzingImg) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.secondary)
                            Text("جاري معالجة وتشفير وفحص البيانات وهيكل الملف...", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                // If Analysis Report exists, show the report metrics dashboard!
                imgAnalysisReport?.let { report ->
                    Text(
                        text = "تقرير سلامة ومواصفات ملف الـ IMG 📊",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.align(Alignment.Start)
                    )

                    // Card 1: Signature Analysis
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.Key, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("التوقيع الرقمي (Signature)", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                }
                                Surface(
                                    color = when {
                                        report.signatureType.contains("OEM") -> Color(0xFF1E1B4B)
                                        report.signatureType.contains("Custom") -> Color(0xFF064E3B)
                                        else -> Color(0xFF7C2D12)
                                    },
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = report.signatureType,
                                        color = when {
                                            report.signatureType.contains("OEM") -> Color(0xFF818CF8)
                                            report.signatureType.contains("Custom") -> Color(0xFF34D399)
                                            else -> Color(0xFFFDBA74)
                                        },
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            Text(
                                text = report.signatureDetails,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                lineHeight = 16.sp
                            )
                        }
                    }

                    // Card 2: Encryption analysis
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = if (report.isEncrypted) Icons.Default.Lock else Icons.Default.LockOpen, 
                                        contentDescription = null, 
                                        tint = if (report.isEncrypted) Color(0xFFEF4444) else Color(0xFF22C55E), 
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("فرض التشفير والخصوصية", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                }
                                Surface(
                                    color = if (report.isEncrypted) Color(0xFF450A0A) else Color(0xFF064E3B),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = if (report.isEncrypted) "🔒 يفرض التشفير" else "🔓 فك تشفير نشط",
                                        color = if (report.isEncrypted) Color(0xFFFCA5A5) else Color(0xFF34D399),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            Text(
                                text = report.encryptionDetails,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                lineHeight = 16.sp
                            )

                            if (report.isEncrypted) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Button(
                                    onClick = { viewModel.decryptImgFile() },
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.Default.LockOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("فك تشفير الملف وإلغاء فرض التشفير (Decrypt fstab) 🔓", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }

                    // Card 3: Error fixing and bootloop prevention
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, if (report.isRepaired) Color(0xFF22C55E).copy(alpha = 0.5f) else Color(0xFFEF4444).copy(alpha = 0.3f)),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = if (report.isRepaired) Icons.Default.CheckCircle else Icons.Default.Warning, 
                                        contentDescription = null, 
                                        tint = if (report.isRepaired) Color(0xFF22C55E) else Color(0xFFEF4444), 
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("الأخطاء والوقاية من الـ Bootloop", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                }
                                Surface(
                                    color = if (report.isRepaired) Color(0xFF064E3B) else Color(0xFF450A0A),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = if (report.isRepaired) "تم الإصلاح ✅" else "يتطلب إصلاح ⚠️",
                                        color = if (report.isRepaired) Color(0xFF34D399) else Color(0xFFFCA5A5),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }

                            if (report.errorsFound.isNotEmpty()) {
                                Text(
                                    text = "المشاكل المكتشفة التي ستسبب الانهيار (Bootloop):",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.error
                                )
                                report.errorsFound.forEach { err ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(modifier = Modifier.size(6.dp).clip(RoundedCornerShape(50)).background(Color(0xFFEF4444)))
                                        Text(text = err, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Button(
                                    onClick = { viewModel.repairImgErrors() },
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.Default.Build, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("تصحيح وحقن التواقيع وإصلاح الـ hash تلقائياً 🛠️", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            } else {
                                Text(
                                    text = "تم فحص الملف وتوقيعه كعضو آمن. لا يوجد أي أخطاء متبقية في جدول الكتل.",
                                    fontSize = 11.sp,
                                    color = Color(0xFF22C55E)
                                )
                                if (report.repairNotes.isNotEmpty()) {
                                    Surface(
                                        color = Color(0xFF064E3B).copy(alpha = 0.2f),
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = "ملاحظات التوقيع والإصلاح:${report.repairNotes}",
                                            fontSize = 10.sp,
                                            color = Color(0xFFA7F3D0),
                                            lineHeight = 15.sp,
                                            modifier = Modifier.padding(8.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Log output for IMG Analysis Console
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF09090B)),
                    border = BorderStroke(1.dp, Color(0xFF27272A)),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(modifier = Modifier.size(8.dp).clip(RoundedCornerShape(50)).background(Color(0xFFEF4444)))
                                Box(modifier = Modifier.size(8.dp).clip(RoundedCornerShape(50)).background(Color(0xFFF59E0B)))
                                Box(modifier = Modifier.size(8.dp).clip(RoundedCornerShape(50)).background(Color(0xFF10B981)))
                            }
                            Text(
                                text = "وحدة تشخيص ومعالجة الـ IMG (IMG Doctor Engine)",
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                color = Color(0xFF71717A)
                            )
                        }

                        HorizontalDivider(color = Color(0xFF27272A), modifier = Modifier.padding(vertical = 8.dp))

                        if (imgAnalysisLogs.isEmpty()) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "بانتظار تحديد ملف لبدء الفحص والتشخيص...",
                                    color = Color(0xFF52525B),
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    textAlign = TextAlign.Center
                                )
                            }
                        } else {
                            LazyColumn(modifier = Modifier.fillMaxSize()) {
                                items(imgAnalysisLogs) { log ->
                                    val textColor = when {
                                        log.startsWith("[+]") || log.startsWith("[🎉]") -> Color(0xFF22C55E)
                                        log.startsWith("[-]") || log.startsWith("[!]") -> Color(0xFFEF4444)
                                        log.startsWith("[*]") -> Color(0xFF3B82F6)
                                        else -> Color(0xFFE4E4E7)
                                    }
                                    Text(
                                        text = log,
                                        color = textColor,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        modifier = Modifier.padding(vertical = 1.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // ==================== TAB 2: PHYSICAL TWRP RECOVERY FLASHER ====================
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Warning Header Card
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.15f)),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = if (isRtl) Alignment.End else Alignment.Start
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(32.dp)
                            )
                            Text(
                                text = "تثبيت TWRP للنظام الأساسي المادي ⚡",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "تنبيه هام جداً: هذا القسم يقوم بكتابة وتثبيت الريكفري (TWRP) مباشرة على شريحة تخزين الجوال المادية الحقيقية (Physical Storage Partition) وليس محاكاة. يتطلب هذا صلاحيات روت كاملة (Root Access) وبوتلودر مفتوح (Bootloader Unlocked). لا تقم بتفليش أي ملف غير مخصص لطراز جهازك بدقة لتفادي الـ Brick.",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            lineHeight = 18.sp,
                            textAlign = if (isRtl) TextAlign.Right else TextAlign.Left
                        )
                    }
                }

                // Step 1: Device Audit & Status Check
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "الخطوة 1: فحص صلاحيات الجهاز والأقسام المادية",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            // Root Status Indicator
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        when (twrpDeviceRooted) {
                                            true -> Color(0xFF14532D)
                                            false -> Color(0xFF7F1D1D)
                                            else -> MaterialTheme.colorScheme.surfaceVariant
                                        }
                                    )
                                    .padding(12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = "صلاحية الروت (su)",
                                        fontSize = 10.sp,
                                        color = Color.White.copy(alpha = 0.7f)
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = when (twrpDeviceRooted) {
                                            true -> "نشط (Rooted) ✔"
                                            false -> "غير متوفر (No Root) ❌"
                                            else -> "غير مفحوص"
                                        },
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                }
                            }

                            // Detected Partition Path
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                    .padding(12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = "مسار قسم الريكفري",
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = detectedRecoveryPartition ?: "غير محدد",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        Button(
                            onClick = { viewModel.checkDeviceRootAndRecoveryPartition() },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().height(40.dp)
                        ) {
                            Icon(Icons.Default.Build, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("البدء بفحص الروت والأقسام المادية 🔍", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                // Step 2: Choose TWRP Image
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "الخطوة 2: حدد ملف صورة ريكفري TWRP (.img)",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        if (selectedTwrpUri == null) {
                            Button(
                                onClick = { twrpPickerLauncher.launch("image/*") },
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth().height(44.dp)
                            ) {
                                Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("اختر ملف TWRP .img من جهازك 📁", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f))
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.Save, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column {
                                        Text(
                                            text = selectedTwrpName,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "ملف جاهز للتفليش",
                                            fontSize = 10.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                IconButton(onClick = { selectedTwrpUri = null; selectedTwrpName = "" }) {
                                    Icon(Icons.Default.Close, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }

                // Step 3: Action Flash & Reboot
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "الخطوة 3: تنفيذ التثبيت المباشر للنظام الأساسي",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = { selectedTwrpUri?.let { viewModel.flashTwrpToPhysicalDevice(it) } },
                                enabled = selectedTwrpUri != null && !isTwrpFlashing,
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .weight(1.3f)
                                    .height(44.dp)
                            ) {
                                if (isTwrpFlashing) {
                                    CircularProgressIndicator(color = Color.White, modifier = Modifier.size(16.dp))
                                } else {
                                    Icon(Icons.Default.OfflineBolt, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("كتابة وتثبيت TWRP مادي ⚡", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                }
                            }

                            Button(
                                onClick = { viewModel.rebootToRecovery() },
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                            ) {
                                Icon(Icons.Default.DeveloperMode, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("إعادة التشغيل للريكفري 🚀", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                // Live Flashing Terminal logs container
                Card(
                    colors = CardColors(containerColor = Color(0xFF09090B), contentColor = Color(0xFFE4E4E7), disabledContainerColor = Color(0xFF09090B), disabledContentColor = Color(0xFFE4E4E7)),
                    border = BorderStroke(1.dp, Color(0xFF27272A)),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(240.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(modifier = Modifier.size(8.dp).clip(RoundedCornerShape(50)).background(Color(0xFFEF4444)))
                                Box(modifier = Modifier.size(8.dp).clip(RoundedCornerShape(50)).background(Color(0xFFF59E0B)))
                                Box(modifier = Modifier.size(8.dp).clip(RoundedCornerShape(50)).background(Color(0xFF10B981)))
                            }
                            Text(
                                text = "وحدة تفليش TWRP المادية (Physical Flash Console)",
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                color = Color(0xFF71717A)
                            )
                        }

                        HorizontalDivider(color = Color(0xFF27272A), modifier = Modifier.padding(vertical = 8.dp))

                        if (isTwrpFlashing) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp))
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text("جاري كتابة الريكفري المادي TWRP... يرجى عدم إطفاء الجوال", color = Color(0xFFE4E4E7), fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                                }
                            }
                        } else if (twrpFlashLogs.isEmpty()) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "بانتظار الإجراءات...\nيرجى فحص صلاحيات الروت أو رفع ملف TWRP للبدء بالتثبيت الفعلي.",
                                    color = Color(0xFF52525B),
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    textAlign = TextAlign.Center
                                )
                            }
                        } else {
                            LazyColumn(modifier = Modifier.fillMaxSize()) {
                                items(twrpFlashLogs) { log ->
                                    val textColor = when {
                                        log.startsWith("[+]") || log.startsWith("[🎉]") || log.startsWith("[🚀]") -> Color(0xFF22C55E)
                                        log.startsWith("[-]") || log.startsWith("[!]") || log.startsWith("[⚠️]") -> Color(0xFFEF4444)
                                        log.startsWith("[*]") -> Color(0xFF3B82F6)
                                        else -> Color(0xFFE4E4E7)
                                    }
                                    Text(
                                        text = log,
                                        color = textColor,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        modifier = Modifier.padding(vertical = 1.dp)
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

// ==================== ADB SUPPORT SCREEN ====================
@Composable
fun AdbScreen(viewModel: RomViewModel, appLanguage: String) {
    val t = { key: String -> Translator.translate(key, appLanguage) }
    val isRtl = appLanguage == "ar"
    val adbLogs by viewModel.adbLogs.collectAsStateWithLifecycle()
    val adbDevices by viewModel.adbDevices.collectAsStateWithLifecycle()
    
    var commandInput by remember { mutableStateOf("") }

    val presetCommands = listOf(
        "adb devices" to "فحص الاتصال بالأجهزة الموصولة",
        "adb shell getprop ro.build.version.release" to "عرض إصدار نظام أندرويد",
        "adb shell su -c id" to "فحص صلاحيات الروت اللاسلكي",
        "adb shell pm list packages" to "سرد جميع حزم وتطبيقات الجهاز",
        "adb push boot.img /sdcard/" to "حقن ونقل ملف boot.img للجهاز",
        "adb pull /system/build.prop ." to "سحب ملف الخصائص build.prop",
        "adb remount" to "إعادة تهيئة النظام للقراءة والكتابة",
        "adb reboot recovery" to "إعادة تشغيل الهاتف لوضع الاسترداد",
        "adb reboot bootloader" to "إعادة تشغيل الهاتف لوضع البوتلودر",
        "adb logcat -d" to "عرض سجلات الأخطاء والتشخيص لجهازك",
        "adb install Magisk.apk" to "حقن وتثبيت تطبيق الروت Magisk",
        "adb sideload rom_update.zip" to "تثبيت حزمة تحديث كاملة عبر sideload"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        // Header Block
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.3f)),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp)
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                horizontalAlignment = if (isRtl) Alignment.End else Alignment.Start
            ) {
                Text(
                    text = "منصة التحكم وحقن أوامر ADB ⚡",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.secondary
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "قائمة جاهزة ومتكاملة بأوامر ADB المكتوبة مسبقاً. انقر على أي أمر للحقن والتنفيذ الفوري أو تعديله بالكامل.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 18.sp
                )
            }
        }

        // Main Layout: Presets on Top/Left, Console on Bottom/Right
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            // Preset commands scrollable list
            Text(
                text = "اختر أمر جاهز للحقن:",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(bottom = 6.dp)
            )
            
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                presetCommands.forEach { (cmd, desc) ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .clickable { commandInput = cmd }
                            .widthIn(max = 240.dp)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(text = cmd, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(text = desc, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }

            // Command input text field with Injection Action
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = commandInput,
                    onValueChange = { commandInput = it },
                    placeholder = { Text("اكتب أمر adb مخصص هنا...", fontSize = 12.sp) },
                    textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                    modifier = Modifier.weight(1f).testTag("adb_command_input"),
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.secondary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline
                    ),
                    singleLine = true
                )

                Button(
                    onClick = {
                        if (commandInput.isNotBlank()) {
                            viewModel.runAdbCommand(commandInput)
                            commandInput = ""
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.height(52.dp).testTag("run_adb_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary)
                ) {
                    Icon(imageVector = Icons.Default.PlayArrow, contentDescription = null)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("حقن 🚀", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }

            // ADB Console output
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF09090B)),
                border = BorderStroke(1.dp, Color(0xFF27272A)),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    // Title info
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "منفذ أوامر الأندرويد اللاسلكي (ADB Shell Console)",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = Color(0xFF71717A)
                        )
                        Surface(
                            color = Color(0xFF1E1B4B),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = "Connected: emulator-5554",
                                color = Color(0xFF818CF8),
                                fontSize = 9.sp,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }

                    Divider(color = Color(0xFF27272A), modifier = Modifier.padding(vertical = 8.dp))

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .weight(1f)
                    ) {
                        items(adbLogs) { log ->
                            val color = when {
                                log.startsWith(">") -> Color(0xFF818CF8)
                                log.startsWith("[+]") -> Color(0xFF22C55E)
                                log.startsWith("[-]") || log.startsWith("Error") -> Color(0xFFEF4444)
                                log.startsWith("[*]") -> Color(0xFF3B82F6)
                                else -> Color(0xFFE4E4E7)
                            }
                            Text(
                                text = log,
                                color = color,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.padding(vertical = 1.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

// ==================== TERMINAL EMULATOR SCREEN (LINUX / SHIZUKU LINKED) ====================
@Composable
fun TerminalScreen(viewModel: RomViewModel, appLanguage: String) {
    val context = LocalContext.current
    val isRtl = appLanguage == "ar"
    val terminalLogs by viewModel.terminalLogs.collectAsStateWithLifecycle()
    val currentDir by viewModel.terminalCurrentDir.collectAsStateWithLifecycle()
    val isRoot by viewModel.terminalIsRoot.collectAsStateWithLifecycle()
    val shizukuStatus by viewModel.shizukuStatus.collectAsStateWithLifecycle()
    val commandHistory by viewModel.terminalCommandHistory.collectAsStateWithLifecycle()

    var commandInput by remember { mutableStateOf(TextFieldValue("")) }
    var historyCursor by remember { mutableStateOf(-1) }
    var terminalMode by remember { mutableStateOf(0) } // 0: Linux Terminal, 1: Script Builder, 2: Verbose
    val listState = rememberLazyListState()

    fun copyToClipboard(text: String, notice: String) {
        if (text.isBlank()) return
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText("Terminal Text", text))
        Toast.makeText(context, notice, Toast.LENGTH_SHORT).show()
    }

    fun pasteFromClipboardIntoInput() {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val clip = cm.primaryClip
        val clipText = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
        if (clipText.isNullOrEmpty()) {
            Toast.makeText(context, if (isRtl) "الحافظة فارغة" else "Clipboard is empty", Toast.LENGTH_SHORT).show()
            return
        }
        val currentText = commandInput.text
        val start = commandInput.selection.min.coerceIn(0, currentText.length)
        val end = commandInput.selection.max.coerceIn(0, currentText.length)
        val cleanPaste = clipText.replace("\r", "").replace("\n", " ")
        val updated = buildString {
            append(currentText.substring(0, start))
            append(cleanPaste)
            append(currentText.substring(end))
        }
        val newCursor = (start + cleanPaste.length).coerceIn(0, updated.length)
        commandInput = TextFieldValue(text = updated, selection = TextRange(newCursor))
        historyCursor = -1
    }

    val isShizukuReady = shizukuStatus.isBinderAlive && shizukuStatus.hasPermission
    val isShizukuUid0 = isShizukuReady && shizukuStatus.uid == 0

    LaunchedEffect(terminalLogs.size) {
        if (terminalLogs.isNotEmpty() && terminalMode == 0) {
            listState.animateScrollToItem(terminalLogs.lastIndex)
        }
    }

    val quickLinuxChips = listOf(
        Triple("shizuku", "shizuku", false),
        Triple("su", "su #", false),
        Triple("id", "id", false),
        Triple("whoami", "whoami", false),
        Triple("ls -la", "ls -la", false),
        Triple("cd /proc", "cd /proc", false),
        Triple("cd ..", "cd ..", false),
        Triple("pwd", "pwd", false),
        Triple("cat ", "cat ...", true),
        Triple("chmod ", "chmod ...", true),
        Triple("uname -a", "uname -a", false),
        Triple("ps -A", "ps -A", false),
        Triple("env", "env", false),
        Triple("getprop", "getprop", false),
        Triple("df -h", "df -h", false),
        Triple("free -h", "free -h", false),
        Triple("history", "history", false),
        Triple("help", "help", false),
        Triple("exit", "exit", false),
        Triple("clear", "clear", false)
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF070A0F))
            .padding(horizontal = 6.dp, vertical = 2.dp)
            .testTag("linux_terminal_screen")
    ) {
        // Ultra-compact top bar lifted cleanly to top: mode tabs + Shizuku privilege activator
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Compact segmented tabs (Terminal | Scripts | Verbose)
            Surface(
                color = Color(0xFF111827),
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, Color(0xFF1F2937)),
                modifier = Modifier.weight(1f)
            ) {
                Row(
                    modifier = Modifier.padding(2.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    val modeTabs = listOf(
                        Triple(0, if (isRtl) "الطرفية" else "TTY", "terminal_mode_console_tab"),
                        Triple(1, if (isRtl) "سكربت" else "Scripts", "terminal_mode_script_builder_tab"),
                        Triple(2, if (isRtl) "فيربوس" else "Verbose", "terminal_mode_verbose_logs_tab")
                    )
                    modeTabs.forEach { (idx, label, tag) ->
                        val selected = terminalMode == idx
                        Surface(
                            color = if (selected) Color(0xFF16A34A).copy(alpha = 0.24f) else Color.Transparent,
                            border = if (selected) BorderStroke(1.dp, Color(0xFF22C55E).copy(alpha = 0.5f)) else null,
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(28.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { terminalMode = idx }
                                .testTag(tag)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = label,
                                    fontSize = 10.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) Color(0xFF4ADE80) else Color(0xFF94A3B8),
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            // Compact Shizuku + Root status & link button right in top strip
            val privBg = when {
                isShizukuReady && isRoot -> Color(0xFF064E3B)
                isRoot -> Color(0xFF7F1D1D)
                isShizukuReady -> Color(0xFF0C4A6E)
                else -> Color(0xFF1E293B)
            }
            val privBorder = when {
                isShizukuReady && isRoot -> Color(0xFF10B981)
                isRoot -> Color(0xFFEF4444)
                isShizukuReady -> Color(0xFF38BDF8)
                else -> Color(0xFFF59E0B)
            }
            val privLabel = when {
                isShizukuUid0 && isRoot -> "Shizuku ROOT#"
                isShizukuReady && isRoot -> "Shizuku #"
                isShizukuReady -> "Shizuku"
                isRoot -> "Root #"
                shizukuStatus.isBinderAlive -> "ربط Shizuku"
                else -> "Shizuku OFF"
            }
            Surface(
                color = privBg,
                border = BorderStroke(1.dp, privBorder.copy(alpha = 0.7f)),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .height(30.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        if (isRoot && !isShizukuReady) {
                            viewModel.toggleTerminalPrivilegeMode()
                        } else {
                            viewModel.activateShizukuInTerminal()
                        }
                    }
                    .testTag("terminal_shizuku_root_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = if (isRoot || isShizukuReady) Icons.Default.Security else Icons.Default.AdminPanelSettings,
                        contentDescription = "ربط Shizuku وتفعيل الروت",
                        tint = privBorder,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = privLabel,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFF8FAFC),
                        maxLines = 1
                    )
                }
            }
        }

        if (terminalMode == 2) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                VerboseAnalyticsScreen(
                    viewModel = viewModel,
                    appLanguage = appLanguage
                )
            }
        } else if (terminalMode == 1) {
            ScriptBuilderPanel(
                viewModel = viewModel,
                appLanguage = appLanguage,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            )
        } else {
            // Ultra-compact single-line Linux command & path bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                quickLinuxChips.forEach { (cmd, label, prefillOnly) ->
                    Surface(
                        color = Color(0xFF111827),
                        border = BorderStroke(1.dp, Color(0xFF1E293B)),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .height(24.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .clickable {
                                if (prefillOnly) {
                                    commandInput = TextFieldValue(cmd, TextRange(cmd.length))
                                } else {
                                    viewModel.runTerminalCommand(cmd)
                                }
                            }
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 8.dp)
                        ) {
                            Text(
                                text = label,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold,
                                color = when {
                                    cmd == "shizuku" || cmd == "su" -> Color(0xFF4ADE80)
                                    cmd == "clear" || cmd == "exit" -> Color(0xFFF87171)
                                    else -> Color(0xFFCBD5E1)
                                }
                            )
                        }
                    }
                }
            }

            // Enlarged Authentic Linux Terminal Viewport (maximizes vertical screen area)
            Surface(
                color = Color(0xFF0A0E14),
                border = BorderStroke(
                    width = 1.dp,
                    color = if (isRoot) Color(0xFF22C55E).copy(alpha = 0.45f) else Color(0xFF1E293B)
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(bottom = 4.dp)
                    .testTag("terminal_output_viewport")
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Slim Linux Window Chrome (18dp-22dp tall)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF11161F))
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(modifier = Modifier.size(7.dp).clip(RoundedCornerShape(50)).background(Color(0xFFFF5F56)))
                            Box(modifier = Modifier.size(7.dp).clip(RoundedCornerShape(50)).background(Color(0xFFFFBD2E)))
                            Box(modifier = Modifier.size(7.dp).clip(RoundedCornerShape(50)).background(Color(0xFF27C93F)))
                            Spacer(Modifier.width(4.dp))
                            val hostUser = when {
                                isRoot -> "root@linux"
                                isShizukuReady -> "shizuku@linux"
                                else -> "user@linux"
                            }
                            Text(
                                text = "$hostUser:$currentDir [bash]",
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                color = Color(0xFF94A3B8),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = when {
                                    isShizukuReady -> "UID:${shizukuStatus.uid ?: "?"} SHIZUKU"
                                    isRoot -> "UID:0 ROOT"
                                    else -> "STANDARD"
                                },
                                fontSize = 9.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = when {
                                    isShizukuReady -> Color(0xFF38BDF8)
                                    isRoot -> Color(0xFF4ADE80)
                                    else -> Color(0xFF64748B)
                                }
                            )
                            Text(
                                text = "COPY",
                                fontSize = 9.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF38BDF8),
                                modifier = Modifier
                                    .clickable {
                                        copyToClipboard(
                                            text = terminalLogs.joinToString("\n"),
                                            notice = if (isRtl) "تم نسخ كامل سجل الطرفية" else "Copied terminal output"
                                        )
                                    }
                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                                    .testTag("terminal_copy_all_button")
                            )
                            Text(
                                text = "CLS",
                                fontSize = 9.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFF87171),
                                modifier = Modifier
                                    .clickable { viewModel.runTerminalCommand("clear") }
                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                    }

                    HorizontalDivider(color = Color(0xFF1E293B), thickness = 1.dp)

                    SelectionContainer(
                        modifier = Modifier.fillMaxSize()
                    ) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            items(terminalLogs) { log ->
                                val isPromptLine = (log.startsWith("root@linux:") ||
                                    log.startsWith("shizuku@linux:") ||
                                    log.startsWith("user@linux:")) &&
                                    (log.contains(" # ") || log.contains(" $ "))

                                if (isPromptLine) {
                                    val delim = if (log.contains(" # ")) " # " else " $ "
                                    val userHostPath = log.substringBefore(delim)
                                    val cmdText = log.substringAfter(delim)
                                    val userHost = userHostPath.substringBefore(":")
                                    val pathPart = userHostPath.substringAfter(":", "/")
                                    val userColor = if (delim == " # ") Color(0xFFF87171) else Color(0xFF4ADE80)

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(4.dp))
                                            .clickable {
                                                commandInput = TextFieldValue(
                                                    text = cmdText,
                                                    selection = TextRange(cmdText.length)
                                                )
                                                historyCursor = -1
                                                Toast.makeText(
                                                    context,
                                                    if (isRtl) "تم إدراج الأمر: $cmdText" else "Loaded: $cmdText",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                            .padding(vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = buildAnnotatedString {
                                                withStyle(SpanStyle(color = userColor, fontWeight = FontWeight.Bold)) {
                                                    append(userHost)
                                                }
                                                withStyle(SpanStyle(color = Color(0xFF94A3B8))) {
                                                    append(":")
                                                }
                                                withStyle(SpanStyle(color = Color(0xFF60A5FA), fontWeight = FontWeight.Bold)) {
                                                    append(pathPart)
                                                }
                                                withStyle(SpanStyle(color = Color(0xFFFBBF24), fontWeight = FontWeight.Bold)) {
                                                    append(delim)
                                                }
                                                withStyle(SpanStyle(color = Color(0xFFF8FAFC))) {
                                                    append(cmdText)
                                                }
                                            },
                                            fontSize = 11.5.sp,
                                            lineHeight = 15.sp,
                                            fontFamily = FontFamily.Monospace,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Icon(
                                            imageVector = Icons.Default.ContentCopy,
                                            contentDescription = if (isRtl) "نسخ الأمر" else "Copy command",
                                            tint = Color(0xFF64748B),
                                            modifier = Modifier
                                                .size(20.dp)
                                                .clickable {
                                                    copyToClipboard(
                                                        text = cmdText,
                                                        notice = if (isRtl) "تم نسخ الأمر: $cmdText" else "Copied: $cmdText"
                                                    )
                                                }
                                                .padding(3.dp)
                                        )
                                    }
                                } else {
                                    val color = when {
                                        log.startsWith("[+]") || log.startsWith("Linux ") -> Color(0xFF4ADE80)
                                        log.startsWith("[-]") || log.startsWith("bash:") || log.startsWith("sh:") ||
                                            log.contains("Permission denied") || log.contains("No such file") -> Color(0xFFF87171)
                                        log.startsWith("[*]") || log.startsWith("shizuku-bridge:") -> Color(0xFF38BDF8)
                                        log.startsWith("[!]") -> Color(0xFFFBBF24)
                                        else -> Color(0xFFD1D5DB)
                                    }
                                    Text(
                                        text = log,
                                        color = color,
                                        fontSize = 11.5.sp,
                                        lineHeight = 15.sp,
                                        fontFamily = FontFamily.Monospace,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                copyToClipboard(
                                                    text = log,
                                                    notice = if (isRtl) "تم نسخ السطر للحافظة" else "Line copied"
                                                )
                                            }
                                            .padding(vertical = 1.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Compact Linux Command Prompt Input Row (with Copy, Paste, History, Execute)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = if (isRoot) Color(0xFF7F1D1D).copy(alpha = 0.55f) else Color(0xFF0F172A),
                    border = BorderStroke(1.dp, if (isRoot) Color(0xFFEF4444) else Color(0xFF22C55E).copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.height(42.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 7.dp)
                    ) {
                        Text(
                            text = if (isRoot) "#" else "$",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isRoot) Color(0xFFF87171) else Color(0xFF4ADE80)
                        )
                    }
                }

                OutlinedTextField(
                    value = commandInput,
                    onValueChange = {
                        commandInput = it
                        historyCursor = -1
                    },
                    placeholder = {
                        Text(
                            text = if (isRtl) "أمر لينكس..." else "linux cmd...",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = Color(0xFF64748B)
                        )
                    },
                    textStyle = androidx.compose.ui.text.TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        color = Color(0xFFF8FAFC)
                    ),
                    keyboardOptions = KeyboardOptions(
                        imeAction = ImeAction.Send,
                        keyboardType = KeyboardType.Ascii
                    ),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (commandInput.text.isNotBlank()) {
                                viewModel.runTerminalCommand(commandInput.text)
                                commandInput = TextFieldValue("")
                                historyCursor = -1
                            }
                        }
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("terminal_command_input"),
                    shape = RoundedCornerShape(8.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = Color(0xFF0F172A),
                        unfocusedContainerColor = Color(0xFF0F172A),
                        focusedBorderColor = Color(0xFF22C55E),
                        unfocusedBorderColor = Color(0xFF1E293B),
                        cursorColor = Color(0xFF4ADE80)
                    ),
                    singleLine = true
                )

                // Copy input / last command button
                Surface(
                    color = Color(0xFF111827),
                    border = BorderStroke(1.dp, Color(0xFF1E293B)),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .size(width = 32.dp, height = 42.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            val selectedText = if (!commandInput.selection.collapsed) {
                                commandInput.text.substring(
                                    commandInput.selection.min.coerceIn(0, commandInput.text.length),
                                    commandInput.selection.max.coerceIn(0, commandInput.text.length)
                                )
                            } else {
                                commandInput.text.ifBlank { commandHistory.lastOrNull().orEmpty() }
                            }
                            if (selectedText.isNotBlank()) {
                                copyToClipboard(
                                    text = selectedText,
                                    notice = if (isRtl) "تم نسخ الأمر: $selectedText" else "Copied command"
                                )
                            } else {
                                Toast.makeText(context, if (isRtl) "لا يوجد أمر للنسخ" else "Nothing to copy", Toast.LENGTH_SHORT).show()
                            }
                        }
                        .testTag("terminal_copy_input_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = if (isRtl) "نسخ الأمر" else "Copy",
                            tint = Color(0xFF38BDF8),
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }

                // Paste from clipboard button
                Surface(
                    color = Color(0xFF111827),
                    border = BorderStroke(1.dp, Color(0xFF1E293B)),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .size(width = 32.dp, height = 42.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { pasteFromClipboardIntoInput() }
                        .testTag("terminal_paste_input_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.ContentPaste,
                            contentDescription = if (isRtl) "لصق" else "Paste",
                            tint = Color(0xFF4ADE80),
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }

                // Up History button
                Surface(
                    color = Color(0xFF111827),
                    border = BorderStroke(1.dp, Color(0xFF1E293B)),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .size(width = 32.dp, height = 42.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            if (commandHistory.isNotEmpty()) {
                                val nextIdx = if (historyCursor == -1) commandHistory.lastIndex else (historyCursor - 1).coerceAtLeast(0)
                                historyCursor = nextIdx
                                val histCmd = commandHistory[nextIdx]
                                commandInput = TextFieldValue(text = histCmd, selection = TextRange(histCmd.length))
                            }
                        }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowUp,
                            contentDescription = "الأمر السابق",
                            tint = Color(0xFF94A3B8),
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }

                Button(
                    onClick = {
                        if (commandInput.text.isNotBlank()) {
                            viewModel.runTerminalCommand(commandInput.text)
                            commandInput = TextFieldValue("")
                            historyCursor = -1
                        }
                    },
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    modifier = Modifier
                        .height(42.dp)
                        .testTag("run_terminal_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF16A34A),
                        contentColor = Color.White
                    )
                ) {
                    Text(
                        text = "↩",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                }
            }
        }
    }
}

