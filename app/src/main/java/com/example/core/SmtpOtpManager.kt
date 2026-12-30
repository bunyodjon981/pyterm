package com.example.core

import android.content.Context
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

data class SmtpConfig(
    val host: String = "smtp.gmail.com",
    val port: Int = 465,
    val senderEmail: String = "",
    val senderPassword: String = "",
    val senderName: String = "PyTerm Cloud",
) {
    val isConfigured: Boolean
        get() = host.isNotBlank() &&
            port in 1..65535 &&
            senderEmail.contains('@') &&
            senderPassword.replace(" ", "").isNotBlank()
}

data class LocalEmailSession(
    val email: String,
    val verifiedAtMs: Long,
)

sealed interface EmailVerifyResult {
    data class CloudAuthenticated(val user: FirebaseUser) : EmailVerifyResult
    data class LocalVerified(val session: LocalEmailSession) : EmailVerifyResult
}

private class SmtpAuthException(message: String) : Exception(message)

/**
 * Supports two real OTP modes:
 * 1) Cloud Custom Token mode (when BuildConfig.OTP_BACKEND_URL is set): the backend sends the
 *    real 6-digit SMTP code, verifies it, and returns a Firebase Admin Custom Token so the app
 *    calls Firebase.auth.signInWithCustomToken(token) — saving the user, email, Premium, and stats
 *    directly to Firebase Firestore identically to Google Sign-In.
 * 2) Direct TLS SMTP fallback (when OTP_BACKEND_URL is UNSET): sends real 6-digit codes via
 *    465 SSL / 587 STARTTLS using workspace/smtp/smtp, assets/smtp/smtp, or BuildConfig.SMTP_*.
 */
class SmtpOtpManager(
    context: Context,
    private val workspaceManager: WorkspaceManager,
    private val httpClient: OkHttpClient,
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val rng = SecureRandom()

    private var pendingEmail: String = ""
    private var pendingHashHex: String = ""
    private var pendingExpiresAtMs: Long = 0L
    private var lastSentAtMs: Long = 0L
    private var failedAttempts: Int = 0

    fun getOtpBackendUrl(): String {
        val raw = com.example.BuildConfig.OTP_BACKEND_URL.trim()
        if (raw.isBlank() || raw == "UNSET") return ""
        return raw.trimEnd('/')
    }

    val isBackendConfigured: Boolean
        get() {
            val url = getOtpBackendUrl()
            return url.startsWith("https://") || url.startsWith("http://")
        }

    fun getSmtpFile(): File = workspaceManager.ensureSmtpFiles()

    fun loadConfig(): SmtpConfig {
        val localFile = getSmtpFile()
        if (localFile.exists()) {
            val localLines = runCatching { localFile.readLines(Charsets.UTF_8) }.getOrDefault(emptyList())
            val localCfg = parseConfigLines(localLines)
            if (localCfg.isConfigured) return localCfg
        }
        val assetLines = runCatching {
            appContext.assets.open("smtp/smtp").bufferedReader(Charsets.UTF_8).use { it.readLines() }
        }.getOrDefault(emptyList())
        val assetCfg = parseConfigLines(assetLines)
        if (assetCfg.isConfigured) return assetCfg
        return SmtpConfig(
            host = com.example.BuildConfig.SMTP_HOST.trim().takeUnless { it == "UNSET" }.orEmpty().ifBlank { "smtp.gmail.com" },
            port = normalizeSmtpPort(com.example.BuildConfig.SMTP_PORT.trim().toIntOrNull()),
            senderEmail = com.example.BuildConfig.SMTP_SENDER_EMAIL.trim().takeUnless { it == "UNSET" }.orEmpty(),
            senderPassword = com.example.BuildConfig.SMTP_SENDER_PASSWORD.trim().takeUnless { it == "UNSET" }.orEmpty(),
            senderName = com.example.BuildConfig.SMTP_SENDER_NAME.trim().takeUnless { it == "UNSET" }.orEmpty().ifBlank { "PyTerm Cloud" },
        )
    }

    private fun parseConfigLines(lines: List<String>): SmtpConfig {
        val map = mutableMapOf<String, String>()
        lines.forEach { raw ->
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#") || !line.contains('=')) return@forEach
            val idx = line.indexOf('=')
            val key = line.substring(0, idx).trim().uppercase()
            val value = line.substring(idx + 1).trim().trim('"', '\'')
            map[key] = value
        }
        val email = map["SENDER_EMAIL"].orEmpty().ifBlank { map["SMTP_SENDER_EMAIL"].orEmpty() }
        val password = map["SENDER_PASSWORD"].orEmpty().ifBlank { map["SMTP_SENDER_PASSWORD"].orEmpty() }
        val name = map["DEFAULT_SENDER_NAME"].orEmpty().ifBlank { map["SMTP_SENDER_NAME"].orEmpty() }
        return SmtpConfig(
            host = map["SMTP_HOST"].orEmpty().ifBlank { "smtp.gmail.com" },
            port = normalizeSmtpPort(map["SMTP_PORT"]?.toIntOrNull()),
            senderEmail = email.takeUnless { it == "UNSET" }.orEmpty(),
            senderPassword = password.takeUnless { it == "UNSET" }.orEmpty(),
            senderName = name.takeUnless { it == "UNSET" }.orEmpty().ifBlank { "PyTerm Cloud" },
        )
    }

    fun saveConfig(config: SmtpConfig): Result<Unit> = runCatching {
        val cleanHost = sanitizeHeader(config.host).ifBlank { "smtp.gmail.com" }
        val cleanPort = normalizeSmtpPort(config.port)
        val cleanEmail = sanitizeHeader(config.senderEmail)
        val cleanPassword = config.senderPassword.replace("\r", "").replace("\n", "").trim()
        val cleanName = sanitizeHeader(config.senderName).ifBlank { "PyTerm Cloud" }
        val content = buildString {
            appendLine("# PyTerm SMTP Sozlamalari (faqat shu qurilmada saqlanadi)")
            appendLine("SMTP_HOST=$cleanHost")
            appendLine("SMTP_PORT=$cleanPort")
            appendLine("SENDER_EMAIL=$cleanEmail")
            appendLine("SENDER_PASSWORD=$cleanPassword")
            appendLine("DEFAULT_SENDER_NAME=$cleanName")
        }
        val file = getSmtpFile()
        file.parentFile?.mkdirs()
        file.writeText(content, Charsets.UTF_8)
    }

    fun loadSession(): LocalEmailSession? {
        val email = prefs.getString(KEY_EMAIL, null)?.takeIf { it.isNotBlank() } ?: return null
        val at = prefs.getLong(KEY_VERIFIED_AT, 0L)
        return LocalEmailSession(email = email, verifiedAtMs = at)
    }

    fun clearSession() {
        prefs.edit().remove(KEY_EMAIL).remove(KEY_VERIFIED_AT).apply()
        clearPendingOtp()
    }

    fun clearPendingOtp() {
        pendingEmail = ""
        pendingHashHex = ""
        pendingExpiresAtMs = 0L
        failedAttempts = 0
    }

    fun isValidEmail(raw: String): Boolean {
        val s = raw.trim()
        return s.length in 5..160 && Regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$").matches(s)
    }

    suspend fun sendVerificationCode(rawEmail: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val targetEmail = sanitizeHeader(rawEmail.trim().lowercase())
            require(isValidEmail(targetEmail)) { "To‘g‘ri email manzilini kiriting." }

            val now = System.currentTimeMillis()
            val waitMs = RESEND_COOLDOWN_MS - (now - lastSentAtMs)
            require(waitMs <= 0L) {
                "Qayta yuborish uchun ${(waitMs / 1000L) + 1} soniya kuting."
            }

            if (isBackendConfigured) {
                sendOtpViaBackend(targetEmail)
                pendingEmail = targetEmail
                pendingExpiresAtMs = now + OTP_TTL_MS
                lastSentAtMs = now
                failedAttempts = 0
                return@withContext Result.success(Unit)
            }

            val config = loadConfig()
            require(config.isConfigured) {
                "Hozircha tasdiqlash kodini yuborib bo‘lmadi. Keyinroq urinib ko‘ring."
            }

            val code = (100000 + rng.nextInt(900000)).toString()
            val cleanHost = sanitizeHeader(config.host).ifBlank { "smtp.gmail.com" }
            val cleanPort = normalizeSmtpPort(config.port)
            val cleanSender = sanitizeHeader(config.senderEmail)
            val cleanName = sanitizeHeader(config.senderName).ifBlank { "PyTerm Cloud" }
            val cleanPassword = config.senderPassword.replace(" ", "").trim()

            sendSmtpEmailWithFallback(
                host = cleanHost,
                preferredPort = cleanPort,
                username = cleanSender,
                password = cleanPassword,
                senderName = cleanName,
                toEmail = targetEmail,
                subject = "$cleanName tasdiqlash kodi: $code",
                body = "Assalomu alaykum!\n\nSizning 6 xonali tasdiqlash kodingiz: $code\n\nBu kod 5 daqiqa amal qiladi. Agar bu siz bo‘lmasangiz, ushbu xabarni e’tiborsiz qoldiring.",
            )

            pendingEmail = targetEmail
            pendingHashHex = sha256Hex("$targetEmail:$code")
            pendingExpiresAtMs = now + OTP_TTL_MS
            lastSentAtMs = now
            failedAttempts = 0
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun verifyCodeAndSignIn(rawEmail: String, rawCode: String): Result<EmailVerifyResult> = withContext(Dispatchers.IO) {
        try {
            val email = rawEmail.trim().lowercase()
            val code = rawCode.trim()
            require(isValidEmail(email)) { "To‘g‘ri email manzilini kiriting." }
            require(Regex("^[0-9]{6}$").matches(code)) { "6 xonali raqam kiriting." }

            if (isBackendConfigured) {
                val customToken = verifyOtpViaBackend(email, code)
                val authResult = Firebase.auth.signInWithCustomToken(customToken).await()
                val user = authResult.user ?: error("Firebase hisobi ochilmadi.")
                clearSession()
                return@withContext Result.success(EmailVerifyResult.CloudAuthenticated(user))
            }

            val localRes = verifyCode(email, code)
            localRes.map { EmailVerifyResult.LocalVerified(it) }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun sendOtpViaBackend(email: String) {
        val url = "${getOtpBackendUrl()}/sendOtp"
        val json = JSONObject().put("email", email).toString()
        val req = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .header("User-Agent", "PyTerm-Android/1.0")
            .post(json.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        httpClient.newCall(req).execute().use { resp ->
            val bodyStr = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val msg = runCatching { JSONObject(bodyStr).optString("error") }.getOrDefault("")
                    .ifBlank { "Kod yuborishda xatolik (HTTP ${resp.code})." }
                error(msg)
            }
        }
    }

    private fun verifyOtpViaBackend(email: String, code: String): String {
        val url = "${getOtpBackendUrl()}/verifyOtp"
        val json = JSONObject()
            .put("email", email)
            .put("code", code)
            .toString()
        val req = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .header("User-Agent", "PyTerm-Android/1.0")
            .post(json.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        httpClient.newCall(req).execute().use { resp ->
            val bodyStr = resp.body?.string().orEmpty()
            val obj = runCatching { JSONObject(bodyStr) }.getOrNull()
            if (!resp.isSuccessful) {
                val msg = obj?.optString("error").orEmpty()
                    .ifBlank { "Kod noto‘g‘ri yoki muddati tugagan (HTTP ${resp.code})." }
                error(msg)
            }
            val token = obj?.optString("customToken").orEmpty()
            require(token.isNotBlank()) { "Serverdan tasdiqlash tokeni olinmadi." }
            return token
        }
    }

    fun verifyCode(rawEmail: String, rawCode: String): Result<LocalEmailSession> {
        val email = rawEmail.trim().lowercase()
        val code = rawCode.trim()
        if (pendingEmail.isBlank() || pendingHashHex.isBlank()) {
            return Result.failure(IllegalStateException("Avval tasdiqlash kodini yuboring."))
        }
        if (email != pendingEmail) {
            return Result.failure(IllegalStateException("Email manzili o‘zgargan. Kodni qayta yuboring."))
        }
        if (System.currentTimeMillis() > pendingExpiresAtMs) {
            clearPendingOtp()
            return Result.failure(IllegalStateException("Kod muddati tugagan. Yangi kod so‘rang."))
        }
        if (failedAttempts >= MAX_ATTEMPTS) {
            clearPendingOtp()
            return Result.failure(IllegalStateException("Juda ko‘p noto‘g‘ri urinish. Yangi kod so‘rang."))
        }
        if (!Regex("^[0-9]{6}$").matches(code)) {
            return Result.failure(IllegalArgumentException("6 xonali raqam kiriting."))
        }
        val candidateHash = sha256Hex("$email:$code")
        val matches = MessageDigest.isEqual(
            candidateHash.toByteArray(Charsets.UTF_8),
            pendingHashHex.toByteArray(Charsets.UTF_8),
        )
        if (!matches) {
            failedAttempts++
            val left = (MAX_ATTEMPTS - failedAttempts).coerceAtLeast(0)
            return Result.failure(IllegalArgumentException("Kod noto‘g‘ri. Qolgan urinishlar: $left"))
        }

        val session = LocalEmailSession(email = email, verifiedAtMs = System.currentTimeMillis())
        prefs.edit()
            .putString(KEY_EMAIL, session.email)
            .putLong(KEY_VERIFIED_AT, session.verifiedAtMs)
            .apply()
        clearPendingOtp()
        return Result.success(session)
    }

    private fun buildCandidatePorts(host: String, preferredPort: Int): List<Int> {
        val ports = linkedSetOf(preferredPort)
        val isGmail = host.contains("gmail", ignoreCase = true)
        if (preferredPort == 465) {
            ports.add(587)
        } else if (preferredPort == 587) {
            ports.add(465)
        } else if (isGmail) {
            ports.add(465)
            ports.add(587)
        }
        return ports.toList()
    }

    private fun sendSmtpEmailWithFallback(
        host: String,
        preferredPort: Int,
        username: String,
        password: String,
        senderName: String,
        toEmail: String,
        subject: String,
        body: String,
    ) {
        val candidates = buildCandidatePorts(host, preferredPort)
        var lastError: Exception? = null
        val tried = mutableListOf<Int>()

        for (port in candidates) {
            tried.add(port)
            try {
                sendSmtpEmail(
                    host = host,
                    port = port,
                    username = username,
                    password = password,
                    senderName = senderName,
                    toEmail = toEmail,
                    subject = subject,
                    body = body,
                )
                return
            } catch (authEx: SmtpAuthException) {
                throw authEx
            } catch (e: Exception) {
                lastError = e
                val canRetry = e is SocketTimeoutException ||
                    e is ConnectException ||
                    e is SSLException
                if (!canRetry) break
            }
        }

        val friendlyMessage = when (lastError) {
            is SocketTimeoutException ->
                "Email serveriga ulanib bo‘lmadi (${tried.joinToString("/")} port javob bermadi). Internet aloqasini tekshirib qayta urinib ko‘ring."
            is UnknownHostException ->
                "Email serveri topilmadi. Internet aloqasini tekshiring."
            is ConnectException ->
                "Email serveri ulanishni rad etdi (${tried.joinToString("/")} port)."
            is SSLException ->
                "Email serveri bilan xavfsiz (TLS/SSL) ulanish o‘rnatilmadi."
            else -> lastError?.message ?: "Tasdiqlash kodini yuborishda xatolik yuz berdi."
        }
        throw IllegalStateException(friendlyMessage, lastError)
    }

    private fun sendSmtpEmail(
        host: String,
        port: Int,
        username: String,
        password: String,
        senderName: String,
        toEmail: String,
        subject: String,
        body: String,
    ) {
        val rawSocket = Socket()
        rawSocket.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
        rawSocket.soTimeout = READ_TIMEOUT_MS

        var socket: Socket = if (port == 465) {
            val sslFactory = SSLSocketFactory.getDefault() as SSLSocketFactory
            (sslFactory.createSocket(rawSocket, host, port, true) as SSLSocket).apply {
                startHandshake()
            }
        } else {
            rawSocket
        }

        try {
            var reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
            var writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8))

            expectCode(reader, 220)
            sendLine(writer, "EHLO pyterm.local")
            var ehloLines = expectCode(reader, 250)

            if (port != 465) {
                sendLine(writer, "STARTTLS")
                expectCode(reader, 220)
                val sslFactory = SSLSocketFactory.getDefault() as SSLSocketFactory
                socket = (sslFactory.createSocket(socket, host, port, true) as SSLSocket).apply {
                    startHandshake()
                }
                reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
                writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8))
                sendLine(writer, "EHLO pyterm.local")
                ehloLines = expectCode(reader, 250)
            }

            val b64 = Base64.getEncoder()
            val authLine = ehloLines.firstOrNull { it.uppercase().contains("AUTH") }.orEmpty().uppercase()
            val usePlainOnly = authLine.contains("PLAIN") && !authLine.contains("LOGIN")

            if (usePlainOnly) {
                val plainToken = b64.encodeToString("\u0000$username\u0000$password".toByteArray(Charsets.UTF_8))
                sendLine(writer, "AUTH PLAIN $plainToken")
                expectCode(reader, 235)
            } else {
                sendLine(writer, "AUTH LOGIN")
                expectCode(reader, 334)
                sendLine(writer, b64.encodeToString(username.toByteArray(Charsets.UTF_8)))
                expectCode(reader, 334)
                sendLine(writer, b64.encodeToString(password.toByteArray(Charsets.UTF_8)))
                expectCode(reader, 235)
            }

            sendLine(writer, "MAIL FROM:<$username>")
            expectCode(reader, 250)
            sendLine(writer, "RCPT TO:<$toEmail>")
            expectCode(reader, 250, 251)
            sendLine(writer, "DATA")
            expectCode(reader, 354)

            val encodedSubject = "=?UTF-8?B?${b64.encodeToString(subject.toByteArray(Charsets.UTF_8))}?="
            val fromHeader = if (senderName.all { it.code < 128 }) {
                "\"$senderName\" <$username>"
            } else {
                "=?UTF-8?B?${b64.encodeToString(senderName.toByteArray(Charsets.UTF_8))}?= <$username>"
            }
            val dateHeader = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }.format(Date())
            val domain = username.substringAfter('@', "pyterm.local")
            val messageId = "<${UUID.randomUUID()}@$domain>"
            val safeBody = body.replace("\r\n", "\n").replace("\n", "\r\n").replace("\r\n.", "\r\n..")
            val message = buildString {
                append("From: $fromHeader\r\n")
                append("To: <$toEmail>\r\n")
                append("Date: $dateHeader\r\n")
                append("Message-ID: $messageId\r\n")
                append("Subject: $encodedSubject\r\n")
                append("MIME-Version: 1.0\r\n")
                append("Content-Type: text/plain; charset=UTF-8\r\n")
                append("Content-Transfer-Encoding: 8bit\r\n")
                append("\r\n")
                append(safeBody)
                append("\r\n.\r\n")
            }
            writer.write(message)
            writer.flush()
            expectCode(reader, 250)

            runCatching { sendLine(writer, "QUIT") }
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun sendLine(writer: BufferedWriter, line: String) {
        writer.write(line)
        writer.write("\r\n")
        writer.flush()
    }

    private fun expectCode(reader: BufferedReader, vararg allowedCodes: Int): List<String> {
        val lines = mutableListOf<String>()
        var lastLine = ""
        while (true) {
            val line = reader.readLine() ?: error("SMTP server javob bermadi.")
            lines.add(line)
            lastLine = line
            if (line.length >= 4 && line[3] == ' ') break
            if (line.length == 3) break
        }
        val code = lastLine.take(3).toIntOrNull()
        if (code == null || code !in allowedCodes) {
            when (code) {
                534, 535 -> throw SmtpAuthException("SMTP login yoki App Password noto‘g‘ri.")
                else -> error("SMTP xatosi: $lastLine")
            }
        }
        return lines
    }

    private fun sanitizeHeader(input: String): String {
        return input.replace("\r", "").replace("\n", "").replace("\"", "").trim()
    }

    private fun sha256Hex(text: String): String {
        return MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val PREFS_NAME = "pyterm_email_session_v1"
        private const val KEY_EMAIL = "verified_email"
        private const val KEY_VERIFIED_AT = "verified_at_ms"
        private const val OTP_TTL_MS = 5L * 60_000L
        private const val RESEND_COOLDOWN_MS = 60_000L
        private const val MAX_ATTEMPTS = 5
        private const val CONNECT_TIMEOUT_MS = 8_000
        private const val READ_TIMEOUT_MS = 15_000

        /** Automatically repairs the common 456 -> 465 SMTP port typo and defaults invalid ports to 465. */
        fun normalizeSmtpPort(raw: Int?): Int = when {
            raw == 456 -> 465
            raw != null && raw in 1..65535 -> raw
            else -> 465
        }
    }
}
