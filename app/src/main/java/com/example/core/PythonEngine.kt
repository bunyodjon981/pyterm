package com.example.core

import android.content.Context
import com.chaquo.python.PyObject
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File

interface PyTextCallback {
    fun onText(text: String)
}

interface PyBoolCallback {
    fun onAwaiting(awaiting: Boolean)
}

interface PyShellCallback {
    fun execCommand(command: String, cwdPath: String): Int
    fun execCommandCapture(command: String, cwdPath: String): String
    fun onClearTerminal()
}

class PythonEngine(
    private val context: Context,
    private val workspaceManager: WorkspaceManager,
) {
    @Volatile
    private var initialized = false
    private var runnerModule: PyObject? = null
    private val initLock = Any()

    var pythonVersionString: String = "Python 3.11"
        private set

    @Volatile
    private var lastCols: Int = 52
    @Volatile
    private var lastRows: Int = 28

    fun ensureInitialized() {
        if (initialized && runnerModule != null) return
        synchronized(initLock) {
            if (initialized && runnerModule != null) return
            if (!Python.isStarted()) {
                Python.start(AndroidPlatform(context.applicationContext))
            }
            val py = Python.getInstance()
            val mod = py.getModule("pyterm_runner")
            val ver = mod.callAttr(
                "init_environment",
                workspaceManager.packagesDir.absolutePath,
                workspaceManager.rootDir.absolutePath,
            ).toString()
            pythonVersionString = "Python ${ver.substringBefore(" ")}"
            runCatching { mod.callAttr("set_terminal_size", lastCols, lastRows) }
            runnerModule = mod
            initialized = true
        }
    }

    fun updateTerminalSize(cols: Int, rows: Int) {
        val c = cols.coerceIn(24, 200)
        val r = rows.coerceIn(10, 120)
        lastCols = c
        lastRows = r
        if (initialized) {
            runCatching { runnerModule?.callAttr("set_terminal_size", c, r) }
        }
    }

    private fun textCb(fn: (String) -> Unit): PyTextCallback = object : PyTextCallback {
        override fun onText(text: String) = fn(text)
    }

    private fun boolCb(fn: (Boolean) -> Unit): PyBoolCallback = object : PyBoolCallback {
        override fun onAwaiting(awaiting: Boolean) = fn(awaiting)
    }

    private fun shellCb(
        defaultCwd: File,
        onStdout: (String) -> Unit,
        onStderr: (String) -> Unit,
        onClear: (() -> Unit)? = null,
    ): PyShellCallback = object : PyShellCallback {
        private fun resolveCwd(cwdPath: String): File {
            if (cwdPath.isNotBlank()) {
                val f = File(cwdPath)
                if (f.exists() && f.isDirectory) return f
            }
            return defaultCwd
        }

        override fun execCommand(command: String, cwdPath: String): Int {
            var proc: Process? = null
            return runCatching {
                proc = ProcessBuilder("/system/bin/sh", "-c", command)
                    .directory(resolveCwd(cwdPath))
                    .start()
                val p = proc!!
                val errThread = Thread {
                    runCatching {
                        p.errorStream.bufferedReader().use { r ->
                            val buf = CharArray(512)
                            while (true) {
                                val n = r.read(buf)
                                if (n <= 0) break
                                onStderr(String(buf, 0, n))
                            }
                        }
                    }
                }.apply { isDaemon = true; start() }
                p.inputStream.bufferedReader().use { r ->
                    val buf = CharArray(512)
                    while (true) {
                        val n = r.read(buf)
                        if (n <= 0) break
                        onStdout(String(buf, 0, n))
                    }
                }
                errThread.join(500)
                p.waitFor()
            }.getOrElse {
                runCatching { proc?.destroyForcibly() }
                1
            }
        }

        override fun execCommandCapture(command: String, cwdPath: String): String {
            var proc: Process? = null
            return runCatching {
                proc = ProcessBuilder("/system/bin/sh", "-c", command)
                    .directory(resolveCwd(cwdPath))
                    .redirectErrorStream(true)
                    .start()
                val p = proc!!
                val out = p.inputStream.bufferedReader().use { it.readText() }
                p.waitFor()
                out
            }.getOrElse {
                runCatching { proc?.destroyForcibly() }
                ""
            }
        }

        override fun onClearTerminal() {
            onClear?.invoke()
        }
    }

    suspend fun runScriptFile(
        jobId: String,
        scriptFile: File,
        cwd: File,
        args: List<String>,
        onStdout: (String) -> Unit,
        onStderr: (String) -> Unit,
        onInputStateChanged: (Boolean) -> Unit,
        onClear: (() -> Unit)? = null,
    ): Int = withContext(Dispatchers.IO) {
        ensureInitialized()
        val mod = runnerModule ?: error("Python runtime ishga tushmadi")
        val pyArgs = args.toTypedArray()
        mod.callAttr(
            "run_script_file",
            jobId,
            scriptFile.absolutePath,
            cwd.absolutePath,
            pyArgs,
            textCb(onStdout),
            textCb(onStderr),
            boolCb(onInputStateChanged),
            shellCb(cwd, onStdout, onStderr, onClear),
        ).toInt()
    }

    suspend fun runInlineCode(
        jobId: String,
        codeStr: String,
        cwd: File,
        onStdout: (String) -> Unit,
        onStderr: (String) -> Unit,
        onInputStateChanged: (Boolean) -> Unit,
        onClear: (() -> Unit)? = null,
    ): Int = withContext(Dispatchers.IO) {
        ensureInitialized()
        val mod = runnerModule ?: error("Python runtime ishga tushmadi")
        mod.callAttr(
            "run_inline_code",
            jobId,
            codeStr,
            cwd.absolutePath,
            textCb(onStdout),
            textCb(onStderr),
            boolCb(onInputStateChanged),
            shellCb(cwd, onStdout, onStderr, onClear),
        ).toInt()
    }

    suspend fun runModule(
        jobId: String,
        moduleName: String,
        cwd: File,
        args: List<String>,
        onStdout: (String) -> Unit,
        onStderr: (String) -> Unit,
        onInputStateChanged: (Boolean) -> Unit,
        onClear: (() -> Unit)? = null,
    ): Int = withContext(Dispatchers.IO) {
        ensureInitialized()
        val mod = runnerModule ?: error("Python runtime ishga tushmadi")
        mod.callAttr(
            "run_module",
            jobId,
            moduleName,
            cwd.absolutePath,
            args.toTypedArray(),
            textCb(onStdout),
            textCb(onStderr),
            boolCb(onInputStateChanged),
            shellCb(cwd, onStdout, onStderr, onClear),
        ).toInt()
    }

    fun sendInput(jobId: String, text: String): Boolean {
        return runCatching {
            ensureInitialized()
            runnerModule?.callAttr("send_input", jobId, text)?.toBoolean() ?: false
        }.getOrDefault(false)
    }

    fun stopJob(jobId: String): Boolean {
        return runCatching {
            ensureInitialized()
            runnerModule?.callAttr("stop_job", jobId)?.toBoolean() ?: false
        }.getOrDefault(false)
    }

    fun reloadPackagesPath() {
        runCatching {
            ensureInitialized()
            runnerModule?.callAttr("reload_packages_path")
        }
    }

    suspend fun runEntryPoint(
        jobId: String,
        commandName: String,
        moduleName: String,
        callableName: String,
        cwd: File,
        args: List<String>,
        onStdout: (String) -> Unit,
        onStderr: (String) -> Unit,
        onInputStateChanged: (Boolean) -> Unit,
        onClear: (() -> Unit)? = null,
    ): Int = withContext(Dispatchers.IO) {
        ensureInitialized()
        val mod = runnerModule ?: error("Python runtime ishga tushmadi")
        mod.callAttr(
            "run_entry_point",
            jobId,
            commandName,
            moduleName,
            callableName,
            cwd.absolutePath,
            args.toTypedArray(),
            textCb(onStdout),
            textCb(onStderr),
            boolCb(onInputStateChanged),
            shellCb(cwd, onStdout, onStderr, onClear),
        ).toInt()
    }

    suspend fun getPackageSourcePaths(packageName: String): List<File> = withContext(Dispatchers.IO) {
        runCatching {
            ensureInitialized()
            val mod = runnerModule ?: return@runCatching emptyList()
            val raw = mod.callAttr("get_package_files_json", packageName).toString()
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val f = File(arr.getString(i))
                    if (f.exists() && f.isFile) add(f)
                }
            }
        }.getOrDefault(emptyList())
    }

    suspend fun pipInstall(
        jobId: String,
        packageSpec: String,
        onStdout: (String) -> Unit,
        onStderr: (String) -> Unit,
    ): Int = withContext(Dispatchers.IO) {
        ensureInitialized()
        val mod = runnerModule ?: error("Python runtime ishga tushmadi")
        mod.callAttr(
            "pip_install",
            jobId,
            packageSpec,
            textCb(onStdout),
            textCb(onStderr),
        ).toInt()
    }

    suspend fun pipUninstall(
        packageName: String,
        onStdout: (String) -> Unit,
        onStderr: (String) -> Unit,
    ): Int = withContext(Dispatchers.IO) {
        ensureInitialized()
        val mod = runnerModule ?: error("Python runtime ishga tushmadi")
        mod.callAttr(
            "pip_uninstall",
            packageName,
            textCb(onStdout),
            textCb(onStderr),
        ).toInt()
    }

    suspend fun pipShow(packageName: String): String? = withContext(Dispatchers.IO) {
        ensureInitialized()
        val mod = runnerModule ?: return@withContext null
        val res = mod.callAttr("pip_show", packageName)
        res?.toString()
    }

    suspend fun listInstalledPackages(): List<PackageInfo> = withContext(Dispatchers.IO) {
        runCatching {
            ensureInitialized()
            val mod = runnerModule ?: return@runCatching emptyList()
            val raw = mod.callAttr("get_installed_packages_json").toString()
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    add(
                        PackageInfo(
                            name = obj.optString("name"),
                            version = obj.optString("version"),
                            summary = obj.optString("summary"),
                            bundled = obj.optBoolean("bundled", false),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    /**
     * Detects whether a Python script is a persistent bot or server (runs 24/7 with notification)
     * as opposed to a simple CLI script or interactive game.
     */
    fun isBackgroundServiceScript(source: String): Boolean {
        val lower = source.lowercase()
        val markers = listOf(
            "telebot",
            "aiogram",
            "python-telegram-bot",
            "telegram.ext",
            "infinity_polling",
            "polling(",
            "start_polling",
            "discord.py",
            "import discord",
            "from flask",
            "app.run(",
            "http.server",
            "httpserver",
            "socketserver",
            "serve_forever",
            "fastapi",
            "uvicorn",
            "aiohttp",
            "websocket",
        )
        return markers.any { lower.contains(it) }
    }
}
