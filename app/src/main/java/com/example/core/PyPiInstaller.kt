package com.example.core

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream

data class PyPiPackageMeta(
    val name: String,
    val version: String,
    val summary: String,
    val wheelUrl: String?,
    val wheelFilename: String?,
    val wheelSizeBytes: Long,
    val sdistUrl: String?,
    val sdistFilename: String?,
    val sdistSizeBytes: Long,
    val requiresDist: List<String>,
    val isPurePythonInstallable: Boolean,
)

data class ConsoleScriptEntry(
    val command: String,
    val module: String,
    val callable: String,
    val packageName: String,
)

class PyPiInstaller(
    private val context: Context,
    private val httpClient: OkHttpClient,
    private val workspaceManager: WorkspaceManager,
    private val pythonEngine: PythonEngine,
) {
    private val packagesDir: File get() = workspaceManager.packagesDir

    suspend fun fetchMetadata(rawName: String, pinnedVersion: String? = null): Result<PyPiPackageMeta> =
        withContext(Dispatchers.IO) {
            runCatching {
                val normalized = normalizeName(rawName)
                val url = if (!pinnedVersion.isNullOrBlank()) {
                    "https://pypi.org/pypi/$normalized/$pinnedVersion/json"
                } else {
                    "https://pypi.org/pypi/$normalized/json"
                }
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", "PyTerm-Android/1.0 (OkHttp)")
                    .header("Accept", "application/json")
                    .build()

                val bodyStr = httpClient.newCall(req).execute().use { resp ->
                    if (resp.code == 404) {
                        throw IllegalArgumentException("PyPI da '$rawName' nomli paket topilmadi (404)")
                    }
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("PyPI server xatosi: HTTP ${resp.code}")
                    }
                    resp.body?.string().orEmpty()
                }

                val root = JSONObject(bodyStr)
                val info = root.getJSONObject("info")
                val name = info.optString("name", rawName)
                val version = info.optString("version", "")
                val summary = info.optString("summary", "")

                val reqs = mutableListOf<String>()
                val reqArr = info.optJSONArray("requires_dist")
                if (reqArr != null) {
                    for (i in 0 until reqArr.length()) {
                        val item = reqArr.optString(i)
                        if (item.isNotBlank()) reqs.add(item)
                    }
                }

                var wheelUrl: String? = null
                var wheelName: String? = null
                var wheelSize = 0L
                var sdistUrl: String? = null
                var sdistName: String? = null
                var sdistSize = 0L

                val urlsArr = root.optJSONArray("urls")
                if (urlsArr != null) {
                    // Priority 1: py3-none-any.whl or py2.py3-none-any.whl
                    for (i in 0 until urlsArr.length()) {
                        val u = urlsArr.getJSONObject(i)
                        val pt = u.optString("packagetype")
                        val fn = u.optString("filename")
                        if (pt == "bdist_wheel" && (fn.endsWith("-py3-none-any.whl") || fn.endsWith("-py2.py3-none-any.whl"))) {
                            wheelUrl = u.optString("url")
                            wheelName = fn
                            wheelSize = u.optLong("size", 0L)
                            break
                        }
                    }
                    // Priority 2: any pure-python *-none-any.whl
                    if (wheelUrl == null) {
                        for (i in 0 until urlsArr.length()) {
                            val u = urlsArr.getJSONObject(i)
                            val pt = u.optString("packagetype")
                            val fn = u.optString("filename")
                            if (pt == "bdist_wheel" && fn.endsWith("-none-any.whl")) {
                                wheelUrl = u.optString("url")
                                wheelName = fn
                                wheelSize = u.optLong("size", 0L)
                                break
                            }
                        }
                    }
                    // Fallback: source archive (.tar.gz) for pure-Python packages without wheels
                    for (i in 0 until urlsArr.length()) {
                        val u = urlsArr.getJSONObject(i)
                        val pt = u.optString("packagetype")
                        val fn = u.optString("filename")
                        if (pt == "sdist" && fn.endsWith(".tar.gz")) {
                            sdistUrl = u.optString("url")
                            sdistName = fn
                            sdistSize = u.optLong("size", 0L)
                            break
                        }
                    }
                }

                PyPiPackageMeta(
                    name = name,
                    version = version,
                    summary = summary,
                    wheelUrl = wheelUrl,
                    wheelFilename = wheelName,
                    wheelSizeBytes = wheelSize,
                    sdistUrl = sdistUrl,
                    sdistFilename = sdistName,
                    sdistSizeBytes = sdistSize,
                    requiresDist = reqs,
                    isPurePythonInstallable = wheelUrl != null || sdistUrl != null,
                )
            }
        }

    suspend fun installPackage(
        packageSpec: String,
        upgrade: Boolean = false,
        onStdout: (String) -> Unit,
        onStderr: (String) -> Unit,
    ): Int = withContext(Dispatchers.IO) {
        packagesDir.mkdirs()
        val visited = mutableSetOf<String>()
        val installedNow = mutableListOf<String>()
        val existingMap = buildInstalledMap()

        var failed = false
        try {
            installRecursive(
                spec = packageSpec.trim(),
                upgrade = upgrade,
                depth = 0,
                visited = visited,
                existingMap = existingMap,
                installedNow = installedNow,
                onStdout = onStdout,
                onStderr = onStderr,
            )
        } catch (e: Exception) {
            failed = true
            onStderr("Xatolik: ${e.message ?: "Noma'lum xato"}\n")
        }

        // Refresh Python sys.path and importlib caches so imports work immediately!
        pythonEngine.reloadPackagesPath()

        if (failed && installedNow.isEmpty()) {
            1
        } else {
            if (installedNow.isNotEmpty()) {
                onStdout("\nMuvaffaqiyatli o‘rnatildi: ${installedNow.joinToString(", ")}\n")
                onStdout("Saqlangan joyi: ${packagesDir.name}/\n")
            }
            0
        }
    }

    private suspend fun installRecursive(
        spec: String,
        upgrade: Boolean,
        depth: Int,
        visited: MutableSet<String>,
        existingMap: MutableMap<String, String>,
        installedNow: MutableList<String>,
        onStdout: (String) -> Unit,
        onStderr: (String) -> Unit,
    ) {
        if (depth > 8) return
        val (rawName, pinnedVersion) = parseRequirementSpec(spec) ?: return
        val norm = normalizeName(rawName)
        if (!visited.add(norm)) return

        val existingVer = existingMap[norm]
        if (existingVer != null && !upgrade && pinnedVersion == null) {
            onStdout("Allaqachon o‘rnatilgan: $rawName ($existingVer)\n")
            return
        }

        onStdout("PyPI dan qidirilmoqda: $spec ...\n")
        val meta = fetchMetadata(rawName, pinnedVersion).getOrElse { err ->
            if (depth == 0) {
                throw err
            } else {
                onStderr("Ogohlantirish: bog‘liqlik '$rawName' yuklanmadi (${err.message})\n")
                return
            }
        }

        if (existingMap[normalizeName(meta.name)] == meta.version && !upgrade) {
            onStdout("Allaqachon eng so‘nggi versiya: ${meta.name}==${meta.version}\n")
            return
        }

        if (meta.wheelUrl != null && meta.wheelFilename != null) {
            val sizeLabel = TerminalEngine.humanSize(meta.wheelSizeBytes)
            onStdout("Yuklanmoqda: ${meta.wheelFilename} ($sizeLabel)\n")
            val bytes = downloadBytes(meta.wheelUrl)
            onStdout("O‘rnatilmoqda: ${meta.name}-${meta.version} -> ilova fayllariga...\n")
            extractWheel(bytes, packagesDir)
            existingMap[normalizeName(meta.name)] = meta.version
            installedNow.add("${meta.name}-${meta.version}")
        } else if (meta.sdistUrl != null && meta.sdistFilename != null) {
            val sizeLabel = TerminalEngine.humanSize(meta.sdistSizeBytes)
            onStdout("Manba arxivi yuklanmoqda: ${meta.sdistFilename} ($sizeLabel)\n")
            val bytes = downloadBytes(meta.sdistUrl)
            val result = extractPurePythonFromSdist(bytes, packagesDir, meta.name, meta.version)
            if (result.extractedFiles == 0) {
                if (result.hasNativeCode) {
                    onStderr(
                        "Eslatma: '${meta.name}' C/Rust native kod talab qiladi. " +
                            "Android xavfsizlik qoidalari sababli runtime da native (.so) fayllar yuklanmaydi.\n",
                    )
                } else {
                    onStderr("Eslatma: '${meta.name}' arxivi bo‘sh yoki mos fayllar topilmadi.\n")
                }
                if (depth == 0) {
                    throw IllegalStateException("'${meta.name}' pure-Python formatda emas")
                }
                return
            }
            existingMap[normalizeName(meta.name)] = meta.version
            installedNow.add("${meta.name}-${meta.version}")
            onStdout("Yuklangan fayllar: ${result.extractedFiles} ta (barcha papka va resurslar bilan)\n")
            if (result.hasNativeCode) {
                onStderr("Eslatma: '${meta.name}' ning ayrim C/native fayllari o‘tkazib yuborildi.\n")
            }
        } else {
            val msg = "Eslatma: '${meta.name}' uchun pure-Python wheel (.whl) topilmadi " +
                "(faqat kompyuter/native binary mavjud)."
            onStderr("$msg\n")
            if (depth == 0) {
                throw IllegalStateException(msg)
            }
            return
        }

        // Recursively install required pure-Python dependencies
        for (reqLine in meta.requiresDist) {
            if (!shouldInstallRequirement(reqLine)) continue
            val (depName, _) = parseRequirementSpec(reqLine) ?: continue
            installRecursive(
                spec = depName,
                upgrade = false,
                depth = depth + 1,
                visited = visited,
                existingMap = existingMap,
                installedNow = installedNow,
                onStdout = onStdout,
                onStderr = onStderr,
            )
        }
    }

    suspend fun installRequirementsFile(
        file: File,
        onStdout: (String) -> Unit,
        onStderr: (String) -> Unit,
    ): Int = withContext(Dispatchers.IO) {
        if (!file.exists() || !file.isFile) {
            onStderr("Fayl topilmadi: ${file.name}\n")
            return@withContext 1
        }
        val lines = file.readLines()
            .map { it.substringBefore("#").trim() }
            .filter { it.isNotEmpty() && !it.startsWith("-") }
        if (lines.isEmpty()) {
            onStdout("requirements.txt bo‘sh.\n")
            return@withContext 0
        }
        var rc = 0
        for (line in lines) {
            val r = installPackage(line, upgrade = false, onStdout = onStdout, onStderr = onStderr)
            if (r != 0) rc = r
        }
        rc
    }

    fun getUserPackagesSizeBytes(): Long {
        if (!packagesDir.exists()) return 0L
        return runCatching {
            packagesDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        }.getOrDefault(0L)
    }

    private fun downloadBytes(url: String): ByteArray {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "PyTerm-Android/1.0 (OkHttp)")
            .build()
        return httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("Yuklab olish xatosi: HTTP ${resp.code}")
            }
            resp.body?.bytes() ?: ByteArray(0)
        }
    }

    private fun isBlockedBinaryExt(path: String): Boolean {
        val lower = path.lowercase(Locale.US)
        return lower.endsWith(".so") || lower.endsWith(".pyd") || lower.endsWith(".dll") ||
            lower.endsWith(".dylib") || lower.endsWith(".dex") || lower.endsWith(".jar") ||
            lower.endsWith(".apk") || lower.endsWith(".exe")
    }

    private fun extractWheel(bytes: ByteArray, destDir: File) {
        val rootCanonical = destDir.canonicalPath + File.separator
        ZipInputStream(BufferedInputStream(bytes.inputStream())).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val entryName = entry.name
                if (!isBlockedBinaryExt(entryName)) {
                    val outFile = File(destDir, entryName)
                    val outCanonical = outFile.canonicalPath
                    if (outCanonical.startsWith(rootCanonical)) {
                        if (entry.isDirectory) {
                            outFile.mkdirs()
                        } else {
                            outFile.parentFile?.mkdirs()
                            FileOutputStream(outFile).use { fos ->
                                zis.copyTo(fos)
                            }
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
    }

    private data class SdistExtractResult(
        val extractedFiles: Int,
        val hasNativeCode: Boolean,
    )

    private fun extractPurePythonFromSdist(
        gzipBytes: ByteArray,
        destDir: File,
        pkgName: String,
        version: String,
    ): SdistExtractResult {
        val rootCanonical = destDir.canonicalPath + File.separator
        val recordedPaths = mutableListOf<String>()
        var extracted = 0
        var hasNative = false
        var pendingLongName: String? = null

        // Pure-JVM POSIX/USTAR/GNU-LongLink tar reader over GZIPInputStream
        GZIPInputStream(BufferedInputStream(gzipBytes.inputStream())).use { gis ->
            val header = ByteArray(512)
            while (true) {
                val read = readFully(gis, header)
                if (read < 512 || header.all { it == 0.toByte() }) break

                val nameField = extractTarString(header, 0, 100)
                val prefixField = extractTarString(header, 345, 155)
                val sizeStr = extractTarString(header, 124, 12).trim()
                val size = if (sizeStr.isEmpty()) 0L else runCatching { sizeStr.toLong(8) }.getOrDefault(0L)
                val typeFlag = header[156].toInt().toChar()

                val data = if (size > 0) {
                    val buf = ByteArray(size.toInt())
                    readFully(gis, buf)
                    val pad = (512 - (size % 512)) % 512
                    if (pad > 0) skipFully(gis, pad)
                    buf
                } else {
                    ByteArray(0)
                }

                // GNU tar long filename entry
                if (typeFlag == 'L') {
                    pendingLongName = String(data, Charsets.UTF_8).trimEnd('\u0000', '\n', '\r')
                    continue
                }
                // Skip PAX extended headers
                if (typeFlag == 'x' || typeFlag == 'g') {
                    continue
                }

                val rawName = pendingLongName ?: if (prefixField.isNotEmpty()) "$prefixField/$nameField" else nameField
                pendingLongName = null

                if (rawName.isEmpty()) continue
                val stripped = rawName.substringAfter('/', missingDelimiterValue = "").trimStart('/')
                if (stripped.isEmpty()) continue

                // Skip noisy CI/vcs/cache folders while preserving ALL package folders, data, configs, templates, and assets
                val normalizedRel = when {
                    stripped.startsWith("src/") -> stripped.removePrefix("src/")
                    else -> stripped
                }
                if (normalizedRel.isEmpty()) continue
                val top = normalizedRel.substringBefore('/')
                if (top in setOf(".github", ".git", "__pycache__", ".pytest_cache")) {
                    continue
                }
                if (normalizedRel.contains("/__pycache__/")) continue

                val lower = normalizedRel.lowercase(Locale.US)
                if (isBlockedBinaryExt(lower) || lower.endsWith(".c") || lower.endsWith(".cpp") ||
                    lower.endsWith(".rs") || lower.endsWith(".pyx")
                ) {
                    hasNative = true
                    continue
                }

                // Directory entry
                if (typeFlag == '5' || normalizedRel.endsWith("/")) {
                    val dir = File(destDir, normalizedRel)
                    if (dir.canonicalPath.startsWith(rootCanonical)) {
                        dir.mkdirs()
                    }
                    continue
                }

                // Ignore root-level build boilerplate files that shouldn't pollute site-packages root
                val isRootFile = !normalizedRel.contains('/')
                if (isRootFile && lower in setOf("setup.py", "setup.cfg", "pyproject.toml", "manifest.in", "pkg-info", ".gitignore")) {
                    continue
                }

                val outFile = File(destDir, normalizedRel)
                if (outFile.canonicalPath.startsWith(rootCanonical)) {
                    outFile.parentFile?.mkdirs()
                    outFile.writeBytes(data)
                    recordedPaths.add(normalizedRel)
                    extracted++
                }
            }
        }

        if (extracted > 0) {
            // Write .dist-info/METADATA and .dist-info/RECORD so pip list / uninstall / file browser see ALL files
            val safeName = pkgName.replace('-', '_')
            val distInfo = File(destDir, "$safeName-$version.dist-info").apply { mkdirs() }
            File(distInfo, "METADATA").writeText(
                "Metadata-Version: 2.1\nName: $pkgName\nVersion: $version\nSummary: PyPI package (barcha fayl va papkalar bilan)\n",
            )
            File(distInfo, "RECORD").writeText(
                recordedPaths.joinToString("\n") { "$it,," } + "\n",
            )
        }

        return SdistExtractResult(extracted, hasNative)
    }

    private fun readFully(stream: java.io.InputStream, buf: ByteArray): Int {
        var total = 0
        while (total < buf.size) {
            val n = stream.read(buf, total, buf.size - total)
            if (n <= 0) break
            total += n
        }
        return total
    }

    private fun skipFully(stream: java.io.InputStream, bytesToSkip: Long) {
        var remaining = bytesToSkip
        val sink = ByteArray(512)
        while (remaining > 0) {
            val chunk = minOf(remaining, sink.size.toLong()).toInt()
            val n = stream.read(sink, 0, chunk)
            if (n <= 0) break
            remaining -= n
        }
    }

    private fun extractTarString(buf: ByteArray, offset: Int, length: Int): String {
        var end = offset
        while (end < offset + length && buf[end] != 0.toByte()) end++
        return String(buf, offset, end - offset, Charsets.UTF_8)
    }

    private fun buildInstalledMap(): MutableMap<String, String> {
        val map = mutableMapOf<String, String>()
        // User-installed packages in filesDir/python_packages
        packagesDir.listFiles()?.forEach { f ->
            if (f.isDirectory && f.name.endsWith(".dist-info")) {
                val meta = File(f, "METADATA")
                var name = f.name.substringBefore('-')
                var version = "0.0.0"
                if (meta.isFile) {
                    meta.useLines { lines ->
                        for (line in lines) {
                            if (line.startsWith("Name:")) name = line.substringAfter(':').trim()
                            else if (line.startsWith("Version:")) version = line.substringAfter(':').trim()
                            else if (line.isBlank()) break
                        }
                    }
                }
                map[normalizeName(name)] = version
            }
        }
        // Known bundled packages inside APK (don't re-download unnecessarily unless -U)
        runCatching {
            val bundledNames = listOf(
                "requests", "pytelegrambotapi", "flask", "beautifulsoup4", "colorama",
                "urllib3", "certifi", "charset-normalizer", "idna", "werkzeug",
                "jinja2", "click", "itsdangerous", "markupsafe", "blinker", "soupsieve",
            )
            bundledNames.forEach { n ->
                if (n !in map) map[n] = "bundled"
            }
        }
        return map
    }

    private fun shouldInstallRequirement(reqLine: String): Boolean {
        val markerPart = reqLine.substringAfter(';', missingDelimiterValue = "").trim().lowercase(Locale.US)
        if (markerPart.isEmpty()) return true
        if ("extra ==" in markerPart || "extra==" in markerPart) return false
        if ("sys_platform" in markerPart && "linux" !in markerPart && "android" !in markerPart) return false
        if ("os_name" in markerPart && "posix" !in markerPart) return false
        if ("platform_system" in markerPart && "linux" !in markerPart) return false
        if ("python_version <" in markerPart || "python_version<" in markerPart) {
            if ("\"3.10\"" in markerPart || "'3.10'" in markerPart || "\"3.9\"" in markerPart || "'3.9'" in markerPart || "\"3.8\"" in markerPart || "'3.8'" in markerPart) {
                return false
            }
        }
        return true
    }

    private fun parseRequirementSpec(spec: String): Pair<String, String?>? {
        val beforeMarker = spec.substringBefore(';').trim()
        val beforeExtras = beforeMarker.replace(Regex("\\[.*?]"), "").trim()
        if (beforeExtras.isEmpty()) return null
        val pinned = if ("==" in beforeExtras) {
            val parts = beforeExtras.split("==", limit = 2)
            parts[0].trim() to parts[1].trim()
        } else {
            val name = beforeExtras.split(Regex("[<>=!~\\s]"), limit = 2)[0].trim()
            name to null
        }
        if (pinned.first.isEmpty()) return null
        return pinned
    }

    fun listConsoleScripts(): List<ConsoleScriptEntry> {
        val entries = mutableListOf<ConsoleScriptEntry>()
        val seenCmds = mutableSetOf<String>()
        if (!packagesDir.exists()) return entries

        packagesDir.listFiles()?.forEach { dist ->
            if (dist.isDirectory && dist.name.endsWith(".dist-info")) {
                val pkgName = dist.name.substringBefore('-')
                val epFile = File(dist, "entry_points.txt")
                if (epFile.isFile) {
                    var inConsoleScripts = false
                    epFile.useLines { lines ->
                        for (rawLine in lines) {
                            val line = rawLine.trim()
                            if (line.isEmpty() || line.startsWith("#")) continue
                            if (line.startsWith("[") && line.endsWith("]")) {
                                inConsoleScripts = line.equals("[console_scripts]", ignoreCase = true) ||
                                    line.equals("[gui_scripts]", ignoreCase = true)
                                continue
                            }
                            if (inConsoleScripts && "=" in line) {
                                val cmd = line.substringBefore("=").trim()
                                val rhs = line.substringAfter("=").trim().substringBefore("[").trim()
                                val module = rhs.substringBefore(":").trim()
                                val callable = if (":" in rhs) rhs.substringAfter(":").trim() else ""
                                if (cmd.isNotEmpty() && module.isNotEmpty() && seenCmds.add(cmd.lowercase(Locale.US))) {
                                    entries.add(ConsoleScriptEntry(cmd, module, callable, pkgName))
                                }
                            }
                        }
                    }
                }
            }
        }

        // Also register top-level packages with __main__.py so typing `<pkg>` runs them cleanly
        packagesDir.listFiles()?.forEach { item ->
            if (item.isDirectory && !item.name.endsWith(".dist-info") && !item.name.endsWith(".data") && !item.name.startsWith("__")) {
                if (File(item, "__main__.py").isFile && seenCmds.add(item.name.lowercase(Locale.US))) {
                    entries.add(ConsoleScriptEntry(item.name, item.name, "", item.name))
                }
            }
        }

        return entries.sortedBy { it.command.lowercase(Locale.US) }
    }

    fun findConsoleScript(command: String): ConsoleScriptEntry? {
        val target = command.trim().lowercase(Locale.US)
        val exact = listConsoleScripts().firstOrNull { it.command.lowercase(Locale.US) == target }
        if (exact != null) return exact

        // Fallback: direct module file `<command>.py` in packagesDir
        val directPy = File(packagesDir, "$command.py")
        if (directPy.isFile) {
            return ConsoleScriptEntry(command, command, "", command)
        }
        val normalizedPkg = command.replace("-", "_")
        val normDir = File(packagesDir, normalizedPkg)
        if (normDir.isDirectory && File(normDir, "__main__.py").isFile) {
            return ConsoleScriptEntry(command, normalizedPkg, "", command)
        }
        return null
    }

    fun listPackageSourceFiles(packageName: String): List<File> {
        val results = mutableListOf<File>()
        val seen = mutableSetOf<String>()
        val targetNorm = normalizeName(packageName)

        // 1. Check ALL files recorded in matching .dist-info/RECORD (not just .py!)
        packagesDir.listFiles()?.forEach { dist ->
            if (dist.isDirectory && dist.name.endsWith(".dist-info")) {
                val baseName = dist.name.substringBefore('-')
                val meta = File(dist, "METADATA")
                var actualName = baseName
                if (meta.isFile) {
                    runCatching {
                        meta.useLines { lines ->
                            val found = lines.firstOrNull { it.startsWith("Name:") }
                            if (found != null) actualName = found.substringAfter(':').trim()
                        }
                    }
                }
                if (normalizeName(baseName) == targetNorm || normalizeName(actualName) == targetNorm) {
                    val record = File(dist, "RECORD")
                    if (record.isFile) {
                        record.useLines { lines ->
                            for (line in lines) {
                                val rel = line.substringBefore(',').trim()
                                if (rel.isEmpty() || rel.contains("__pycache__") || rel.endsWith(".pyc") || rel.endsWith(".pyo")) {
                                    continue
                                }
                                val f = File(packagesDir, rel)
                                if (f.isFile && seen.add(f.absolutePath)) results.add(f)
                            }
                        }
                    }
                    // Include dist-info metadata files too (entry_points.txt, METADATA, etc.)
                    dist.listFiles()?.forEach { mf ->
                        if (mf.isFile && seen.add(mf.absolutePath)) results.add(mf)
                    }
                }
            }
        }

        // 2. Also include matching folder tree (all files & subfolders!) and single-file module inside packagesDir
        val folderCandidates = listOf(
            packageName,
            packageName.lowercase(Locale.US),
            packageName.replace("-", "_"),
            packageName.lowercase(Locale.US).replace("-", "_"),
        ).distinct()
        for (cand in folderCandidates) {
            val dir = File(packagesDir, cand)
            if (dir.isDirectory) {
                dir.walkTopDown()
                    .filter {
                        it.isFile &&
                            !it.path.contains("__pycache__") &&
                            !it.extension.equals("pyc", ignoreCase = true) &&
                            !it.extension.equals("pyo", ignoreCase = true)
                    }
                    .take(400)
                    .forEach { f -> if (seen.add(f.absolutePath)) results.add(f) }
            }
            val single = File(packagesDir, "$cand.py")
            if (single.isFile && seen.add(single.absolutePath)) {
                results.add(single)
            }
        }

        return results.sortedBy { it.absolutePath.lowercase(Locale.US) }
    }

    /**
     * Builds a folder-aware view for a specific relative subdirectory path from the package's full file list.
     */
    fun buildPackageEntriesForPath(
        allFiles: List<File>,
        packageName: String,
        currentSubPath: String,
    ): List<PackageFileEntry> {
        if (allFiles.isEmpty()) return emptyList()

        // Find common root base (usually packagesDir)
        val pkgBase = packagesDir.canonicalPath + File.separator
        val allInPackagesDir = allFiles.all { it.canonicalPath.startsWith(pkgBase) }
        val basePrefix = if (allInPackagesDir) {
            pkgBase
        } else {
            findCommonParentPath(allFiles)
        }

        val normCurrent = currentSubPath.trim('/').replace('\\', '/')
        val folders = linkedMapOf<String, MutableSet<String>>()
        val directFiles = mutableListOf<PackageFileEntry>()

        for (file in allFiles) {
            val full = file.canonicalPath
            val rel = if (full.startsWith(basePrefix)) full.removePrefix(basePrefix) else file.name
            val cleanRel = rel.replace('\\', '/').trim('/')
            if (normCurrent.isNotEmpty() && !cleanRel.startsWith("$normCurrent/")) continue

            val tail = if (normCurrent.isEmpty()) cleanRel else cleanRel.removePrefix("$normCurrent/")
            if (tail.isEmpty()) continue

            if ('/' in tail) {
                val folderName = tail.substringBefore('/')
                val folderRel = if (normCurrent.isEmpty()) folderName else "$normCurrent/$folderName"
                folders.getOrPut(folderRel) { mutableSetOf() }.add(cleanRel)
            } else {
                directFiles.add(
                    PackageFileEntry(
                        file = file,
                        relativePath = cleanRel,
                        name = file.name,
                        isDirectory = false,
                        sizeBytes = file.length(),
                        extension = file.extension.lowercase(Locale.US),
                    ),
                )
            }
        }

        val folderEntries = folders.entries.map { (folderRel, descendants) ->
            val fName = folderRel.substringAfterLast('/')
            PackageFileEntry(
                file = File(basePrefix + folderRel),
                relativePath = folderRel,
                name = fName,
                isDirectory = true,
                sizeBytes = 0L,
                extension = "",
                childCount = descendants.size,
            )
        }.sortedBy { it.name.lowercase(Locale.US) }

        return folderEntries + directFiles.sortedBy { it.name.lowercase(Locale.US) }
    }

    private fun findCommonParentPath(files: List<File>): String {
        val paths = files.map { it.parentFile?.canonicalPath.orEmpty() }
        if (paths.isEmpty()) return ""
        var prefix = paths.first()
        for (p in paths.drop(1)) {
            while (!p.startsWith(prefix) && prefix.isNotEmpty()) {
                prefix = prefix.substringBeforeLast('/', "")
            }
        }
        return if (prefix.isEmpty()) "" else "$prefix/"
    }

    suspend fun exportPackageFilesToWorkspace(
        packageName: String,
        files: List<File>,
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            require(files.isNotEmpty()) { "Nusxalash uchun fayllar topilmadi" }
            val safeFolder = packageName.trim().replace(Regex("[^A-Za-z0-9._-]"), "_")
            val destRoot = File(workspaceManager.rootDir, "packages/$safeFolder").apply { mkdirs() }
            val pkgBase = packagesDir.canonicalPath + File.separator
            val allInPackagesDir = files.all { it.canonicalPath.startsWith(pkgBase) }
            val basePrefix = if (allInPackagesDir) pkgBase else findCommonParentPath(files)

            files.forEach { src ->
                if (!src.isFile) return@forEach
                val rel = if (src.canonicalPath.startsWith(basePrefix)) {
                    src.canonicalPath.removePrefix(basePrefix)
                } else {
                    src.name
                }
                val dst = File(destRoot, rel)
                if (dst.canonicalPath.startsWith(destRoot.canonicalPath + File.separator)) {
                    dst.parentFile?.mkdirs()
                    src.copyTo(dst, overwrite = true)
                }
            }
            destRoot
        }
    }

    companion object {
        fun normalizeName(name: String): String =
            name.trim().lowercase(Locale.US).replace(Regex("[-_.]+"), "-")
    }
}
