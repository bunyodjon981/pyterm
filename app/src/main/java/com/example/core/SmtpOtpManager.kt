package com.example.core

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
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

/**
 * Reads user-supplied SMTP credentials from device-local workspace/smtp/smtp (never bundled in APK),
 * sends real 6-digit verification codes via TLS SMTP (465 SSL or 587 STARTTLS), and verifies codes
 * using constant-time SHA-256 comparison with expiry and attempt limits.
 *
 * Note: A local email session unlocks the offline IDE only; Cloud Firestore, Premium, and Admin
 * remain strictly gated behind verified Google Sign-In.
 */
class SmtpOtpManager(
    context: Context,
    private val workspaceManager: WorkspaceManager,
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val rng = SecureRandom()

    private var pendingEmail: String = ""
    private var pendingHashHex: String = ""
    private var pendingExpiresAtMs: Long = 0L
    private var lastSentAtMs: Long = 0L
    private var failedAttempts: Int = 0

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
            host = com.example.BuildConfig.SMTP_HOST.trim().ifBlank { "smtp.gmail.com" },
            port = com.example.BuildConfig.SMTP_PORT.trim().toIntOrNull()?.takeIf { it in 1..65535 } ?: 465,
            senderEmail = com.example.BuildConfig.SMTP_SENDER_EMAIL.trim().takeUnless { it == "UNSET" }.orEmpty(),
            senderPassword = com.example.BuildConfig.SMTP_SENDER_PASSWORD.trim().takeUnless { it == "UNSET" }.orEmpty(),
            senderName = com.example.BuildConfig.SMTP_SENDER_NAME.trim().ifBlank { "PyTerm Cloud" },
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
        return SmtpConfig(
            host = map["SMTP_HOST"].orEmpty().ifBlank { "smtp.gmail.com" },
            port = map["SMTP_PORT"]?.toIntOrNull()?.takeIf { it in 1..65535 } ?: 465,
            senderEmail = map["SENDER_EMAIL"].orEmpty(),
            senderPassword = map["SENDER_PASSWORD"].orEmpty(),
            senderName = map["DEFAULT_SENDER_NAME"].orEmpty().ifBlank { "PyTerm Cloud" },
        )
    }

    fun saveConfig(config: SmtpConfig): Result<Unit> = runCatching {
        val cleanHost = sanitizeHeader(config.host).ifBlank { "smtp.gmail.com" }
        val cleanPort = config.port.coerceIn(1, 65535)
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
        runCatching {
            val targetEmail = sanitizeHeader(rawEmail.trim().lowercase())
            require(isValidEmail(targetEmail)) { "To‘g‘ri email manzilini kiriting." }

            val config = loadConfig()
            require(config.isConfigured) {
                "Hozircha tasdiqlash kodini yuborib bo‘lmadi. Keyinroq urinib ko‘ring."
            }

            val now = System.currentTimeMillis()
            val waitMs = RESEND_COOLDOWN_MS - (now - lastSentAtMs)
            require(waitMs <= 0L) {
                "Qayta yuborish uchun ${(waitMs / 1000L) + 1} soniya kuting."
            }

            val code = (100000 + rng.nextInt(900000)).toString()
            val cleanSender = sanitizeHeader(config.senderEmail)
            val cleanName = sanitizeHeader(config.senderName).ifBlank { "PyTerm Cloud" }
            val cleanPassword = config.senderPassword.replace(" ", "").trim()

            sendSmtpEmail(
                host = sanitizeHeader(config.host),
                port = config.port,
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
            expectCode(reader, 250)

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
                expectCode(reader, 250)
            }

            val b64 = Base64.getEncoder()
            sendLine(writer, "AUTH LOGIN")
            expectCode(reader, 334)
            sendLine(writer, b64.encodeToString(username.toByteArray(Charsets.UTF_8)))
            expectCode(reader, 334)
            sendLine(writer, b64.encodeToString(password.toByteArray(Charsets.UTF_8)))
            expectCode(reader, 235)

            sendLine(writer, "MAIL FROM:<$username>")
            expectCode(reader, 250)
            sendLine(writer, "RCPT TO:<$toEmail>")
            expectCode(reader, 250, 251)
            sendLine(writer, "DATA")
            expectCode(reader, 354)

            val encodedSubject = "=?UTF-8?B?${b64.encodeToString(subject.toByteArray(Charsets.UTF_8))}?="
            val safeBody = body.replace("\r\n", "\n").replace("\n", "\r\n").replace("\r\n.", "\r\n..")
            val message = buildString {
                append("From: \"$senderName\" <$username>\r\n")
                append("To: <$toEmail>\r\n")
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

            sendLine(writer, "QUIT")
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun sendLine(writer: BufferedWriter, line: String) {
        writer.write(line)
        writer.write("\r\n")
        writer.flush()
    }

    private fun expectCode(reader: BufferedReader, vararg allowedCodes: Int) {
        var lastLine = ""
        while (true) {
            val line = reader.readLine() ?: error("SMTP server javob bermadi.")
            lastLine = line
            if (line.length >= 4 && line[3] == ' ') break
            if (line.length == 3) break
        }
        val code = lastLine.take(3).toIntOrNull()
        if (code == null || code !in allowedCodes) {
            val detail = when (code) {
                534, 535 -> "SMTP login yoki App Password noto‘g‘ri."
                else -> "SMTP xatosi: $lastLine"
            }
            error(detail)
        }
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
        private const val CONNECT_TIMEOUT_MS = 12_000
        private const val READ_TIMEOUT_MS = 15_000
    }
}
