package com.example.core

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.Buffer
import okio.BufferedSink
import okio.ForwardingSink
import okio.buffer
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.Base64
import java.util.zip.CRC32
import java.util.zip.Deflater

data class StagedLibraryItem(
    val id: String,
    val relativePath: String,
    val isDirectory: Boolean,
    val bytes: ByteArray = ByteArray(0),
    val entryCommand: String = "",
    val hasCommandError: Boolean = false,
) {
    val name: String
        get() = relativePath.substringAfterLast('/')

    val isPython: Boolean
        get() = !isDirectory && relativePath.lowercase().endsWith(".py")
}

sealed interface AvailabilityResult {
    data class Available(val normalizedName: String) : AvailabilityResult
    data class Taken(val normalizedName: String, val version: String, val summary: String) : AvailabilityResult
    data class Error(val message: String) : AvailabilityResult
}

data class PublishResult(
    val normalizedName: String,
    val version: String,
    val entryPoints: List<String>,
    val fileCount: Int,
    val wheelBytesSize: Long,
)

class PyPiPublisher(
    private val context: Context,
    private val httpClient: OkHttpClient,
    private val workspaceManager: WorkspaceManager,
) {
    fun getTokenFile(): File {
        workspaceManager.ensureTokenFile()
        return File(File(workspaceManager.rootDir, TOKEN_FOLDER), TOKEN_FILE)
    }

    fun readRawToken(): String {
        val localFile = getTokenFile()
        if (localFile.exists()) {
            val localLines = runCatching { localFile.readLines(Charsets.UTF_8) }.getOrDefault(emptyList())
            val localToken = localLines
                .map { it.trim() }
                .firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
                .orEmpty()
            if (localToken.isNotEmpty()) return localToken
        }
        val assetToken = runCatching {
            context.assets.open("$TOKEN_FOLDER/$TOKEN_FILE").bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines
                    .map { it.trim() }
                    .firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
                    .orEmpty()
            }
        }.getOrDefault("")
        if (assetToken.isNotEmpty()) return assetToken
        return com.example.BuildConfig.PYPI_API_TOKEN.trim().takeUnless { it == "UNSET" }.orEmpty()
    }

    fun hasValidToken(): Boolean {
        val t = readRawToken()
        return t.startsWith("pypi-") && t.length > 20
    }

    fun normalizePackageName(raw: String): String {
        return raw.trim().lowercase().replace(Regex("[-_.]+"), "-")
    }

    fun normalizeModuleName(packageName: String): String {
        val cleaned = packageName.trim().lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')
        return if (cleaned.isEmpty() || cleaned[0].isDigit()) "pyterm_pkg_$cleaned" else cleaned
    }

    fun isValidPackageName(raw: String): Boolean {
        val s = raw.trim()
        return s.isNotEmpty() && Regex("^[A-Za-z0-9]([A-Za-z0-9._-]*[A-Za-z0-9])?$").matches(s)
    }

    suspend fun checkAvailability(rawName: String): AvailabilityResult = withContext(Dispatchers.IO) {
        val clean = rawName.trim()
        if (!isValidPackageName(clean)) {
            return@withContext AvailabilityResult.Error("Paket nomi faqat harf, son, '-', '_' va '.' dan iborat bo‘lishi kerak.")
        }
        val normalized = normalizePackageName(clean)
        val req = Request.Builder()
            .url("https://pypi.org/pypi/$normalized/json")
            .header("User-Agent", "PyTerm-Android-Publisher/1.0")
            .get()
            .build()
        try {
            httpClient.newCall(req).execute().use { resp ->
                when (resp.code) {
                    404 -> AvailabilityResult.Available(normalized)
                    in 200..299 -> {
                        val body = resp.body?.string().orEmpty()
                        val (ver, sum) = runCatching {
                            val json = org.json.JSONObject(body)
                            val info = json.optJSONObject("info")
                            (info?.optString("version") ?: "") to (info?.optString("summary") ?: "")
                        }.getOrDefault("" to "")
                        AvailabilityResult.Taken(normalized, ver, sum)
                    }
                    else -> AvailabilityResult.Error("PyPI javobi: HTTP ${resp.code}")
                }
            }
        } catch (e: Exception) {
            AvailabilityResult.Error("Internet xatosi: ${e.message ?: "ulaşib bo‘lmadi"}")
        }
    }

    fun readBytesFromUri(uri: Uri): Result<Pair<String, ByteArray>> = runCatching {
        val resolver = context.contentResolver
        var displayName = "file_${System.currentTimeMillis()}"
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    val found = c.getString(idx)
                    if (!found.isNullOrBlank()) displayName = found
                }
            }
        }
        val lower = displayName.lowercase()
        val forbiddenExts = setOf(".so", ".dex", ".jar", ".apk", ".exe", ".dll", ".dylib", ".pyd")
        require(forbiddenExts.none { lower.endsWith(it) }) {
            "Xavfsizlik qoidasi: native/bajariluvchi fayllarni ($displayName) yuklab bo‘lmaydi."
        }
        val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error("Faylni o‘qib bo‘lmadi: $displayName")
        require(bytes.size <= 15 * 1024 * 1024) {
            "Fayl hajmi 15 MB dan oshmasligi kerak ($displayName)."
        }
        displayName to bytes
    }

    suspend fun buildAndUploadWheel(
        packageName: String,
        version: String,
        summary: String,
        authorName: String,
        authorEmail: String,
        items: List<StagedLibraryItem>,
        onProgress: (Int) -> Unit,
    ): Result<PublishResult> = withContext(Dispatchers.IO) {
        runCatching {
            val token = readRawToken()
            require(token.isNotBlank()) {
                "PyPI token topilmadi."
            }
            require(token.startsWith("pypi-")) {
                "Token formati noto‘g‘ri."
            }
            val cleanName = normalizePackageName(packageName)
            require(isValidPackageName(cleanName)) { "Paket nomi noto‘g‘ri: $packageName" }
            val cleanVersion = version.trim().ifBlank { "1.0.0" }
            require(Regex("^[0-9]+\\.[0-9]+(\\.[0-9]+)?([a-zA-Z0-9._-]+)?$").matches(cleanVersion)) {
                "Versiya formati noto‘g‘ri (masalan: 1.0.0)"
            }
            val files = items.filter { !it.isDirectory }
            require(files.isNotEmpty()) { "Kamida bitta fayl qo‘shing!" }
            val pyFiles = files.filter { it.isPython }
            pyFiles.forEach { pf ->
                val cmd = pf.entryCommand.trim()
                require(cmd.isNotEmpty()) {
                    "${pf.relativePath} uchun chaqiruvchi nomni kiriting!"
                }
                require(Regex("^[A-Za-z_][A-Za-z0-9._-]*$").matches(cmd)) {
                    "Chaqiruvchi nom noto‘g‘ri ('$cmd'). Faqat harf, son, '_', '-', '.' ishlating va harf bilan boshlang."
                }
            }

            onProgress(3)
            val distName = normalizeModuleName(cleanName)
            val wheelFileName = "$distName-$cleanVersion-py3-none-any.whl"
            val wheelBytes = buildWheelBytes(
                distName = distName,
                displayName = cleanName,
                version = cleanVersion,
                summary = summary.ifBlank { "PyTerm orqali yaratilgan Python kutubxona" },
                authorName = authorName.ifBlank { "PyTerm Developer" },
                authorEmail = authorEmail,
                items = items,
            )
            onProgress(12)

            val sha256Hex = MessageDigest.getInstance("SHA-256").digest(wheelBytes)
                .joinToString("") { "%02x".format(it) }
            val md5Hex = MessageDigest.getInstance("MD5").digest(wheelBytes)
                .joinToString("") { "%02x".format(it) }

            val description = buildString {
                appendLine("# $cleanName")
                appendLine()
                appendLine(summary.ifBlank { "PyTerm orqali Android qurilmadan joylangan Python kutubxona." })
                if (pyFiles.isNotEmpty()) {
                    appendLine()
                    appendLine("## Buyruqlar")
                    pyFiles.forEach { pf ->
                        appendLine("- `${pf.entryCommand.trim()}` -> `${pf.relativePath}`")
                    }
                }
            }

            val filePartBody = wheelBytes.toRequestBody(
                "application/octet-stream".toMediaType(),
            )
            val multipart = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart(":action", "file_upload")
                .addFormDataPart("protocol_version", "1")
                .addFormDataPart("metadata_version", "2.1")
                .addFormDataPart("name", cleanName)
                .addFormDataPart("version", cleanVersion)
                .addFormDataPart("filetype", "bdist_wheel")
                .addFormDataPart("pyversion", "py3")
                .addFormDataPart("summary", summary.ifBlank { "PyTerm Python package" })
                .addFormDataPart("description", description)
                .addFormDataPart("description_content_type", "text/markdown")
                .addFormDataPart("author", authorName.ifBlank { "PyTerm Developer" })
                .apply {
                    if (authorEmail.contains('@')) addFormDataPart("author_email", authorEmail.trim())
                }
                .addFormDataPart("requires_python", ">=3.7")
                .addFormDataPart("md5_digest", md5Hex)
                .addFormDataPart("sha256_digest", sha256Hex)
                .addFormDataPart("content", wheelFileName, filePartBody)
                .build()

            val countingBody = CountingRequestBody(multipart) { bytesWritten, contentLength ->
                if (contentLength > 0L) {
                    val uploadRatio = (bytesWritten.toDouble() / contentLength.toDouble()).coerceIn(0.0, 1.0)
                    val pct = (12 + (uploadRatio * 84)).toInt().coerceIn(12, 96)
                    onProgress(pct)
                }
            }

            val req = Request.Builder()
                .url("https://upload.pypi.org/legacy/")
                .header("Authorization", Credentials.basic("__token__", token))
                .header("User-Agent", "PyTerm-Android-Publisher/1.0")
                .post(countingBody)
                .build()

            httpClient.newCall(req).execute().use { resp ->
                val respBody = resp.body?.string().orEmpty().trim()
                if (!resp.isSuccessful) {
                    val friendly = when (resp.code) {
                        403 -> "PyPI ruxsat bermadi (403). Tokenni tekshiring yoki bu nom boshqa akkauntga tegishli."
                        400 -> "PyPI rad etdi (400): ${respBody.take(240)}"
                        429 -> "Juda ko‘p so‘rov (429). Biroz kuting va qayta urinib ko‘ring."
                        else -> "PyPI yuklash xatosi (HTTP ${resp.code}): ${respBody.take(200)}"
                    }
                    error(friendly)
                }
            }
            onProgress(100)
            PublishResult(
                normalizedName = cleanName,
                version = cleanVersion,
                entryPoints = pyFiles.map { it.entryCommand.trim() }.distinct(),
                fileCount = files.size,
                wheelBytesSize = wheelBytes.size.toLong(),
            )
        }
    }

    private fun buildWheelBytes(
        distName: String,
        displayName: String,
        version: String,
        summary: String,
        authorName: String,
        authorEmail: String,
        items: List<StagedLibraryItem>,
    ): ByteArray {
        val entries = LinkedHashMap<String, ByteArray>()
        val distInfo = "$distName-$version.dist-info"
        val pyFiles = items.filter { it.isPython }

        // Ensure package __init__.py exists (user's own __init__.py overrides default below)
        val initBytes = buildString {
            appendLine("# Generated by PyTerm Publisher")
            appendLine("__version__ = \"$version\"")
        }.toByteArray(Charsets.UTF_8)
        entries["$distName/__init__.py"] = initBytes

        // Ensure __init__.py exists for every staged subfolder
        val dirs = linkedSetOf<String>()
        items.forEach { item ->
            val cleanRel = item.relativePath.trim('/')
            if (item.isDirectory && cleanRel.isNotEmpty()) {
                dirs.add(cleanRel)
            } else if (cleanRel.contains('/')) {
                var parent = cleanRel.substringBeforeLast('/')
                while (parent.isNotEmpty()) {
                    dirs.add(parent)
                    parent = if (parent.contains('/')) parent.substringBeforeLast('/') else ""
                }
            }
        }
        dirs.forEach { d ->
            val subInit = "$distName/$d/__init__.py"
            entries.putIfAbsent(subInit, ByteArray(0))
        }

        // Write all staged files (deduplicated via LinkedHashMap so duplicate ZIP entries never happen)
        val entryFunctions = mutableListOf<Pair<String, String>>()
        items.filter { !it.isDirectory }.forEach { item ->
            val rel = item.relativePath.trim('/')
            if (rel.isEmpty()) return@forEach
            val zipPath = "$distName/$rel"
            entries[zipPath] = item.bytes
            if (item.isPython && item.entryCommand.isNotBlank()) {
                val safeCmd = item.entryCommand.trim()
                entryFunctions.add(safeCmd to rel)
            }
        }

        // Generate _pyterm_cli.py universal entry-point runner using runpy
        if (entryFunctions.isNotEmpty()) {
            val cliCode = buildString {
                appendLine("import os, runpy, sys")
                appendLine()
                appendLine("_PKG_DIR = os.path.dirname(os.path.abspath(__file__))")
                appendLine()
                appendLine("def _run_rel(rel_path):")
                appendLine("    target = os.path.join(_PKG_DIR, rel_path)")
                appendLine("    if _PKG_DIR not in sys.path:")
                appendLine("        sys.path.insert(0, _PKG_DIR)")
                appendLine("    runpy.run_path(target, run_name='__main__')")
                appendLine()
                entryFunctions.forEachIndexed { idx, (_, rel) ->
                    val escaped = rel.replace("\\", "\\\\").replace("'", "\\'")
                    appendLine("def _entry_$idx():")
                    appendLine("    _run_rel('$escaped')")
                    appendLine()
                }
            }
            entries["$distName/_pyterm_cli.py"] = cliCode.toByteArray(Charsets.UTF_8)
        }

        // METADATA
        val safeSummary = summary.replace('\r', ' ').replace('\n', ' ').trim()
        val metadata = buildString {
            appendLine("Metadata-Version: 2.1")
            appendLine("Name: $displayName")
            appendLine("Version: $version")
            appendLine("Summary: $safeSummary")
            appendLine("Author: $authorName")
            if (authorEmail.contains('@')) appendLine("Author-email: ${authorEmail.trim()}")
            appendLine("Requires-Python: >=3.7")
            appendLine("Description-Content-Type: text/markdown")
            appendLine()
            appendLine("# $displayName")
            appendLine()
            appendLine(safeSummary)
            if (pyFiles.isNotEmpty()) {
                appendLine()
                appendLine("## CLI Commands")
                pyFiles.forEach { pf ->
                    appendLine("- `${pf.entryCommand.trim()}` -> `${pf.relativePath}`")
                }
            }
        }
        entries["$distInfo/METADATA"] = metadata.toByteArray(Charsets.UTF_8)

        // WHEEL
        val wheelInfo = """
            Wheel-Version: 1.0
            Generator: pyterm-publisher (1.0.0)
            Root-Is-Purelib: true
            Tag: py3-none-any
        """.trimIndent() + "\n"
        entries["$distInfo/WHEEL"] = wheelInfo.toByteArray(Charsets.UTF_8)

        // entry_points.txt
        if (entryFunctions.isNotEmpty()) {
            val entryPoints = buildString {
                appendLine("[console_scripts]")
                entryFunctions.forEachIndexed { idx, (cmd, _) ->
                    appendLine("$cmd = $distName._pyterm_cli:_entry_$idx")
                }
            }
            entries["$distInfo/entry_points.txt"] = entryPoints.toByteArray(Charsets.UTF_8)
        }

        // top_level.txt
        entries["$distInfo/top_level.txt"] = "$distName\n".toByteArray(Charsets.UTF_8)

        // RECORD (must be last, computed strictly from final deduplicated entries, empty hash/size for itself)
        val recordPath = "$distInfo/RECORD"
        val recordLines = entries.map { (path, bytes) ->
            "$path,sha256=${sha256Base64UrlNoPad(bytes)},${bytes.size}"
        }.toMutableList()
        recordLines.add("$recordPath,,")
        entries[recordPath] = (recordLines.joinToString("\n") + "\n").toByteArray(Charsets.UTF_8)

        return writeStrictZip(entries)
    }

    /**
     * Writes a PKWARE ZIP archive strictly compatible with PyPI (https://docs.pypi.org/archives):
     * - NO data descriptors (general purpose bit 3 is always 0)
     * - Exact CRC-32, compressed size, and uncompressed size written in both LFH and CDH
     * - Raw DEFLATE compression when smaller than raw bytes, STORED otherwise
     * - Fixed DOS timestamp (1980-01-01) and Unix regular file mode 0644
     */
    private fun writeStrictZip(entries: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        val centralDir = ByteArrayOutputStream()

        var entryCount = 0
        for ((path, rawBytes) in entries) {
            val nameBytes = path.toByteArray(Charsets.UTF_8)
            val crc32 = CRC32().apply { update(rawBytes) }.value.toInt()
            val deflated = rawDeflate(rawBytes)
            val useDeflate = rawBytes.isNotEmpty() && deflated.size < rawBytes.size
            val method = if (useDeflate) 8 else 0
            val payload = if (useDeflate) deflated else rawBytes

            val localOffset = out.size()

            // Local File Header (30 bytes)
            out.write(
                ByteBuffer.allocate(30).order(ByteOrder.LITTLE_ENDIAN).apply {
                    putInt(0x04034B50)      // Local file header signature
                    putShort(20)            // Version needed to extract (2.0)
                    putShort(0x0800)        // GPBF: UTF-8 flag only (bit 3 data descriptor = 0)
                    putShort(method.toShort())
                    putShort(0x0000)        // DOS mod time (00:00:00)
                    putShort(0x0021)        // DOS mod date (1980-01-01)
                    putInt(crc32)
                    putInt(payload.size)
                    putInt(rawBytes.size)
                    putShort(nameBytes.size.toShort())
                    putShort(0)             // Extra field length
                }.array(),
            )
            out.write(nameBytes)
            out.write(payload)

            // Central Directory Header (46 bytes)
            centralDir.write(
                ByteBuffer.allocate(46).order(ByteOrder.LITTLE_ENDIAN).apply {
                    putInt(0x02014B50)      // Central directory signature
                    putShort(0x0314)        // Version made by: Unix (3), spec 2.0 (20)
                    putShort(20)            // Version needed to extract (2.0)
                    putShort(0x0800)        // GPBF: UTF-8 flag only (bit 3 data descriptor = 0)
                    putShort(method.toShort())
                    putShort(0x0000)        // DOS mod time
                    putShort(0x0021)        // DOS mod date
                    putInt(crc32)
                    putInt(payload.size)
                    putInt(rawBytes.size)
                    putShort(nameBytes.size.toShort())
                    putShort(0)             // Extra field length
                    putShort(0)             // File comment length
                    putShort(0)             // Disk number start
                    putShort(0)             // Internal file attributes
                    putInt(0x81A40000.toInt()) // External file attributes: Unix -rw-r--r-- (0100644)
                    putInt(localOffset)     // Relative offset of local header
                }.array(),
            )
            centralDir.write(nameBytes)
            entryCount++
        }

        val cdBytes = centralDir.toByteArray()
        val cdOffset = out.size()
        out.write(cdBytes)

        // End of Central Directory Record (22 bytes)
        out.write(
            ByteBuffer.allocate(22).order(ByteOrder.LITTLE_ENDIAN).apply {
                putInt(0x06054B50)          // EOCD signature
                putShort(0)                 // Disk number
                putShort(0)                 // Disk where CD starts
                putShort(entryCount.toShort())
                putShort(entryCount.toShort())
                putInt(cdBytes.size)
                putInt(cdOffset)
                putShort(0)                 // ZIP file comment length
            }.array(),
        )
        return out.toByteArray()
    }

    private fun rawDeflate(input: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.DEFAULT_COMPRESSION, true)
        return try {
            deflater.setInput(input)
            deflater.finish()
            val out = ByteArrayOutputStream(input.size)
            val buf = ByteArray(4096)
            while (!deflater.finished()) {
                val count = deflater.deflate(buf)
                if (count > 0) out.write(buf, 0, count)
                else if (deflater.needsInput()) break
            }
            out.toByteArray()
        } finally {
            deflater.end()
        }
    }

    private fun sha256Base64UrlNoPad(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }

    private fun ByteArray.toRequestBody(mediaType: MediaType): RequestBody {
        val data = this
        return object : RequestBody() {
            override fun contentType(): MediaType = mediaType
            override fun contentLength(): Long = data.size.toLong()
            override fun writeTo(sink: BufferedSink) {
                sink.write(data)
            }
        }
    }

    private class CountingRequestBody(
        private val delegate: RequestBody,
        private val onProgress: (bytesWritten: Long, contentLength: Long) -> Unit,
    ) : RequestBody() {
        override fun contentType(): MediaType? = delegate.contentType()
        override fun contentLength(): Long = runCatching { delegate.contentLength() }.getOrDefault(-1L)

        override fun writeTo(sink: BufferedSink) {
            val total = contentLength()
            var written = 0L
            val countingSink = object : ForwardingSink(sink) {
                override fun write(source: Buffer, byteCount: Long) {
                    super.write(source, byteCount)
                    written += byteCount
                    onProgress(written, total)
                }
            }
            val buffered = countingSink.buffer()
            delegate.writeTo(buffered)
            buffered.flush()
        }
    }

    companion object {
        const val TOKEN_FOLDER = "token"
        const val TOKEN_FILE = "token"
    }
}
