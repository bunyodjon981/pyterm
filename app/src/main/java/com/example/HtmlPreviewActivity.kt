package com.example

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.core.ConsoleEntry
import com.example.ui.theme.AmberPython
import com.example.ui.theme.CoralError
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.EmeraldPrimary
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.PyTermTheme
import com.example.ui.theme.TextSecondary
import java.io.File

class HtmlPreviewActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val filePath = intent.getStringExtra(EXTRA_FILE_PATH)
        val url = intent.getStringExtra(EXTRA_URL)

        setContent {
            PyTermTheme {
                HtmlPreviewScreen(
                    filePath = filePath,
                    remoteUrl = url,
                    onExit = { finish() },
                )
            }
        }
    }

    companion object {
        const val EXTRA_FILE_PATH = "extra_file_path"
        const val EXTRA_URL = "extra_url"
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun HtmlPreviewScreen(
    filePath: String?,
    remoteUrl: String?,
    onExit: () -> Unit,
) {
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var menuExpanded by remember { mutableStateOf(false) }
    var consoleVisible by remember { mutableStateOf(false) }
    val consoleLogs = remember { mutableStateListOf<ConsoleEntry>() }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.apply {
                stopLoading()
                webChromeClient = null
                loadUrl("about:blank")
                removeAllViews()
                destroy()
            }
            webViewRef = null
        }
    }

    BackHandler {
        val wv = webViewRef
        if (consoleVisible) {
            consoleVisible = false
        } else if (wv != null && wv.canGoBack()) {
            wv.goBack()
        } else {
            onExit()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    setBackgroundColor(android.graphics.Color.parseColor("#0B0E14"))
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        databaseEnabled = true
                        allowFileAccess = true
                        allowContentAccess = true
                        useWideViewPort = true
                        loadWithOverviewMode = true
                        builtInZoomControls = true
                        displayZoomControls = false
                        mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                        mediaPlaybackRequiresUserGesture = false
                    }
                    webViewClient = object : WebViewClient() {
                        override fun onReceivedError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            error: WebResourceError?,
                        ) {
                            consoleLogs.add(
                                ConsoleEntry("ERROR", "${error?.description ?: "Yuklash xatosi"} (${request?.url})"),
                            )
                        }
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onConsoleMessage(msg: ConsoleMessage?): Boolean {
                            if (msg != null) {
                                val lvl = when (msg.messageLevel()) {
                                    ConsoleMessage.MessageLevel.ERROR -> "ERROR"
                                    ConsoleMessage.MessageLevel.WARNING -> "WARN"
                                    else -> "LOG"
                                }
                                consoleLogs.add(ConsoleEntry(lvl, "${msg.message()}  [line ${msg.lineNumber()}]"))
                            }
                            return true
                        }
                    }
                    when {
                        !remoteUrl.isNullOrBlank() -> loadUrl(remoteUrl)
                        !filePath.isNullOrBlank() -> {
                            val f = File(filePath)
                            if (f.exists()) {
                                loadUrl("file://${f.absolutePath}")
                            } else {
                                loadDataWithBaseURL(null, "<h2>Fayl topilmadi</h2>", "text/html", "UTF-8", null)
                            }
                        }
                    }
                    webViewRef = this
                }
            },
        )

        // Subtle, unobtrusive floating pill button — keeps screen 100% pure & blank for HTML output
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp),
        ) {
            if (!menuExpanded) {
                Surface(
                    onClick = { menuExpanded = true },
                    shape = CircleShape,
                    color = ObsidianSurface.copy(alpha = 0.78f),
                    border = androidx.compose.foundation.BorderStroke(1.dp, ObsidianBorder.copy(alpha = 0.8f)),
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("preview_menu_toggle"),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.Menu,
                            contentDescription = "Ko‘rish boshqaruvi",
                            tint = EmeraldPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = ObsidianSurface.copy(alpha = 0.94f),
                    border = androidx.compose.foundation.BorderStroke(1.dp, ObsidianBorder),
                    tonalElevation = 8.dp,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = onExit,
                            modifier = Modifier.testTag("preview_exit_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Chiqish",
                                tint = CoralError,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        IconButton(
                            onClick = { webViewRef?.reload() },
                            modifier = Modifier.testTag("preview_reload_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = "Yangilash",
                                tint = CyanAccent,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        IconButton(
                            onClick = { consoleVisible = !consoleVisible },
                            modifier = Modifier.testTag("preview_console_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.BugReport,
                                contentDescription = "Konsol",
                                tint = if (consoleLogs.any { it.level == "ERROR" }) CoralError else AmberPython,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        IconButton(
                            onClick = { menuExpanded = false },
                            modifier = Modifier.testTag("preview_hide_controls"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Fullscreen,
                                contentDescription = "Tugmalarni yashirish",
                                tint = TextSecondary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }

        // Slide-up JS Console Inspector overlay
        AnimatedVisibility(
            visible = consoleVisible,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(240.dp)
                    .padding(horizontal = 8.dp, vertical = 72.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(ObsidianSurface.copy(alpha = 0.96f))
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(16.dp))
                    .windowInsetsPadding(WindowInsets.navigationBars),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "JS Konsol (${consoleLogs.size})",
                        style = MaterialTheme.typography.titleSmall,
                        color = EmeraldPrimary,
                    )
                    Row {
                        IconButton(onClick = { consoleLogs.clear() }) {
                            Icon(Icons.Filled.DeleteSweep, contentDescription = "Tozalash", tint = TextSecondary, modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { consoleVisible = false }) {
                            Icon(Icons.Filled.Close, contentDescription = "Yopish", tint = TextSecondary, modifier = Modifier.size(18.dp))
                        }
                    }
                }
                if (consoleLogs.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            "Konsol xabarlari yo‘q",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(consoleLogs) { entry ->
                            val color = when (entry.level) {
                                "ERROR" -> CoralError
                                "WARN" -> AmberPython
                                else -> EmeraldPrimary
                            }
                            Row(verticalAlignment = Alignment.Top) {
                                Text(
                                    text = "[${entry.level}] ",
                                    color = color,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = entry.message,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 11.sp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
