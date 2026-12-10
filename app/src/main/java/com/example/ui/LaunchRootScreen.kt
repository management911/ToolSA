package com.example.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale

@Composable
fun LaunchRootScreen(
    viewModel: RomViewModel,
    appLanguage: String
) {
    val context = LocalContext.current
    val isRtl = appLanguage == "ar"

    val kernelStatus by viewModel.kernelStatus.collectAsStateWithLifecycle()
    val showKernelPrompt by viewModel.showKernelInstallPrompt.collectAsStateWithLifecycle()
    val isDownloading by viewModel.isDownloadingApk.collectAsStateWithLifecycle()
    val downloadProgress by viewModel.apkDownloadProgress.collectAsStateWithLifecycle()
    val downloadTarget by viewModel.apkDownloadTarget.collectAsStateWithLifecycle()
    val logs by viewModel.launchRootLogs.collectAsStateWithLifecycle()
    val customKernels by viewModel.customKernels.collectAsStateWithLifecycle()
    val selectedKernelId by viewModel.selectedLaunchKernelId.collectAsStateWithLifecycle()
    val shizukuStatus by viewModel.shizukuStatus.collectAsStateWithLifecycle()

    val activeCustomKernel = remember(customKernels, selectedKernelId) {
        customKernels.firstOrNull { it.id == selectedKernelId }
    }

    var showAddUrlDialog by remember { mutableStateOf(false) }
    var urlKernelName by remember { mutableStateOf("") }
    var urlKernelLink by remember { mutableStateOf("") }
    var urlError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        viewModel.refreshKernelEnvironment()
        viewModel.refreshShizukuStatus()
    }

    val importKernelLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            val fileName = resolveDisplayName(context, it) ?: "imported_kernel.apk"
            viewModel.importKernelFromDevice(it, fileName)
        }
    }

    fun openExternalUrl(url: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {}
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .testTag("launch_root_screen"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // DFRoot-Style Launch Root Hero Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    horizontalAlignment = if (isRtl) Alignment.End else Alignment.Start
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = "DFRoot • KernelSU",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "Launch Root",
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Icon(
                                imageVector = Icons.Default.RocketLaunch,
                                contentDescription = "Launch Root",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Text(
                        text = if (isRtl) {
                            "قائمة استيراد وتشغيل بيئة الروت على غرار DFRoot. عند الضغط على Launch Root يتم فحص النواة وطلب تثبيت الكيرنال المحدد أو KernelSU v3.3.1 تلقائياً."
                        } else {
                            "DFRoot-style root & kernel import launcher. Pressing Launch Root checks your kernel environment and prompts to install the selected kernel or KernelSU v3.3.1."
                        },
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = if (isRtl) TextAlign.End else TextAlign.Start,
                        lineHeight = 19.sp
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    // Live Kernel Environment Badges
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StatusChip(
                            label = "Kernel",
                            value = kernelStatus.kernelVersion.take(14),
                            isPositive = true,
                            modifier = Modifier.weight(1f)
                        )
                        StatusChip(
                            label = "Arch",
                            value = kernelStatus.architecture,
                            isPositive = true,
                            modifier = Modifier.weight(1f)
                        )
                        StatusChip(
                            label = "KernelSU",
                            value = if (kernelStatus.isKernelSuInstalled) "مثبت ✓" else "غير مثبت",
                            isPositive = kernelStatus.isKernelSuInstalled,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Active Kernel Indicator
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (activeCustomKernel != null) {
                                TextButton(
                                    onClick = { viewModel.selectLaunchKernel(null) },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Text("استعادة الافتراضي", fontSize = 11.sp)
                                }
                            } else {
                                Text(
                                    text = "افتراضي",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Text(
                                text = "الكيرنال النشط: ${activeCustomKernel?.name ?: "KernelSU v3.3.1 (32680)"}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // Primary Launch Root Button
                    Button(
                        onClick = { viewModel.onLaunchRootPressed() },
                        enabled = !isDownloading,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 54.dp)
                            .testTag("launch_root_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.RocketLaunch,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Launch Root",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    if (kernelStatus.isKernelSuInstalled) {
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = { viewModel.openInstalledKernelSu() },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("open_installed_kernelsu_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "فتح تطبيق KernelSU المثبت",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }
        }

        // Shizuku Permission & Service Card
        item {
            ShizukuPermissionCard(
                status = shizukuStatus,
                isRtl = isRtl,
                onRefresh = { viewModel.refreshShizukuStatus() },
                onRequestPermission = { viewModel.requestShizukuPermission() },
                onOpenShizuku = { viewModel.openShizukuManager() }
            )
        }

        // Download Progress Card
        if (isDownloading) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${(downloadProgress * 100).toInt()}%",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "جاري تحميل $downloadTarget...",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false).padding(start = 8.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        if (downloadProgress > 0f) {
                            LinearProgressIndicator(
                                progress = { downloadProgress },
                                modifier = Modifier.fillMaxWidth().height(8.dp)
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth().height(8.dp)
                            )
                        }
                    }
                }
            }
        }

        // Import Kernel from Device & Add Kernel from URL Section
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = if (isRtl) Arrangement.End else Arrangement.Start,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isRtl) "استيراد وإضافة كيرنال مخصص" else "Import & Add Custom Kernel",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(
                            imageVector = Icons.Default.AddLink,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }

                    Text(
                        text = "يمكنك استيراد ملف كيرنال مباشرة من ذاكرة الجهاز (APK / boot.img / AnyKernel ZIP) أو إضافة كيرنال عبر رابط مباشر.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = if (isRtl) TextAlign.End else TextAlign.Start,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Import Kernel from Device Button
                        Button(
                            onClick = { importKernelLauncher.launch(arrayOf("*/*")) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 52.dp)
                                .testTag("import_kernel_device_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.UploadFile,
                                contentDescription = "استيراد كيرنال من الجهاز",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "استيراد من الجهاز",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }

                        // Add Kernel from URL Button
                        OutlinedButton(
                            onClick = {
                                urlError = null
                                showAddUrlDialog = true
                            },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 52.dp)
                                .testTag("add_kernel_url_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Link,
                                contentDescription = "إضافة كيرنال من رابط",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "إضافة من رابط",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }

                    // Custom Imported / Linked Kernels List
                    if (customKernels.isNotEmpty()) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                        Text(
                            text = "الكيرنالات المستوردة والمضافة (${customKernels.size})",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.End,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            customKernels.forEach { entry ->
                                CustomKernelItemCard(
                                    entry = entry,
                                    isSelectedForLaunch = entry.id == selectedKernelId,
                                    isBusy = isDownloading,
                                    onSelectForLaunch = {
                                        viewModel.selectLaunchKernel(
                                            if (entry.id == selectedKernelId) null else entry.id
                                        )
                                    },
                                    onInstallOrApply = { viewModel.installOrApplyCustomKernel(entry) },
                                    onDelete = { viewModel.removeCustomKernel(entry.id) }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Built-in KernelSU & DFRoot Reference Packages
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = if (isRtl) Arrangement.End else Arrangement.Start,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isRtl) "حزم الكيرنال الرسمية (KernelSU / DFRoot)" else "Official Kernel & DFRoot Packages",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(
                            imageVector = Icons.Default.DownloadForOffline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }

                    PackageImportCard(
                        title = "KernelSU v3.3.1 (32680)",
                        subtitle = if (isRtl) {
                            "حزمة الكيرنال الرسمية (GKI 2.0 / 5.10+) لتشغيل صلاحيات الروت على مستوى النواة."
                        } else {
                            "Official KernelSU v3.3.1 manager package (GKI 2.0 / 5.10+)."
                        },
                        fileName = RomViewModel.KERNELSU_APK_NAME,
                        badge = "GKI APK",
                        isDownloading = isDownloading && downloadTarget == RomViewModel.KERNELSU_APK_NAME,
                        installTestTag = "install_kernelsu_direct_button",
                        openLinkTestTag = "open_kernelsu_link_button",
                        isSelectedAsActive = activeCustomKernel == null,
                        setActiveTestTag = "set_kernelsu_331_active_button",
                        onSetActiveClick = { viewModel.selectLaunchKernel(null) },
                        onInstallClick = {
                            viewModel.downloadAndInstallApk(
                                url = RomViewModel.KERNELSU_APK_URL,
                                fileName = RomViewModel.KERNELSU_APK_NAME
                            )
                        },
                        onOpenLinkClick = { openExternalUrl(RomViewModel.KERNELSU_APK_URL) }
                    )

                    PackageImportCard(
                        title = "Samsung 5.4.286 (KernelSU v0.9.5)",
                        subtitle = if (isRtl) {
                            "الإصدار الرسمي الداعم لنواة سامسونج 5.4.286 (Non-GKI / GKI 1.0) مع صلاحيات الروت على مستوى النواة."
                        } else {
                            "Official KernelSU Non-GKI v0.9.5 manager for Samsung Linux 5.4.286 kernels."
                        },
                        fileName = RomViewModel.SAMSUNG_54286_KSU_APK_NAME,
                        badge = "5.4.286 Non-GKI",
                        isDownloading = isDownloading && downloadTarget == RomViewModel.SAMSUNG_54286_KSU_APK_NAME,
                        installTestTag = "install_samsung_54286_ksu_button",
                        openLinkTestTag = "open_samsung_54286_ksu_link_button",
                        isSelectedAsActive = activeCustomKernel?.id == "preset_samsung_54286_ksu_095",
                        setActiveTestTag = "set_samsung_54286_active_button",
                        onSetActiveClick = { viewModel.selectSamsung54286NonGkiKernel() },
                        onInstallClick = {
                            viewModel.downloadAndInstallApk(
                                url = RomViewModel.SAMSUNG_54286_KSU_APK_URL,
                                fileName = RomViewModel.SAMSUNG_54286_KSU_APK_NAME
                            )
                        },
                        onOpenLinkClick = { openExternalUrl(RomViewModel.SAMSUNG_54286_KSU_APK_URL) }
                    )

                    PackageImportCard(
                        title = "KernelSU-Next (Samsung 5.4 + SuSFS)",
                        subtitle = if (isRtl) {
                            "فرع KernelSU-Next الرسمي الداعم لنواة 4.4 – 5.4 (Non-GKI) وإخفاء الروت SuSFS لأجهزة سامسونج."
                        } else {
                            "KernelSU-Next manager with Non-GKI 5.4.x and SuSFS root-hiding support."
                        },
                        fileName = "KernelSU-Next/releases/latest (.apk)",
                        badge = "5.4 + SuSFS",
                        isDownloading = isDownloading && downloadTarget == "KernelSU-Next",
                        installTestTag = "install_kernelsu_next_button",
                        openLinkTestTag = "open_kernelsu_next_link_button",
                        onInstallClick = {
                            viewModel.downloadAndInstallLatestGitHubApk(
                                releasesApiUrl = RomViewModel.KERNELSUNEXT_LATEST_API_URL,
                                fallbackBrowserUrl = RomViewModel.KERNELSUNEXT_RELEASES_URL,
                                targetLabel = "KernelSU-Next"
                            )
                        },
                        onOpenLinkClick = { openExternalUrl(RomViewModel.KERNELSUNEXT_RELEASES_URL) }
                    )

                    // Samsung 5.4.286 Per-Model Boot/AnyKernel3 Notice & Repository Card
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.4f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("samsung_54286_device_kernel_card")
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
                                Surface(
                                    color = Color(0xFFF59E0B).copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = "Non-GKI Per-Model",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFFFBBF24),
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                                Text(
                                    text = if (isRtl) {
                                        "حزم بوت سامسونج 5.4.286 (حسب الموديل)"
                                    } else {
                                        "Samsung 5.4.286 Boot / AnyKernel3 Builds"
                                    },
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }

                            Text(
                                text = if (isRtl) {
                                    "نواة لينوكس 5.4.286 على سامسونج هي نواة Non-GKI، لذا يختلف ملف boot.img أو AnyKernel3.zip أو .tar حسب موديل جهازك (مثل Exynos 2100 / A52s / A23 / S20 FE). تصفح مستودع Samsung_KernelSU_SUSFS أو استورد ملف موديلك مباشرة."
                                } else {
                                    "Linux 5.4.286 on Samsung is Non-GKI, so boot.img / AnyKernel3.zip / Odin .tar builds are device-specific (e.g. Exynos 2100, A52s, A23, S20 FE). Browse Samsung_KernelSU_SUSFS or import your device's file."
                                },
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = if (isRtl) TextAlign.End else TextAlign.Start,
                                lineHeight = 16.sp,
                                modifier = Modifier.fillMaxWidth()
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { openExternalUrl(RomViewModel.SAMSUNG_KERNELSU_SUSFS_RELEASES_URL) },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("open_samsung_susfs_repo_button")
                                ) {
                                    Icon(Icons.Default.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = if (isRtl) "مستودع سامسونج" else "Samsung Builds",
                                        fontSize = 11.sp,
                                        maxLines = 1
                                    )
                                }

                                Button(
                                    onClick = { importKernelLauncher.launch(arrayOf("*/*")) },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .weight(1.2f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("import_samsung_54286_file_button")
                                ) {
                                    Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = if (isRtl) "استيراد ملف 5.4.286" else "Import 5.4.286 File",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    PackageImportCard(
                        title = "itel A70 (A665L) • Magisk Root",
                        subtitle = if (isRtl) {
                            "جهاز itel A70 (معالج Unisoc T603 ونواة 5.4.286 Non-GKI) لا يملك مصدر كيرنال مفتوح لـ KernelSU؛ الطريقة المعتمدة للروت هي ترقيع ملف boot.img المستخرج من روم A665L عبر Magisk الرسمي."
                        } else {
                            "itel A70 (A665L, Unisoc T603, Linux 5.4.286 Non-GKI) has no public KernelSU source tree; root by patching stock A665L boot.img with official Magisk."
                        },
                        fileName = "topjohnwu/Magisk/releases/latest (.apk)",
                        badge = "A665L • 5.4.286",
                        isDownloading = isDownloading && downloadTarget == "Magisk (itel A70)",
                        installTestTag = "install_itel_a70_magisk_button",
                        openLinkTestTag = "open_itel_a70_magisk_link_button",
                        onInstallClick = {
                            viewModel.downloadAndInstallLatestGitHubApk(
                                releasesApiUrl = RomViewModel.MAGISK_LATEST_API_URL,
                                fallbackBrowserUrl = RomViewModel.MAGISK_RELEASES_URL,
                                targetLabel = "Magisk (itel A70)"
                            )
                        },
                        onOpenLinkClick = { openExternalUrl(RomViewModel.MAGISK_RELEASES_URL) }
                    )

                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.4f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("itel_a70_unisoc_tools_card")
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
                                Surface(
                                    color = Color(0xFF10B981).copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = "Unisoc T603",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFF34D399),
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                                Text(
                                    text = if (isRtl) {
                                        "أدوات روت itel A70 (A665L)"
                                    } else {
                                        "itel A70 (A665L) Root Tools"
                                    },
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }

                            Text(
                                text = if (isRtl) {
                                    "1) افتح البوتلودر لأجهزة Unisoc (ثغرة CVE-2022-38694 أو fastboot).\n2) استخرج boot.img من حزمة .pac المطابقة لإصدار A665L ثم استورده هنا لفحصه وترقيعه وتفليشه."
                                } else {
                                    "1) Unlock the Unisoc bootloader (CVE-2022-38694 exploit / fastboot).\n2) Extract boot.img from your matching A665L .pac firmware and import it here to analyze, patch, and flash."
                                },
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = if (isRtl) TextAlign.End else TextAlign.Start,
                                lineHeight = 16.sp,
                                modifier = Modifier.fillMaxWidth()
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { openExternalUrl(RomViewModel.ITEL_A70_UNLOCK_REPO_URL) },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("open_itel_a70_unlock_repo_button")
                                ) {
                                    Icon(Icons.Default.LockOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = if (isRtl) "فك بوتلودر Unisoc" else "Unisoc Unlock",
                                        fontSize = 11.sp,
                                        maxLines = 1
                                    )
                                }

                                Button(
                                    onClick = { importKernelLauncher.launch(arrayOf("*/*")) },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .weight(1.2f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("import_itel_a70_boot_button")
                                ) {
                                    Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = if (isRtl) "استيراد boot.img" else "Import boot.img",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    PackageImportCard(
                        title = "DFRoot v4.7 Launcher",
                        subtitle = "أداة DFRoot المرجعية لتشغيل بيئة الروت واستدعاء مثبت الكيرنال.",
                        fileName = RomViewModel.DFROOT_APK_NAME,
                        badge = "DFRoot APK",
                        isDownloading = isDownloading && downloadTarget == RomViewModel.DFROOT_APK_NAME,
                        installTestTag = "install_dfroot_button",
                        openLinkTestTag = "open_dfroot_link_button",
                        onInstallClick = {
                            viewModel.downloadAndInstallApk(
                                url = RomViewModel.DFROOT_APK_URL,
                                fileName = RomViewModel.DFROOT_APK_NAME
                            )
                        },
                        onOpenLinkClick = { openExternalUrl(RomViewModel.DFROOT_APK_URL) }
                    )
                }
            }
        }

        // Launch Root Console Output
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF09090B)),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 180.dp, max = 280.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Launch Root Console",
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF9E9EA9)
                        )
                        Icon(
                            imageVector = Icons.Default.Terminal,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    HorizontalDivider(
                        color = Color(0xFF27272A),
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(logs) { line ->
                            val lineColor = when {
                                line.startsWith("[+]") || line.startsWith("[🎉]") -> Color(0xFF34D399)
                                line.startsWith("[-]") -> Color(0xFFF87171)
                                line.startsWith("[!]") -> Color(0xFFFBBF24)
                                else -> Color(0xFFE4E4E7)
                            }
                            Text(
                                text = line,
                                color = lineColor,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                lineHeight = 16.sp
                            )
                        }
                    }
                }
            }
        }
    }

    // Add Kernel from URL Dialog
    if (showAddUrlDialog) {
        AlertDialog(
            onDismissRequest = { showAddUrlDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            icon = {
                Icon(
                    imageVector = Icons.Default.AddLink,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(32.dp)
                )
            },
            title = {
                Text(
                    text = "إضافة كيرنال من رابط",
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    textAlign = TextAlign.Center
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "أدخل رابط التحميل المباشر للكيرنال (يدعم ملفات .apk و .img و .zip مثل AnyKernel3 أو KernelSU).",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.End
                    )

                    OutlinedTextField(
                        value = urlKernelName,
                        onValueChange = { urlKernelName = it },
                        label = { Text("اسم الكيرنال (اختياري)") },
                        placeholder = { Text("مثال: KernelSU Custom أو AnyKernel3") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("kernel_url_name_input")
                    )

                    OutlinedTextField(
                        value = urlKernelLink,
                        onValueChange = {
                            urlKernelLink = it
                            urlError = null
                        },
                        label = { Text("رابط الكيرنال (URL)") },
                        placeholder = { Text("https://github.com/.../kernel.apk") },
                        isError = urlError != null,
                        supportingText = urlError?.let { err -> { Text(err) } },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("kernel_url_input")
                    )

                    OutlinedButton(
                        onClick = {
                            val trimmed = urlKernelLink.trim()
                            if (!trimmed.startsWith("http://", true) && !trimmed.startsWith("https://", true)) {
                                urlError = "يجب أن يبدأ الرابط بـ https:// أو http://"
                            } else {
                                viewModel.addKernelFromUrl(urlKernelName, trimmed, autoInstall = true)
                                urlKernelName = ""
                                urlKernelLink = ""
                                showAddUrlDialog = false
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("add_and_install_kernel_url_button")
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("إضافة وتحميل/تثبيت مباشرة", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = urlKernelLink.trim()
                        if (!trimmed.startsWith("http://", true) && !trimmed.startsWith("https://", true)) {
                            urlError = "يجب أن يبدأ الرابط بـ https:// أو http://"
                        } else {
                            viewModel.addKernelFromUrl(urlKernelName, trimmed, autoInstall = false)
                            urlKernelName = ""
                            urlKernelLink = ""
                            showAddUrlDialog = false
                        }
                    },
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("confirm_add_kernel_url_button")
                ) {
                    Text("إضافة للقائمة", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddUrlDialog = false }) {
                    Text("إلغاء")
                }
            }
        )
    }

    // Kernel Install Prompt Dialog (shown when pressing "Launch Root")
    if (showKernelPrompt) {
        val targetDisplayName = activeCustomKernel?.name ?: "KernelSU v3.3.1 (32680)"
        val targetFileName = activeCustomKernel?.fileName ?: RomViewModel.KERNELSU_APK_NAME
        val targetSource = activeCustomKernel?.sourceValue ?: RomViewModel.KERNELSU_APK_URL

        AlertDialog(
            onDismissRequest = { if (!isDownloading) viewModel.dismissKernelInstallPrompt() },
            containerColor = MaterialTheme.colorScheme.surface,
            icon = {
                Icon(
                    imageVector = Icons.Default.SecurityUpdateGood,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(34.dp)
                )
            },
            title = {
                Text(
                    text = "تثبيت الكيرنال ($targetDisplayName)",
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    textAlign = TextAlign.Center
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = if (activeCustomKernel != null) {
                            "سيتم تثبيت وتطبيق الكيرنال المحدد ($targetDisplayName) لتشغيل بيئة Launch Root."
                        } else if (kernelStatus.isKernelSuInstalled) {
                            "مدير الكيرنال KernelSU مثبت بالفعل على جهازك. يمكنك تشغيله مباشرة أو تحميل وتثبيت الإصدار المحدد v3.3.1 (32680)."
                        } else {
                            "لتشغيل بيئة Launch Root، يتطلب النظام تثبيت مدير الكيرنال KernelSU v3.3.1 (32680) على جهازك."
                        },
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.End,
                        lineHeight = 19.sp
                    )

                    Surface(
                        color = Color(0xFF09090B),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(
                                text = targetFileName,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = targetSource,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                color = Color(0xFFA1A1AA),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                viewModel.dismissKernelInstallPrompt()
                                importKernelLauncher.launch(arrayOf("*/*"))
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("dialog_import_kernel_device_button")
                        ) {
                            Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("من الجهاز", fontSize = 11.sp, maxLines = 1)
                        }

                        OutlinedButton(
                            onClick = {
                                viewModel.dismissKernelInstallPrompt()
                                urlError = null
                                showAddUrlDialog = true
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("dialog_add_kernel_url_button")
                        ) {
                            Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("من رابط", fontSize = 11.sp, maxLines = 1)
                        }
                    }

                    if (targetSource.startsWith("http", ignoreCase = true)) {
                        TextButton(
                            onClick = { openExternalUrl(targetSource) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("فتح رابط التحميل في المتصفح", fontSize = 12.sp)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (activeCustomKernel != null) {
                            viewModel.installOrApplyCustomKernel(activeCustomKernel)
                        } else {
                            viewModel.downloadAndInstallApk(
                                url = RomViewModel.KERNELSU_APK_URL,
                                fileName = RomViewModel.KERNELSU_APK_NAME
                            )
                        }
                    },
                    enabled = !isDownloading,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("confirm_install_kernel_button")
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isDownloading) "جاري التحميل..." else "تثبيت الكيرنال الآن",
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { viewModel.dismissKernelInstallPrompt() },
                    enabled = !isDownloading
                ) {
                    Text("إلغاء")
                }
            }
        )
    }
}

@Composable
private fun CustomKernelItemCard(
    entry: CustomKernelEntry,
    isSelectedForLaunch: Boolean,
    isBusy: Boolean,
    onSelectForLaunch: () -> Unit,
    onInstallOrApply: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(
            1.dp,
            if (isSelectedForLaunch) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("custom_kernel_card_${entry.id}")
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
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = entry.fileKind,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                    Surface(
                        color = Color(0xFF27272A),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = if (entry.sourceType == KernelSourceType.LOCAL_DEVICE) "من الجهاز" else "من رابط",
                            fontSize = 10.sp,
                            color = Color(0xFFE4E4E7),
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }

                Text(
                    text = entry.name,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).padding(start = 8.dp)
                )
            }

            val sizeText = if (entry.sizeBytes > 0L) {
                " • ${String.format(Locale.US, "%.2f", entry.sizeBytes / (1024.0 * 1024.0))} MB"
            } else {
                ""
            }
            Text(
                text = "${entry.fileName}$sizeText",
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            if (entry.sourceType == KernelSourceType.REMOTE_URL) {
                Text(
                    text = entry.sourceValue,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = "حذف الكيرنال",
                        tint = Color(0xFFF87171)
                    )
                }

                OutlinedButton(
                    onClick = onSelectForLaunch,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(
                        1.dp,
                        if (isSelectedForLaunch) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(
                        text = if (isSelectedForLaunch) "محدد للبدء ✓" else "تعيين للبدء",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }

                Button(
                    onClick = onInstallOrApply,
                    enabled = !isBusy,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1.1f)
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    Icon(Icons.Default.InstallMobile, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = when (entry.fileKind) {
                            "APK" -> "تثبيت"
                            "IMG" -> "تفليش/فحص"
                            "ZIP" -> "دمج"
                            else -> "تطبيق"
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusChip(
    label: String,
    value: String,
    isPositive: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(
            1.dp,
            if (isPositive) Color(0xFF22C55E).copy(alpha = 0.45f) else MaterialTheme.colorScheme.outline
        ),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = value,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = if (isPositive) Color(0xFF4ADE80) else Color(0xFFFBBF24),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PackageImportCard(
    title: String,
    subtitle: String,
    fileName: String,
    badge: String,
    isDownloading: Boolean,
    installTestTag: String,
    openLinkTestTag: String,
    isSelectedAsActive: Boolean = false,
    setActiveTestTag: String? = null,
    onSetActiveClick: (() -> Unit)? = null,
    onInstallClick: () -> Unit,
    onOpenLinkClick: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(
            1.dp,
            if (isSelectedAsActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
        ),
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
                Surface(
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = badge,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                Text(
                    text = title,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.End,
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                text = fileName,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (onSetActiveClick != null) {
                OutlinedButton(
                    onClick = onSetActiveClick,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(
                        1.dp,
                        if (isSelectedAsActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .then(if (setActiveTestTag != null) Modifier.testTag(setActiveTestTag) else Modifier)
                ) {
                    Icon(
                        imageVector = if (isSelectedAsActive) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isSelectedAsActive) "محدد لـ Launch Root ✓" else "تعيين كـ كيرنال Launch Root",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onOpenLinkClick,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag(openLinkTestTag)
                ) {
                    Icon(Icons.Default.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("فتح الرابط", fontSize = 12.sp, maxLines = 1)
                }
                Button(
                    onClick = onInstallClick,
                    enabled = !isDownloading,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1.4f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag(installTestTag)
                ) {
                    Icon(Icons.Default.InstallMobile, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isDownloading) "جاري التحميل..." else "تحميل وتثبيت",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

private fun resolveDisplayName(context: Context, uri: Uri): String? {
    var name: String? = null
    if (uri.scheme == "content") {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx != -1) {
                    name = cursor.getString(idx)
                }
            }
        }
    }
    if (name == null) {
        name = uri.path?.substringAfterLast('/')
    }
    return name
}

@Composable
fun ShizukuPermissionCard(
    status: com.example.data.ShizukuStatus,
    isRtl: Boolean,
    onRefresh: () -> Unit,
    onRequestPermission: () -> Unit,
    onOpenShizuku: () -> Unit
) {
    val accentColor = when {
        status.hasPermission -> Color(0xFF10B981)
        status.isBinderAlive -> Color(0xFFF59E0B)
        else -> MaterialTheme.colorScheme.primary
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.55f)),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("shizuku_permission_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.AdminPanelSettings,
                        contentDescription = "Shizuku Permission",
                        tint = accentColor,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = if (isRtl) "صلاحية تطبيق Shizuku" else "Shizuku API Permission",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "moe.shizuku.manager.permission.API_V23",
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                IconButton(
                    onClick = onRefresh,
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .testTag("refresh_shizuku_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = if (isRtl) "تحديث حالة Shizuku" else "Refresh Shizuku",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StatusChip(
                    label = if (isRtl) "التطبيق" else "App",
                    value = if (status.isInstalled) (if (isRtl) "مثبت" else "Installed") else (if (isRtl) "غير مثبت" else "Missing"),
                    isPositive = status.isInstalled,
                    modifier = Modifier.weight(1f)
                )
                StatusChip(
                    label = if (isRtl) "الخدمة" else "Service",
                    value = if (status.isBinderAlive) (if (isRtl) "نشطة" else "Running") else (if (isRtl) "متوقفة" else "Stopped"),
                    isPositive = status.isBinderAlive,
                    modifier = Modifier.weight(1f)
                )
                StatusChip(
                    label = if (isRtl) "الصلاحية" else "Permission",
                    value = if (status.hasPermission) (if (isRtl) "ممنوحة" else "Granted") else (if (isRtl) "غير ممنوحة" else "Denied"),
                    isPositive = status.hasPermission,
                    modifier = Modifier.weight(1f)
                )
            }

            Text(
                text = status.statusText,
                fontSize = 12.sp,
                color = accentColor,
                fontWeight = FontWeight.SemiBold,
                textAlign = if (isRtl) TextAlign.End else TextAlign.Start,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onOpenShizuku,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("open_shizuku_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.OpenInBrowser,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (status.isInstalled) (if (isRtl) "فتح Shizuku" else "Open Shizuku") else (if (isRtl) "تحميل Shizuku" else "Get Shizuku"),
                        fontSize = 12.sp,
                        maxLines = 1
                    )
                }

                Button(
                    onClick = onRequestPermission,
                    enabled = !status.hasPermission,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accentColor,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1.3f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("request_shizuku_permission_button")
                ) {
                    Icon(
                        imageVector = if (status.hasPermission) Icons.Default.CheckCircle else Icons.Default.VerifiedUser,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (status.hasPermission) {
                            if (isRtl) "الصلاحية مفعلة ✓" else "Granted ✓"
                        } else {
                            if (isRtl) "طلب صلاحية Shizuku" else "Grant Shizuku"
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

