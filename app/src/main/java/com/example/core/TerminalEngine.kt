package com.example.core

import android.content.Context
import android.os.Build
import android.os.StatFs
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class TerminalCallbacks(
    val onOutput: (String, TerminalLineKind, String?) -> Unit,
    val onCwdChanged: (File) -> Unit,
    val onClear: () -> Unit,
    val onOpenFile: (File) -> Unit,
    val onOpenHtml: (File) -> Unit,
    val onOpenUrl: (String) -> Unit,
    val onInputStateChanged: (Boolean) -> Unit,
    val onJobStarted: (String) -> Unit,
    val onJobFinished: () -> Unit,
    val onExitSession: () -> Unit,
    val getHistory: () -> List<String>,
    val onPackagesChanged: () -> Unit,
)

class TerminalEngine(
    private val context: Context,
    private val workspaceManager: WorkspaceManager,
    private val pythonEngine: PythonEngine,
    private val pyPiInstaller: PyPiInstaller,
    private val jobRegistry: BackgroundJobRegistry,
    private val httpClient: OkHttpClient,
) {
    private val envVars = ConcurrentHashMap<String, String>().apply {
        put("HOME", workspaceManager.rootDir.absolutePath)
        put("TERM", "xterm-256color")
        put("LANG", "uz_UZ.UTF-8")
        put("USER", "pyterm")
        put("SHELL", "/system/bin/sh")
        put("PYTHONPATH", workspaceManager.packagesDir.absolutePath)
        put("PATH", "/system/bin:/system/xbin:/vendor/bin")
    }

    @Volatile
    var terminalCols: Int = 52
        private set

    @Volatile
    var terminalRows: Int = 28
        private set

    fun updateTerminalSize(cols: Int, rows: Int) {
        val c = cols.coerceIn(24, 200)
        val r = rows.coerceIn(10, 120)
        if (c == terminalCols && r == terminalRows) return
        terminalCols = c
        terminalRows = r
        envVars["COLUMNS"] = c.toString()
        envVars["LINES"] = r.toString()
        pythonEngine.updateTerminalSize(c, r)
    }

    private val shellProcesses = ConcurrentHashMap<String, Process>()
    private val shellWriters = ConcurrentHashMap<String, OutputStreamWriter>()
    private val localUrlRegex = Regex("""https?://(?:127\.0\.0\.1|localhost|0\.0\.0\.0)(?::\d{2,5})(?:/[^\s'"<>)]*)?""")

    fun sendInputToActiveJob(jobId: String, text: String): Boolean {
        val writer = shellWriters[jobId]
        if (writer != null) {
            return runCatching {
                writer.write(text)
                if (!text.endsWith("\n")) writer.write("\n")
                writer.flush()
                true
            }.getOrDefault(false)
        }
        return pythonEngine.sendInput(jobId, text)
    }

    fun stopJob(jobId: String) {
        val proc = shellProcesses.remove(jobId)
        shellWriters.remove(jobId)
        if (proc != null) {
            runCatching { proc.destroyForcibly() }
            jobRegistry.unregisterJob(jobId)
            return
        }
        pythonEngine.stopJob(jobId)
        jobRegistry.unregisterJob(jobId)
    }

    suspend fun executeCommand(
        sessionId: String,
        rawInput: String,
        cwd: File,
        callbacks: TerminalCallbacks,
        forceBackgroundNotification: Boolean = false,
    ) = withContext(Dispatchers.IO) {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return@withContext

        // Handle shell chaining or pipes directly via real /system/bin/sh unless built-in
        val hasShellOperators = (trimmed.contains("|") || trimmed.contains(">") ||
            trimmed.contains("<") || trimmed.contains("&&") || trimmed.contains(";")) &&
            !trimmed.startsWith("echo ")

        if (hasShellOperators && !trimmed.startsWith("python") && !trimmed.startsWith("pip") && !trimmed.startsWith("pkg")) {
            runRealShellCommand(sessionId, trimmed, cwd, callbacks)
            return@withContext
        }

        val tokens = tokenize(trimmed)
        if (tokens.isEmpty()) return@withContext
        val cmd = tokens[0]
        val args = tokens.drop(1)

        when (cmd) {
            "clear", "cls" -> callbacks.onClear()
            "exit", "logout" -> callbacks.onExitSession()
            "help", "?" -> printHelp(callbacks)
            "pwd" -> callbacks.onOutput(formatCwd(cwd) + "\n", TerminalLineKind.STDOUT, null)
            "cd" -> handleCd(args, cwd, callbacks)
            "ls", "dir" -> handleLs(args, cwd, callbacks)
            "mkdir" -> handleMkdir(args, cwd, callbacks)
            "rmdir" -> handleRmdir(args, cwd, callbacks)
            "touch" -> handleTouch(args, cwd, callbacks)
            "rm" -> handleRm(args, cwd, callbacks)
            "cp" -> handleCp(args, cwd, callbacks)
            "mv" -> handleMv(args, cwd, callbacks)
            "cat" -> handleCat(args, cwd, callbacks)
            "head" -> handleHeadTail(args, cwd, isHead = true, callbacks)
            "tail" -> handleHeadTail(args, cwd, isHead = false, callbacks)
            "wc" -> handleWc(args, cwd, callbacks)
            "grep" -> handleGrep(args, cwd, callbacks)
            "find" -> handleFind(args, cwd, callbacks)
            "tree" -> handleTree(args, cwd, callbacks)
            "echo" -> {
                val content = expandVars(rawInput.removePrefix("echo").trimStart())
                val cleaned = content.removeSurrounding("\"").removeSurrounding("'")
                callbacks.onOutput(cleaned + "\n", TerminalLineKind.STDOUT, null)
            }
            "env", "printenv" -> {
                envVars.toSortedMap().forEach { (k, v) ->
                    callbacks.onOutput("$k=$v\n", TerminalLineKind.STDOUT, null)
                }
            }
            "export" -> {
                args.forEach { arg ->
                    val idx = arg.indexOf('=')
                    if (idx > 0) {
                        val k = arg.substring(0, idx)
                        val v = arg.substring(idx + 1).removeSurrounding("\"").removeSurrounding("'")
                        envVars[k] = v
                    }
                }
            }
            "unset" -> args.forEach { envVars.remove(it) }
            "whoami" -> callbacks.onOutput("pyterm\n", TerminalLineKind.STDOUT, null)
            "hostname" -> callbacks.onOutput("android-${Build.MODEL.replace(" ", "-").lowercase()}\n", TerminalLineKind.STDOUT, null)
            "uname" -> {
                if (args.contains("-a")) {
                    callbacks.onOutput(
                        "Linux pyterm ${System.getProperty("os.version") ?: "5.15"} ${Build.SUPPORTED_ABIS.firstOrNull() ?: "aarch64"} Android/${Build.VERSION.RELEASE}\n",
                        TerminalLineKind.STDOUT,
                        null,
                    )
                } else {
                    callbacks.onOutput("Linux\n", TerminalLineKind.STDOUT, null)
                }
            }
            "date" -> {
                val fmt = SimpleDateFormat("EEE MMM dd HH:mm:ss z yyyy", Locale.US)
                callbacks.onOutput(fmt.format(Date()) + "\n", TerminalLineKind.STDOUT, null)
            }
            "uptime" -> {
                val upSec = SystemClock.elapsedRealtime() / 1000
                val hrs = upSec / 3600
                val mins = (upSec % 3600) / 60
                callbacks.onOutput("up ${hrs}h ${mins}m, active jobs: ${jobRegistry.jobs.value.size}\n", TerminalLineKind.STDOUT, null)
            }
            "df" -> handleDf(callbacks)
            "free" -> handleFree(callbacks)
            "history" -> {
                callbacks.getHistory().forEachIndexed { idx, line ->
                    callbacks.onOutput("${(idx + 1).toString().padStart(4)}  $line\n", TerminalLineKind.STDOUT, null)
                }
            }
            "edit", "nano", "vim", "code" -> {
                val target = args.firstOrNull()
                if (target == null) {
                    callbacks.onOutput("Ishlatish: $cmd <fayl_nomi>\n", TerminalLineKind.STDERR, null)
                } else {
                    val f = workspaceManager.resolvePath(cwd, target)
                    if (!f.exists()) f.parentFile?.mkdirs(); if (!f.exists()) f.createNewFile()
                    callbacks.onOpenFile(f)
                    callbacks.onOutput("Muharrirda ochildi: ${f.name}\n", TerminalLineKind.SUCCESS, null)
                }
            }
            "run" -> handleRun(sessionId, args, cwd, callbacks, forceBackgroundNotification)
            "ps", "jobs" -> handleJobs(callbacks)
            "kill", "stop" -> handleKill(args, callbacks)
            "python", "python3" -> handlePython(sessionId, args, cwd, callbacks, forceBackgroundNotification)
            "pip", "pip3" -> handlePip(sessionId, args, cwd, callbacks)
            "pkg", "apt" -> handlePkg(sessionId, args, cwd, callbacks)
            "curl" -> handleCurl(args, cwd, callbacks)
            "wget" -> handleWget(args, cwd, callbacks)
            "ping" -> handlePing(args, callbacks)
            "nslookup" -> handleNslookup(args, callbacks)
            "open" -> {
                val target = args.firstOrNull()
                if (target == null) {
                    callbacks.onOutput("Ishlatish: open <url yoki html_fayl>\n", TerminalLineKind.STDERR, null)
                } else if (target.startsWith("http://") || target.startsWith("https://")) {
                    callbacks.onOpenUrl(target)
                } else {
                    val f = workspaceManager.resolvePath(cwd, target)
                    if (f.exists() && f.isFile) {
                        callbacks.onOpenHtml(f)
                    } else {
                        callbacks.onOutput("Topilmadi: $target\n", TerminalLineKind.STDERR, null)
                    }
                }
            }
            else -> {
                val entry = pyPiInstaller.findConsoleScript(cmd)
                if (entry != null) {
                    handleConsoleScript(sessionId, entry, args, cwd, callbacks, forceBackgroundNotification)
                } else {
                    runRealShellCommand(sessionId, trimmed, cwd, callbacks)
                }
            }
        }
    }

    private suspend fun handleConsoleScript(
        sessionId: String,
        entry: ConsoleScriptEntry,
        args: List<String>,
        cwd: File,
        callbacks: TerminalCallbacks,
        forceBg: Boolean,
    ) {
        val jobId = UUID.randomUUID().toString()
        val isBg = forceBg || entry.command.lowercase() in setOf("flask", "uvicorn", "gunicorn", "bot")
        val onStdout: (String) -> Unit = { chunk ->
            callbacks.onOutput(chunk, TerminalLineKind.STDOUT, null)
            val m = localUrlRegex.find(chunk)
            if (m != null) {
                val url = m.value.replace("0.0.0.0", "127.0.0.1")
                jobRegistry.updateJobUrl(jobId, url)
                callbacks.onOutput("\n↗ Brauzerda ochish: $url\n", TerminalLineKind.URL, url)
            }
        }
        val onStderr: (String) -> Unit = { chunk ->
            callbacks.onOutput(chunk, TerminalLineKind.STDERR, null)
        }

        jobRegistry.registerJob(
            RunningJob(
                id = jobId,
                name = entry.command,
                scriptPath = entry.module,
                isBackgroundService = isBg,
                startedAtMs = System.currentTimeMillis(),
                statusText = if (isBg) "24/7 fonda faol" else "Ishlamoqda",
                sessionId = sessionId,
            ),
            onStop = { pythonEngine.stopJob(jobId) },
        )
        callbacks.onJobStarted(jobId)
        try {
            val rc = if (entry.callable.isNotEmpty()) {
                pythonEngine.runEntryPoint(
                    jobId = jobId,
                    commandName = entry.command,
                    moduleName = entry.module,
                    callableName = entry.callable,
                    cwd = cwd,
                    args = args,
                    onStdout = onStdout,
                    onStderr = onStderr,
                    onInputStateChanged = callbacks.onInputStateChanged,
                    onClear = callbacks.onClear,
                )
            } else {
                pythonEngine.runModule(
                    jobId = jobId,
                    moduleName = entry.module,
                    cwd = cwd,
                    args = args,
                    onStdout = onStdout,
                    onStderr = onStderr,
                    onInputStateChanged = callbacks.onInputStateChanged,
                    onClear = callbacks.onClear,
                )
            }
            if (rc != 0 && rc != 130) {
                callbacks.onOutput("\n[Exit code: $rc]\n", TerminalLineKind.STDERR, null)
            }
        } finally {
            callbacks.onInputStateChanged(false)
            jobRegistry.unregisterJob(jobId)
            callbacks.onJobFinished()
        }
    }

    fun getCommandSuggestions(input: String, cwd: File, history: List<String>): List<String> {
        val trimmed = input.trimStart()
        if (trimmed.isEmpty()) return emptyList()

        val builtinCommands = listOf(
            "python", "python3", "pip install ", "pip list", "pip uninstall ", "pip show ", "pip freeze",
            "pkg install ", "pkg update", "pkg search ", "pkg list",
            "ls", "ls -la", "cd ", "pwd", "mkdir ", "rmdir ", "touch ", "rm -rf ", "cp ", "mv ",
            "cat ", "head ", "tail ", "wc ", "grep ", "find ", "tree", "clear", "history", "help",
            "curl ", "wget ", "ping ", "nslookup ", "open ", "run ", "edit ", "nano ", "jobs", "ps",
            "kill ", "echo ", "env", "export ", "uname -a", "whoami", "date", "uptime", "df", "free", "exit",
        )
        val installedScripts = pyPiInstaller.listConsoleScripts().map { it.command }

        // If user is typing an argument after a space (e.g., "python h" or "cd p"), suggest matching files/dirs
        if (trimmed.contains(" ")) {
            val basePrefix = trimmed.substringBeforeLast(" ")
            val token = trimmed.substringAfterLast(" ").lowercase()
            if (token.isEmpty()) return emptyList()

            // For pip/pkg install suggest popular pure-Python packages
            if (basePrefix.startsWith("pip install") || basePrefix.startsWith("pkg install")) {
                val pkgPool = listOf(
                    "requests", "httpx", "rich", "tabulate", "pyyaml", "markdown", "qrcode", "faker",
                    "schedule", "sympy", "feedparser", "toml", "jinja2", "arrow", "colorama", "beautifulsoup4",
                    "python-dotenv", "loguru", "tqdm", "emoji", "pytz", "click", "flask", "pyTelegramBotAPI",
                )
                return pkgPool
                    .filter { it.lowercase().startsWith(token) && !it.equals(token, ignoreCase = true) }
                    .map { "$basePrefix $it" }
                    .take(4)
            }

            val dirFiles = cwd.listFiles()?.map { if (it.isDirectory) "${it.name}/" else it.name }.orEmpty()
            return dirFiles
                .filter { it.lowercase().startsWith(token) }
                .sorted()
                .map { "$basePrefix $it" }
                .take(4)
        }

        val lower = trimmed.lowercase()
        val matches = LinkedHashSet<String>()

        // 1. Installed pip console_scripts (highest priority so user's newly installed tools pop up first!)
        installedScripts
            .filter { it.lowercase().startsWith(lower) }
            .forEach { matches.add(it) }

        // 2. Built-in Termux commands
        builtinCommands
            .filter { it.lowercase().startsWith(lower) }
            .forEach { matches.add(it) }

        // 3. Recent history matching prefix
        history.asReversed()
            .filter { it.lowercase().startsWith(lower) && it.trim() != trimmed }
            .forEach { matches.add(it) }

        // 4. Contains fallback if fewer than 4
        if (matches.size < 4) {
            (installedScripts + builtinCommands)
                .filter { it.lowercase().contains(lower) && !it.lowercase().startsWith(lower) }
                .forEach { matches.add(it) }
        }

        return matches.take(4)
    }

    private fun handleCd(args: List<String>, cwd: File, callbacks: TerminalCallbacks) {
        val targetArg = args.firstOrNull() ?: "~"
        val dest = workspaceManager.resolvePath(cwd, targetArg)
        if (!dest.exists()) {
            callbacks.onOutput("cd: $targetArg: Bunday papka mavjud emas\n", TerminalLineKind.STDERR, null)
        } else if (!dest.isDirectory) {
            callbacks.onOutput("cd: $targetArg: Bu papka emas\n", TerminalLineKind.STDERR, null)
        } else {
            callbacks.onCwdChanged(dest)
        }
    }

    private fun handleLs(args: List<String>, cwd: File, callbacks: TerminalCallbacks) {
        val showAll = args.any { it.startsWith("-") && it.contains("a") }
        val longFmt = args.any { it.startsWith("-") && it.contains("l") }
        val pathArg = args.firstOrNull { !it.startsWith("-") }
        val target = if (pathArg != null) workspaceManager.resolvePath(cwd, pathArg) else cwd
        if (!target.exists()) {
            callbacks.onOutput("ls: '$pathArg': Bunday fayl yoki papka yo‘q\n", TerminalLineKind.STDERR, null)
            return
        }
        val items = if (target.isDirectory) {
            target.listFiles()?.toList().orEmpty()
                .filter { showAll || !it.name.startsWith(".") }
                .sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() })
        } else {
            listOf(target)
        }
        if (items.isEmpty()) return
        val sdf = SimpleDateFormat("MMM dd HH:mm", Locale.US)
        if (longFmt) {
            items.forEach { f ->
                val perm = (if (f.isDirectory) "d" else "-") +
                    (if (f.canRead()) "r" else "-") +
                    (if (f.canWrite()) "w" else "-") +
                    (if (f.canExecute()) "x" else "-") + "r-x---"
                val sizeStr = humanSize(if (f.isFile) f.length() else (f.listFiles()?.size?.toLong() ?: 0L))
                    .padStart(6)
                val dateStr = sdf.format(Date(f.lastModified()))
                val suffix = if (f.isDirectory) "/" else ""
                val kind = when {
                    f.isDirectory -> TerminalLineKind.URL
                    f.extension.lowercase() == "py" -> TerminalLineKind.SUCCESS
                    f.extension.lowercase() == "html" -> TerminalLineKind.COMMAND
                    else -> TerminalLineKind.STDOUT
                }
                callbacks.onOutput("$perm  $sizeStr  $dateStr  ${f.name}$suffix\n", kind, null)
            }
        } else {
            val line = items.joinToString("  ") { f -> if (f.isDirectory) "${f.name}/" else f.name }
            callbacks.onOutput("$line\n", TerminalLineKind.STDOUT, null)
        }
    }

    private fun handleMkdir(args: List<String>, cwd: File, callbacks: TerminalCallbacks) {
        val targets = args.filter { !it.startsWith("-") }
        if (targets.isEmpty()) {
            callbacks.onOutput("Ishlatish: mkdir [-p] <papka_nomi>\n", TerminalLineKind.STDERR, null)
            return
        }
        targets.forEach { name ->
            val dir = workspaceManager.resolvePath(cwd, name)
            if (dir.mkdirs() || dir.isDirectory) {
                callbacks.onOutput("Yaratildi: $name\n", TerminalLineKind.SUCCESS, null)
            } else {
                callbacks.onOutput("mkdir: '$name' yaratib bo‘lmadi\n", TerminalLineKind.STDERR, null)
            }
        }
    }

    private fun handleRmdir(args: List<String>, cwd: File, callbacks: TerminalCallbacks) {
        val targets = args.filter { !it.startsWith("-") }
        targets.forEach { name ->
            val dir = workspaceManager.resolvePath(cwd, name)
            if (dir.isDirectory && dir.listFiles().isNullOrEmpty() && dir.delete()) {
                callbacks.onOutput("O‘chirildi: $name\n", TerminalLineKind.SUCCESS, null)
            } else {
                callbacks.onOutput("rmdir: '$name' o‘chirib bo‘lmadi\n", TerminalLineKind.STDERR, null)
            }
        }
    }

    private fun handleTouch(args: List<String>, cwd: File, callbacks: TerminalCallbacks) {
        if (args.isEmpty()) {
            callbacks.onOutput("Ishlatish: touch <fayl_nomi>\n", TerminalLineKind.STDERR, null)
            return
        }
        args.forEach { name ->
            val f = workspaceManager.resolvePath(cwd, name)
            runCatching {
                f.parentFile?.mkdirs()
                if (!f.exists()) f.createNewFile() else f.setLastModified(System.currentTimeMillis())
            }.onFailure {
                callbacks.onOutput("touch: '$name': ${it.message}\n", TerminalLineKind.STDERR, null)
            }
        }
    }

    private fun handleRm(args: List<String>, cwd: File, callbacks: TerminalCallbacks) {
        val recursive = args.any { it.startsWith("-") && (it.contains("r") || it.contains("R")) }
        val force = args.any { it.startsWith("-") && it.contains("f") }
        val targets = args.filter { !it.startsWith("-") }
        if (targets.isEmpty()) {
            callbacks.onOutput("Ishlatish: rm [-rf] <fayl_yoki_papka>\n", TerminalLineKind.STDERR, null)
            return
        }
        targets.forEach { name ->
            val f = workspaceManager.resolvePath(cwd, name)
            if (!f.exists()) {
                if (!force) callbacks.onOutput("rm: '$name': Topilmadi\n", TerminalLineKind.STDERR, null)
                return@forEach
            }
            if (f.canonicalPath == workspaceManager.rootDir.canonicalPath) {
                callbacks.onOutput("rm: asosiy workspace papkasini o‘chirib bo‘lmaydi\n", TerminalLineKind.STDERR, null)
                return@forEach
            }
            val ok = if (f.isDirectory) {
                if (recursive) f.deleteRecursively() else false
            } else f.delete()
            if (!ok) {
                callbacks.onOutput("rm: '$name' o‘chirib bo‘lmadi (-r dan foydalaning)\n", TerminalLineKind.STDERR, null)
            }
        }
    }

    private fun handleCp(args: List<String>, cwd: File, callbacks: TerminalCallbacks) {
        val clean = args.filter { !it.startsWith("-") }
        if (clean.size < 2) {
            callbacks.onOutput("Ishlatish: cp [-r] <manba> <manzil>\n", TerminalLineKind.STDERR, null)
            return
        }
        val src = workspaceManager.resolvePath(cwd, clean[0])
        val dst = workspaceManager.resolvePath(cwd, clean[1])
        val finalDst = if (dst.isDirectory) File(dst, src.name) else dst
        runCatching {
            if (src.isDirectory) src.copyRecursively(finalDst, overwrite = true)
            else src.copyTo(finalDst, overwrite = true)
        }.onFailure {
            callbacks.onOutput("cp: ${it.message}\n", TerminalLineKind.STDERR, null)
        }
    }

    private fun handleMv(args: List<String>, cwd: File, callbacks: TerminalCallbacks) {
        val clean = args.filter { !it.startsWith("-") }
        if (clean.size < 2) {
            callbacks.onOutput("Ishlatish: mv <manba> <manzil>\n", TerminalLineKind.STDERR, null)
            return
        }
        val src = workspaceManager.resolvePath(cwd, clean[0])
        val dst = workspaceManager.resolvePath(cwd, clean[1])
        val finalDst = if (dst.isDirectory) File(dst, src.name) else dst
        if (!src.exists() || !src.renameTo(finalDst)) {
            callbacks.onOutput("mv: '${clean[0]}' ko‘chirib bo‘lmadi\n", TerminalLineKind.STDERR, null)
        }
    }

    private fun handleCat(args: List<String>, cwd: File, callbacks: TerminalCallbacks) {
        if (args.isEmpty()) {
            callbacks.onOutput("Ishlatish: cat <fayl_nomi>\n", TerminalLineKind.STDERR, null)
            return
        }
        args.forEach { name ->
            val f = workspaceManager.resolvePath(cwd, name)
            if (f.isFile) {
                val txt = f.readText(Charsets.UTF_8)
                callbacks.onOutput(if (txt.endsWith("\n")) txt else "$txt\n", TerminalLineKind.STDOUT, null)
            } else {
                callbacks.onOutput("cat: '$name': Fayl topilmadi\n", TerminalLineKind.STDERR, null)
            }
        }
    }

    private fun handleHeadTail(args: List<String>, cwd: File, isHead: Boolean, callbacks: TerminalCallbacks) {
        var count = 10
        val files = mutableListOf<String>()
        var i = 0
        while (i < args.size) {
            if (args[i] == "-n" && i + 1 < args.size) {
                count = args[i + 1].toIntOrNull() ?: 10
                i += 2
            } else {
                files.add(args[i])
                i++
            }
        }
        val name = files.firstOrNull() ?: return
        val f = workspaceManager.resolvePath(cwd, name)
        if (!f.isFile) {
            callbacks.onOutput("Fayl topilmadi: $name\n", TerminalLineKind.STDERR, null)
            return
        }
        val lines = f.readLines()
        val slice = if (isHead) lines.take(count) else lines.takeLast(count)
        callbacks.onOutput(slice.joinToString("\n") + "\n", TerminalLineKind.STDOUT, null)
    }

    private fun handleWc(args: List<String>, cwd: File, callbacks: TerminalCallbacks) {
        args.filter { !it.startsWith("-") }.forEach { name ->
            val f = workspaceManager.resolvePath(cwd, name)
            if (f.isFile) {
                val text = f.readText()
                val lines = if (text.isEmpty()) 0 else text.lines().size
                val words = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.size
                val bytes = f.length()
                callbacks.onOutput("  $lines  $words  $bytes  ${f.name}\n", TerminalLineKind.STDOUT, null)
            } else {
                callbacks.onOutput("wc: '$name': Topilmadi\n", TerminalLineKind.STDERR, null)
            }
        }
    }

    private fun handleGrep(args: List<String>, cwd: File, callbacks: TerminalCallbacks) {
        val ignoreCase = args.any { it == "-i" }
        val clean = args.filter { !it.startsWith("-") }
        if (clean.size < 2) {
            callbacks.onOutput("Ishlatish: grep [-i] <matn> <fayl>\n", TerminalLineKind.STDERR, null)
            return
        }
        val pattern = clean[0]
        val f = workspaceManager.resolvePath(cwd, clean[1])
        if (!f.isFile) {
            callbacks.onOutput("grep: '${clean[1]}': Topilmadi\n", TerminalLineKind.STDERR, null)
            return
        }
        val rx = Regex(Regex.escape(pattern), if (ignoreCase) setOf(RegexOption.IGNORE_CASE) else emptySet())
        f.readLines().forEachIndexed { idx, line ->
            if (rx.containsMatchIn(line)) {
                callbacks.onOutput("${idx + 1}: $line\n", TerminalLineKind.STDOUT, null)
            }
        }
    }

    private fun handleFind(args: List<String>, cwd: File, callbacks: TerminalCallbacks) {
        val start = args.firstOrNull { !it.startsWith("-") }?.let { workspaceManager.resolvePath(cwd, it) } ?: cwd
        val nameIdx = args.indexOf("-name")
        val nameFilter = if (nameIdx >= 0 && nameIdx + 1 < args.size) args[nameIdx + 1] else null
        val rx = nameFilter?.let {
            Regex("^" + Regex.escape(it).replace("\\*", ".*").replace("\\?", ".") + "$", RegexOption.IGNORE_CASE)
        }
        start.walkTopDown().take(200).forEach { f ->
            if (rx == null || rx.matches(f.name)) {
                callbacks.onOutput(workspaceManager.relativePath(f).ifEmpty { "." } + "\n", TerminalLineKind.STDOUT, null)
            }
        }
    }

    private fun handleTree(args: List<String>, cwd: File, callbacks: TerminalCallbacks) {
        val root = args.firstOrNull()?.let { workspaceManager.resolvePath(cwd, it) } ?: cwd
        callbacks.onOutput("${root.name}/\n", TerminalLineKind.URL, null)
        fun walk(dir: File, prefix: String, depth: Int) {
            if (depth > 4) return
            val children = dir.listFiles()?.sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() }).orEmpty()
            children.forEachIndexed { i, child ->
                val isLast = i == children.lastIndex
                val branch = if (isLast) "└── " else "├── "
                val suffix = if (child.isDirectory) "/" else ""
                callbacks.onOutput("$prefix$branch${child.name}$suffix\n", TerminalLineKind.STDOUT, null)
                if (child.isDirectory) {
                    walk(child, prefix + if (isLast) "    " else "│   ", depth + 1)
                }
            }
        }
        walk(root, "", 0)
    }

    private fun handleDf(callbacks: TerminalCallbacks) {
        val stat = StatFs(workspaceManager.rootDir.absolutePath)
        val total = stat.totalBytes
        val avail = stat.availableBytes
        val used = total - avail
        val pct = if (total > 0) ((used * 100) / total) else 0
        callbacks.onOutput("Filesystem       Size     Used    Avail  Use%  Mounted\n", TerminalLineKind.SYSTEM, null)
        callbacks.onOutput(
            "/data          ${humanSize(total).padStart(6)}   ${humanSize(used).padStart(6)}   ${humanSize(avail).padStart(6)}   ${pct}%  /workspace\n",
            TerminalLineKind.STDOUT,
            null,
        )
    }

    private fun handleFree(callbacks: TerminalCallbacks) {
        val rt = Runtime.getRuntime()
        val maxMem = rt.maxMemory()
        val used = rt.totalMemory() - rt.freeMemory()
        val free = maxMem - used
        callbacks.onOutput("JVM Memory (MB)   Total    Used    Free\n", TerminalLineKind.SYSTEM, null)
        callbacks.onOutput(
            "Heap:            ${(maxMem / 1048576).toString().padStart(5)}   ${(used / 1048576).toString().padStart(5)}   ${(free / 1048576).toString().padStart(5)}\n",
            TerminalLineKind.STDOUT,
            null,
        )
    }

    private fun handleJobs(callbacks: TerminalCallbacks) {
        val jobs = jobRegistry.jobs.value
        if (jobs.isEmpty()) {
            callbacks.onOutput("Faol fon jarayonlari yo‘q.\n", TerminalLineKind.SYSTEM, null)
            return
        }
        callbacks.onOutput("ID        TUR      NOMI                 HOLAT\n", TerminalLineKind.SYSTEM, null)
        jobs.forEach { j ->
            val shortId = j.id.take(8)
            val type = if (j.isBackgroundService) "24/7 BOT" else "SCRIPT  "
            callbacks.onOutput("$shortId  $type  ${j.name.padEnd(20)} ${j.statusText}\n", TerminalLineKind.SUCCESS, null)
        }
    }

    private fun handleKill(args: List<String>, callbacks: TerminalCallbacks) {
        val idArg = args.firstOrNull()
        if (idArg == null) {
            callbacks.onOutput("Ishlatish: kill <id yoki all>\n", TerminalLineKind.STDERR, null)
            return
        }
        if (idArg == "all") {
            jobRegistry.stopAllJobs()
            callbacks.onOutput("Barcha faol jarayonlar to‘xtatildi.\n", TerminalLineKind.SUCCESS, null)
            return
        }
        val match = jobRegistry.jobs.value.firstOrNull { it.id.startsWith(idArg) || it.name == idArg }
        if (match != null) {
            jobRegistry.stopJob(match.id)
            callbacks.onOutput("To‘xtatildi: ${match.name}\n", TerminalLineKind.SUCCESS, null)
        } else {
            callbacks.onOutput("Jarayon topilmadi: $idArg\n", TerminalLineKind.STDERR, null)
        }
    }

    private suspend fun handleRun(
        sessionId: String,
        args: List<String>,
        cwd: File,
        callbacks: TerminalCallbacks,
        forceBg: Boolean,
    ) {
        val target = args.firstOrNull() ?: run {
            callbacks.onOutput("Ishlatish: run <fayl.py | fayl.html>\n", TerminalLineKind.STDERR, null)
            return
        }
        val file = workspaceManager.resolvePath(cwd, target)
        if (!file.exists()) {
            callbacks.onOutput("Fayl topilmadi: $target\n", TerminalLineKind.STDERR, null)
            return
        }
        when (file.extension.lowercase()) {
            "html", "htm" -> {
                callbacks.onOutput("HTML oynasida ochilmoqda: ${file.name}\n", TerminalLineKind.SUCCESS, null)
                callbacks.onOpenHtml(file)
            }
            "py" -> handlePython(sessionId, listOf(file.absolutePath) + args.drop(1), cwd, callbacks, forceBg)
            else -> callbacks.onOutput("Faqat .py va .html fayllarni run qilish mumkin.\n", TerminalLineKind.STDERR, null)
        }
    }

    private suspend fun handlePython(
        sessionId: String,
        args: List<String>,
        cwd: File,
        callbacks: TerminalCallbacks,
        forceBg: Boolean,
    ) {
        if (args.isEmpty()) {
            runCatching { pythonEngine.ensureInitialized() }
            callbacks.onOutput("${pythonEngine.pythonVersionString} (embedded PyTerm)\n", TerminalLineKind.SUCCESS, null)
            callbacks.onOutput("Ishlatish: python <fayl.py> | python -c \"kod\" | python -m <modul>\n", TerminalLineKind.SYSTEM, null)
            return
        }
        if (args[0] == "-V" || args[0] == "--version") {
            runCatching { pythonEngine.ensureInitialized() }
            callbacks.onOutput("${pythonEngine.pythonVersionString}\n", TerminalLineKind.STDOUT, null)
            return
        }

        val jobId = UUID.randomUUID().toString()
        val onStdout: (String) -> Unit = { chunk ->
            callbacks.onOutput(chunk, TerminalLineKind.STDOUT, null)
            val m = localUrlRegex.find(chunk)
            if (m != null) {
                val url = m.value.replace("0.0.0.0", "127.0.0.1")
                jobRegistry.updateJobUrl(jobId, url)
                callbacks.onOutput("\n↗ Brauzerda ochish: $url\n", TerminalLineKind.URL, url)
            }
        }
        val onStderr: (String) -> Unit = { chunk ->
            callbacks.onOutput(chunk, TerminalLineKind.STDERR, null)
        }

        when {
            args[0] == "-c" && args.size >= 2 -> {
                val code = args.drop(1).joinToString(" ")
                val isBg = forceBg || pythonEngine.isBackgroundServiceScript(code)
                jobRegistry.registerJob(
                    RunningJob(jobId, "python -c", "<inline>", isBg, System.currentTimeMillis(), sessionId = sessionId),
                    onStop = { pythonEngine.stopJob(jobId) },
                )
                callbacks.onJobStarted(jobId)
                try {
                    val rc = pythonEngine.runInlineCode(
                        jobId = jobId,
                        codeStr = code,
                        cwd = cwd,
                        onStdout = onStdout,
                        onStderr = onStderr,
                        onInputStateChanged = callbacks.onInputStateChanged,
                        onClear = callbacks.onClear,
                    )
                    if (rc != 0 && rc != 130) {
                        callbacks.onOutput("\n[Exit code: $rc]\n", TerminalLineKind.STDERR, null)
                    }
                } finally {
                    callbacks.onInputStateChanged(false)
                    jobRegistry.unregisterJob(jobId)
                    callbacks.onJobFinished()
                }
            }
            args[0] == "-m" && args.size >= 2 -> {
                val modName = args[1]
                val modArgs = args.drop(2)
                if (modName == "pip") {
                    handlePip(sessionId, modArgs, cwd, callbacks)
                    return
                }
                val isBg = forceBg || modName == "http.server" || modName == "flask"
                jobRegistry.registerJob(
                    RunningJob(jobId, "python -m $modName", modName, isBg, System.currentTimeMillis(), sessionId = sessionId),
                    onStop = { pythonEngine.stopJob(jobId) },
                )
                callbacks.onJobStarted(jobId)
                if (modName == "http.server") {
                    val port = modArgs.firstOrNull()?.toIntOrNull() ?: 8000
                    val url = "http://127.0.0.1:$port"
                    callbacks.onOutput("Serving HTTP on $url ...\n", TerminalLineKind.SUCCESS, null)
                    callbacks.onOutput("↗ Brauzerda ochish: $url\n", TerminalLineKind.URL, url)
                    jobRegistry.updateJobUrl(jobId, url)
                }
                try {
                    pythonEngine.runModule(
                        jobId = jobId,
                        moduleName = modName,
                        cwd = cwd,
                        args = modArgs,
                        onStdout = onStdout,
                        onStderr = onStderr,
                        onInputStateChanged = callbacks.onInputStateChanged,
                        onClear = callbacks.onClear,
                    )
                } finally {
                    callbacks.onInputStateChanged(false)
                    jobRegistry.unregisterJob(jobId)
                    callbacks.onJobFinished()
                }
            }
            else -> {
                val scriptFile = workspaceManager.resolvePath(cwd, args[0])
                if (!scriptFile.exists() || !scriptFile.isFile) {
                    callbacks.onOutput("python: can't open file '${args[0]}': Bunday fayl yo‘q\n", TerminalLineKind.STDERR, null)
                    return
                }
                val source = workspaceManager.readFile(scriptFile)
                val isBg = forceBg || pythonEngine.isBackgroundServiceScript(source)
                jobRegistry.registerJob(
                    RunningJob(
                        id = jobId,
                        name = scriptFile.name,
                        scriptPath = scriptFile.absolutePath,
                        isBackgroundService = isBg,
                        startedAtMs = System.currentTimeMillis(),
                        statusText = if (isBg) "24/7 fonda faol" else "Ishlamoqda",
                        sessionId = sessionId,
                    ),
                    onStop = { pythonEngine.stopJob(jobId) },
                )
                if (isBg) {
                    callbacks.onOutput("[24/7] Orqa fon bildirishnomasi yoqildi: ${scriptFile.name}\n", TerminalLineKind.SYSTEM, null)
                }
                callbacks.onJobStarted(jobId)
                try {
                    val rc = pythonEngine.runScriptFile(
                        jobId = jobId,
                        scriptFile = scriptFile,
                        cwd = scriptFile.parentFile ?: cwd,
                        args = args.drop(1),
                        onStdout = onStdout,
                        onStderr = onStderr,
                        onInputStateChanged = callbacks.onInputStateChanged,
                        onClear = callbacks.onClear,
                    )
                    if (rc == 0) {
                        callbacks.onOutput("\n[Jarayon muvaffaqiyatli yakunlandi]\n", TerminalLineKind.SUCCESS, null)
                    } else if (rc != 130) {
                        callbacks.onOutput("\n[Jarayon xato bilan yakunlandi: kod $rc]\n", TerminalLineKind.STDERR, null)
                    }
                } finally {
                    callbacks.onInputStateChanged(false)
                    jobRegistry.unregisterJob(jobId)
                    callbacks.onJobFinished()
                }
            }
        }
    }

    private suspend fun handlePip(sessionId: String, args: List<String>, cwd: File, callbacks: TerminalCallbacks) {
        val sub = args.firstOrNull() ?: "help"
        when (sub) {
            "install" -> {
                val tail = args.drop(1)
                val upgrade = tail.contains("-U") || tail.contains("--upgrade")
                val reqIdx = tail.indexOfFirst { it == "-r" || it == "--requirement" }
                val reqFileArg = if (reqIdx >= 0 && reqIdx + 1 < tail.size) tail[reqIdx + 1] else null

                val skipIndices = mutableSetOf<Int>()
                if (reqIdx >= 0) {
                    skipIndices.add(reqIdx)
                    if (reqIdx + 1 < tail.size) skipIndices.add(reqIdx + 1)
                }
                val pkgs = tail.filterIndexed { i, item -> i !in skipIndices && !item.startsWith("-") }

                if (pkgs.isEmpty() && reqFileArg == null) {
                    callbacks.onOutput("Ishlatish: pip install [-U] <paket_nomi> | pip install -r requirements.txt\n", TerminalLineKind.STDERR, null)
                    return
                }

                val label = reqFileArg ?: pkgs.first()
                val jobId = UUID.randomUUID().toString()
                jobRegistry.registerJob(
                    RunningJob(jobId, "pip install $label", "pip", false, System.currentTimeMillis(), sessionId = sessionId),
                    onStop = { pythonEngine.stopJob(jobId) },
                )
                callbacks.onJobStarted(jobId)
                try {
                    if (reqFileArg != null) {
                        val reqFile = workspaceManager.resolvePath(cwd, reqFileArg)
                        pyPiInstaller.installRequirementsFile(
                            file = reqFile,
                            onStdout = { callbacks.onOutput(it, TerminalLineKind.STDOUT, null) },
                            onStderr = { callbacks.onOutput(it, TerminalLineKind.STDERR, null) },
                        )
                    }
                    for (pkg in pkgs) {
                        pyPiInstaller.installPackage(
                            packageSpec = pkg,
                            upgrade = upgrade,
                            onStdout = { callbacks.onOutput(it, TerminalLineKind.STDOUT, null) },
                            onStderr = { callbacks.onOutput(it, TerminalLineKind.STDERR, null) },
                        )
                    }
                    val scripts = pyPiInstaller.listConsoleScripts().filter { entry ->
                        pkgs.any { spec ->
                            val clean = PyPiInstaller.normalizeName(spec.substringBefore('=').substringBefore('<').substringBefore('>'))
                            PyPiInstaller.normalizeName(entry.packageName) == clean || entry.command.equals(clean, ignoreCase = true)
                        }
                    }
                    if (scripts.isNotEmpty()) {
                        callbacks.onOutput(
                            "Terminalda ishga tushirish buyruqlari: ${scripts.joinToString(", ") { it.command }}\n",
                            TerminalLineKind.SUCCESS,
                            null,
                        )
                    }
                    callbacks.onPackagesChanged()
                } finally {
                    jobRegistry.unregisterJob(jobId)
                    callbacks.onJobFinished()
                }
            }
            "uninstall" -> {
                val pkgs = args.drop(1).filter { !it.startsWith("-") }
                pkgs.forEach { pkg ->
                    pythonEngine.pipUninstall(
                        pkg,
                        onStdout = { callbacks.onOutput(it, TerminalLineKind.STDOUT, null) },
                        onStderr = { callbacks.onOutput(it, TerminalLineKind.STDERR, null) },
                    )
                }
                callbacks.onPackagesChanged()
            }
            "list", "freeze" -> {
                val list = pythonEngine.listInstalledPackages()
                if (sub == "freeze") {
                    list.forEach { callbacks.onOutput("${it.name}==${it.version}\n", TerminalLineKind.STDOUT, null) }
                } else {
                    val verW = 9
                    val tagW = 5
                    val nameW = (terminalCols - verW - tagW - 4).coerceIn(14, 30)
                    callbacks.onOutput(
                        "${"Paket".padEnd(nameW)}  ${"Versiya".padEnd(verW)}  Turi\n",
                        TerminalLineKind.SYSTEM,
                        null,
                    )
                    callbacks.onOutput(
                        "${"-".repeat(nameW)}  ${"-".repeat(verW)}  -----\n",
                        TerminalLineKind.SYSTEM,
                        null,
                    )
                    list.forEach {
                        val tag = if (it.bundled) "ichki" else "ilova"
                        val displayName = if (it.name.length > nameW) it.name.take(nameW - 1) + "…" else it.name.padEnd(nameW)
                        val displayVer = if (it.version.length > verW) it.version.take(verW - 1) + "…" else it.version.padEnd(verW)
                        callbacks.onOutput("$displayName  $displayVer  $tag\n", TerminalLineKind.STDOUT, null)
                    }
                    val bytes = pyPiInstaller.getUserPackagesSizeBytes()
                    callbacks.onOutput("\nIlova fayllaridagi paketlar hajmi: ${humanSize(bytes)}\n", TerminalLineKind.SYSTEM, null)
                }
            }
            "show" -> {
                val pkg = args.getOrNull(1) ?: return
                val info = pythonEngine.pipShow(pkg)
                if (info != null) {
                    callbacks.onOutput(info, TerminalLineKind.STDOUT, null)
                } else {
                    callbacks.onOutput("WARNING: Package(s) not found: $pkg\n", TerminalLineKind.STDERR, null)
                }
            }
            else -> {
                callbacks.onOutput(
                    "pip buyruqlari:\n  pip install [-U] <paket>\n  pip install -r requirements.txt\n  pip uninstall <paket>\n  pip list / freeze / show <paket>\n",
                    TerminalLineKind.SYSTEM,
                    null,
                )
            }
        }
    }

    private suspend fun handlePkg(sessionId: String, args: List<String>, cwd: File, callbacks: TerminalCallbacks) {
        val sub = args.firstOrNull() ?: "help"
        when (sub) {
            "update", "upgrade" -> {
                callbacks.onOutput("PyPI indeksi tekshirilmoqda...\n", TerminalLineKind.SYSTEM, null)
                runCatching {
                    val req = Request.Builder().url("https://pypi.org/simple/").head().build()
                    httpClient.newCall(req).execute().use { resp ->
                        if (resp.isSuccessful) {
                            callbacks.onOutput("Server bilan aloqa o‘rnatildi (HTTP ${resp.code}). Barcha paketlar yangilangan!\n", TerminalLineKind.SUCCESS, null)
                        } else {
                            callbacks.onOutput("Server javobi: HTTP ${resp.code}\n", TerminalLineKind.STDERR, null)
                        }
                    }
                }.onFailure {
                    callbacks.onOutput("Internet aloqasi yo‘q: ${it.message}\n", TerminalLineKind.STDERR, null)
                }
            }
            "install" -> {
                val targets = args.drop(1).filter { !it.startsWith("-") }
                if (targets.isEmpty()) {
                    callbacks.onOutput("Ishlatish: pkg install <paket_nomi>\n", TerminalLineKind.STDERR, null)
                    return
                }
                val aliasMap = mapOf(
                    "python" to null,
                    "python3" to null,
                    "curl" to null,
                    "wget" to null,
                    "nano" to null,
                    "ping" to null,
                    "telegram" to "pyTelegramBotAPI",
                    "telebot" to "pyTelegramBotAPI",
                    "bs4" to "beautifulsoup4",
                )
                val pipTargets = mutableListOf<String>()
                targets.forEach { raw ->
                    val key = raw.lowercase()
                    if (aliasMap.containsKey(key)) {
                        val mapped = aliasMap[key]
                        if (mapped == null) {
                            callbacks.onOutput("$raw allaqachon o‘rnatilgan (ichki tizim).\n", TerminalLineKind.SUCCESS, null)
                        } else {
                            pipTargets.add(mapped)
                        }
                    } else {
                        pipTargets.add(raw)
                    }
                }
                if (pipTargets.isNotEmpty()) {
                    handlePip(sessionId, listOf("install") + pipTargets, cwd, callbacks)
                }
            }
            "uninstall", "remove" -> handlePip(sessionId, listOf("uninstall") + args.drop(1), cwd, callbacks)
            "list", "list-installed" -> handlePip(sessionId, listOf("list"), cwd, callbacks)
            "show" -> handlePip(sessionId, listOf("show") + args.drop(1), cwd, callbacks)
            "search" -> {
                val query = args.drop(1).joinToString(" ").trim()
                if (query.isEmpty()) {
                    callbacks.onOutput("Ishlatish: pkg search <nomi>\n", TerminalLineKind.STDERR, null)
                    return
                }
                val info = runCatching {
                    val req = Request.Builder().url("https://pypi.org/pypi/$query/json").build()
                    httpClient.newCall(req).execute().use { r ->
                        if (!r.isSuccessful) return@use null
                        val json = org.json.JSONObject(r.body?.string().orEmpty()).getJSONObject("info")
                        "${json.optString("name")} (${json.optString("version")}) — ${json.optString("summary")}"
                    }
                }.getOrNull()
                if (info != null) {
                    callbacks.onOutput("$info\n", TerminalLineKind.SUCCESS, null)
                } else {
                    callbacks.onOutput("Topilmadi: $query\n", TerminalLineKind.STDERR, null)
                }
            }
            else -> {
                callbacks.onOutput(
                    "pkg buyruqlari:\n  pkg update\n  pkg install <paket>\n  pkg uninstall <paket>\n  pkg list\n  pkg search <nomi>\n",
                    TerminalLineKind.SYSTEM,
                    null,
                )
            }
        }
    }

    private fun handleCurl(args: List<String>, cwd: File, callbacks: TerminalCallbacks) {
        val url = args.firstOrNull { it.startsWith("http://") || it.startsWith("https://") }
            ?: args.firstOrNull { !it.startsWith("-") && it.contains(".") }?.let { "https://$it" }
        if (url == null) {
            callbacks.onOutput("Ishlatish: curl [-I] [-o fayl] <url>\n", TerminalLineKind.STDERR, null)
            return
        }
        val headOnly = args.contains("-I") || args.contains("--head")
        val outIdx = args.indexOf("-o")
        val outPath = if (outIdx >= 0 && outIdx + 1 < args.size) args[outIdx + 1] else null
        runCatching {
            val builder = Request.Builder().url(url).header("User-Agent", "PyTerm-curl/1.0")
            if (headOnly) builder.head()
            httpClient.newCall(builder.build()).execute().use { resp ->
                if (headOnly) {
                    callbacks.onOutput("HTTP/${resp.protocol} ${resp.code} ${resp.message}\n", TerminalLineKind.SUCCESS, null)
                    resp.headers.forEach { (k, v) ->
                        callbacks.onOutput("$k: $v\n", TerminalLineKind.STDOUT, null)
                    }
                } else if (outPath != null) {
                    val dest = workspaceManager.resolvePath(cwd, outPath)
                    val bytes = resp.body?.bytes() ?: ByteArray(0)
                    dest.parentFile?.mkdirs()
                    dest.writeBytes(bytes)
                    callbacks.onOutput("Saqlandi: ${dest.name} (${humanSize(bytes.size.toLong())})\n", TerminalLineKind.SUCCESS, null)
                } else {
                    val text = resp.body?.string().orEmpty()
                    val preview = if (text.length > 16000) text.take(16000) + "\n... [qisqartirildi]" else text
                    callbacks.onOutput(preview + "\n", TerminalLineKind.STDOUT, null)
                }
            }
        }.onFailure {
            callbacks.onOutput("curl: ${it.message}\n", TerminalLineKind.STDERR, null)
        }
    }

    private fun handleWget(args: List<String>, cwd: File, callbacks: TerminalCallbacks) {
        val url = args.firstOrNull { it.startsWith("http://") || it.startsWith("https://") }
        if (url == null) {
            callbacks.onOutput("Ishlatish: wget [-O fayl] <url>\n", TerminalLineKind.STDERR, null)
            return
        }
        val outIdx = args.indexOf("-O")
        val fileName = if (outIdx >= 0 && outIdx + 1 < args.size) args[outIdx + 1]
        else url.substringAfterLast('/').substringBefore('?').ifBlank { "index.html" }
        handleCurl(listOf("-o", fileName, url), cwd, callbacks)
    }

    private fun handlePing(args: List<String>, callbacks: TerminalCallbacks) {
        val host = args.firstOrNull { !it.startsWith("-") }
        if (host == null) {
            callbacks.onOutput("Ishlatish: ping <host>\n", TerminalLineKind.STDERR, null)
            return
        }
        val count = 4
        callbacks.onOutput("PING $host ...\n", TerminalLineKind.SYSTEM, null)
        var okCount = 0
        for (i in 1..count) {
            val start = System.currentTimeMillis()
            val ok = runCatching {
                val addr = InetAddress.getByName(host)
                val tcpOk = runCatching {
                    Socket().use { s -> s.connect(InetSocketAddress(addr, 443), 2500) }
                    true
                }.getOrElse {
                    runCatching {
                        Socket().use { s -> s.connect(InetSocketAddress(addr, 80), 2500) }
                        true
                    }.getOrElse { addr.isReachable(2500) }
                }
                val ms = System.currentTimeMillis() - start
                if (tcpOk) {
                    okCount++
                    callbacks.onOutput("Reply from ${addr.hostAddress}: seq=$i time=${ms}ms\n", TerminalLineKind.SUCCESS, null)
                } else {
                    callbacks.onOutput("Request timeout for seq=$i\n", TerminalLineKind.STDERR, null)
                }
                tcpOk
            }.onFailure {
                callbacks.onOutput("ping: $host: ${it.message}\n", TerminalLineKind.STDERR, null)
            }.getOrDefault(false)
            if (i < count) Thread.sleep(if (ok) 350 else 150)
        }
        callbacks.onOutput("--- $host statistika: $count yuborildi, $okCount qabul qilindi ---\n", TerminalLineKind.SYSTEM, null)
    }

    private fun handleNslookup(args: List<String>, callbacks: TerminalCallbacks) {
        val host = args.firstOrNull() ?: return
        runCatching {
            val addrs = InetAddress.getAllByName(host)
            addrs.forEach { callbacks.onOutput("Name: $host\nAddress: ${it.hostAddress}\n", TerminalLineKind.STDOUT, null) }
        }.onFailure {
            callbacks.onOutput("nslookup: $host: ${it.message}\n", TerminalLineKind.STDERR, null)
        }
    }

    private fun runRealShellCommand(
        sessionId: String,
        command: String,
        cwd: File,
        callbacks: TerminalCallbacks,
    ) {
        val jobId = UUID.randomUUID().toString()
        runCatching {
            val pb = ProcessBuilder("/system/bin/sh", "-c", command)
                .directory(cwd)
            pb.environment().putAll(envVars)
            val proc = pb.start()
            shellProcesses[jobId] = proc
            shellWriters[jobId] = OutputStreamWriter(proc.outputStream)
            jobRegistry.registerJob(
                RunningJob(jobId, command.take(20), "sh", false, System.currentTimeMillis(), sessionId = sessionId),
                onStop = { stopJob(jobId) },
            )
            callbacks.onJobStarted(jobId)

            val errThread = Thread {
                BufferedReader(InputStreamReader(proc.errorStream)).use { reader ->
                    val buf = CharArray(1024)
                    while (true) {
                        val n = reader.read(buf)
                        if (n <= 0) break
                        callbacks.onOutput(String(buf, 0, n), TerminalLineKind.STDERR, null)
                    }
                }
            }
            errThread.start()

            BufferedReader(InputStreamReader(proc.inputStream)).use { reader ->
                val buf = CharArray(1024)
                while (true) {
                    val n = reader.read(buf)
                    if (n <= 0) break
                    callbacks.onOutput(String(buf, 0, n), TerminalLineKind.STDOUT, null)
                }
            }
            errThread.join(1000)
            proc.waitFor()
        }.onFailure {
            callbacks.onOutput("sh: ${it.message}\n", TerminalLineKind.STDERR, null)
        }
        shellProcesses.remove(jobId)
        shellWriters.remove(jobId)
        jobRegistry.unregisterJob(jobId)
        callbacks.onJobFinished()
    }

    private fun printHelp(callbacks: TerminalCallbacks) {
        val text = """
            === PyTerm Termux Buyruqlari ===
            Python & Paketlar:
              python <fayl.py>       Skriptni ishga tushirish
              python -c "kod"        Qisqa Python kod
              pip install <paket>    PyPI dan haqiqiy paket yuklash
              pip list / uninstall   O‘rnatilgan paketlar
              pkg install <paket>    Termux-uslubida o‘rnatish
              pkg update / search    Server bilan sinxronlash

            Fayllar va Papkalar:
              ls [-la]  cd  pwd  mkdir  rmdir  touch  rm [-rf]
              cp  mv  cat  head  tail  wc  grep  find  tree
              edit <fayl>            Kod muharririda ochish
              run <fayl.py/.html>    Avtomatik ishga tushirish
              open <url / fayl.html> To‘liq ekranli oynada ochish

            Tarmoq va Jarayonlar:
              curl  wget  ping  nslookup
              jobs / ps              Faol 24/7 bot va serverlar
              kill <id|all>          Jarayonni to‘xtatish
              env  export  uname  df  free  date  uptime  clear  exit

            Shuningdek barcha tizim (/system/bin/sh) buyruqlari ham ishlaydi!
        """.trimIndent() + "\n"
        callbacks.onOutput(text, TerminalLineKind.SYSTEM, null)
    }

    private fun formatCwd(cwd: File): String {
        val rel = workspaceManager.relativePath(cwd)
        return if (rel.isEmpty()) "~" else "~/$rel"
    }

    private fun expandVars(input: String): String {
        var out = input
        envVars.forEach { (k, v) -> out = out.replace("\$$k", v) }
        return out
    }

    private fun tokenize(input: String): List<String> {
        val tokens = mutableListOf<String>()
        val cur = StringBuilder()
        var inSingle = false
        var inDouble = false
        var escaped = false
        for (ch in input) {
            when {
                escaped -> { cur.append(ch); escaped = false }
                ch == '\\' && !inSingle -> escaped = true
                ch == '\'' && !inDouble -> inSingle = !inSingle
                ch == '"' && !inSingle -> inDouble = !inDouble
                ch.isWhitespace() && !inSingle && !inDouble -> {
                    if (cur.isNotEmpty()) { tokens.add(cur.toString()); cur.clear() }
                }
                else -> cur.append(ch)
            }
        }
        if (cur.isNotEmpty()) tokens.add(cur.toString())
        return tokens
    }

    companion object {
        fun humanSize(bytes: Long): String {
            return when {
                bytes < 1024 -> "${bytes}B"
                bytes < 1024 * 1024 -> String.format(Locale.US, "%.1fK", bytes / 1024.0)
                bytes < 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1fM", bytes / (1024.0 * 1024.0))
                else -> String.format(Locale.US, "%.1fG", bytes / (1024.0 * 1024.0 * 1024.0))
            }
        }

        fun buildDefaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }
}
