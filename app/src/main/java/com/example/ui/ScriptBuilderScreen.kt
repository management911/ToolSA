package com.example.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ClearAll
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.ScriptCommandStep
import com.example.data.ScriptValidationSeverity

private val ValidatorGreen = Color(0xFF10B981)
private val ValidatorAmber = Color(0xFFF59E0B)
private val ValidatorRed = Color(0xFFEF4444)

@Composable
fun ScriptBuilderPanel(
    viewModel: RomViewModel,
    appLanguage: String,
    modifier: Modifier = Modifier
) {
    val isArabic = appLanguage == "ar"
    val steps by viewModel.scriptSteps.collectAsStateWithLifecycle()
    val validation by viewModel.scriptValidation.collectAsStateWithLifecycle()
    val logs by viewModel.scriptExecutionLogs.collectAsStateWithLifecycle()
    val isExecuting by viewModel.isExecutingScript.collectAsStateWithLifecycle()

    var newCommandInput by remember { mutableStateOf("") }
    var draggingStepId by remember { mutableStateOf<String?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    val itemHeights = remember { mutableStateMapOf<String, Int>() }
    val currentStepsState by rememberUpdatedState(steps)

    val exportScriptLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/x-shellscript")
    ) { uri: Uri? ->
        uri?.let { viewModel.exportValidatedScript(it) }
    }

    val paletteBlocks = remember {
        listOf(
            "uname -a" to "Kernel",
            "id" to "User ID",
            "df -h" to "Storage",
            "cat /proc/version" to "Proc Ver",
            "ls -la /vendor/lib64" to "vendor/lib64",
            "getprop ro.build.version.release" to "Android Ver",
            "echo \"Verification Complete\"" to "Echo"
        )
    }

    val (statusColor, statusIcon, statusTitle) = when (validation.overallSeverity) {
        ScriptValidationSeverity.VALID -> Triple(
            ValidatorGreen,
            Icons.Default.CheckCircle,
            if (isArabic) "آمن وصالح للتنفيذ" else "Validated • Safe"
        )
        ScriptValidationSeverity.WARNING -> Triple(
            ValidatorAmber,
            Icons.Default.Warning,
            if (isArabic) "تحذيرات قبل التنفيذ" else "Warnings Detected"
        )
        ScriptValidationSeverity.SYNTAX_ERROR -> Triple(
            ValidatorRed,
            Icons.Default.ErrorOutline,
            if (isArabic) "خطأ في صياغة الأوامر" else "Syntax Error"
        )
        ScriptValidationSeverity.BLOCKED_DANGEROUS -> Triple(
            ValidatorRed,
            Icons.Default.Block,
            if (isArabic) "محظور: عملية خطرة على الجذر /" else "Blocked • Root Safety Violation"
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("script_builder_panel"),
        contentPadding = PaddingValues(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Command Palette & Input Row
        item(key = "palette_and_input") {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (isArabic) "مكتبة أوامر السحب والإفلات" else "Drag-and-Drop Script Sequencer",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        paletteBlocks.forEach { (cmd, label) ->
                            AssistChip(
                                onClick = { viewModel.addScriptStep(cmd, label) },
                                label = {
                                    Text(
                                        text = "+ $label",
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
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = newCommandInput,
                            onValueChange = { newCommandInput = it },
                            singleLine = true,
                            placeholder = {
                                Text(
                                    text = if (isArabic) "أدخل أمر Shell لإضافته..." else "Add shell command block...",
                                    fontSize = 12.sp
                                )
                            },
                            textStyle = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("script_step_input")
                        )

                        Button(
                            onClick = {
                                if (newCommandInput.isNotBlank()) {
                                    viewModel.addScriptStep(newCommandInput)
                                    newCommandInput = ""
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("add_script_step_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = if (isArabic) "إضافة خطوة" else "Add Step",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        // Validation Status Banner
        item(key = "validation_banner") {
            Surface(
                color = statusColor.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, statusColor.copy(alpha = 0.55f)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("script_validation_banner")
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = statusIcon,
                            contentDescription = statusTitle,
                            tint = statusColor,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = statusTitle,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = statusColor
                        )
                    }
                    Text(
                        text = validation.summary,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    validation.issues.forEach { issue ->
                        val issueColor = when (issue.severity) {
                            ScriptValidationSeverity.WARNING -> ValidatorAmber
                            ScriptValidationSeverity.VALID -> ValidatorGreen
                            else -> ValidatorRed
                        }
                        Text(
                            text = "• ${issue.message}",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = issueColor
                        )
                    }
                }
            }
        }

        // Reorderable Command Sequence Cards
        if (steps.isEmpty()) {
            item(key = "empty_steps") {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (isArabic) "لا توجد أوامر في التسلسل. أضف أوامر من المكتبة أعلاه." else "No commands in sequence. Tap a preset or enter a command above.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            itemsIndexed(steps, key = { _, step -> step.id }) { index, step ->
                val isDragging = draggingStepId == step.id
                val stepIssues = validation.issues.filter { it.stepId == step.id }
                val hasStepError = stepIssues.any {
                    it.severity == ScriptValidationSeverity.BLOCKED_DANGEROUS ||
                        it.severity == ScriptValidationSeverity.SYNTAX_ERROR
                }

                DraggableScriptStepCard(
                    index = index,
                    totalCount = steps.size,
                    step = step,
                    hasError = hasStepError,
                    isDragging = isDragging,
                    dragOffsetY = if (isDragging) dragOffsetY else 0f,
                    onHeightMeasured = { h -> itemHeights[step.id] = h },
                    onDragStart = {
                        draggingStepId = step.id
                        dragOffsetY = 0f
                    },
                    onDragDelta = { deltaY ->
                        if (draggingStepId == step.id) {
                            dragOffsetY += deltaY
                            val listSnapshot = currentStepsState
                            val curIdx = listSnapshot.indexOfFirst { it.id == step.id }
                            if (curIdx != -1) {
                                val curHeight = (itemHeights[step.id] ?: 160).coerceAtLeast(80)
                                if (dragOffsetY > curHeight * 0.55f && curIdx < listSnapshot.lastIndex) {
                                    viewModel.moveScriptStep(curIdx, curIdx + 1)
                                    dragOffsetY -= curHeight
                                } else if (dragOffsetY < -curHeight * 0.55f && curIdx > 0) {
                                    viewModel.moveScriptStep(curIdx, curIdx - 1)
                                    dragOffsetY += curHeight
                                }
                            }
                        }
                    },
                    onDragEnd = {
                        draggingStepId = null
                        dragOffsetY = 0f
                    },
                    onMoveUp = { if (index > 0) viewModel.moveScriptStep(index, index - 1) },
                    onMoveDown = { if (index < steps.lastIndex) viewModel.moveScriptStep(index, index + 1) },
                    onToggleEnabled = { viewModel.toggleScriptStep(step.id) },
                    onCommandChanged = { updatedCmd -> viewModel.updateScriptStepCommand(step.id, updatedCmd) },
                    onRemove = { viewModel.removeScriptStep(step.id) }
                )
            }
        }

        // Generated Script Preview & Execution Actions
        item(key = "script_actions_and_preview") {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = if (isArabic) "معاينة السكربت المجمع" else "Generated Script Preview",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Surface(
                        color = Color(0xFF0C0C0D),
                        border = BorderStroke(1.dp, Color(0xFF27272A)),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = validation.generatedScript.trimEnd(),
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = Color(0xFFE4E4E7),
                            modifier = Modifier.padding(10.dp)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { viewModel.executeValidatedScript() },
                            enabled = validation.isExecutable && !isExecuting,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (validation.isExecutable) ValidatorGreen else ValidatorRed,
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("execute_sequenced_script_button")
                        ) {
                            if (isExecuting) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    color = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (isArabic) "تشغيل السكربت" else "Run Script",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                exportScriptLauncher.launch("toolsSA_script_${System.currentTimeMillis()}.sh")
                            },
                            enabled = validation.isExecutable && !isExecuting,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("export_script_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.SaveAlt,
                                contentDescription = if (isArabic) "تصدير .sh" else "Export .sh",
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        OutlinedButton(
                            onClick = { viewModel.clearScriptSteps() },
                            enabled = !isExecuting && steps.isNotEmpty(),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("clear_script_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.ClearAll,
                                contentDescription = if (isArabic) "مسح الكل" else "Clear All",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        // Execution Output Console
        if (logs.isNotEmpty()) {
            item(key = "script_output_console") {
                Surface(
                    color = Color(0xFF0C0C0D),
                    border = BorderStroke(1.dp, Color(0xFF27272A)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = if (isArabic) "مخرجات التنفيذ" else "Execution Output",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = ValidatorGreen
                        )
                        logs.forEach { line ->
                            Text(
                                text = line,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                color = when {
                                    line.startsWith("[BLOCKED]") || line.startsWith("[stderr]") || line.startsWith("[error]") -> ValidatorRed
                                    line.startsWith("$") -> ValidatorGreen
                                    else -> Color(0xFFD4D4D8)
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DraggableScriptStepCard(
    index: Int,
    totalCount: Int,
    step: ScriptCommandStep,
    hasError: Boolean,
    isDragging: Boolean,
    dragOffsetY: Float,
    onHeightMeasured: (Int) -> Unit,
    onDragStart: () -> Unit,
    onDragDelta: (Float) -> Unit,
    onDragEnd: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onToggleEnabled: () -> Unit,
    onCommandChanged: (String) -> Unit,
    onRemove: () -> Unit
) {
    val borderColor = when {
        hasError -> ValidatorRed
        isDragging -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
    }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (isDragging) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(if (isDragging || hasError) 1.5.dp else 1.dp, borderColor),
        shape = RoundedCornerShape(12.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = if (isDragging) 10.dp else 2.dp),
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(if (isDragging) 10f else 0f)
            .graphicsLayer {
                translationY = dragOffsetY
                alpha = if (step.isEnabled) 1f else 0.55f
            }
            .onGloballyPositioned { coords ->
                onHeightMeasured(coords.size.height)
            }
            .testTag("script_step_card_$index")
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    // Drag handle for direct vertical drag reordering
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .background(
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                                RoundedCornerShape(10.dp)
                            )
                            .pointerInput(step.id) {
                                detectDragGestures(
                                    onDragStart = { onDragStart() },
                                    onDragEnd = { onDragEnd() },
                                    onDragCancel = { onDragEnd() },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        onDragDelta(dragAmount.y)
                                    }
                                )
                            }
                            .testTag("drag_handle_${step.id}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.DragIndicator,
                            contentDescription = "Drag to reorder step ${index + 1}",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "#${index + 1} ${step.label.ifBlank { "Command" }}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (hasError) ValidatorRed else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Hold & drag handle to reorder",
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onMoveUp,
                        enabled = index > 0,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.Default.ArrowUpward,
                            contentDescription = "Move step up",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = onMoveDown,
                        enabled = index < totalCount - 1,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.Default.ArrowDownward,
                            contentDescription = "Move step down",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Switch(
                        checked = step.isEnabled,
                        onCheckedChange = { onToggleEnabled() }
                    )
                    IconButton(
                        onClick = onRemove,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Remove step",
                            tint = ValidatorRed,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            OutlinedTextField(
                value = step.command,
                onValueChange = onCommandChanged,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("step_command_field_$index")
            )
        }
    }
}
