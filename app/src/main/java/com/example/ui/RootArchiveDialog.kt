package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.FsExecutionBackend
import com.example.data.RootArchiveEntry
import com.example.data.RootArchiveInfo
import com.example.data.ShizukuStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun RootArchiveDialog(
    currentExplorerPath: String,
    activeBackend: FsExecutionBackend,
    shizukuStatus: ShizukuStatus = ShizukuStatus(),
    archives: List<RootArchiveInfo>,
    isPulling: Boolean,
    isRestoring: Boolean = false,
    pullProgressFraction: Float = 0f,
    pullProgressText: String,
    activeArchive: RootArchiveInfo?,
    archiveEntries: List<RootArchiveEntry>,
    onDismiss: () -> Unit,
    onRequestShizuku: () -> Unit = {},
    onOpenShizukuApp: () -> Unit = {},
    onPullToZip: (sourcePath: String, includeVirtualPseudoFs: Boolean) -> Unit,
    onExportToStorage: (RootArchiveInfo) -> Unit,
    onShareArchive: (RootArchiveInfo) -> Unit,
    onOpenArchive: (RootArchiveInfo) -> Unit,
    onCloseArchiveViewer: () -> Unit,
    onEditEntry: (RootArchiveEntry) -> Unit,
    onOpenEntryBinary: (RootArchiveEntry) -> Unit,
    onRemoveEntry: (RootArchiveEntry) -> Unit = {},
    onRestoreArchive: (archive: RootArchiveInfo, cleanBeforeWrite: Boolean) -> Unit = { _, _ -> },
    onImportAndRestoreFromStorage: (cleanBeforeWrite: Boolean) -> Unit = {},
    onDeleteArchive: (RootArchiveInfo) -> Unit
) {
    var selectedSourcePath by remember(currentExplorerPath) {
        mutableStateOf(if (currentExplorerPath.isBlank()) "/" else currentExplorerPath)
    }
    var includeVirtualPseudoFs by remember { mutableStateOf(false) }
    var entrySearchQuery by remember(activeArchive?.filePath) { mutableStateOf("") }
    var restoreConfirmTarget by remember { mutableStateOf<RootArchiveInfo?>(null) }
    var cleanBeforeRestore by remember { mutableStateOf(true) }

    val isBusy = isPulling || isRestoring

    val filteredEntries = remember(archiveEntries, entrySearchQuery) {
        if (entrySearchQuery.isBlank()) {
            archiveEntries
        } else {
            archiveEntries.filter { it.zipPath.contains(entrySearchQuery, ignoreCase = true) }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.90f)
                .testTag("root_archive_dialog"),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
            ) {
                // Header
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
                        if (activeArchive != null) {
                            IconButton(
                                onClick = onCloseArchiveViewer,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("root_archive_back_to_list")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "العودة لقائمة الأرشيفات"
                                )
                            }
                        } else {
                            Icon(
                                imageVector = Icons.Default.FolderZip,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        Column {
                            Text(
                                text = activeArchive?.fileName ?: "سحب وضغط واستعادة ملفات الجذر (ZIP)",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "المحرك النشط: ${activeBackend.labelAr}",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("root_archive_close_button")
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "إغلاق")
                    }
                }

                // Interactive Progress Bar for Pull / Compress / Restore operations
                if (isBusy) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("root_archive_progress_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (isRestoring) "جاري إرجاع الملفات بعد التنظيف لمكانها..." else "جاري سحب وضغط الملفات (ZIP)...",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "${(pullProgressFraction.coerceIn(0f, 1f) * 100).toInt()}%",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (pullProgressFraction > 0f) {
                                LinearProgressIndicator(
                                    progress = { pullProgressFraction.coerceIn(0f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(8.dp)
                                )
                            } else {
                                LinearProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(8.dp)
                                )
                            }
                            if (pullProgressText.isNotBlank()) {
                                Text(
                                    text = pullProgressText,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                if (activeArchive == null) {
                    // Shizuku Authorization & Privilege Card
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = if (shizukuStatus.hasPermission) {
                                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f)
                            } else {
                                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.30f)
                            }
                        ),
                        border = BorderStroke(
                            1.dp,
                            if (shizukuStatus.hasPermission) {
                                MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)
                            } else {
                                MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
                            }
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = if (shizukuStatus.hasPermission) Icons.Default.VerifiedUser else Icons.Default.AdminPanelSettings,
                                    contentDescription = null,
                                    tint = if (shizukuStatus.hasPermission) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
                                )
                                Column {
                                    Text(
                                        text = if (shizukuStatus.hasPermission) {
                                            "Shizuku مربوط ومفعل (UID: ${shizukuStatus.uid ?: "?"})"
                                        } else {
                                            "ربط Shizuku لسحب واستبدال جميع الملفات"
                                        },
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = shizukuStatus.statusText,
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            if (!shizukuStatus.hasPermission) {
                                FilledTonalButton(
                                    onClick = {
                                        if (shizukuStatus.isBinderAlive) {
                                            onRequestShizuku()
                                        } else {
                                            onOpenShizukuApp()
                                        }
                                    },
                                    enabled = !isBusy,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("root_archive_grant_shizuku_button")
                                ) {
                                    Text(
                                        text = if (shizukuStatus.isBinderAlive) "منح الصلاحية" else "تشغيل Shizuku",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }

                    // Pull Control Card
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "اختر مسار السحب لضغط جميع الملفات والمجلدات (ZIP):",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )

                            val pathOptions = remember(currentExplorerPath) {
                                buildList {
                                    add("/" to "كامل الجذر (/)")
                                    if (currentExplorerPath != "/" && currentExplorerPath.isNotBlank()) {
                                        add(currentExplorerPath to "المسار الحالي ($currentExplorerPath)")
                                    }
                                    add("/system" to "/system")
                                    add("/vendor" to "/vendor")
                                    add("/apex" to "/apex")
                                    add("/etc" to "/etc")
                                    add("/data/local/tmp" to "/data/local/tmp")
                                }.distinctBy { it.first }
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                pathOptions.forEach { (path, label) ->
                                    FilterChip(
                                        selected = selectedSourcePath == path,
                                        onClick = { selectedSourcePath = path },
                                        enabled = !isBusy,
                                        label = {
                                            Text(
                                                text = label,
                                                fontSize = 11.sp,
                                                fontFamily = FontFamily.Monospace
                                            )
                                        },
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "تضمين مجلدات النواة الوهمية (/proc, /sys, /dev)",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f)
                                )
                                Switch(
                                    checked = includeVirtualPseudoFs,
                                    onCheckedChange = { includeVirtualPseudoFs = it },
                                    enabled = !isBusy
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = { onPullToZip(selectedSourcePath, includeVirtualPseudoFs) },
                                    enabled = !isBusy,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1.3f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("root_archive_pull_button")
                                ) {
                                    Icon(Icons.Default.DownloadForOffline, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (isPulling) "جاري السحب والضغط..." else "سحب $selectedSourcePath إلى ZIP",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp
                                    )
                                }

                                OutlinedButton(
                                    onClick = { onImportAndRestoreFromStorage(cleanBeforeRestore) },
                                    enabled = !isBusy,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("root_archive_import_restore_button")
                                ) {
                                    Icon(Icons.Default.RestorePage, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("استعادة من الذاكرة", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Text(
                        text = "الأرشيفات المضغوطة المحفوظة (${archives.size})",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    if (archives.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Archive,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.outline,
                                    modifier = Modifier.size(56.dp)
                                )
                                Text(
                                    text = "لا توجد أرشيفات جذرية بعد.\nاسحب الملفات للضغط ثم انقلها للذاكرة أو عدّلها ونظّفها ثم أعدها لمكانها.",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(archives, key = { it.filePath }) { archive ->
                                RootArchiveCard(
                                    archive = archive,
                                    enabled = !isBusy,
                                    onExportToStorage = { onExportToStorage(archive) },
                                    onShare = { onShareArchive(archive) },
                                    onOpen = { onOpenArchive(archive) },
                                    onRestore = { restoreConfirmTarget = archive },
                                    onDelete = { onDeleteArchive(archive) }
                                )
                            }
                        }
                    }
                } else {
                    // Entry Browser for Active ZIP Archive
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "المصدر: ${activeArchive.sourceRootPath} • ${activeArchive.entryCount} ملف",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "الحجم: ${formatArchiveByteSize(activeArchive.sizeBytes)}",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    FilledTonalButton(
                                        onClick = { onExportToStorage(activeArchive) },
                                        enabled = !isBusy,
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("active_archive_save_storage_button")
                                    ) {
                                        Icon(Icons.Default.SaveAlt, contentDescription = "نقل للذاكرة", modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("نقل للذاكرة", fontSize = 11.sp)
                                    }
                                    IconButton(
                                        onClick = { onShareArchive(activeArchive) },
                                        enabled = !isBusy,
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) {
                                        Icon(Icons.Default.Share, contentDescription = "مشاركة")
                                    }
                                }
                            }

                            Button(
                                onClick = { restoreConfirmTarget = activeArchive },
                                enabled = !isBusy,
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("active_archive_restore_button")
                            ) {
                                Icon(Icons.Default.SettingsBackupRestore, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("إرجاع واستبدال الملفات القديمة في مكانها الأصلي", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    OutlinedTextField(
                        value = entrySearchQuery,
                        onValueChange = { entrySearchQuery = it },
                        placeholder = { Text("ابحث داخل الملفات المضغوطة (مثال: build.prop أو hosts)...", fontSize = 12.sp) },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(filteredEntries, key = { it.zipPath }) { entry ->
                            if (entry.isDirectory) {
                                Card(
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Folder,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = entry.name.ifBlank { entry.zipPath.trimEnd('/') },
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "/${entry.zipPath} (مجلد)",
                                                fontSize = 10.sp,
                                                fontFamily = FontFamily.Monospace,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            } else {
                                RootArchiveEntryRow(
                                    entry = entry,
                                    onEditText = { onEditEntry(entry) },
                                    onReadBinary = { onOpenEntryBinary(entry) },
                                    onRemoveFromArchive = { onRemoveEntry(entry) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    restoreConfirmTarget?.let { targetArchive ->
        AlertDialog(
            onDismissRequest = { restoreConfirmTarget = null },
            title = { Text("إرجاع الملفات إلى مكانها الأصلي") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "سيتم استخراج ${targetArchive.entryCount} ملف من (${targetArchive.fileName}) وإعادتها إلى مساراتها الأصلية عبر ${activeBackend.labelAr}.",
                        fontSize = 13.sp
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "تنظيف النسخة القديمة قبل الكتابة",
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = cleanBeforeRestore,
                            onCheckedChange = { cleanBeforeRestore = it }
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        restoreConfirmTarget = null
                        onRestoreArchive(targetArchive, cleanBeforeRestore)
                    }
                ) {
                    Text("إرجاع الآن")
                }
            },
            dismissButton = {
                TextButton(onClick = { restoreConfirmTarget = null }) {
                    Text("إلغاء")
                }
            }
        )
    }
}

@Composable
private fun RootArchiveCard(
    archive: RootArchiveInfo,
    enabled: Boolean,
    onExportToStorage: () -> Unit,
    onShare: () -> Unit,
    onOpen: () -> Unit,
    onRestore: () -> Unit,
    onDelete: () -> Unit
) {
    val formattedDate = remember(archive.createdAt) {
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(archive.createdAt))
    }
    Card(
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.background),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = archive.fileName,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onDelete,
                    enabled = enabled,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "حذف الأرشيف",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }

            Text(
                text = "المسار: ${archive.sourceRootPath} • ${archive.entryCount} ملف • ${formatArchiveByteSize(archive.sizeBytes)}",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "$formattedDate • SHA-256: ${archive.sha256.take(16)}...",
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Button(
                    onClick = onOpen,
                    enabled = enabled,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1.2f)
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    Icon(Icons.Default.EditNote, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("قراءة وتنظيف", fontSize = 11.sp)
                }

                FilledTonalButton(
                    onClick = onRestore,
                    enabled = enabled,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1.2f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("restore_archive_button")
                ) {
                    Icon(Icons.Default.SettingsBackupRestore, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("إرجاع لمكانه", fontSize = 11.sp)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = onExportToStorage,
                    enabled = enabled,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    Icon(Icons.Default.SaveAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("نقل للذاكرة", fontSize = 11.sp)
                }

                OutlinedButton(
                    onClick = onShare,
                    enabled = enabled,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("مشاركة", fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
private fun RootArchiveEntryRow(
    entry: RootArchiveEntry,
    onEditText: () -> Unit,
    onReadBinary: () -> Unit,
    onRemoveFromArchive: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.background),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
            ) {
                Text(
                    text = entry.name,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "/${entry.zipPath} (${formatArchiveByteSize(entry.sizeBytes)})",
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                IconButton(
                    onClick = onEditText,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = "قراءة وتعديل النص",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(
                    onClick = onReadBinary,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = Icons.Default.Memory,
                        contentDescription = "قراءة بالبيناري",
                        tint = MaterialTheme.colorScheme.secondary
                    )
                }
                IconButton(
                    onClick = onRemoveFromArchive,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteSweep,
                        contentDescription = "تنظيف وإزالة من الأرشيف",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

private fun formatArchiveByteSize(bytes: Long): String {
    return when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
    }
}
