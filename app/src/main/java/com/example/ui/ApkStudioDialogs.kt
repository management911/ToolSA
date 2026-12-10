package com.example.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.DalvikPatchPreset
import com.example.data.DexMethodDetail
import com.example.data.ManagedAppSummary
import java.util.Locale

@Composable
fun DalvikAssemblyEditorDialog(
    method: DexMethodDetail,
    isRtl: Boolean,
    onDismiss: () -> Unit,
    onApplyPreset: (DalvikPatchPreset) -> Unit,
    onAssembleAndPatch: (String) -> Unit,
    onCompareWithOriginal: (editedSource: String) -> Unit
) {
    val initialSource = remember(method) {
        method.disassemblyLines.joinToString("\n")
    }
    var assemblyText by remember(method) { mutableStateOf(initialSource) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.96f)
                .fillMaxHeight(0.9f)
                .testTag("dalvik_assembly_editor_dialog"),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.Code,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${method.methodName}${method.signature}",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${method.className} • regs=${method.registersSize} • ins=${method.insSize} • ${method.insnsSizeUnits} units @ 0x${method.insnsOffset.toString(16)}",
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = if (isRtl) "إغلاق" else "Close")
                    }
                }

                // Quick One-Tap Assembly Presets
                Text(
                    text = if (isRtl) "باتشات الاسمبلي السريعة (One-Tap Patches):" else "Quick Assembly Patches:",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DalvikPatchPreset.entries.forEach { preset ->
                        AssistChip(
                            onClick = { onApplyPreset(preset) },
                            label = {
                                Text(
                                    text = if (isRtl) preset.labelAr else preset.labelEn,
                                    fontSize = 11.sp
                                )
                            },
                            modifier = Modifier.testTag("asm_preset_${preset.name}")
                        )
                    }
                }

                // Raw Hex Opcodes Summary
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Raw Hex: ${method.rawCodeHex}",
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(8.dp)
                    )
                }

                Text(
                    text = if (isRtl) {
                        "محرر أوامر Dalvik Assembly (يدعم: nop, return-void, return v0, return-object v0, const/4 v0, 1, const/16, const, move, goto, if-eqz, if-nez, .word 0xXXXX):"
                    } else {
                        "Dalvik Assembly Editor (supports nop, return-void, return, const/4, const/16, const, move, goto, if-*, .word):"
                    },
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = assemblyText,
                    onValueChange = { assemblyText = it },
                    textStyle = LocalTextStyle.current.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 240.dp, max = 360.dp)
                        .testTag("dalvik_assembly_code_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { onCompareWithOriginal(assemblyText) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Default.Compare, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (isRtl) "مقارنة Diff" else "Diff", fontSize = 12.sp)
                    }
                    Button(
                        onClick = { onAssembleAndPatch(assemblyText) },
                        modifier = Modifier
                            .weight(1.4f)
                            .heightIn(min = 48.dp)
                            .testTag("apply_assembly_patch_button")
                    ) {
                        Icon(Icons.Default.Build, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isRtl) "تجميع وتطبيق + إصلاح DEX" else "Assemble & Patch DEX",
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun StringPoolEditDialog(
    title: String,
    index: Int,
    originalValue: String,
    note: String?,
    isRtl: Boolean,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var value by remember(index, originalValue) { mutableStateOf(originalValue) }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("string_pool_edit_dialog"),
        title = {
            Text("$title #$index", fontSize = 15.sp, fontWeight = FontWeight.Bold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!note.isNullOrBlank()) {
                    Text(note, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    label = { Text(if (isRtl) "القيمة الجديدة" else "New Value") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("string_pool_value_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(value) },
                modifier = Modifier.testTag("string_pool_save_button")
            ) {
                Text(if (isRtl) "حفظ وتحديث" else "Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(if (isRtl) "إلغاء" else "Cancel")
            }
        }
    )
}

@Composable
fun CloneApkDialog(
    currentPackage: String,
    currentVersionName: String,
    currentVersionCode: Int?,
    isRtl: Boolean,
    onDismiss: () -> Unit,
    onCloneAndSign: (newPkg: String, newVerName: String, newVerCode: Int?) -> Unit
) {
    val suggestedPkg = remember(currentPackage) {
        if (currentPackage.isNotBlank()) "${currentPackage}.clone" else "com.example.clonedapp"
    }
    var newPkg by remember(currentPackage) { mutableStateOf(suggestedPkg) }
    var newVerName by remember(currentVersionName) { mutableStateOf(currentVersionName) }
    var newVerCodeText by remember(currentVersionCode) { mutableStateOf(currentVersionCode?.toString() ?: "") }

    val isPkgValid = remember(newPkg) {
        Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+)+$").matches(newPkg.trim())
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("clone_apk_dialog"),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.FileCopy, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(
                    text = if (isRtl) "استنساخ APK وتغيير المعرف الآمن" else "Clone & Rename APK",
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (isRtl) {
                        "يعيد تسمية معرف الحزمة ومعرفات FileProvider المرتبطة داخل Manifest ويحدث رقم الإصدار ثم يوقّع الحزمة تلقائياً للتثبيت بجانب الأصلي."
                    } else {
                        "Renames package ID and matching authority prefixes inside AndroidManifest.xml, updates version fields, and re-signs cleanly."
                    },
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = newPkg,
                    onValueChange = { newPkg = it },
                    label = { Text(if (isRtl) "معرف الحزمة الجديد (Package)" else "New Package Name") },
                    isError = newPkg.isNotBlank() && !isPkgValid,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("clone_pkg_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newVerName,
                        onValueChange = { newVerName = it },
                        label = { Text(if (isRtl) "اسم الإصدار" else "Version Name") },
                        singleLine = true,
                        modifier = Modifier.weight(1.2f)
                    )
                    OutlinedTextField(
                        value = newVerCodeText,
                        onValueChange = { newVerCodeText = it.filter { ch -> ch.isDigit() } },
                        label = { Text(if (isRtl) "كود الإصدار" else "Version Code") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onCloneAndSign(newPkg.trim(), newVerName.trim(), newVerCodeText.toIntOrNull()) },
                enabled = isPkgValid,
                modifier = Modifier.testTag("confirm_clone_apk_button")
            ) {
                Text(if (isRtl) "استنساخ وتوقيع" else "Clone & Sign")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(if (isRtl) "إلغاء" else "Cancel")
            }
        }
    )
}

@Composable
fun PickInstalledAppForStudioDialog(
    apps: List<ManagedAppSummary>,
    isLoading: Boolean,
    isRtl: Boolean,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
    onSelectApp: (ManagedAppSummary) -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(apps, query) {
        val q = query.trim()
        if (q.isEmpty()) apps.sortedBy { it.isSystemApp }
        else apps.filter {
            it.appName.contains(q, ignoreCase = true) || it.packageName.contains(q, ignoreCase = true)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.84f)
                .testTag("pick_installed_app_studio_dialog"),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
        ) {
            Column(
                modifier = Modifier.fillMaxSize().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Apps, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isRtl) "استيراد تطبيق مثبت للتعديل الآمن" else "Open Installed App in APK Studio",
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Default.Refresh, contentDescription = if (isRtl) "تحديث" else "Refresh")
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = if (isRtl) "إغلاق" else "Close")
                    }
                }

                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(if (isRtl) "ابحث بالاسم أو معرف الحزمة" else "Search app or package") },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    modifier = Modifier.fillMaxWidth().testTag("studio_installed_app_search")
                )

                if (isLoading && apps.isEmpty()) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else if (filtered.isEmpty()) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text(
                            text = if (isRtl) "لا توجد تطبيقات مطابقة." else "No matching installed apps.",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(filtered, key = { it.packageName }) { app ->
                            val sizeMb = String.format(Locale.US, "%.1f MB", app.apkSizeBytes / (1024f * 1024f))
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f)
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectApp(app) }
                                    .testTag("studio_app_item_${app.packageName}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(app.appName, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(app.packageName, fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("v${app.versionName} • $sizeMb" + if (app.isSystemApp) " • System" else " • User", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    FilledTonalButton(onClick = { onSelectApp(app) }) {
                                        Text(if (isRtl) "فتح نسخة" else "Import", fontSize = 11.sp)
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
fun ArchiveEntryPreviewDialog(
    entryPath: String,
    content: String,
    isRtl: Boolean,
    onDismiss: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.84f)
                .testTag("archive_entry_preview_dialog"),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
        ) {
            Column(
                modifier = Modifier.fillMaxSize().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Description, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = entryPath,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { clipboard.setText(AnnotatedString(content)) }) {
                        Icon(Icons.Default.ContentCopy, contentDescription = if (isRtl) "نسخ" else "Copy")
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = if (isRtl) "إغلاق" else "Close")
                    }
                }
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f).fillMaxWidth()
                ) {
                    Text(
                        text = content,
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

@Composable
fun InjectArchiveEntryDialog(
    initialEntryPath: String,
    isRtl: Boolean,
    onDismiss: () -> Unit,
    onInject: (entryPath: String, uri: Uri) -> Unit
) {
    var entryPath by remember(initialEntryPath) { mutableStateOf(initialEntryPath) }
    var pickedUri by remember { mutableStateOf<Uri?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) pickedUri = uri
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("inject_archive_entry_dialog"),
        title = {
            Text(
                text = if (isRtl) "حقن أو استبدال ملف داخل APK" else "Inject / Replace APK Entry",
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = entryPath,
                    onValueChange = { entryPath = it },
                    label = { Text(if (isRtl) "المسار داخل APK (مثلاً assets/config.json)" else "Internal Path (e.g. assets/config.json)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("inject_entry_path_input")
                )
                OutlinedButton(
                    onClick = { picker.launch(arrayOf("*/*")) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(pickedUri?.lastPathSegment ?: if (isRtl) "اختيار الملف المراد حقنه" else "Select File to Inject")
                }
                Text(
                    text = if (isRtl) "يتم حفظ نسخة أمان تلقائية قبل الحقن، وفي حال كان الملف .dex يتم إصلاح البصمة تلقائياً." else "Automatic safety snapshot is created before injection.",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val u = pickedUri ?: return@Button
                    onInject(entryPath.trim(), u)
                },
                enabled = entryPath.isNotBlank() && pickedUri != null,
                modifier = Modifier.testTag("confirm_inject_entry_button")
            ) {
                Text(if (isRtl) "حقن بأمان" else "Inject Safely")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(if (isRtl) "إلغاء" else "Cancel")
            }
        }
    )
}

@Composable
fun CustomCertificateDialog(
    isRtl: Boolean,
    onDismiss: () -> Unit,
    onGenerate: (cn: String, org: String, ou: String, country: String, years: Int) -> Unit
) {
    var cn by remember { mutableStateOf("toolsSA Signer") }
    var org by remember { mutableStateOf("mastoor alharbi") }
    var ou by remember { mutableStateOf("APK Studio") }
    var country by remember { mutableStateOf("SA") }
    var yearsText by remember { mutableStateOf("25") }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("custom_cert_dialog"),
        title = {
            Text(
                text = if (isRtl) "توليد شهادة X.509 جديدة (RSA-2048)" else "Generate X.509 Certificate",
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = cn, onValueChange = { cn = it }, label = { Text("Common Name (CN)") }, singleLine = true)
                OutlinedTextField(value = org, onValueChange = { org = it }, label = { Text("Organization (O)") }, singleLine = true)
                OutlinedTextField(value = ou, onValueChange = { ou = it }, label = { Text("Org Unit (OU)") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = country,
                        onValueChange = { country = it.take(2) },
                        label = { Text("Country (C)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = yearsText,
                        onValueChange = { yearsText = it.filter { ch -> ch.isDigit() } },
                        label = { Text(if (isRtl) "السنوات" else "Years") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onGenerate(cn, org, ou, country, yearsText.toIntOrNull() ?: 25)
                },
                modifier = Modifier.testTag("generate_cert_confirm_button")
            ) {
                Text(if (isRtl) "توليد وحفظ" else "Generate")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(if (isRtl) "إلغاء" else "Cancel")
            }
        }
    )
}

@Composable
fun CustomKeystoreSignDialog(
    isRtl: Boolean,
    onDismiss: () -> Unit,
    onSign: (uri: Uri, storePass: String, alias: String, keyPass: String) -> Unit
) {
    var pickedUri by remember { mutableStateOf<Uri?>(null) }
    var storePass by remember { mutableStateOf("android") }
    var alias by remember { mutableStateOf("") }
    var keyPass by remember { mutableStateOf("") }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) pickedUri = uri
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("custom_keystore_sign_dialog"),
        title = {
            Text(
                text = if (isRtl) "التوقيع بملف KeyStore (.p12 / .jks / .bks)" else "Sign with KeyStore File",
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { picker.launch(arrayOf("*/*")) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = pickedUri?.lastPathSegment
                            ?: if (isRtl) "اختيار ملف KeyStore" else "Pick KeyStore File"
                    )
                }
                OutlinedTextField(
                    value = storePass,
                    onValueChange = { storePass = it },
                    label = { Text(if (isRtl) "كلمة مرور المستودع" else "Store Password") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = alias,
                    onValueChange = { alias = it },
                    label = { Text(if (isRtl) "Alias (اختياري)" else "Alias (optional)") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = keyPass,
                    onValueChange = { keyPass = it },
                    label = { Text(if (isRtl) "كلمة مرور المفتاح (اختياري)" else "Key Password (optional)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val uri = pickedUri ?: return@Button
                    onSign(uri, storePass, alias, keyPass)
                },
                enabled = pickedUri != null,
                modifier = Modifier.testTag("confirm_keystore_sign_button")
            ) {
                Text(if (isRtl) "توقيع APK" else "Sign APK")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(if (isRtl) "إلغاء" else "Cancel")
            }
        }
    )
}
