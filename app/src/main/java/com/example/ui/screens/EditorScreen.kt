package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.TextDecrease
import androidx.compose.material.icons.filled.TextIncrease
import androidx.compose.material.icons.filled.WrapText
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.CodeSyntaxTransformation
import com.example.core.RunningJob
import com.example.core.TerminalSession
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

@Composable
fun EditorScreen(
    uiState: MainUiState,
    runningJobs: List<RunningJob>,
    formatPromptCwd: (File) -> String,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onContentChange: (String) -> Unit,
    onSave: () -> Unit,
    onRun: () -> Unit,
    onStopJob: (String) -> Unit,
    onToggleDrawer: () -> Unit,
    onOpenFullscreenTerminal: () -> Unit,
    onOpenFiles: () -> Unit,
    onZoom: (Float) -> Unit,
    onToggleWrap: () -> Unit,
    onToggleForceBg: () -> Unit,
    onTerminalSubmit: (String, String) -> Unit,
    onTerminalCtrlC: () -> Unit,
    onToggleCtrl: () -> Unit,
    onToggleAlt: () -> Unit,
    onClearTerminal: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onCycleTerminalFitMode: () -> Unit = {},
    onTerminalSizeChanged: (Int, Int) -> Unit = { _, _ -> },
    getTerminalSuggestions: (TerminalSession, String) -> List<String> = { _, _ -> emptyList() },
    onOpenMenu: () -> Unit = {},
) {
    val activeTab = uiState.activeTab

    if (activeTab == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(ObsidianBg)
                .padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(ObsidianSurfaceHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.Code, contentDescription = null, tint = EmeraldPrimary, modifier = Modifier.size(34.dp))
                }
                Spacer(Modifier.height(16.dp))
                Text("Hech qanday fayl ochilmagan", style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
                Spacer(Modifier.height(6.dp))
                Text("Fayllar bo‘limidan HTML yoki Python faylini tanlang.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = onOpenFiles,
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary, contentColor = ObsidianBg),
                ) {
                    Text("Fayllarga o‘tish")
                }
            }
        }
        return
    }

    val activeFileJob = runningJobs.firstOrNull { it.scriptPath == activeTab.path }
    val syntax = remember(activeTab.extension) { CodeSyntaxTransformation(activeTab.extension) }
    val vScroll = rememberScrollState()
    val hScroll = rememberScrollState()
    val lineCount = remember(activeTab.content) { activeTab.content.count { it == '\n' } + 1 }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg),
    ) {
        // Open tabs strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(ObsidianSurface)
                .padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onOpenMenu,
                modifier = Modifier.testTag("editor_menu_button"),
            ) {
                Icon(Icons.Filled.MoreVert, contentDescription = "Menyu", tint = TextPrimary)
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
            uiState.openTabs.forEach { tab ->
                val selected = tab.path == activeTab.path
                val dotColor = when {
                    tab.isHtml -> CyanAccent
                    tab.isPython -> AmberPython
                    else -> TextMuted
                }
                Surface(
                    onClick = { onSelectTab(tab.path) },
                    shape = RoundedCornerShape(10.dp),
                    color = if (selected) ObsidianSurfaceHigh else ObsidianBg,
                    border = BorderStroke(
                        1.dp,
                        if (selected) dotColor.copy(alpha = 0.65f) else ObsidianBorder,
                    ),
                ) {
                    Row(
                        modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(dotColor),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (tab.isModified) "${tab.name} •" else tab.name,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            color = if (selected) TextPrimary else TextSecondary,
                        )
                        Spacer(Modifier.width(6.dp))
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = "Yopish",
                            tint = TextMuted,
                            modifier = Modifier
                                .size(15.dp)
                                .clickable { onCloseTab(tab.path) },
                        )
                    }
                }
            }
            }
        }

        // Action toolbar: Save, Font, Wrap, 24/7 Bg Toggle, Smart Run Button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(ObsidianSurface)
                .padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onSave,
                    modifier = Modifier.testTag("editor_save_button"),
                ) {
                    Icon(
                        Icons.Filled.Save,
                        contentDescription = "Saqlash",
                        tint = if (activeTab.isModified) AmberPython else TextSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                IconButton(onClick = { onZoom(-1f) }) {
                    Icon(Icons.Filled.TextDecrease, contentDescription = "Shriftni kichraytirish", tint = TextSecondary, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = { onZoom(1f) }) {
                    Icon(Icons.Filled.TextIncrease, contentDescription = "Shriftni kattalashtirish", tint = TextSecondary, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onToggleWrap) {
                    Icon(
                        Icons.Filled.WrapText,
                        contentDescription = "Qator o‘rash",
                        tint = if (uiState.wordWrap) CyanAccent else TextSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
                if (activeTab.isPython) {
                    IconButton(
                        onClick = onToggleForceBg,
                        modifier = Modifier.testTag("editor_toggle_bg_mode"),
                    ) {
                        Icon(
                            Icons.Filled.NotificationsActive,
                            contentDescription = "24/7 orqa fon rejimi",
                            tint = if (uiState.forceBackgroundOnRun) EmeraldPrimary else TextMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            if (activeFileJob != null) {
                Button(
                    onClick = { onStopJob(activeFileJob.id) },
                    colors = ButtonDefaults.buttonColors(containerColor = CoralError, contentColor = ObsidianBg),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .padding(end = 4.dp)
                        .testTag("editor_stop_button"),
                ) {
                    Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("To‘xtatish", style = MaterialTheme.typography.labelLarge)
                }
            } else if (activeTab.isRunnable) {
                Button(
                    onClick = onRun,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (activeTab.isHtml) CyanAccent else EmeraldPrimary,
                        contentColor = ObsidianBg,
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .padding(end = 4.dp)
                        .testTag("editor_run_button"),
                ) {
                    Icon(
                        imageVector = if (activeTab.isHtml) Icons.Filled.OpenInNew else Icons.Filled.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = "Ishga tushirish",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }

        HorizontalDivider(color = ObsidianBorder)

        // Code Editor area (line numbers + highlighted editable code)
        val editorModifier = Modifier
            .fillMaxWidth()
            .weight(if (uiState.bottomTerminalOpen) 0.52f else 1f)
            .background(Color(0xFF0B0E14))

        Row(
            modifier = editorModifier
                .verticalScroll(vScroll)
                .padding(vertical = 10.dp),
        ) {
            // Line number gutter
            val lineNums = remember(lineCount) { (1..lineCount).joinToString("\n") }
            Text(
                text = lineNums,
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = uiState.editorFontSizeSp.sp,
                lineHeight = (uiState.editorFontSizeSp + 6f).sp,
                color = TextMuted,
                textAlign = TextAlign.End,
                modifier = Modifier
                    .width(44.dp)
                    .padding(end = 10.dp),
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .then(if (!uiState.wordWrap) Modifier.horizontalScroll(hScroll) else Modifier)
                    .padding(end = 16.dp),
            ) {
                BasicTextField(
                    value = activeTab.content,
                    onValueChange = onContentChange,
                    textStyle = TextStyle(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = uiState.editorFontSizeSp.sp,
                        lineHeight = (uiState.editorFontSizeSp + 6f).sp,
                        color = TextPrimary,
                    ),
                    cursorBrush = SolidColor(EmeraldPrimary),
                    visualTransformation = syntax,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("code_editor_input"),
                )
            }
        }

        // Quick symbol helper strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(ObsidianSurface)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val symbols = if (activeTab.isHtml) {
                listOf("    ", "<", ">", "/", "=", "\"", "'", ":", ";", "{", "}", "(", ")", "-", "_", "!")
            } else {
                listOf("    ", "(", ")", "[", "]", "{", "}", ":", "=", "\"", "'", "#", "_", ".", "+", "-", "*", "/", "%")
            }
            symbols.forEach { sym ->
                val label = if (sym == "    ") "TAB" else sym
                Surface(
                    onClick = { onContentChange(activeTab.content + sym) },
                    shape = RoundedCornerShape(6.dp),
                    color = ObsidianSurfaceHigh,
                    border = BorderStroke(1.dp, ObsidianBorder),
                ) {
                    Text(
                        text = label,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 12.sp,
                        color = TextPrimary,
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                    )
                }
            }
        }

        HorizontalDivider(color = ObsidianBorder)

        // Bottom Terminal Drawer Header (always accessible in Editor!)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(if (uiState.bottomTerminalOpen) Color(0xFF0E141F) else ObsidianSurface)
                .clickable(onClick = onToggleDrawer)
                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
                .testTag("editor_terminal_drawer_toggle"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Terminal,
                    contentDescription = null,
                    tint = if (uiState.activeSession?.isBusy == true) AmberPython else EmeraldPrimary,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (uiState.activeSession?.isBusy == true) "Terminal • Ishlamoqda..." else "Terminal",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onOpenFullscreenTerminal) {
                    Icon(Icons.Filled.OpenInFull, contentDescription = "Katta terminal", tint = CyanAccent, modifier = Modifier.size(17.dp))
                }
                IconButton(onClick = onToggleDrawer) {
                    Icon(
                        imageVector = if (uiState.bottomTerminalOpen) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowUp,
                        contentDescription = "Terminalni ochish/yopish",
                        tint = TextSecondary,
                    )
                }
            }
        }

        // Slide-open bottom Python/Termux terminal drawer!
        AnimatedVisibility(
            visible = uiState.bottomTerminalOpen,
            enter = expandVertically(),
            exit = shrinkVertically(),
            modifier = Modifier.weight(if (uiState.bottomTerminalOpen) 0.48f else 0.001f),
        ) {
            val session: TerminalSession? = uiState.activeSession
            if (session != null) {
                TerminalConsoleView(
                    session = session,
                    fontSizeSp = (uiState.terminalFontSizeSp - 0.5f).coerceAtLeast(10f),
                    ctrlActive = uiState.ctrlActive,
                    altActive = uiState.altActive,
                    promptLabel = formatPromptCwd(File(session.cwdPath)),
                    modifier = Modifier.fillMaxHeight(),
                    onSubmit = { cmd -> onTerminalSubmit(session.id, cmd) },
                    onCtrlC = onTerminalCtrlC,
                    onToggleCtrl = onToggleCtrl,
                    onToggleAlt = onToggleAlt,
                    onClear = onClearTerminal,
                    onOpenUrl = onOpenUrl,
                    fitMode = uiState.terminalFitMode,
                    onCycleFitMode = onCycleTerminalFitMode,
                    onTerminalSizeChanged = onTerminalSizeChanged,
                    getSuggestions = { txt -> getTerminalSuggestions(session, txt) },
                )
            }
        }
    }
}
