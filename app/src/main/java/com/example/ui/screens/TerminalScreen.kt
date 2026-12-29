package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.TextDecrease
import androidx.compose.material.icons.filled.TextIncrease
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.AnsiParser
import com.example.core.TerminalFitMode
import com.example.core.TerminalLineKind
import com.example.core.TerminalSession
import com.example.ui.theme.AmberPython
import com.example.ui.theme.AnsiBlue
import com.example.ui.theme.AnsiGreen
import com.example.ui.theme.AnsiRed
import com.example.ui.theme.AnsiYellow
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
import java.io.File

@Composable
fun FullscreenTerminalScreen(
    sessions: List<TerminalSession>,
    activeSession: TerminalSession?,
    fontSizeSp: Float,
    ctrlActive: Boolean,
    altActive: Boolean,
    formatPromptCwd: (File) -> String,
    onSelectSession: (String) -> Unit,
    onNewSession: () -> Unit,
    onCloseSession: (String) -> Unit,
    onSubmitCommand: (String, String) -> Unit,
    onCtrlC: () -> Unit,
    onToggleCtrl: () -> Unit,
    onToggleAlt: () -> Unit,
    onClear: () -> Unit,
    onZoom: (Float) -> Unit,
    onOpenUrl: (String) -> Unit,
    onExitToFiles: () -> Unit,
    fitMode: TerminalFitMode = TerminalFitMode.FIT,
    onCycleFitMode: () -> Unit = {},
    onTerminalSizeChanged: (Int, Int) -> Unit = { _, _ -> },
    getSuggestions: (TerminalSession, String) -> List<String> = { _, _ -> emptyList() },
    onOpenMenu: () -> Unit = {},
) {
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF070A0F)),
    ) {
        // Fullscreen terminal header with session tabs
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(ObsidianSurface)
                .padding(start = 2.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onOpenMenu,
                modifier = Modifier.testTag("terminal_menu_button"),
            ) {
                Icon(Icons.Filled.MoreVert, contentDescription = "Menyu", tint = TextPrimary)
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                sessions.forEach { session ->
                    val selected = session.id == activeSession?.id
                    Surface(
                        onClick = { onSelectSession(session.id) },
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) EmeraldContainer else ObsidianSurfaceHigh,
                        border = BorderStroke(
                            1.dp,
                            if (selected) EmeraldPrimary.copy(alpha = 0.6f) else ObsidianBorder,
                        ),
                        modifier = Modifier.height(36.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 10.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (session.isBusy) AmberPython else EmeraldPrimary),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = session.title,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 11.sp,
                                color = if (selected) EmeraldPrimary else TextSecondary,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            )
                            if (sessions.size > 1) {
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription = "Sessiyani yopish",
                                    tint = TextMuted,
                                    modifier = Modifier
                                        .padding(start = 6.dp, end = 2.dp)
                                        .size(14.dp)
                                        .clickable { onCloseSession(session.id) },
                                )
                            } else {
                                Spacer(Modifier.width(6.dp))
                            }
                        }
                    }
                }
                IconButton(
                    onClick = onNewSession,
                    modifier = Modifier.testTag("terminal_new_session"),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = "Yangi sessiya", tint = EmeraldPrimary, modifier = Modifier.size(20.dp))
                }
            }

            IconButton(onClick = { onZoom(-1f) }) {
                Icon(Icons.Filled.TextDecrease, contentDescription = "Kichikroq shrift", tint = TextSecondary, modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = { onZoom(1f) }) {
                Icon(Icons.Filled.TextIncrease, contentDescription = "Kattaroq shrift", tint = TextSecondary, modifier = Modifier.size(18.dp))
            }
            IconButton(
                onClick = {
                    val all = activeSession?.lines?.joinToString("") { it.text }.orEmpty()
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("PyTerm Output", all))
                },
            ) {
                Icon(Icons.Filled.ContentCopy, contentDescription = "Nusxa olish", tint = TextSecondary, modifier = Modifier.size(18.dp))
            }
            IconButton(
                onClick = onClear,
                modifier = Modifier.testTag("terminal_clear_button"),
            ) {
                Icon(Icons.Filled.DeleteSweep, contentDescription = "Tozalash", tint = TextSecondary, modifier = Modifier.size(18.dp))
            }
            IconButton(
                onClick = onExitToFiles,
                modifier = Modifier.testTag("terminal_exit_button"),
            ) {
                Icon(Icons.Filled.Close, contentDescription = "Chiqish", tint = CoralError, modifier = Modifier.size(20.dp))
            }
        }

        HorizontalDivider(color = ObsidianBorder)

        if (activeSession != null) {
            TerminalConsoleView(
                session = activeSession,
                fontSizeSp = fontSizeSp,
                ctrlActive = ctrlActive,
                altActive = altActive,
                promptLabel = formatPromptCwd(File(activeSession.cwdPath)),
                modifier = Modifier.weight(1f),
                onSubmit = { cmd -> onSubmitCommand(activeSession.id, cmd) },
                onCtrlC = onCtrlC,
                onToggleCtrl = onToggleCtrl,
                onToggleAlt = onToggleAlt,
                onClear = onClear,
                onOpenUrl = onOpenUrl,
                fitMode = fitMode,
                onCycleFitMode = onCycleFitMode,
                onTerminalSizeChanged = onTerminalSizeChanged,
                getSuggestions = { txt -> getSuggestions(activeSession, txt) },
            )
        }
    }
}

@Composable
fun TerminalConsoleView(
    session: TerminalSession,
    fontSizeSp: Float,
    ctrlActive: Boolean,
    altActive: Boolean,
    promptLabel: String,
    modifier: Modifier = Modifier,
    onSubmit: (String) -> Unit,
    onCtrlC: () -> Unit,
    onToggleCtrl: () -> Unit,
    onToggleAlt: () -> Unit,
    onClear: () -> Unit,
    onOpenUrl: (String) -> Unit,
    fitMode: TerminalFitMode = TerminalFitMode.FIT,
    onCycleFitMode: () -> Unit = {},
    onTerminalSizeChanged: (Int, Int) -> Unit = { _, _ -> },
    getSuggestions: (String) -> List<String> = { emptyList() },
) {
    val listState = rememberLazyListState()
    val hScrollState = rememberScrollState()
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    var inputText by remember(session.id) { mutableStateOf("") }
    var histIdx by remember(session.id) { mutableIntStateOf(-1) }

    LaunchedEffect(session.lines.size) {
        if (session.lines.isNotEmpty()) {
            listState.animateScrollToItem(session.lines.lastIndex)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Color(0xFF070A0F)),
    ) {
        // Clickable local server URL banner when Flask / http.server starts
        val liveUrl = session.detectedUrl
        if (liveUrl != null) {
            Surface(
                onClick = { onOpenUrl(liveUrl) },
                color = CyanContainer,
                border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .testTag("terminal_open_url_banner"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.OpenInBrowser, contentDescription = null, tint = CyanAccent, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Server ishlayapti: $liveUrl",
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 11.sp,
                            color = CyanAccent,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Text(
                        text = "Ochish →",
                        style = MaterialTheme.typography.labelLarge,
                        color = EmeraldPrimary,
                    )
                }
            }
        }

        // Screen-aware scrollable output buffer with ANSI colors and auto-fit scaling
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            val availWidthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
            val availHeightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)

            val baseCharWidthPx = remember(fontSizeSp, density) {
                textMeasurer.measure(
                    text = "MMMMMMMMMM",
                    style = TextStyle(fontFamily = JetBrainsMonoFontFamily, fontSize = fontSizeSp.sp),
                ).size.width / 10f
            }.coerceAtLeast(1f)

            val baseLineHeightPx = with(density) { (fontSizeSp + 4.5f).sp.toPx() }.coerceAtLeast(1f)
            val measuredCols = (availWidthPx / baseCharWidthPx).toInt().coerceIn(28, 180)
            val measuredRows = (availHeightPx / baseLineHeightPx).toInt().coerceIn(10, 90)

            LaunchedEffect(measuredCols, measuredRows) {
                onTerminalSizeChanged(measuredCols, measuredRows)
            }

            // Compute max visible line length across recent output so wide ASCII banners/tables auto-fit cleanly!
            val maxLineChars = remember(session.lines) {
                var maxW = 0
                for (ln in session.lines.takeLast(200)) {
                    val w = AnsiParser.displayWidth(ln.text.trimEnd('\n'))
                    if (w > maxW) maxW = w
                }
                maxW
            }

            val effectiveFontSp = remember(fitMode, fontSizeSp, maxLineChars, availWidthPx, baseCharWidthPx) {
                if (fitMode == TerminalFitMode.FIT && maxLineChars > 0) {
                    val neededWidthPx = maxLineChars * baseCharWidthPx
                    if (neededWidthPx > availWidthPx) {
                        val scale = (availWidthPx / neededWidthPx).coerceIn(0.45f, 1f)
                        (fontSizeSp * scale).coerceIn(6.5f, fontSizeSp)
                    } else {
                        fontSizeSp
                    }
                } else {
                    fontSizeSp
                }
            }
            val effectiveLineHeightSp = (effectiveFontSp + if (effectiveFontSp < 10f) 2.5f else 4.5f).sp
            val useHScroll = fitMode == TerminalFitMode.SCROLL
            val listModifier = Modifier
                .fillMaxSize()
                .let { if (useHScroll) it.horizontalScroll(hScrollState) else it }

            LazyColumn(
                state = listState,
                modifier = listModifier,
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                items(session.lines, key = { it.id }) { line ->
                    val defaultColor = when (line.kind) {
                        TerminalLineKind.STDOUT -> TextPrimary
                        TerminalLineKind.STDERR -> AnsiRed
                        TerminalLineKind.COMMAND -> AnsiBlue
                        TerminalLineKind.SYSTEM -> TextSecondary
                        TerminalLineKind.SUCCESS -> AnsiGreen
                        TerminalLineKind.URL -> CyanAccent
                    }
                    val clean = line.text.trimEnd('\n')
                    val annotated = remember(clean, defaultColor) {
                        AnsiParser.parse(clean, defaultColor)
                    }
                    if (line.url != null) {
                        Text(
                            text = AnsiParser.stripAnsi(clean),
                            color = CyanAccent,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = effectiveFontSp.sp,
                            lineHeight = effectiveLineHeightSp,
                            softWrap = !useHScroll,
                            textDecoration = TextDecoration.Underline,
                            modifier = Modifier
                                .clickable { onOpenUrl(line.url) }
                                .padding(vertical = 2.dp),
                        )
                    } else {
                        Text(
                            text = annotated,
                            color = defaultColor,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = effectiveFontSp.sp,
                            lineHeight = effectiveLineHeightSp,
                            softWrap = !useHScroll,
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = ObsidianBorder.copy(alpha = 0.7f))

        // Live command autocomplete suggestions strip (up to 4 smart matches above input)
        val suggestions = remember(inputText, session.cwdPath, session.commandHistory.size, session.lines.size) {
            if (session.awaitingInput || inputText.isBlank()) emptyList() else getSuggestions(inputText)
        }
        if (suggestions.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF0E1520))
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 5.dp)
                    .testTag("terminal_suggestions_bar"),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                suggestions.forEach { suggestion ->
                    Surface(
                        onClick = { inputText = suggestion },
                        shape = RoundedCornerShape(8.dp),
                        color = ObsidianSurfaceHigh,
                        border = BorderStroke(1.dp, EmeraldPrimary.copy(alpha = 0.45f)),
                        modifier = Modifier.testTag("suggestion_${suggestion.trim().replace(" ", "_")}"),
                    ) {
                        Text(
                            text = suggestion.trim(),
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = EmeraldPrimary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }

        // Input line
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF0B0F17))
                .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (session.awaitingInput) "input> " else "$promptLabel $ ",
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = fontSizeSp.sp,
                fontWeight = FontWeight.Bold,
                color = if (session.awaitingInput) AnsiYellow else EmeraldPrimary,
            )
            BasicTextField(
                value = inputText,
                onValueChange = { inputText = it },
                singleLine = true,
                textStyle = TextStyle(
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = fontSizeSp.sp,
                    color = TextPrimary,
                ),
                cursorBrush = SolidColor(EmeraldPrimary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(
                    onSend = {
                        val toSend = inputText
                        inputText = ""
                        histIdx = -1
                        onSubmit(toSend)
                    },
                ),
                decorationBox = { inner ->
                    Box(modifier = Modifier.fillMaxWidth()) {
                        if (inputText.isEmpty()) {
                            Text(
                                text = if (session.awaitingInput) "Javob yozing..." else "Buyruq yozing (help, ls, pip install...)",
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = (fontSizeSp - 0.5f).sp,
                                color = TextMuted,
                            )
                        }
                        inner()
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 8.dp)
                    .testTag("terminal_command_input"),
            )
            if (session.isBusy) {
                IconButton(
                    onClick = onCtrlC,
                    modifier = Modifier.testTag("terminal_stop_button"),
                ) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(CoralContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Filled.Stop, contentDescription = "To‘xtatish", tint = CoralError, modifier = Modifier.size(18.dp))
                    }
                }
            }
            IconButton(
                onClick = {
                    val toSend = inputText
                    inputText = ""
                    histIdx = -1
                    onSubmit(toSend)
                },
                modifier = Modifier.testTag("terminal_send_button"),
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.Send,
                    contentDescription = "Yuborish",
                    tint = EmeraldPrimary,
                    modifier = Modifier.size(19.dp),
                )
            }
        }

        // Termux-style quick keys toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(ObsidianSurface)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TermuxKey("CTRL", active = ctrlActive, onClick = onToggleCtrl)
            TermuxKey("ALT", active = altActive, onClick = onToggleAlt)
            TermuxKey("^C", accent = CoralError, onClick = onCtrlC)
            TermuxKey("TAB", onClick = { inputText += "    " })
            TermuxKey("↑", onClick = {
                val h = session.commandHistory
                if (h.isNotEmpty()) {
                    histIdx = if (histIdx == -1) h.lastIndex else (histIdx - 1).coerceAtLeast(0)
                    inputText = h[histIdx]
                }
            })
            TermuxKey("↓", onClick = {
                val h = session.commandHistory
                if (h.isNotEmpty() && histIdx != -1) {
                    histIdx = (histIdx + 1)
                    if (histIdx > h.lastIndex) { histIdx = -1; inputText = "" }
                    else inputText = h[histIdx]
                }
            })
            listOf("/", "-", "~", "|", "&&", ">", "\"", "'").forEach { sym ->
                TermuxKey(sym, onClick = { inputText += sym })
            }
            TermuxKey("ls", accent = CyanAccent, onClick = { onSubmit("ls -la") })
            TermuxKey("pip", accent = AmberPython, onClick = { inputText = "pip install " })
            TermuxKey(
                label = fitMode.label,
                active = fitMode != TerminalFitMode.WRAP,
                accent = CyanAccent,
                onClick = onCycleFitMode,
            )
            TermuxKey("clear", onClick = onClear)
        }
    }
}

@Composable
private fun TermuxKey(
    label: String,
    active: Boolean = false,
    accent: Color = TextPrimary,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(6.dp),
        color = if (active) EmeraldContainer else ObsidianSurfaceHigh,
        border = BorderStroke(1.dp, if (active) EmeraldPrimary else ObsidianBorder),
        modifier = Modifier
            .height(34.dp)
            .padding(horizontal = 0.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 10.dp),
        ) {
            Text(
                text = label,
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (active) EmeraldPrimary else accent,
            )
        }
    }
}
