package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.PyTermApplication
import com.example.core.EditorTab
import com.example.core.FileTemplate
import com.example.core.MainTab
import com.example.core.PackageInfo
import com.example.core.PackageFileEntry
import com.example.core.RunningJob
import com.example.core.TerminalCallbacks
import com.example.core.AnsiParser
import com.example.core.TerminalFitMode
import com.example.core.TerminalLine
import com.example.core.TerminalLineKind
import com.example.core.TerminalSession
import com.example.core.WorkspaceNode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

sealed interface PreviewEvent {
    data class OpenHtmlFile(val filePath: String) : PreviewEvent
    data class OpenUrl(val url: String) : PreviewEvent
}

data class MainUiState(
    val currentTab: MainTab = MainTab.FILES,
    val currentDirPath: String = "",
    val breadcrumb: List<Pair<String, String>> = emptyList(),
    val nodes: List<WorkspaceNode> = emptyList(),
    val searchQuery: String = "",
    val openTabs: List<EditorTab> = emptyList(),
    val activeTabPath: String? = null,
    val bottomTerminalOpen: Boolean = false,
    val terminalSessions: List<TerminalSession> = emptyList(),
    val activeSessionId: String = "",
    val editorFontSizeSp: Float = 13f,
    val terminalFontSizeSp: Float = 12.5f,
    val terminalFitMode: TerminalFitMode = TerminalFitMode.FIT,
    val terminalCols: Int = 52,
    val terminalRows: Int = 28,
    val wordWrap: Boolean = false,
    val installedPackages: List<PackageInfo> = emptyList(),
    val userPackagesSizeBytes: Long = 0L,
    val isLoadingPackages: Boolean = false,
    val forceBackgroundOnRun: Boolean = false,
    val snackbarMessage: String? = null,
    val ctrlActive: Boolean = false,
    val altActive: Boolean = false,
    val pythonReadyText: String = "Python 3.11",
    val isInstallingPackage: Boolean = false,
) {
    val activeTab: EditorTab?
        get() = openTabs.firstOrNull { it.path == activeTabPath }

    val activeSession: TerminalSession?
        get() = terminalSessions.firstOrNull { it.id == activeSessionId }
            ?: terminalSessions.firstOrNull()
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as PyTermApplication).container
    private val workspace = container.workspaceManager
    private val pythonEngine = container.pythonEngine
    private val pyPiInstaller = container.pyPiInstaller
    private val terminalEngine = container.terminalEngine
    val jobRegistry = container.jobRegistry

    private val lineIdGen = AtomicLong(1L)

    private val _previewEvents = MutableSharedFlow<PreviewEvent>(extraBufferCapacity = 8)
    val previewEvents: SharedFlow<PreviewEvent> = _previewEvents.asSharedFlow()

    val runningJobs: StateFlow<List<RunningJob>> = jobRegistry.jobs

    private val _uiState: MutableStateFlow<MainUiState>

    val uiState: StateFlow<MainUiState>

    init {
        val firstSessionId = UUID.randomUUID().toString()
        val welcomeLines = listOf(
            TerminalLine(
                lineIdGen.getAndIncrement(),
                "PyTerm Terminal v1.0 • Python 3.11 (offline + PyPI)\n",
                TerminalLineKind.SUCCESS,
            ),
            TerminalLine(
                lineIdGen.getAndIncrement(),
                "Buyruqlar ro‘yxati uchun 'help' yozing. Paket yuklash: 'pip install <nomi>'\n\n",
                TerminalLineKind.SYSTEM,
            ),
        )
        val firstSession = TerminalSession(
            id = firstSessionId,
            title = "sh-1",
            cwdPath = workspace.rootDir.absolutePath,
            lines = welcomeLines,
        )
        _uiState = MutableStateFlow(
            MainUiState(
                currentTab = MainTab.FILES,
                currentDirPath = workspace.rootDir.absolutePath,
                breadcrumb = buildBreadcrumb(workspace.rootDir),
                nodes = workspace.listDirectory(workspace.rootDir),
                terminalSessions = listOf(firstSession),
                activeSessionId = firstSessionId,
            ),
        )
        uiState = _uiState.asStateFlow()

        // Warm up starter tab & Python runtime quietly on IO
        openFile(File(workspace.rootDir, "index.html"), switchToEditor = false)
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { pythonEngine.ensureInitialized() }
            _uiState.update { it.copy(pythonReadyText = pythonEngine.pythonVersionString) }
            refreshPackages()
        }
    }

    val templates: List<FileTemplate>
        get() = workspace.templates()

    fun selectTab(tab: MainTab) {
        _uiState.update { it.copy(currentTab = tab) }
        if (tab == MainTab.FILES) refreshDirectory()
        if (tab == MainTab.PACKAGES) refreshPackages()
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    private fun showMessage(msg: String) {
        _uiState.update { it.copy(snackbarMessage = msg) }
    }

    fun navigateToDirectory(dir: File) {
        val target = if (dir.exists() && dir.isDirectory) dir else workspace.rootDir
        _uiState.update {
            it.copy(
                currentDirPath = target.absolutePath,
                breadcrumb = buildBreadcrumb(target),
                nodes = workspace.listDirectory(target),
                searchQuery = "",
            )
        }
    }

    fun navigateUp(): Boolean {
        val current = File(_uiState.value.currentDirPath)
        if (current.canonicalPath == workspace.rootDir.canonicalPath) return false
        val parent = current.parentFile ?: return false
        navigateToDirectory(parent)
        return true
    }

    fun refreshDirectory() {
        val q = _uiState.value.searchQuery
        val current = File(_uiState.value.currentDirPath)
        val nodes = if (q.isNotBlank()) workspace.searchFiles(q) else workspace.listDirectory(current)
        _uiState.update { it.copy(nodes = nodes, breadcrumb = buildBreadcrumb(current)) }
    }

    fun updateSearchQuery(query: String) {
        val current = File(_uiState.value.currentDirPath)
        val nodes = if (query.isNotBlank()) workspace.searchFiles(query) else workspace.listDirectory(current)
        _uiState.update { it.copy(searchQuery = query, nodes = nodes) }
    }

    fun createNewFile(name: String, content: String = "", openAfter: Boolean = true) {
        val dir = File(_uiState.value.currentDirPath)
        workspace.createFile(dir, name, content).onSuccess { file ->
            refreshDirectory()
            if (openAfter) openFile(file, switchToEditor = true)
            showMessage("Fayl yaratildi: ${file.name}")
        }.onFailure {
            showMessage(it.message ?: "Xatolik")
        }
    }

    fun createNewFolder(name: String) {
        val dir = File(_uiState.value.currentDirPath)
        workspace.createFolder(dir, name).onSuccess { folder ->
            refreshDirectory()
            showMessage("Papka yaratildi: ${folder.name}")
        }.onFailure {
            showMessage(it.message ?: "Xatolik")
        }
    }

    fun renameNode(node: WorkspaceNode, newName: String) {
        workspace.rename(node.file, newName).onSuccess { dest ->
            val oldPath = node.file.absolutePath
            _uiState.update { st ->
                val updatedTabs = st.openTabs.map { tab ->
                    if (tab.path == oldPath) tab.copy(path = dest.absolutePath, name = dest.name, extension = dest.extension.lowercase())
                    else tab
                }
                val newActive = if (st.activeTabPath == oldPath) dest.absolutePath else st.activeTabPath
                st.copy(openTabs = updatedTabs, activeTabPath = newActive)
            }
            refreshDirectory()
            showMessage("Nomi o‘zgartirildi: ${dest.name}")
        }.onFailure { showMessage(it.message ?: "Xatolik") }
    }

    fun duplicateNode(node: WorkspaceNode) {
        workspace.duplicate(node.file).onSuccess { dest ->
            refreshDirectory()
            showMessage("Nusxa olindi: ${dest.name}")
        }.onFailure { showMessage(it.message ?: "Xatolik") }
    }

    fun deleteNode(node: WorkspaceNode) {
        workspace.delete(node.file).onSuccess {
            val targetPath = node.file.absolutePath
            _uiState.update { st ->
                val remaining = st.openTabs.filterNot { it.path == targetPath || it.path.startsWith("$targetPath/") }
                val newActive = if (st.activeTabPath in remaining.map { it.path }) st.activeTabPath else remaining.firstOrNull()?.path
                st.copy(openTabs = remaining, activeTabPath = newActive)
            }
            refreshDirectory()
            showMessage("O‘chirildi: ${node.name}")
        }.onFailure { showMessage(it.message ?: "Xatolik") }
    }

    fun importFile(uri: Uri) {
        val dir = File(_uiState.value.currentDirPath)
        viewModelScope.launch(Dispatchers.IO) {
            workspace.importFromUri(dir, uri).onSuccess { file ->
                refreshDirectory()
                openFile(file, switchToEditor = true)
                showMessage("Import qilindi: ${file.name}")
            }.onFailure { showMessage(it.message ?: "Import xatoligi") }
        }
    }

    fun openFile(file: File, switchToEditor: Boolean = true) {
        if (!file.exists() || !file.isFile) return
        if (workspace.isBinaryFile(file)) {
            showMessage("Bu binar fayl (${file.name}, ${com.example.core.TerminalEngine.humanSize(file.length())}) — matn muharririda ochib bo‘lmaydi.")
            return
        }
        val existing = _uiState.value.openTabs.firstOrNull { it.path == file.absolutePath }
        if (existing != null) {
            _uiState.update {
                it.copy(
                    activeTabPath = existing.path,
                    currentTab = if (switchToEditor) MainTab.EDITOR else it.currentTab,
                )
            }
            return
        }
        val content = workspace.readFile(file)
        val tab = EditorTab(
            path = file.absolutePath,
            name = file.name,
            extension = file.extension.lowercase(),
            content = content,
            savedContent = content,
        )
        _uiState.update { st ->
            st.copy(
                openTabs = st.openTabs + tab,
                activeTabPath = tab.path,
                currentTab = if (switchToEditor) MainTab.EDITOR else st.currentTab,
            )
        }
    }

    fun selectEditorTab(path: String) {
        _uiState.update { it.copy(activeTabPath = path) }
    }

    fun closeEditorTab(path: String) {
        saveTabIfExists(path)
        _uiState.update { st ->
            val remaining = st.openTabs.filterNot { it.path == path }
            val next = if (st.activeTabPath == path) remaining.lastOrNull()?.path else st.activeTabPath
            st.copy(openTabs = remaining, activeTabPath = next)
        }
    }

    fun updateActiveTabContent(newText: String) {
        val activePath = _uiState.value.activeTabPath ?: return
        _uiState.update { st ->
            st.copy(
                openTabs = st.openTabs.map { tab ->
                    if (tab.path == activePath) tab.copy(content = newText) else tab
                },
            )
        }
    }

    fun saveActiveTab(showToast: Boolean = true) {
        val path = _uiState.value.activeTabPath ?: return
        saveTabIfExists(path, showToast)
    }

    private fun saveTabIfExists(path: String, showToast: Boolean = false) {
        val tab = _uiState.value.openTabs.firstOrNull { it.path == path } ?: return
        val file = File(tab.path)
        workspace.writeFile(file, tab.content).onSuccess {
            _uiState.update { st ->
                st.copy(
                    openTabs = st.openTabs.map {
                        if (it.path == path) it.copy(savedContent = it.content) else it
                    },
                )
            }
            if (showToast) showMessage("Saqlandi: ${tab.name}")
        }.onFailure {
            showMessage("Saqlash xatosi: ${it.message}")
        }
    }

    fun adjustEditorFontSize(delta: Float) {
        _uiState.update { it.copy(editorFontSizeSp = (it.editorFontSizeSp + delta).coerceIn(9f, 24f)) }
    }

    fun toggleWordWrap() {
        _uiState.update { it.copy(wordWrap = !it.wordWrap) }
    }

    fun toggleForceBackground() {
        _uiState.update { it.copy(forceBackgroundOnRun = !it.forceBackgroundOnRun) }
    }

    fun toggleBottomTerminal(open: Boolean? = null) {
        _uiState.update { st ->
            st.copy(bottomTerminalOpen = open ?: !st.bottomTerminalOpen)
        }
    }

    fun adjustTerminalFontSize(delta: Float) {
        _uiState.update { it.copy(terminalFontSizeSp = (it.terminalFontSizeSp + delta).coerceIn(8f, 22f)) }
    }

    fun cycleTerminalFitMode() {
        val next = when (_uiState.value.terminalFitMode) {
            TerminalFitMode.FIT -> TerminalFitMode.WRAP
            TerminalFitMode.WRAP -> TerminalFitMode.SCROLL
            TerminalFitMode.SCROLL -> TerminalFitMode.FIT
        }
        _uiState.update { it.copy(terminalFitMode = next) }
    }

    fun updateTerminalDimensions(cols: Int, rows: Int) {
        val c = cols.coerceIn(24, 200)
        val r = rows.coerceIn(10, 120)
        if (c == _uiState.value.terminalCols && r == _uiState.value.terminalRows) return
        _uiState.update { it.copy(terminalCols = c, terminalRows = r) }
        terminalEngine.updateTerminalSize(c, r)
    }

    fun runActiveTab() {
        val tab = _uiState.value.activeTab ?: return
        saveTabIfExists(tab.path, showToast = false)
        val file = File(tab.path)
        when {
            tab.isHtml -> {
                _previewEvents.tryEmit(PreviewEvent.OpenHtmlFile(file.absolutePath))
            }
            tab.isPython -> {
                runPythonFileInDrawer(file)
            }
            else -> {
                showMessage("Faqat HTML va Python fayllarni ishga tushirish mumkin.")
            }
        }
    }

    fun runFileNode(node: WorkspaceNode) {
        if (node.isDirectory) {
            navigateToDirectory(node.file)
            return
        }
        when {
            node.isHtml -> {
                _previewEvents.tryEmit(PreviewEvent.OpenHtmlFile(node.file.absolutePath))
            }
            node.isPython -> {
                openFile(node.file, switchToEditor = true)
                runPythonFileInDrawer(node.file)
            }
            else -> openFile(node.file, switchToEditor = true)
        }
    }

    private fun runPythonFileInDrawer(file: File) {
        val rel = workspace.relativePath(file).ifEmpty { file.name }
        val command = if (rel.contains(" ")) "python \"$rel\"" else "python $rel"
        val sessionId = _uiState.value.activeSession?.id ?: createNewTerminalSession()
        _uiState.update {
            it.copy(
                currentTab = MainTab.EDITOR,
                bottomTerminalOpen = true,
                activeSessionId = sessionId,
            )
        }
        // If this session is currently busy, spin up a fresh session so bots don't collide
        val targetSessionId = if (_uiState.value.terminalSessions.firstOrNull { it.id == sessionId }?.isBusy == true) {
            createNewTerminalSession()
        } else sessionId

        // Always execute from workspace root when launching via relative path
        updateSession(targetSessionId) { it.copy(cwdPath = workspace.rootDir.absolutePath) }
        submitTerminalInput(targetSessionId, command, forceBg = _uiState.value.forceBackgroundOnRun)
    }

    fun createNewTerminalSession(): String {
        val idx = _uiState.value.terminalSessions.size + 1
        val id = UUID.randomUUID().toString()
        val session = TerminalSession(
            id = id,
            title = "sh-$idx",
            cwdPath = workspace.rootDir.absolutePath,
            lines = listOf(
                TerminalLine(lineIdGen.getAndIncrement(), "Yangi terminal sessiya ochildi (sh-$idx)\n", TerminalLineKind.SYSTEM),
            ),
        )
        _uiState.update {
            it.copy(
                terminalSessions = it.terminalSessions + session,
                activeSessionId = id,
            )
        }
        return id
    }

    fun selectTerminalSession(sessionId: String) {
        _uiState.update { it.copy(activeSessionId = sessionId) }
    }

    fun closeTerminalSession(sessionId: String) {
        val session = _uiState.value.terminalSessions.firstOrNull { it.id == sessionId }
        session?.activeJobId?.let { terminalEngine.stopJob(it) }
        _uiState.update { st ->
            val remaining = st.terminalSessions.filterNot { it.id == sessionId }
            if (remaining.isEmpty()) {
                val freshId = UUID.randomUUID().toString()
                val fresh = TerminalSession(
                    id = freshId,
                    title = "sh-1",
                    cwdPath = workspace.rootDir.absolutePath,
                    lines = listOf(
                        TerminalLine(lineIdGen.getAndIncrement(), "PyTerm Terminal tayyor.\n", TerminalLineKind.SYSTEM),
                    ),
                )
                st.copy(terminalSessions = listOf(fresh), activeSessionId = freshId)
            } else {
                val nextId = if (st.activeSessionId == sessionId) remaining.last().id else st.activeSessionId
                st.copy(terminalSessions = remaining, activeSessionId = nextId)
            }
        }
    }

    fun clearActiveTerminal() {
        val sid = _uiState.value.activeSession?.id ?: return
        updateSession(sid) { it.copy(lines = emptyList(), detectedUrl = null) }
    }

    fun toggleCtrl() {
        _uiState.update { it.copy(ctrlActive = !it.ctrlActive) }
    }

    fun toggleAlt() {
        _uiState.update { it.copy(altActive = !it.altActive) }
    }

    fun sendCtrlC() {
        val session = _uiState.value.activeSession ?: return
        val jobId = session.activeJobId
        if (jobId != null) {
            terminalEngine.stopJob(jobId)
            appendLine(session.id, "^C\n", TerminalLineKind.STDERR)
        } else {
            appendLine(session.id, "^C\n", TerminalLineKind.SYSTEM)
        }
        _uiState.update { it.copy(ctrlActive = false) }
    }

    fun stopJob(jobId: String) {
        jobRegistry.stopJob(jobId)
        terminalEngine.stopJob(jobId)
        showMessage("Jarayon to‘xtatildi")
    }

    fun stopAllBackgroundJobs() {
        jobRegistry.stopAllBackgroundJobs()
        showMessage("Barcha fon botlari to‘xtatildi")
    }

    fun submitTerminalInput(sessionId: String, rawText: String, forceBg: Boolean = false) {
        val session = _uiState.value.terminalSessions.firstOrNull { it.id == sessionId } ?: return
        if (_uiState.value.ctrlActive) {
            _uiState.update { it.copy(ctrlActive = false) }
            if (rawText.equals("c", ignoreCase = true)) {
                sendCtrlC()
                return
            } else if (rawText.equals("l", ignoreCase = true)) {
                clearActiveTerminal()
                return
            } else if (rawText.equals("d", ignoreCase = true)) {
                closeTerminalSession(sessionId)
                return
            }
        }

        // If a running script/shell is awaiting interactive input()
        val activeJob = session.activeJobId
        if (session.isBusy && activeJob != null) {
            appendLine(sessionId, "$rawText\n", TerminalLineKind.COMMAND)
            viewModelScope.launch(Dispatchers.IO) {
                terminalEngine.sendInputToActiveJob(activeJob, rawText)
            }
            return
        }

        val prompt = "${formatPromptCwd(File(session.cwdPath))} $ $rawText\n"
        appendLine(sessionId, prompt, TerminalLineKind.COMMAND)
        if (rawText.isBlank()) return

        updateSession(sessionId) {
            it.copy(
                commandHistory = (it.commandHistory + rawText).takeLast(100),
                historyIndex = -1,
                isBusy = true,
            )
        }

        val callbacks = TerminalCallbacks(
            onOutput = { text, kind, url ->
                appendLine(sessionId, text, kind, url)
                if (url != null) {
                    updateSession(sessionId) { it.copy(detectedUrl = url) }
                }
            },
            onCwdChanged = { newDir ->
                updateSession(sessionId) { it.copy(cwdPath = newDir.absolutePath) }
            },
            onClear = {
                updateSession(sessionId) { it.copy(lines = emptyList(), detectedUrl = null) }
            },
            onOpenFile = { f ->
                viewModelScope.launch(Dispatchers.Main) {
                    openFile(f, switchToEditor = true)
                }
            },
            onOpenHtml = { f ->
                _previewEvents.tryEmit(PreviewEvent.OpenHtmlFile(f.absolutePath))
            },
            onOpenUrl = { url ->
                _previewEvents.tryEmit(PreviewEvent.OpenUrl(url))
            },
            onInputStateChanged = { awaiting ->
                updateSession(sessionId) { it.copy(awaitingInput = awaiting) }
            },
            onJobStarted = { jobId ->
                updateSession(sessionId) { it.copy(activeJobId = jobId, isBusy = true) }
            },
            onJobFinished = {
                updateSession(sessionId) { it.copy(activeJobId = null, isBusy = false, awaitingInput = false) }
                refreshDirectory()
            },
            onExitSession = {
                viewModelScope.launch(Dispatchers.Main) {
                    if (_uiState.value.bottomTerminalOpen && _uiState.value.currentTab == MainTab.EDITOR) {
                        toggleBottomTerminal(false)
                    } else {
                        closeTerminalSession(sessionId)
                    }
                }
            },
            getHistory = {
                _uiState.value.terminalSessions.firstOrNull { it.id == sessionId }?.commandHistory.orEmpty()
            },
            onPackagesChanged = {
                refreshPackages()
            },
        )

        viewModelScope.launch {
            try {
                terminalEngine.executeCommand(
                    sessionId = sessionId,
                    rawInput = rawText,
                    cwd = File(session.cwdPath),
                    callbacks = callbacks,
                    forceBackgroundNotification = forceBg,
                )
            } finally {
                updateSession(sessionId) { it.copy(isBusy = false, activeJobId = null, awaitingInput = false) }
                refreshDirectory()
            }
        }
    }

    fun openUrlInPreview(url: String) {
        _previewEvents.tryEmit(PreviewEvent.OpenUrl(url))
    }

    fun refreshPackages() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingPackages = true) }
            val list = pythonEngine.listInstalledPackages()
            val bytes = pyPiInstaller.getUserPackagesSizeBytes()
            _uiState.update {
                it.copy(
                    installedPackages = list,
                    userPackagesSizeBytes = bytes,
                    isLoadingPackages = false,
                )
            }
        }
    }

    fun installPackageFromUi(packageName: String) {
        val clean = packageName.trim()
        if (clean.isEmpty()) return
        val sid = _uiState.value.activeSession?.id ?: createNewTerminalSession()
        _uiState.update {
            it.copy(
                currentTab = MainTab.TERMINAL,
                activeSessionId = sid,
                isInstallingPackage = true,
            )
        }
        viewModelScope.launch {
            try {
                submitTerminalInput(sid, "pip install $clean")
            } finally {
                _uiState.update { it.copy(isInstallingPackage = false) }
            }
        }
    }

    fun uninstallPackageFromUi(packageName: String) {
        viewModelScope.launch {
            pythonEngine.pipUninstall(
                packageName,
                onStdout = { showMessage("$packageName o‘chirildi") },
                onStderr = { showMessage(it.trim()) },
            )
            refreshPackages()
        }
    }

    fun getTerminalSuggestions(session: TerminalSession, currentInput: String): List<String> {
        if (session.awaitingInput) return emptyList()
        return terminalEngine.getCommandSuggestions(
            input = currentInput,
            cwd = File(session.cwdPath),
            history = session.commandHistory,
        )
    }

    suspend fun getPackageSourceFiles(pkg: com.example.core.PackageInfo): List<File> {
        val localFiles = pyPiInstaller.listPackageSourceFiles(pkg.name)
        val runtimeFiles = pythonEngine.getPackageSourcePaths(pkg.name)
        val merged = linkedMapOf<String, File>()
        localFiles.forEach { merged[it.absolutePath] = it }
        runtimeFiles.forEach { merged[it.absolutePath] = it }
        return merged.values.sortedBy { it.absolutePath.lowercase() }
    }

    fun buildPackageEntries(pkgName: String, allFiles: List<File>, subPath: String): List<PackageFileEntry> {
        return pyPiInstaller.buildPackageEntriesForPath(allFiles, pkgName, subPath)
    }

    fun exportPackageToWorkspace(pkg: PackageInfo, files: List<File>) {
        viewModelScope.launch {
            pyPiInstaller.exportPackageFilesToWorkspace(pkg.name, files)
                .onSuccess { destDir ->
                    refreshDirectory()
                    showMessage("Nusxalandi: workspace/packages/${destDir.name}/ (${files.size} ta fayl)")
                }
                .onFailure {
                    showMessage("Nusxalash xatosi: ${it.message}")
                }
        }
    }

    fun openPackageSourceFile(file: File) {
        openFile(file, switchToEditor = true)
    }

    fun formatPromptCwd(cwd: File): String {
        val rel = workspace.relativePath(cwd)
        return if (rel.isEmpty()) "~" else "~/$rel"
    }

    private fun buildBreadcrumb(dir: File): List<Pair<String, String>> {
        val root = workspace.rootDir
        val rel = workspace.relativePath(dir)
        val crumbs = mutableListOf("workspace" to root.absolutePath)
        if (rel.isNotEmpty()) {
            var acc = root
            rel.split(File.separator).forEach { seg ->
                acc = File(acc, seg)
                crumbs.add(seg to acc.absolutePath)
            }
        }
        return crumbs
    }

    private fun appendLine(sessionId: String, text: String, kind: TerminalLineKind, url: String? = null) {
        if (text.isEmpty()) return
        val hasClear = AnsiParser.containsClearScreen(text)
        val cleanedText = AnsiParser.applyCarriageReturns(text)
        updateSession(sessionId) { st ->
            val baseLines = if (hasClear) emptyList() else st.lines
            val updated = if (
                url == null &&
                baseLines.isNotEmpty() &&
                text.contains('\r') &&
                !text.startsWith('\n') &&
                baseLines.last().url == null &&
                baseLines.last().kind == kind
            ) {
                val last = baseLines.last()
                val newText = cleanedText.substringAfterLast('\r')
                baseLines.dropLast(1) + last.copy(text = newText)
            } else {
                val id = lineIdGen.getAndIncrement()
                baseLines + TerminalLine(id, cleanedText, kind, url)
            }
            st.copy(lines = updated.takeLast(800))
        }
    }

    private fun updateSession(sessionId: String, transform: (TerminalSession) -> TerminalSession) {
        _uiState.update { st ->
            st.copy(
                terminalSessions = st.terminalSessions.map { s ->
                    if (s.id == sessionId) transform(s) else s
                },
            )
        }
    }

    override fun onCleared() {
        // Keep 24/7 background bots alive even if UI clears — user stops them from UI or notification!
        super.onCleared()
    }
}
