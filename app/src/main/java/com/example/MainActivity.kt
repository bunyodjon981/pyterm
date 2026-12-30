package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.MainTab
import com.example.core.OverlayScreen
import com.example.ui.CloudViewModel
import com.example.ui.MainViewModel
import com.example.ui.PreviewEvent
import com.example.ui.screens.AdminPanelScreen
import com.example.ui.screens.AppDrawerContent
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.EditorScreen
import com.example.ui.screens.FilesScreen
import com.example.ui.screens.FullscreenTerminalScreen
import com.example.ui.screens.LibraryCreatorScreen
import com.example.ui.screens.PackagesScreen
import com.example.ui.screens.PremiumScreen
import com.example.ui.theme.CoralError
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.CyanContainer
import com.example.ui.theme.EmeraldContainer
import com.example.ui.theme.EmeraldPrimary
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.PyTermTheme
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()
    private val cloudViewModel: CloudViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PyTermTheme {
                PyTermRoot(viewModel = viewModel, cloudViewModel = cloudViewModel)
            }
        }
    }
}

@Composable
private fun PyTermRoot(
    viewModel: MainViewModel,
    cloudViewModel: CloudViewModel,
) {
    val context = LocalContext.current
    val cloudState by cloudViewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        cloudViewModel.tryAutoSignIn(context)
    }

    LaunchedEffect(cloudState.toastMessage) {
        cloudState.toastMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            cloudViewModel.clearToast()
        }
    }

    if (!cloudState.isSignedIn) {
        Box(modifier = Modifier.fillMaxSize()) {
            AuthScreen(
                isSigningIn = cloudState.isSigningIn,
                isSendingOtp = cloudState.isSendingOtp,
                isVerifyingOtp = cloudState.isVerifyingOtp,
                otpBackendConfigured = cloudState.otpBackendConfigured,
                otpSentToEmail = cloudState.otpSentToEmail,
                otpCooldownSeconds = cloudState.otpCooldownSeconds,
                errorMessage = cloudState.authError,
                showConfigErrorDialog = cloudState.authConfigError,
                onDismissConfigError = { cloudViewModel.dismissAuthConfigError() },
                onGoogleSignIn = { cloudViewModel.signInWithGoogle(context) },
                onSendEmailOtp = cloudViewModel::sendEmailOtp,
                onVerifyEmailOtp = cloudViewModel::verifyEmailOtp,
                onResetEmailOtp = cloudViewModel::resetEmailOtpStep,
                onCopyToast = { cloudViewModel.showToast(it) },
            )
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing),
            )
        }
    } else {
        key(cloudState.activeUid) {
            PyTermApp(
                viewModel = viewModel,
                cloudViewModel = cloudViewModel,
            )
        }
    }
}

@Composable
private fun PyTermApp(
    viewModel: MainViewModel,
    cloudViewModel: CloudViewModel,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(DrawerValue.Closed)

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val cloudState by cloudViewModel.state.collectAsStateWithLifecycle()
    val premiumStatus by cloudViewModel.premiumStatus.collectAsStateWithLifecycle()
    val runningJobs by viewModel.runningJobs.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    val displayName = cloudState.activeDisplayName
    val email = cloudState.activeEmail
    val uid = cloudState.activeUid

    // Request POST_NOTIFICATIONS on Android 13+ so 24/7 bot & announcement notifications display reliably
    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.previewEvents.collect { event ->
            val intent = Intent(context, HtmlPreviewActivity::class.java).apply {
                when (event) {
                    is PreviewEvent.OpenHtmlFile -> putExtra(HtmlPreviewActivity.EXTRA_FILE_PATH, event.filePath)
                    is PreviewEvent.OpenUrl -> putExtra(HtmlPreviewActivity.EXTRA_URL, event.url)
                }
            }
            context.startActivity(intent)
        }
    }

    LaunchedEffect(uiState.snackbarMessage) {
        uiState.snackbarMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearSnackbar()
        }
    }

    LaunchedEffect(cloudState.toastMessage) {
        cloudState.toastMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            cloudViewModel.clearToast()
        }
    }

    val openMenu: () -> Unit = { scope.launch { drawerState.open() } }
    val closeMenuAnd: (() -> Unit) -> Unit = { action ->
        scope.launch {
            drawerState.close()
            action()
        }
    }

    // Proper back navigation inside drawer, overlays, tabs & workspace folders
    BackHandler(
        enabled = drawerState.isOpen ||
            cloudState.overlayScreen != OverlayScreen.NONE ||
            uiState.currentTab != MainTab.FILES ||
            uiState.breadcrumb.size > 1,
    ) {
        when {
            drawerState.isOpen -> scope.launch { drawerState.close() }
            cloudState.overlayScreen != OverlayScreen.NONE -> cloudViewModel.closeOverlay()
            uiState.currentTab == MainTab.FILES -> viewModel.navigateUp()
            uiState.currentTab == MainTab.EDITOR -> {
                if (uiState.bottomTerminalOpen) viewModel.toggleBottomTerminal(false)
                else viewModel.selectTab(MainTab.FILES)
            }
            uiState.currentTab == MainTab.TERMINAL || uiState.currentTab == MainTab.PACKAGES -> {
                viewModel.selectTab(MainTab.FILES)
            }
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = cloudState.overlayScreen == OverlayScreen.NONE,
        drawerContent = {
            AppDrawerContent(
                displayName = displayName,
                email = email,
                uid = uid,
                isAdmin = cloudState.isAdmin,
                isGoogleSignedIn = cloudState.isGoogleSignedIn,
                premiumStatus = premiumStatus,
                latestAnnouncement = cloudState.announcements.firstOrNull(),
                onOpenLibraryCreator = {
                    closeMenuAnd { cloudViewModel.openOverlay(OverlayScreen.LIBRARY_CREATOR) }
                },
                onOpenPremium = {
                    closeMenuAnd { cloudViewModel.openOverlay(OverlayScreen.PREMIUM) }
                },
                onOpenAdminPanel = {
                    closeMenuAnd { cloudViewModel.openOverlay(OverlayScreen.ADMIN_PANEL) }
                },
                onLinkGoogle = {
                    closeMenuAnd { cloudViewModel.signInWithGoogle(context) }
                },
                onSignOut = {
                    closeMenuAnd { cloudViewModel.signOut(context) }
                },
            )
        },
    ) {
        when (cloudState.overlayScreen) {
            OverlayScreen.LIBRARY_CREATOR -> {
                Scaffold(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(ObsidianBg)
                        .windowInsetsPadding(WindowInsets.safeDrawing),
                    containerColor = ObsidianBg,
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                ) { pad ->
                    Box(modifier = Modifier.fillMaxSize().padding(pad)) {
                        LibraryCreatorScreen(
                            publisher = cloudViewModel.pyPiPublisher,
                            authorName = displayName,
                            authorEmail = email,
                            onBack = { cloudViewModel.closeOverlay() },
                            onPublishedRecord = { res, summary ->
                                cloudViewModel.recordPublishedPackage(res, summary)
                                cloudViewModel.showToast("PyPI ga joylandi: ${res.normalizedName}!")
                            },
                            onInstallPublished = { pkgName ->
                                cloudViewModel.closeOverlay()
                                viewModel.installPackageFromUi(pkgName)
                            },
                            onShowMessage = { cloudViewModel.showToast(it) },
                        )
                    }
                }
            }

            OverlayScreen.PREMIUM -> {
                Scaffold(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(ObsidianBg)
                        .windowInsetsPadding(WindowInsets.safeDrawing),
                    containerColor = ObsidianBg,
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                ) { pad ->
                    Box(modifier = Modifier.fillMaxSize().padding(pad)) {
                        PremiumScreen(
                            displayName = displayName,
                            email = email,
                            uid = uid,
                            premiumStatus = premiumStatus,
                            onBack = { cloudViewModel.closeOverlay() },
                            onOpenCreator = { cloudViewModel.openOverlay(OverlayScreen.LIBRARY_CREATOR) },
                        )
                    }
                }
            }

            OverlayScreen.ADMIN_PANEL -> {
                Scaffold(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(ObsidianBg)
                        .windowInsetsPadding(WindowInsets.safeDrawing),
                    containerColor = ObsidianBg,
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                ) { pad ->
                    Box(modifier = Modifier.fillMaxSize().padding(pad)) {
                        AdminPanelScreen(
                            users = cloudState.allUsers,
                            packages = cloudState.allPackages,
                            onBack = { cloudViewModel.closeOverlay() },
                            onGrantPremium = cloudViewModel::grantOrRevokePremium,
                            onPublishAnnouncement = cloudViewModel::publishAnnouncement,
                        )
                    }
                }
            }

            OverlayScreen.NONE -> {
                MainIdeScaffold(
                    uiState = uiState,
                    runningJobs = runningJobs,
                    latestBanner = cloudState.latestAnnouncementBanner,
                    snackbarHostState = snackbarHostState,
                    viewModel = viewModel,
                    onOpenMenu = openMenu,
                    onDismissAnnouncement = { cloudViewModel.dismissAnnouncementBanner() },
                )
            }
        }
    }
}

@Composable
private fun MainIdeScaffold(
    uiState: com.example.ui.MainUiState,
    runningJobs: List<com.example.core.RunningJob>,
    latestBanner: com.example.core.Announcement?,
    snackbarHostState: SnackbarHostState,
    viewModel: MainViewModel,
    onOpenMenu: () -> Unit,
    onDismissAnnouncement: () -> Unit,
) {
    val bgJobs = runningJobs.filter { it.isBackgroundService }
    val lastBannerJob = remember { mutableStateOf(bgJobs.lastOrNull()) }
    if (bgJobs.isNotEmpty()) {
        lastBannerJob.value = bgJobs.last()
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .windowInsetsPadding(WindowInsets.safeDrawing),
        containerColor = ObsidianBg,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (uiState.currentTab != MainTab.TERMINAL) {
                NavigationBar(
                    containerColor = ObsidianSurface,
                    tonalElevation = 0.dp,
                ) {
                    val items = listOf(
                        Triple(MainTab.FILES, "Fayllar", Pair(Icons.Filled.Folder, Icons.Outlined.Folder)),
                        Triple(MainTab.EDITOR, "Muharrir", Pair(Icons.Filled.Code, Icons.Outlined.Code)),
                        Triple(MainTab.TERMINAL, "Terminal", Pair(Icons.Filled.Terminal, Icons.Outlined.Terminal)),
                        Triple(MainTab.PACKAGES, "Paketlar", Pair(Icons.Filled.Inventory2, Icons.Outlined.Inventory2)),
                    )
                    items.forEach { (tab, label, icons) ->
                        val selected = uiState.currentTab == tab
                        NavigationBarItem(
                            selected = selected,
                            onClick = { viewModel.selectTab(tab) },
                            icon = {
                                if (tab == MainTab.PACKAGES && bgJobs.isNotEmpty()) {
                                    BadgedBox(
                                        badge = {
                                            Badge(containerColor = EmeraldPrimary, contentColor = ObsidianBg) {
                                                Text("${bgJobs.size}")
                                            }
                                        },
                                    ) {
                                        Icon(
                                            if (selected) icons.first else icons.second,
                                            contentDescription = label,
                                        )
                                    }
                                } else {
                                    Icon(
                                        if (selected) icons.first else icons.second,
                                        contentDescription = label,
                                    )
                                }
                            },
                            label = { Text(label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = EmeraldPrimary,
                                selectedTextColor = EmeraldPrimary,
                                indicatorColor = EmeraldContainer,
                                unselectedIconColor = TextSecondary,
                                unselectedTextColor = TextSecondary,
                            ),
                            modifier = Modifier.testTag("nav_${tab.name.lowercase()}"),
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            // Live real-time Admin announcement banner
            AnimatedVisibility(visible = latestBanner != null && uiState.currentTab != MainTab.TERMINAL) {
                val ann = latestBanner ?: return@AnimatedVisibility
                Surface(
                    color = CyanContainer,
                    border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(0.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.Campaign, contentDescription = null, tint = CyanAccent, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(ann.title, style = MaterialTheme.typography.labelLarge, color = CyanAccent)
                            Text(ann.body, style = MaterialTheme.typography.bodySmall, color = TextPrimary, maxLines = 2)
                        }
                        IconButton(onClick = onDismissAnnouncement) {
                            Icon(Icons.Filled.Close, contentDescription = "Yopish", tint = TextSecondary, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            // Live 24/7 running bot/server status bar across app (except fullscreen terminal)
            AnimatedVisibility(visible = bgJobs.isNotEmpty() && uiState.currentTab != MainTab.TERMINAL) {
                val primary = bgJobs.lastOrNull() ?: lastBannerJob.value ?: return@AnimatedVisibility
                Surface(
                    onClick = { viewModel.selectTab(MainTab.PACKAGES) },
                    color = EmeraldContainer,
                    border = BorderStroke(1.dp, EmeraldPrimary.copy(alpha = 0.45f)),
                    shape = RoundedCornerShape(0.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(EmeraldPrimary),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "24/7 Faol: ${primary.name}" + if (bgJobs.size > 1) " (+${bgJobs.size - 1})" else "",
                                style = MaterialTheme.typography.labelLarge,
                                color = EmeraldPrimary,
                            )
                        }
                        IconButton(
                            onClick = { viewModel.stopAllBackgroundJobs() },
                            modifier = Modifier.testTag("banner_stop_all_bots"),
                        ) {
                            Icon(Icons.Filled.Stop, contentDescription = "Botni to‘xtatish", tint = CoralError, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            Box(modifier = Modifier.weight(1f)) {
                when (uiState.currentTab) {
                    MainTab.FILES -> FilesScreen(
                        uiState = uiState,
                        templates = viewModel.templates,
                        onNavigateDir = viewModel::navigateToDirectory,
                        onRefresh = viewModel::refreshDirectory,
                        onSearchChange = viewModel::updateSearchQuery,
                        onOpenFile = { viewModel.openFile(it, switchToEditor = true) },
                        onRunNode = viewModel::runFileNode,
                        onCreateFile = { name, content -> viewModel.createNewFile(name, content) },
                        onCreateFolder = viewModel::createNewFolder,
                        onRenameNode = viewModel::renameNode,
                        onDuplicateNode = viewModel::duplicateNode,
                        onDeleteNode = viewModel::deleteNode,
                        onImportUri = viewModel::importFile,
                        onOpenTerminalHere = { viewModel.selectTab(MainTab.TERMINAL) },
                        onOpenMenu = onOpenMenu,
                    )

                    MainTab.EDITOR -> EditorScreen(
                        uiState = uiState,
                        runningJobs = runningJobs,
                        formatPromptCwd = viewModel::formatPromptCwd,
                        onSelectTab = viewModel::selectEditorTab,
                        onCloseTab = viewModel::closeEditorTab,
                        onContentChange = viewModel::updateActiveTabContent,
                        onSave = { viewModel.saveActiveTab(true) },
                        onRun = viewModel::runActiveTab,
                        onStopJob = viewModel::stopJob,
                        onToggleDrawer = { viewModel.toggleBottomTerminal() },
                        onOpenFullscreenTerminal = { viewModel.selectTab(MainTab.TERMINAL) },
                        onOpenFiles = { viewModel.selectTab(MainTab.FILES) },
                        onZoom = viewModel::adjustEditorFontSize,
                        onToggleWrap = viewModel::toggleWordWrap,
                        onToggleForceBg = viewModel::toggleForceBackground,
                        onTerminalSubmit = { sid, cmd -> viewModel.submitTerminalInput(sid, cmd) },
                        onTerminalCtrlC = viewModel::sendCtrlC,
                        onToggleCtrl = viewModel::toggleCtrl,
                        onToggleAlt = viewModel::toggleAlt,
                        onClearTerminal = viewModel::clearActiveTerminal,
                        onOpenUrl = viewModel::openUrlInPreview,
                        onCycleTerminalFitMode = viewModel::cycleTerminalFitMode,
                        onTerminalSizeChanged = viewModel::updateTerminalDimensions,
                        getTerminalSuggestions = viewModel::getTerminalSuggestions,
                        onOpenMenu = onOpenMenu,
                    )

                    MainTab.TERMINAL -> FullscreenTerminalScreen(
                        sessions = uiState.terminalSessions,
                        activeSession = uiState.activeSession,
                        fontSizeSp = uiState.terminalFontSizeSp,
                        ctrlActive = uiState.ctrlActive,
                        altActive = uiState.altActive,
                        formatPromptCwd = viewModel::formatPromptCwd,
                        onSelectSession = viewModel::selectTerminalSession,
                        onNewSession = { viewModel.createNewTerminalSession() },
                        onCloseSession = viewModel::closeTerminalSession,
                        onSubmitCommand = { sid, cmd -> viewModel.submitTerminalInput(sid, cmd) },
                        onCtrlC = viewModel::sendCtrlC,
                        onToggleCtrl = viewModel::toggleCtrl,
                        onToggleAlt = viewModel::toggleAlt,
                        onClear = viewModel::clearActiveTerminal,
                        onZoom = viewModel::adjustTerminalFontSize,
                        onOpenUrl = viewModel::openUrlInPreview,
                        onExitToFiles = { viewModel.selectTab(MainTab.EDITOR) },
                        fitMode = uiState.terminalFitMode,
                        onCycleFitMode = viewModel::cycleTerminalFitMode,
                        onTerminalSizeChanged = viewModel::updateTerminalDimensions,
                        getSuggestions = viewModel::getTerminalSuggestions,
                        onOpenMenu = onOpenMenu,
                    )

                    MainTab.PACKAGES -> PackagesScreen(
                        uiState = uiState,
                        runningJobs = runningJobs,
                        onInstallPackage = viewModel::installPackageFromUi,
                        onUninstallPackage = viewModel::uninstallPackageFromUi,
                        onRefreshPackages = viewModel::refreshPackages,
                        onStopJob = viewModel::stopJob,
                        onStopAllBots = viewModel::stopAllBackgroundJobs,
                        onOpenUrl = viewModel::openUrlInPreview,
                        loadPackageFiles = viewModel::getPackageSourceFiles,
                        buildPackageEntries = viewModel::buildPackageEntries,
                        onExportPackage = viewModel::exportPackageToWorkspace,
                        onOpenPackageFile = viewModel::openPackageSourceFile,
                        onOpenMenu = onOpenMenu,
                    )
                }
            }
        }
    }
}
