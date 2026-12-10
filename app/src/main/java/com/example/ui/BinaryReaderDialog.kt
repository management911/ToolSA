package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.BinaryDisplayMode
import com.example.data.BinaryFileReader
import com.example.data.ExtractedString
import java.util.Locale

data class BinaryViewerState(
    val isVisible: Boolean = false,
    val fileName: String = "",
    val sourceLabel: String = "",
    val totalSize: Long = 0L,
    val offset: Long = 0L,
    val pageSize: Int = BinaryFileReader.DEFAULT_PAGE_SIZE,
    val bytes: ByteArray = ByteArray(0),
    val magicSignature: String = "",
    val extractedStrings: List<ExtractedString> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val isWritable: Boolean = false,
    val isDexFile: Boolean = false
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is BinaryViewerState) return false
        return isVisible == other.isVisible &&
            fileName == other.fileName &&
            sourceLabel == other.sourceLabel &&
            totalSize == other.totalSize &&
            offset == other.offset &&
            pageSize == other.pageSize &&
            bytes.contentEquals(other.bytes) &&
            magicSignature == other.magicSignature &&
            extractedStrings == other.extractedStrings &&
            isLoading == other.isLoading &&
            errorMessage == other.errorMessage &&
            isWritable == other.isWritable &&
            isDexFile == other.isDexFile
    }

    override fun hashCode(): Int {
        var result = isVisible.hashCode()
        result = 31 * result + fileName.hashCode()
        result = 31 * result + sourceLabel.hashCode()
        result = 31 * result + totalSize.hashCode()
        result = 31 * result + offset.hashCode()
        result = 31 * result + pageSize
        result = 31 * result + bytes.contentHashCode()
        result = 31 * result + magicSignature.hashCode()
        result = 31 * result + extractedStrings.hashCode()
        result = 31 * result + isLoading.hashCode()
        result = 31 * result + (errorMessage?.hashCode() ?: 0)
        result = 31 * result + isWritable.hashCode()
        result = 31 * result + isDexFile.hashCode()
        return result
    }
}

@Composable
fun BinaryReaderDialog(
    state: BinaryViewerState,
    appLanguage: String,
    onDismiss: () -> Unit,
    onLoadPage: (offset: Long, pageSize: Int) -> Unit,
    onSearchBytes: (query: String, isHexQuery: Boolean) -> Unit,
    onPickFile: () -> Unit,
    onCopiedNotice: (String) -> Unit,
    onEditBytes: (absoluteOffset: Long, hexOrText: String, isHex: Boolean) -> Unit = { _, _, _ -> },
    onReplaceAllBytes: (findQuery: String, replaceQuery: String, isHex: Boolean) -> Unit = { _, _, _ -> },
    onRepairDexChecksum: () -> Unit = {}
) {
    val isArabic = appLanguage == "ar"
    val clipboard = LocalClipboardManager.current

    var displayMode by remember { mutableStateOf(BinaryDisplayMode.HEX_ASCII) }
    var offsetInput by remember(state.offset) {
        mutableStateOf("0x${state.offset.toString(16).uppercase(Locale.US)}")
    }
    var searchQuery by remember { mutableStateOf("") }
    var replaceQuery by remember { mutableStateOf("") }
    var showReplaceBar by remember { mutableStateOf(false) }
    var isHexSearch by remember { mutableStateOf(true) }
    var selectedByteIndex by remember(state.offset, state.bytes) { mutableStateOf<Int?>(null) }

    val bytesPerRow = if (displayMode == BinaryDisplayMode.BITS) 4 else 8
    val rows = remember(state.bytes, state.offset, bytesPerRow) {
        BinaryFileReader.formatRows(state.bytes, state.offset, bytesPerRow)
    }

    val selectedByteInfo = remember(selectedByteIndex, state.bytes, state.offset) {
        val idx = selectedByteIndex
        if (idx != null && idx in state.bytes.indices) {
            val b = state.bytes[idx]
            val u = b.toInt() and 0xFF
            val absOffset = state.offset + idx
            val asciiLabel = if (u in 32..126) "'${u.toChar()}'" else "CTRL($u)"
            "0x${absOffset.toString(16).uppercase(Locale.US)}  •  HEX: ${BinaryFileReader.byteToHex(b)}  •  BIN: ${BinaryFileReader.byteToBinaryString(b)}  •  DEC: $u  •  $asciiLabel"
        } else {
            null
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.97f)
                .fillMaxHeight(0.92f)
                .testTag("binary_reader_dialog"),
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
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("binary_reader_close_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = if (isArabic) "إغلاق" else "Close"
                            )
                        }
                        IconButton(
                            onClick = onPickFile,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("binary_reader_pick_file_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.FolderOpen,
                                contentDescription = if (isArabic) "اختيار ملف" else "Pick File",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.End
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = state.fileName.ifBlank { if (isArabic) "قارئ الملفات بالبيناري" else "Binary Reader" },
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.Default.Memory,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Text(
                            text = state.sourceLabel,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Magic header & file size badges
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = state.magicSignature.ifBlank { "Binary" },
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = "${formatByteSize(state.totalSize)} (${state.totalSize} B)",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        val rangeEnd = (state.offset + state.bytes.size - 1).coerceAtLeast(state.offset)
                        val rangeText = if (state.bytes.isEmpty()) {
                            "0 B"
                        } else {
                            "0x${state.offset.toString(16).uppercase(Locale.US)}..0x${rangeEnd.toString(16).uppercase(Locale.US)}"
                        }
                        Text(
                            text = rangeText,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    if (state.isWritable) {
                        Surface(
                            color = Color(0xFF10B981).copy(alpha = 0.16f),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = if (isArabic) "قابل للتعديل (RW)" else "Writable (RW)",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF059669),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    if (state.isDexFile && state.isWritable) {
                        AssistChip(
                            onClick = onRepairDexChecksum,
                            label = {
                                Text(
                                    text = if (isArabic) "إصلاح DEX Checksum" else "Fix DEX Checksum",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            },
                            leadingIcon = {
                                Icon(Icons.Default.Verified, contentDescription = null, modifier = Modifier.size(14.dp))
                            },
                            modifier = Modifier.testTag("binary_fix_dex_checksum_btn")
                        )
                    }
                }

                // Display Mode Switcher (Hex+ASCII / Bits 0-1 / Strings)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val modes = listOf(
                        Triple(
                            BinaryDisplayMode.HEX_ASCII,
                            if (isArabic) "Hex + ASCII" else "Hex + ASCII",
                            "mode_hex_ascii"
                        ),
                        Triple(
                            BinaryDisplayMode.BITS,
                            if (isArabic) "ثنائي (0/1)" else "Binary (0/1)",
                            "mode_bits"
                        ),
                        Triple(
                            BinaryDisplayMode.STRINGS,
                            if (isArabic) "النصوص (${state.extractedStrings.size})" else "Strings (${state.extractedStrings.size})",
                            "mode_strings"
                        )
                    )
                    modes.forEach { (mode, label, tag) ->
                        val active = displayMode == mode
                        FilterChip(
                            selected = active,
                            onClick = { displayMode = mode },
                            label = {
                                Text(
                                    text = label,
                                    fontSize = 11.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag(tag)
                        )
                    }
                }

                // Offset Jump + Search Controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = offsetInput,
                        onValueChange = { offsetInput = it },
                        singleLine = true,
                        label = { Text(if (isArabic) "الإزاحة" else "Offset", fontSize = 10.sp) },
                        textStyle = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("binary_offset_input")
                    )
                    Button(
                        onClick = {
                            val parsed = BinaryFileReader.parseOffsetInput(offsetInput)
                            if (parsed != null) {
                                onLoadPage(parsed, state.pageSize)
                            } else {
                                onCopiedNotice(if (isArabic) "صيغة الإزاحة غير صالحة (مثال: 0x100)" else "Invalid offset (e.g. 0x100)")
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("binary_offset_go_button")
                    ) {
                        Text(if (isArabic) "انتقال" else "Go", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        placeholder = {
                            Text(
                                text = if (isHexSearch) "7F 45 4C 46" else "ELF / init",
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        },
                        label = {
                            Text(
                                text = if (isArabic) "بحث داخل البيناري" else "Search Bytes",
                                fontSize = 10.sp
                            )
                        },
                        textStyle = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("binary_search_input")
                    )
                    FilterChip(
                        selected = isHexSearch,
                        onClick = { isHexSearch = !isHexSearch },
                        label = {
                            Text(
                                text = if (isHexSearch) "HEX" else "TXT",
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            )
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("binary_search_type_chip")
                    )
                    FilledTonalButton(
                        onClick = { onSearchBytes(searchQuery, isHexSearch) },
                        enabled = searchQuery.isNotBlank() && !state.isLoading,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("binary_search_button")
                    ) {
                        Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                    if (state.isWritable) {
                        FilterChip(
                            selected = showReplaceBar,
                            onClick = { showReplaceBar = !showReplaceBar },
                            label = { Text(if (isArabic) "استبدال" else "Replace", fontSize = 10.sp) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("binary_toggle_replace_chip")
                        )
                    }
                }

                // Find & Replace Bar (Hex or Text)
                if (showReplaceBar && state.isWritable) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = replaceQuery,
                            onValueChange = { replaceQuery = it },
                            singleLine = true,
                            label = { Text(if (isArabic) "استبدال بـ (${if (isHexSearch) "HEX" else "TXT"})" else "Replace with", fontSize = 10.sp) },
                            placeholder = { Text(if (isHexSearch) "00 00" else "patched", fontSize = 11.sp, fontFamily = FontFamily.Monospace) },
                            textStyle = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("binary_replace_input")
                        )
                        Button(
                            onClick = { onReplaceAllBytes(searchQuery, replaceQuery, isHexSearch) },
                            enabled = searchQuery.isNotBlank() && !state.isLoading,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("binary_replace_all_button")
                        ) {
                            Text(if (isArabic) "استبدال الكل" else "Replace All", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                // Selected byte inspector & Interactive Hex / Bit Editor
                if (selectedByteInfo != null && selectedByteIndex != null) {
                    val idx = selectedByteIndex!!
                    val currentByte = state.bytes.getOrNull(idx)
                    val absOffset = state.offset + idx

                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = selectedByteInfo,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.horizontalScroll(rememberScrollState())
                            )

                            if (state.isWritable && currentByte != null) {
                                var hexEditValue by remember(absOffset, currentByte) {
                                    mutableStateOf(BinaryFileReader.byteToHex(currentByte))
                                }
                                var editAsHex by remember { mutableStateOf(true) }

                                // 8 Binary Bit Flip Buttons (b7..b0)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (isArabic) "البتات:" else "Bits:",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    val unsigned = currentByte.toInt() and 0xFF
                                    for (bit in 7 downTo 0) {
                                        val isSet = ((unsigned ushr bit) and 1) == 1
                                        FilledTonalButton(
                                            onClick = {
                                                val toggled = unsigned xor (1 shl bit)
                                                val hex = "%02X".format(Locale.US, toggled)
                                                onEditBytes(absOffset, hex, true)
                                            },
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                            colors = ButtonDefaults.filledTonalButtonColors(
                                                containerColor = if (isSet) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                                                contentColor = if (isSet) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                            ),
                                            modifier = Modifier
                                                .height(30.dp)
                                                .testTag("binary_bit_toggle_$bit")
                                        ) {
                                            Text(
                                                text = if (isSet) "1" else "0",
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }

                                // Direct Hex / Multi-byte / ASCII Patch Row
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedTextField(
                                        value = hexEditValue,
                                        onValueChange = { hexEditValue = it },
                                        singleLine = true,
                                        label = {
                                            Text(
                                                text = if (editAsHex) "HEX (مثل: FF أو 90 00)" else "ASCII / Text",
                                                fontSize = 10.sp
                                            )
                                        },
                                        textStyle = MaterialTheme.typography.bodySmall.copy(
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 12.sp
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("binary_byte_edit_input")
                                    )
                                    FilterChip(
                                        selected = editAsHex,
                                        onClick = { editAsHex = !editAsHex },
                                        label = { Text(if (editAsHex) "HEX" else "TXT", fontSize = 10.sp) }
                                    )
                                    Button(
                                        onClick = { onEditBytes(absOffset, hexEditValue, editAsHex) },
                                        enabled = hexEditValue.isNotEmpty() && !state.isLoading,
                                        contentPadding = PaddingValues(horizontal = 10.dp),
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("binary_apply_patch_button")
                                    ) {
                                        Text(if (isArabic) "حفظ البايت" else "Patch", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }

                // Dark Console Binary Viewport
                Surface(
                    color = Color(0xFF020617),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    when {
                        state.isLoading -> {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                            }
                        }
                        state.errorMessage != null -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(20.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.WarningAmber,
                                        contentDescription = null,
                                        tint = Color(0xFFF59E0B),
                                        modifier = Modifier.size(36.dp)
                                    )
                                    Text(
                                        text = state.errorMessage,
                                        color = Color(0xFFE2E8F0),
                                        fontSize = 12.sp,
                                        textAlign = TextAlign.Center
                                    )
                                    OutlinedButton(onClick = onPickFile) {
                                        Text(if (isArabic) "اختيار ملف من الجهاز" else "Pick File from Device")
                                    }
                                }
                            }
                        }
                        displayMode == BinaryDisplayMode.STRINGS -> {
                            if (state.extractedStrings.isEmpty()) {
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text(
                                        text = if (isArabic) "لم يتم العثور على نصوص مقروءة." else "No printable ASCII strings found.",
                                        color = Color(0xFF94A3B8),
                                        fontSize = 12.sp
                                    )
                                }
                            } else {
                                LazyColumn(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    itemsIndexed(state.extractedStrings) { _, item ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { onLoadPage(item.offset, state.pageSize) }
                                                .padding(vertical = 3.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "0x${item.offset.toString(16).uppercase(Locale.US).padStart(8, '0')}",
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 11.sp,
                                                color = Color(0xFF38BDF8)
                                            )
                                            Spacer(modifier = Modifier.width(10.dp))
                                            Text(
                                                text = item.value,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 12.sp,
                                                color = Color(0xFF34D399),
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        rows.isEmpty() -> {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(
                                    text = if (isArabic) "الملف فارغ (0 بايت)." else "Empty file (0 bytes).",
                                    color = Color(0xFF94A3B8),
                                    fontSize = 12.sp
                                )
                            }
                        }
                        else -> {
                            val horizontalScroll = rememberScrollState()
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .horizontalScroll(horizontalScroll)
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                itemsIndexed(rows) { rowIdx, row ->
                                    val rowStartInPage = rowIdx * bytesPerRow
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(vertical = 1.dp)
                                    ) {
                                        Text(
                                            text = row.offset.toString(16).uppercase(Locale.US).padStart(8, '0'),
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp,
                                            color = Color(0xFF38BDF8)
                                        )
                                        Spacer(modifier = Modifier.width(10.dp))

                                        if (displayMode == BinaryDisplayMode.HEX_ASCII) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                                for (col in 0 until bytesPerRow) {
                                                    val globalIdx = rowStartInPage + col
                                                    if (col < row.bytes.size) {
                                                        val isSelected = selectedByteIndex == globalIdx
                                                        val b = row.bytes[col]
                                                        val isZero = (b.toInt() and 0xFF) == 0
                                                        Text(
                                                            text = BinaryFileReader.byteToHex(b),
                                                            fontFamily = FontFamily.Monospace,
                                                            fontSize = 12.sp,
                                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                                            color = when {
                                                                isSelected -> Color(0xFF020617)
                                                                isZero -> Color(0xFF64748B)
                                                                else -> Color(0xFFE2E8F0)
                                                            },
                                                            modifier = Modifier
                                                                .background(
                                                                    color = if (isSelected) Color(0xFFFACC15) else Color.Transparent,
                                                                    shape = RoundedCornerShape(3.dp)
                                                                )
                                                                .clickable { selectedByteIndex = globalIdx }
                                                                .padding(horizontal = 2.dp, vertical = 1.dp)
                                                        )
                                                    } else {
                                                        Text(
                                                            text = "  ",
                                                            fontFamily = FontFamily.Monospace,
                                                            fontSize = 12.sp,
                                                            modifier = Modifier.padding(horizontal = 2.dp, vertical = 1.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        } else {
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                for (col in 0 until bytesPerRow) {
                                                    val globalIdx = rowStartInPage + col
                                                    if (col < row.bytes.size) {
                                                        val isSelected = selectedByteIndex == globalIdx
                                                        val b = row.bytes[col]
                                                        Text(
                                                            text = BinaryFileReader.byteToBinaryString(b),
                                                            fontFamily = FontFamily.Monospace,
                                                            fontSize = 11.sp,
                                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                                            color = if (isSelected) Color(0xFF020617) else Color(0xFFA7F3D0),
                                                            modifier = Modifier
                                                                .background(
                                                                    color = if (isSelected) Color(0xFFFACC15) else Color.Transparent,
                                                                    shape = RoundedCornerShape(3.dp)
                                                                )
                                                                .clickable { selectedByteIndex = globalIdx }
                                                                .padding(horizontal = 2.dp, vertical = 1.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        Spacer(modifier = Modifier.width(12.dp))
                                        Text(
                                            text = "|${row.asciiColumn}|",
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 12.sp,
                                            color = Color(0xFFFDE68A)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Footer Pagination + Copy Dump
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val canPrev = state.offset > 0L && !state.isLoading
                        val canNext = (state.offset + state.bytes.size) < state.totalSize && !state.isLoading

                        IconButton(
                            onClick = { onLoadPage(0L, state.pageSize) },
                            enabled = canPrev,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.Default.FirstPage, contentDescription = "First Page")
                        }
                        IconButton(
                            onClick = { onLoadPage((state.offset - state.pageSize).coerceAtLeast(0L), state.pageSize) },
                            enabled = canPrev,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous Page")
                        }
                        IconButton(
                            onClick = { onLoadPage(state.offset + state.pageSize, state.pageSize) },
                            enabled = canNext,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next Page")
                        }
                        IconButton(
                            onClick = {
                                val lastOffset = ((state.totalSize - 1L).coerceAtLeast(0L) / state.pageSize) * state.pageSize
                                onLoadPage(lastOffset, state.pageSize)
                            },
                            enabled = canNext,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.Default.LastPage, contentDescription = "Last Page")
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val nextPageSize = when (state.pageSize) {
                            256 -> 512
                            512 -> 1024
                            else -> 256
                        }
                        OutlinedButton(
                            onClick = { onLoadPage(state.offset, nextPageSize) },
                            contentPadding = PaddingValues(horizontal = 10.dp),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Text("${state.pageSize} B", fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                        }

                        Button(
                            onClick = {
                                val text = if (displayMode == BinaryDisplayMode.STRINGS) {
                                    state.extractedStrings.joinToString("\n") {
                                        "0x${it.offset.toString(16).uppercase(Locale.US).padStart(8, '0')}: ${it.value}"
                                    }
                                } else {
                                    BinaryFileReader.formatFullDumpText(
                                        bytes = state.bytes,
                                        baseOffset = state.offset,
                                        mode = displayMode,
                                        bytesPerRow = bytesPerRow
                                    )
                                }
                                if (text.isNotEmpty()) {
                                    clipboard.setText(AnnotatedString(text))
                                    onCopiedNotice(if (isArabic) "تم نسخ القراءة البينارية." else "Binary dump copied.")
                                }
                            },
                            enabled = state.bytes.isNotEmpty(),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("copy_binary_dump_button")
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (isArabic) "نسخ" else "Copy", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

private fun formatByteSize(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.2f MB", mb)
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f GB", gb)
}
