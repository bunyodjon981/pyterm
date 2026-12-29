package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DataObject
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.PackageFileEntry
import com.example.core.PackageInfo
import com.example.core.RunningJob
import com.example.ui.MainUiState
import com.example.ui.theme.AmberContainer
import com.example.ui.theme.AmberPython
import com.example.ui.theme.CoralContainer
import com.example.ui.theme.CoralError
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.CyanContainer
import com.example.ui.theme.EmeraldContainer
import com.example.ui.theme.EmeraldPrimary
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceHigh
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PackagesScreen(
    uiState: MainUiState,
    runningJobs: List<RunningJob>,
    onInstallPackage: (String) -> Unit,
    onUninstallPackage: (String) -> Unit,
    onRefreshPackages: () -> Unit,
    onStopJob: (String) -> Unit,
    onStopAllBots: () -> Unit,
    onOpenUrl: (String) -> Unit,
    loadPackageFiles: suspend (PackageInfo) -> List<File> = { emptyList() },
    buildPackageEntries: (String, List<File>, String) -> List<PackageFileEntry> = { _, _, _ -> emptyList() },
    onExportPackage: (PackageInfo, List<File>) -> Unit = { _, _ -> },
    onOpenPackageFile: (File) -> Unit = {},
    onOpenMenu: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    var pkgQuery by remember { mutableStateOf("") }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var inspectingPkg by remember { mutableStateOf<PackageInfo?>(null) }
    var inspectingFiles by remember { mutableStateOf<List<File>>(emptyList()) }
    var inspectingSubPath by remember { mutableStateOf("") }
    var inspectingSearch by remember { mutableStateOf("") }
    var loadingFiles by remember { mutableStateOf(false) }

    LaunchedEffect(runningJobs.isNotEmpty()) {
        while (runningJobs.isNotEmpty()) {
            nowMs = System.currentTimeMillis()
            delay(1000)
        }
    }

    val popularPurePython = remember {
        listOf(
            "httpx",
            "rich",
            "tabulate",
            "pyyaml",
            "markdown",
            "qrcode",
            "faker",
            "schedule",
            "sympy",
            "feedparser",
            "toml",
            "jinja2",
            "arrow",
            "humanize",
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg),
        contentPadding = PaddingValues(bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Header
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(listOf(Color(0xFF14211E), ObsidianBg)),
                    )
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        IconButton(
                            onClick = onOpenMenu,
                            modifier = Modifier.testTag("packages_menu_button"),
                        ) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "Menyu", tint = TextPrimary)
                        }
                        Column {
                            Text(
                                text = "Paketlar & Botlar",
                                style = MaterialTheme.typography.displaySmall,
                                color = TextPrimary,
                            )
                            Text(
                                text = "PyPI dan ilova fayllariga • ${uiState.installedPackages.size} ta (${com.example.core.TerminalEngine.humanSize(uiState.userPackagesSizeBytes)})",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                            )
                        }
                    }
                    IconButton(onClick = onRefreshPackages) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Yangilash", tint = EmeraldPrimary)
                    }
                }
            }
        }

        // Active 24/7 Background Processes Section
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Bolt, contentDescription = null, tint = EmeraldPrimary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Faol jarayonlar (${runningJobs.size})",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                        )
                    }
                    if (runningJobs.any { it.isBackgroundService }) {
                        Surface(
                            onClick = onStopAllBots,
                            shape = RoundedCornerShape(8.dp),
                            color = CoralContainer,
                            border = BorderStroke(1.dp, CoralError.copy(alpha = 0.5f)),
                        ) {
                            Text(
                                "Hammasini to‘xtatish",
                                style = MaterialTheme.typography.labelMedium,
                                color = CoralError,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                    }
                }

                if (runningJobs.isEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = ObsidianSurface,
                        border = BorderStroke(1.dp, ObsidianBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "Hozirda 24/7 ishlayotgan bot yoki server yo‘q. Telegram bot yoki Flask serverni ishga tushirganingizda bu yerda va bildirishnomada ko‘rinadi.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                } else {
                    runningJobs.forEach { job ->
                        RunningJobCard(
                            job = job,
                            uptimeSec = ((nowMs - job.startedAtMs) / 1000L).coerceAtLeast(0L),
                            onStop = { onStopJob(job.id) },
                            onOpenUrl = job.detectedUrl?.let { u -> { onOpenUrl(u) } },
                        )
                    }
                }
            }
        }

        // Real pip install bar
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Yangi kutubxona yuklash (pip)",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = pkgQuery,
                        onValueChange = { pkgQuery = it },
                        placeholder = { Text("Masalan: httpx, rich, qrcode", color = TextMuted) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = EmeraldPrimary,
                            unfocusedBorderColor = ObsidianBorder,
                            focusedContainerColor = ObsidianSurface,
                            unfocusedContainerColor = ObsidianSurface,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("pip_package_input"),
                    )
                    Button(
                        onClick = {
                            if (pkgQuery.isNotBlank()) {
                                onInstallPackage(pkgQuery.trim())
                                pkgQuery = ""
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary, contentColor = ObsidianBg),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .height(54.dp)
                            .testTag("pip_install_button"),
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Yuklash")
                    }
                }

                // Popular quick-install chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    popularPurePython.forEach { name ->
                        val installed = uiState.installedPackages.any { it.name.equals(name, ignoreCase = true) }
                        Surface(
                            onClick = { if (!installed) onInstallPackage(name) },
                            shape = RoundedCornerShape(10.dp),
                            color = if (installed) EmeraldContainer else ObsidianSurface,
                            border = BorderStroke(1.dp, if (installed) EmeraldPrimary.copy(alpha = 0.5f) else ObsidianBorder),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = if (installed) "✓ $name" else "+ $name",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 11.sp,
                                    color = if (installed) EmeraldPrimary else TextPrimary,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Installed packages header
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Inventory2, contentDescription = null, tint = CyanAccent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "O‘rnatilgan paketlar",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                )
            }
        }

        if (uiState.isLoadingPackages) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = EmeraldPrimary, modifier = Modifier.size(28.dp))
                }
            }
        } else {
            items(uiState.installedPackages, key = { it.name }) { pkg ->
                PackageCard(
                    pkg = pkg,
                    onViewCode = {
                        inspectingPkg = pkg
                        inspectingFiles = emptyList()
                        inspectingSubPath = ""
                        inspectingSearch = ""
                        loadingFiles = true
                        scope.launch {
                            inspectingFiles = loadPackageFiles(pkg)
                            loadingFiles = false
                        }
                    },
                    onUninstall = { onUninstallPackage(pkg.name) },
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
        }
    }

    // Full package file & folder explorer sheet (all files & folders, not only .py)
    inspectingPkg?.let { pkg ->
        val folderEntries = remember(inspectingFiles, inspectingSubPath, inspectingSearch, pkg.name) {
            if (inspectingSearch.isNotBlank()) {
                val q = inspectingSearch.trim().lowercase()
                inspectingFiles
                    .filter { it.name.lowercase().contains(q) || it.path.lowercase().contains(q) }
                    .map { f ->
                        PackageFileEntry(
                            file = f,
                            relativePath = f.parentFile?.name?.let { "$it/${f.name}" } ?: f.name,
                            name = f.name,
                            isDirectory = false,
                            sizeBytes = f.length(),
                            extension = f.extension.lowercase(),
                        )
                    }
            } else {
                buildPackageEntries(pkg.name, inspectingFiles, inspectingSubPath)
            }
        }
        val pathCrumbs = remember(inspectingSubPath) {
            if (inspectingSubPath.isBlank()) emptyList()
            else inspectingSubPath.split('/').filter { it.isNotBlank() }
        }

        ModalBottomSheet(
            onDismissRequest = { inspectingPkg = null },
            containerColor = ObsidianSurface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 26.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${pkg.name} fayllari",
                            style = MaterialTheme.typography.headlineSmall,
                            color = TextPrimary,
                        )
                        Text(
                            text = "v${pkg.version} • jami ${inspectingFiles.size} ta fayl (barcha papka va turlar)",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                    }
                    if (inspectingFiles.isNotEmpty()) {
                        Surface(
                            onClick = { onExportPackage(pkg, inspectingFiles) },
                            shape = RoundedCornerShape(10.dp),
                            color = EmeraldContainer,
                            border = BorderStroke(1.dp, EmeraldPrimary.copy(alpha = 0.5f)),
                            modifier = Modifier.testTag("export_pkg_${pkg.name}"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Filled.ContentCopy, contentDescription = null, tint = EmeraldPrimary, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    text = "Nusxalash",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = EmeraldPrimary,
                                )
                            }
                        }
                    }
                }

                // Breadcrumb bar with back navigation
                if (inspectingSubPath.isNotEmpty() && inspectingSearch.isBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Surface(
                            onClick = {
                                inspectingSubPath = pathCrumbs.dropLast(1).joinToString("/")
                            },
                            shape = RoundedCornerShape(8.dp),
                            color = ObsidianSurfaceHigh,
                            border = BorderStroke(1.dp, ObsidianBorder),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Orqaga",
                                    tint = EmeraldPrimary,
                                    modifier = Modifier.size(14.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("Orqaga", fontSize = 11.sp, color = EmeraldPrimary)
                            }
                        }
                        Surface(
                            onClick = { inspectingSubPath = "" },
                            shape = RoundedCornerShape(8.dp),
                            color = ObsidianSurfaceHigh,
                        ) {
                            Text(
                                text = "/",
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 11.sp,
                                color = TextSecondary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            )
                        }
                        pathCrumbs.forEachIndexed { idx, seg ->
                            val target = pathCrumbs.take(idx + 1).joinToString("/")
                            Surface(
                                onClick = { inspectingSubPath = target },
                                shape = RoundedCornerShape(8.dp),
                                color = if (idx == pathCrumbs.lastIndex) EmeraldContainer else ObsidianSurfaceHigh,
                            ) {
                                Text(
                                    text = seg,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 11.sp,
                                    color = if (idx == pathCrumbs.lastIndex) EmeraldPrimary else TextPrimary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }
                }

                // Filter/search bar inside package
                OutlinedTextField(
                    value = inspectingSearch,
                    onValueChange = { inspectingSearch = it },
                    placeholder = { Text("Fayl yoki papka qidirish...", color = TextMuted, fontSize = 12.sp) },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = TextMuted, modifier = Modifier.size(18.dp)) },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = EmeraldPrimary,
                        unfocusedBorderColor = ObsidianBorder,
                        focusedContainerColor = ObsidianSurfaceHigh,
                        unfocusedContainerColor = ObsidianSurfaceHigh,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )

                if (loadingFiles) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(color = EmeraldPrimary, modifier = Modifier.size(28.dp))
                    }
                } else if (folderEntries.isEmpty()) {
                    Text(
                        text = if (inspectingSearch.isNotBlank()) "Qidiruv bo‘yicha fayl topilmadi." else "Ushbu paketning fayllari topilmadi.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                        modifier = Modifier.padding(vertical = 16.dp),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(340.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(folderEntries, key = { "${it.isDirectory}_${it.relativePath}_${it.file.absolutePath}" }) { entry ->
                            val icon = when {
                                entry.isDirectory -> Icons.Filled.Folder
                                entry.extension in setOf("py", "pyi", "html", "htm", "css", "js", "ts", "sh") -> Icons.Filled.Code
                                entry.extension in setOf("json", "yaml", "yml", "toml", "xml", "csv", "ini", "cfg") -> Icons.Filled.DataObject
                                entry.extension in setOf("png", "jpg", "jpeg", "gif", "webp", "svg", "ico") -> Icons.Filled.Image
                                else -> Icons.Filled.Description
                            }
                            val tint = when {
                                entry.isDirectory -> CyanAccent
                                entry.extension == "py" || entry.extension == "pyi" -> AmberPython
                                entry.extension in setOf("html", "htm", "css", "js") -> EmeraldPrimary
                                entry.extension in setOf("json", "yaml", "yml", "toml", "xml") -> CyanAccent
                                entry.extension in setOf("png", "jpg", "jpeg", "gif", "webp", "svg") -> Color(0xFFC084FC)
                                else -> TextSecondary
                            }
                            Surface(
                                onClick = {
                                    if (entry.isDirectory) {
                                        inspectingSubPath = entry.relativePath
                                    } else {
                                        inspectingPkg = null
                                        onOpenPackageFile(entry.file)
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                color = ObsidianSurfaceHigh,
                                border = BorderStroke(1.dp, ObsidianBorder),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(19.dp))
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = if (entry.isDirectory) "${entry.name}/" else entry.name,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = TextPrimary,
                                        )
                                        Text(
                                            text = if (entry.isDirectory) {
                                                "${entry.childCount} ta element"
                                            } else {
                                                val meta = if (inspectingSearch.isNotBlank()) "${entry.relativePath} • " else ""
                                                "$meta${com.example.core.TerminalEngine.humanSize(entry.sizeBytes)}"
                                            },
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontSize = 10.sp,
                                            color = TextSecondary,
                                            maxLines = 1,
                                        )
                                    }
                                    Text(
                                        text = if (entry.isDirectory) "Kirish →" else "Ochish →",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (entry.isDirectory) CyanAccent else EmeraldPrimary,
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
private fun RunningJobCard(
    job: RunningJob,
    uptimeSec: Long,
    onStop: () -> Unit,
    onOpenUrl: (() -> Unit)?,
) {
    val mins = uptimeSec / 60
    val secs = uptimeSec % 60
    val timeStr = if (mins > 0) "${mins}m ${secs}s" else "${secs}s"

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (job.isBackgroundService) EmeraldContainer.copy(alpha = 0.65f) else ObsidianSurface,
        border = BorderStroke(
            1.dp,
            if (job.isBackgroundService) EmeraldPrimary.copy(alpha = 0.55f) else AmberPython.copy(alpha = 0.4f),
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(if (job.isBackgroundService) EmeraldPrimary else AmberPython),
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = job.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                )
                Text(
                    text = "${if (job.isBackgroundService) "24/7 orqa fon" else "Jarayon"} • $timeStr",
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 11.sp,
                    color = if (job.isBackgroundService) EmeraldPrimary else TextSecondary,
                )
            }
            if (onOpenUrl != null) {
                IconButton(onClick = onOpenUrl) {
                    Icon(Icons.Filled.OpenInBrowser, contentDescription = "Brauzerda ochish", tint = CyanAccent)
                }
            }
            IconButton(
                onClick = onStop,
                modifier = Modifier.testTag("stop_job_${job.name}"),
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(CoralContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.Stop, contentDescription = "To‘xtatish", tint = CoralError, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun PackageCard(
    pkg: PackageInfo,
    onViewCode: () -> Unit,
    onUninstall: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onViewCode,
        shape = RoundedCornerShape(14.dp),
        color = ObsidianSurface,
        border = BorderStroke(1.dp, ObsidianBorder),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (pkg.bundled) CyanContainer else AmberContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (pkg.bundled) Icons.Filled.Verified else Icons.Filled.Inventory2,
                    contentDescription = null,
                    tint = if (pkg.bundled) CyanAccent else AmberPython,
                    modifier = Modifier.size(18.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(pkg.name, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "v${pkg.version}",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 10.sp,
                        color = EmeraldPrimary,
                    )
                }
                Text(
                    text = pkg.summary.ifBlank { if (pkg.bundled) "Ichki paket (offline tayyor)" else "Ilova fayllarida (PyPI)" },
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 1,
                )
            }
            IconButton(
                onClick = onViewCode,
                modifier = Modifier.testTag("view_code_${pkg.name}"),
            ) {
                Icon(Icons.Filled.Code, contentDescription = "Kodni ko‘rish", tint = CyanAccent, modifier = Modifier.size(20.dp))
            }
            if (!pkg.bundled) {
                IconButton(onClick = onUninstall) {
                    Icon(Icons.Filled.DeleteOutline, contentDescription = "O‘chirish", tint = CoralError, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}
