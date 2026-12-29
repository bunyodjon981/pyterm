package com.example.core

import java.io.File
import java.util.UUID

enum class MainTab {
    FILES,
    EDITOR,
    TERMINAL,
    PACKAGES,
}

enum class TerminalLineKind {
    STDOUT,
    STDERR,
    COMMAND,
    SYSTEM,
    SUCCESS,
    URL,
}

enum class TerminalFitMode(val label: String) {
    FIT("Moslash"),
    WRAP("O‘rash"),
    SCROLL("Surish"),
}

data class TerminalLine(
    val id: Long,
    val text: String,
    val kind: TerminalLineKind = TerminalLineKind.STDOUT,
    val url: String? = null,
)

data class WorkspaceNode(
    val file: File,
    val name: String,
    val relativePath: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModified: Long,
    val extension: String,
) {
    val isHtml: Boolean
        get() = !isDirectory && (extension == "html" || extension == "htm")
    val isPython: Boolean
        get() = !isDirectory && extension == "py"
    val isRunnable: Boolean
        get() = isHtml || isPython
}

data class EditorTab(
    val path: String,
    val name: String,
    val extension: String,
    val content: String,
    val savedContent: String,
    val cursorPosition: Int = 0,
) {
    val isModified: Boolean get() = content != savedContent
    val isHtml: Boolean get() = extension == "html" || extension == "htm"
    val isPython: Boolean get() = extension == "py"
    val isRunnable: Boolean get() = isHtml || isPython
}

data class RunningJob(
    val id: String,
    val name: String,
    val scriptPath: String,
    val isBackgroundService: Boolean,
    val startedAtMs: Long,
    val statusText: String = "Ishlamoqda",
    val detectedUrl: String? = null,
    val sessionId: String? = null,
)

data class PackageInfo(
    val name: String,
    val version: String,
    val summary: String,
    val bundled: Boolean,
)

data class PackageFileEntry(
    val file: File,
    val relativePath: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val extension: String,
    val childCount: Int = 0,
)

data class TerminalSession(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val cwdPath: String,
    val lines: List<TerminalLine> = emptyList(),
    val isBusy: Boolean = false,
    val awaitingInput: Boolean = false,
    val activeJobId: String? = null,
    val detectedUrl: String? = null,
    val commandHistory: List<String> = emptyList(),
    val historyIndex: Int = -1,
)

data class FileTemplate(
    val id: String,
    val title: String,
    val subtitle: String,
    val defaultFileName: String,
    val content: String,
    val badge: String,
)

data class ConsoleEntry(
    val level: String,
    val message: String,
    val timestampMs: Long = System.currentTimeMillis(),
)
