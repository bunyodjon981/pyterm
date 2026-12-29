package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.FileTemplate
import com.example.core.TerminalEngine
import com.example.core.WorkspaceNode
import com.example.ui.MainUiState
import com.example.ui.theme.AmberContainer
import com.example.ui.theme.AmberPython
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
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilesScreen(
    uiState: MainUiState,
    templates: List<FileTemplate>,
    onNavigateDir: (File) -> Unit,
    onRefresh: () -> Unit,
    onSearchChange: (String) -> Unit,
    onOpenFile: (File) -> Unit,
    onRunNode: (WorkspaceNode) -> Unit,
    onCreateFile: (String, String) -> Unit,
    onCreateFolder: (String) -> Unit,
    onRenameNode: (WorkspaceNode, String) -> Unit,
    onDuplicateNode: (WorkspaceNode) -> Unit,
    onDeleteNode: (WorkspaceNode) -> Unit,
    onImportUri: (android.net.Uri) -> Unit,
    onOpenTerminalHere: () -> Unit,
    onOpenMenu: () -> Unit = {},
) {
    val context = LocalContext.current
    var showCreateSheet by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var pendingNewFileTemplate by remember { mutableStateOf<FileTemplate?>(null) }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<WorkspaceNode?>(null) }
    var deleteTarget by remember { mutableStateOf<WorkspaceNode?>(null) }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) onImportUri(uri)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header card with subtle gradient atmosphere
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color(0xFF0E1A26), ObsidianBg),
                        ),
                    )
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = onOpenMenu,
                            modifier = Modifier.testTag("files_menu_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.MoreVert,
                                contentDescription = "Menyu",
                                tint = TextPrimary,
                            )
                        }
                        Column {
                            Text(
                                text = "Fayllar",
                                style = MaterialTheme.typography.displaySmall,
                                color = TextPrimary,
                            )
                            Text(
                                text = "${uiState.nodes.size} ta element • ${uiState.pythonReadyText}",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { showSearch = !showSearch; if (!showSearch) onSearchChange("") },
                            modifier = Modifier.testTag("files_search_toggle"),
                        ) {
                            Icon(
                                imageVector = if (showSearch) Icons.Filled.Close else Icons.Filled.Search,
                                contentDescription = "Qidirish",
                                tint = TextSecondary,
                            )
                        }
                        IconButton(
                            onClick = { importLauncher.launch(arrayOf("*/*")) },
                            modifier = Modifier.testTag("files_import_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.UploadFile,
                                contentDescription = "Fayl import qilish",
                                tint = CyanAccent,
                            )
                        }
                        IconButton(
                            onClick = onRefresh,
                            modifier = Modifier.testTag("files_refresh_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = "Yangilash",
                                tint = TextSecondary,
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(visible = showSearch) {
                OutlinedTextField(
                    value = uiState.searchQuery,
                    onValueChange = onSearchChange,
                    placeholder = { Text("Fayl yoki papka qidirish...", color = TextMuted) },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = TextMuted) },
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = EmeraldPrimary,
                        unfocusedBorderColor = ObsidianBorder,
                        focusedContainerColor = ObsidianSurface,
                        unfocusedContainerColor = ObsidianSurface,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .testTag("files_search_input"),
                )
            }

            // Breadcrumb path bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                uiState.breadcrumb.forEachIndexed { idx, (label, path) ->
                    val isLast = idx == uiState.breadcrumb.lastIndex
                    Surface(
                        onClick = { onNavigateDir(File(path)) },
                        shape = RoundedCornerShape(8.dp),
                        color = if (isLast) EmeraldContainer else ObsidianSurface,
                        border = BorderStroke(1.dp, if (isLast) EmeraldPrimary.copy(alpha = 0.45f) else ObsidianBorder),
                        modifier = Modifier.height(34.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (idx == 0) {
                                Icon(
                                    Icons.Filled.FolderOpen,
                                    contentDescription = null,
                                    tint = if (isLast) EmeraldPrimary else CyanAccent,
                                    modifier = Modifier.size(14.dp),
                                )
                                Spacer(Modifier.width(5.dp))
                            }
                            Text(
                                text = label,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 11.sp,
                                color = if (isLast) EmeraldPrimary else TextSecondary,
                                fontWeight = if (isLast) FontWeight.Bold else FontWeight.Normal,
                            )
                        }
                    }
                    if (!isLast) {
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = TextMuted,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            Spacer(Modifier.height(4.dp))

            // Quick actions strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                QuickActionChip(
                    label = "Yangi fayl",
                    icon = Icons.Filled.Code,
                    accent = EmeraldPrimary,
                    onClick = { showCreateSheet = true },
                    tag = "quick_new_file",
                )
                QuickActionChip(
                    label = "Yangi papka",
                    icon = Icons.Filled.CreateNewFolder,
                    accent = CyanAccent,
                    onClick = { showNewFolderDialog = true },
                    tag = "quick_new_folder",
                )
                QuickActionChip(
                    label = "Terminal",
                    icon = Icons.Filled.OpenInNew,
                    accent = AmberPython,
                    onClick = onOpenTerminalHere,
                    tag = "quick_open_terminal",
                )
            }

            Spacer(Modifier.height(6.dp))

            if (uiState.nodes.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(ObsidianSurfaceHigh),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Filled.FolderOpen,
                                contentDescription = null,
                                tint = TextMuted,
                                modifier = Modifier.size(32.dp),
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = if (uiState.searchQuery.isNotBlank()) "Hech narsa topilmadi" else "Bu papka bo‘sh",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Yangi Python skript, Telegram bot yoki HTML sahifa yarating.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(uiState.nodes, key = { it.file.absolutePath }) { node ->
                        FileNodeCard(
                            node = node,
                            onClick = {
                                if (node.isDirectory) onNavigateDir(node.file)
                                else onOpenFile(node.file)
                            },
                            onRun = { onRunNode(node) },
                            onRename = { renameTarget = node },
                            onDuplicate = { onDuplicateNode(node) },
                            onDelete = { deleteTarget = node },
                            onShare = {
                                runCatching {
                                    val content = node.file.readText()
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_SUBJECT, node.name)
                                        putExtra(Intent.EXTRA_TEXT, content)
                                    }
                                    context.startActivity(Intent.createChooser(intent, node.name))
                                }
                            },
                        )
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = { showCreateSheet = true },
            containerColor = EmeraldPrimary,
            contentColor = ObsidianBg,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .testTag("files_fab_create"),
        ) {
            Icon(Icons.Filled.Add, contentDescription = "Yangi yaratish")
        }
    }

    // Create template sheet
    if (showCreateSheet) {
        ModalBottomSheet(
            onDismissRequest = { showCreateSheet = false },
            containerColor = ObsidianSurface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "Yangi yaratish",
                    style = MaterialTheme.typography.headlineSmall,
                    color = TextPrimary,
                )
                templates.forEach { tpl ->
                    val badgeColor = when (tpl.badge) {
                        "HTML" -> CyanAccent
                        "PY", "CLI" -> AmberPython
                        "BOT", "WEB" -> EmeraldPrimary
                        else -> TextSecondary
                    }
                    Surface(
                        onClick = {
                            showCreateSheet = false
                            pendingNewFileTemplate = tpl
                        },
                        shape = RoundedCornerShape(14.dp),
                        color = ObsidianSurfaceHigh,
                        border = BorderStroke(1.dp, ObsidianBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(badgeColor.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    tpl.badge,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = badgeColor,
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(tpl.title, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                Text(tpl.subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            }
                        }
                    }
                }
                Surface(
                    onClick = {
                        showCreateSheet = false
                        showNewFolderDialog = true
                    },
                    shape = RoundedCornerShape(14.dp),
                    color = ObsidianSurfaceHigh,
                    border = BorderStroke(1.dp, ObsidianBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(CyanContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Filled.CreateNewFolder, contentDescription = null, tint = CyanAccent, modifier = Modifier.size(20.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("Yangi papka", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Text("Loyihalarni tartiblash uchun", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        }
                    }
                }
            }
        }
    }

    pendingNewFileTemplate?.let { tpl ->
        NameInputDialog(
            title = tpl.title,
            label = "Fayl nomi",
            initialValue = tpl.defaultFileName,
            confirmText = "Yaratish",
            onDismiss = { pendingNewFileTemplate = null },
            onConfirm = { name ->
                pendingNewFileTemplate = null
                onCreateFile(name, tpl.content)
            },
        )
    }

    if (showNewFolderDialog) {
        NameInputDialog(
            title = "Yangi papka",
            label = "Papka nomi",
            initialValue = "yangi_loyiha",
            confirmText = "Yaratish",
            onDismiss = { showNewFolderDialog = false },
            onConfirm = { name ->
                showNewFolderDialog = false
                onCreateFolder(name)
            },
        )
    }

    renameTarget?.let { node ->
        NameInputDialog(
            title = "Nomini o‘zgartirish",
            label = "Yangi nom",
            initialValue = node.name,
            confirmText = "Saqlash",
            onDismiss = { renameTarget = null },
            onConfirm = { newName ->
                renameTarget = null
                onRenameNode(node, newName)
            },
        )
    }

    deleteTarget?.let { node ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = ObsidianSurface,
            title = { Text("O‘chirilsinmi?", color = TextPrimary) },
            text = { Text("«${node.name}» butunlay o‘chiriladi.", color = TextSecondary) },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleteTarget = null
                        onDeleteNode(node)
                    },
                ) { Text("O‘chirish", color = CoralError) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text("Bekor qilish", color = TextSecondary)
                }
            },
        )
    }
}

@Composable
private fun QuickActionChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Color,
    onClick: () -> Unit,
    tag: String,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = ObsidianSurface,
        border = BorderStroke(1.dp, ObsidianBorder),
        modifier = Modifier
            .height(40.dp)
            .testTag(tag),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, color = TextPrimary)
        }
    }
}

@Composable
private fun FileNodeCard(
    node: WorkspaceNode,
    onClick: () -> Unit,
    onRun: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onShare: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }

    val (icon, iconTint, bgTint) = when {
        node.isDirectory -> Triple(Icons.Filled.Folder, CyanAccent, CyanContainer)
        node.isPython -> Triple(Icons.Filled.Code, AmberPython, AmberContainer)
        node.isHtml -> Triple(Icons.Filled.Language, EmeraldPrimary, EmeraldContainer)
        else -> Triple(Icons.AutoMirrored.Filled.InsertDriveFile, TextSecondary, ObsidianSurfaceHigh)
    }

    val subtitle = if (node.isDirectory) {
        "${node.sizeBytes} ta element"
    } else {
        val ext = node.extension.uppercase().ifEmpty { "FILE" }
        "$ext • ${TerminalEngine.humanSize(node.sizeBytes)}"
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = ObsidianSurface,
        border = BorderStroke(1.dp, ObsidianBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("file_card_${node.name}"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(bgTint),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(22.dp))
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = node.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 11.sp,
                    color = TextSecondary,
                )
            }

            if (node.isRunnable) {
                IconButton(
                    onClick = onRun,
                    modifier = Modifier.testTag("run_file_${node.name}"),
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(if (node.isHtml) CyanContainer else EmeraldContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (node.isHtml) Icons.Filled.OpenInNew else Icons.Filled.PlayArrow,
                            contentDescription = "Ishga tushirish",
                            tint = if (node.isHtml) CyanAccent else EmeraldPrimary,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
            }

            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "Amallar", tint = TextSecondary, modifier = Modifier.size(20.dp))
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    containerColor = ObsidianSurfaceHigh,
                ) {
                    if (node.isRunnable) {
                        DropdownMenuItem(
                            text = { Text("Ishga tushirish", color = EmeraldPrimary) },
                            leadingIcon = { Icon(Icons.Filled.PlayArrow, null, tint = EmeraldPrimary) },
                            onClick = { menuOpen = false; onRun() },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Nomini o‘zgartirish", color = TextPrimary) },
                        leadingIcon = { Icon(Icons.Filled.DriveFileRenameOutline, null, tint = TextSecondary) },
                        onClick = { menuOpen = false; onRename() },
                    )
                    DropdownMenuItem(
                        text = { Text("Nusxa olish", color = TextPrimary) },
                        leadingIcon = { Icon(Icons.Filled.ContentCopy, null, tint = TextSecondary) },
                        onClick = { menuOpen = false; onDuplicate() },
                    )
                    if (!node.isDirectory) {
                        DropdownMenuItem(
                            text = { Text("Ulashish", color = TextPrimary) },
                            leadingIcon = { Icon(Icons.Filled.Share, null, tint = TextSecondary) },
                            onClick = { menuOpen = false; onShare() },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("O‘chirish", color = CoralError) },
                        leadingIcon = { Icon(Icons.Filled.DeleteOutline, null, tint = CoralError) },
                        onClick = { menuOpen = false; onDelete() },
                    )
                }
            }
        }
    }
}

@Composable
private fun NameInputDialog(
    title: String,
    label: String,
    initialValue: String,
    confirmText: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var value by remember(initialValue) { mutableStateOf(initialValue) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        title = { Text(title, color = TextPrimary) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(label) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = EmeraldPrimary,
                    unfocusedBorderColor = ObsidianBorder,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    focusedLabelColor = EmeraldPrimary,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { if (value.isNotBlank()) onConfirm(value.trim()) },
            ) {
                Text(confirmText, color = EmeraldPrimary, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Bekor qilish", color = TextSecondary)
            }
        },
    )
}
