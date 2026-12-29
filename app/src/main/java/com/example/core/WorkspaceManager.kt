package com.example.core

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File

class WorkspaceManager(private val context: Context) {

    val rootDir: File = File(context.filesDir, "workspace").apply { mkdirs() }
    val packagesDir: File = File(context.filesDir, "python_packages").apply { mkdirs() }

    init {
        seedStarterProjectIfEmpty()
        ensureTokenFile()
        ensureSmtpFiles()
    }

    fun ensureTokenFile(): File {
        val tokenDir = File(rootDir, "token").apply { mkdirs() }
        val tokenFile = File(tokenDir, "token")
        if (!tokenFile.exists()) {
            tokenFile.writeText(DEFAULT_TOKEN_TEMPLATE)
        }
        return tokenFile
    }

    fun ensureSmtpFiles(): File {
        val smtpDir = File(rootDir, "smtp").apply { mkdirs() }
        val smtpFile = File(smtpDir, "smtp")
        if (!smtpFile.exists()) {
            smtpFile.writeText(DEFAULT_SMTP_TEMPLATE)
        }
        val exampleFile = File(smtpDir, "send_code_example.py")
        if (!exampleFile.exists()) {
            exampleFile.writeText(DEFAULT_SMTP_EXAMPLE_PY)
        }
        return smtpFile
    }

    private fun seedStarterProjectIfEmpty() {
        val marker = File(context.filesDir, ".pyterm_seeded_v1")
        if (marker.exists() && rootDir.listFiles()?.isNotEmpty() == true) return

        val files = mapOf(
            "index.html" to DEFAULT_INDEX_HTML,
            "hello.py" to DEFAULT_HELLO_PY,
            "telegram_bot.py" to DEFAULT_TELEGRAM_BOT_PY,
            "web_server.py" to DEFAULT_WEB_SERVER_PY,
            "number_game.py" to DEFAULT_NUMBER_GAME_PY,
            "README.md" to DEFAULT_README_MD,
        )
        files.forEach { (name, content) ->
            val f = File(rootDir, name)
            if (!f.exists()) {
                f.writeText(content)
            }
        }
        File(rootDir, "projects").mkdirs()
        marker.writeText("ok")
    }

    fun relativePath(file: File): String {
        val rootPath = rootDir.canonicalPath
        val filePath = file.canonicalPath
        return if (filePath == rootPath) {
            ""
        } else if (filePath.startsWith(rootPath + File.separator)) {
            filePath.substring(rootPath.length + 1)
        } else {
            file.absolutePath
        }
    }

    fun resolvePath(cwd: File, input: String): File {
        val trimmed = input.trim()
        if (trimmed.isEmpty() || trimmed == "~") return rootDir
        val expanded = if (trimmed.startsWith("~/")) {
            File(rootDir, trimmed.removePrefix("~/"))
        } else if (trimmed.startsWith("/")) {
            File(trimmed)
        } else {
            File(cwd, trimmed)
        }
        return expanded.canonicalFile
    }

    fun listDirectory(dir: File): List<WorkspaceNode> {
        val target = if (dir.exists() && dir.isDirectory) dir else rootDir
        val children = target.listFiles()?.toList().orEmpty()
        return children
            .sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() })
            .map { toNode(it) }
    }

    fun searchFiles(query: String): List<WorkspaceNode> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return listDirectory(rootDir)
        return rootDir.walkTopDown()
            .filter { it != rootDir && it.name.lowercase().contains(q) }
            .take(100)
            .sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() })
            .map { toNode(it) }
            .toList()
    }

    fun toNode(file: File): WorkspaceNode {
        return WorkspaceNode(
            file = file,
            name = file.name,
            relativePath = relativePath(file),
            isDirectory = file.isDirectory,
            sizeBytes = if (file.isFile) file.length() else (file.listFiles()?.size?.toLong() ?: 0L),
            lastModified = file.lastModified(),
            extension = if (file.isFile) file.extension.lowercase() else "",
        )
    }

    fun createFile(parentDir: File, name: String, content: String = ""): Result<File> = runCatching {
        val clean = name.trim().replace(Regex("[/\\\\:*?\"<>|]"), "_")
        require(clean.isNotEmpty()) { "Fayl nomi bo‘sh bo‘lishi mumkin emas" }
        val target = File(parentDir, clean)
        require(!target.exists()) { "Bunday fayl allaqachon mavjud: $clean" }
        target.parentFile?.mkdirs()
        target.writeText(content)
        target
    }

    fun createFolder(parentDir: File, name: String): Result<File> = runCatching {
        val clean = name.trim().replace(Regex("[/\\\\:*?\"<>|]"), "_")
        require(clean.isNotEmpty()) { "Papka nomi bo‘sh bo‘lishi mumkin emas" }
        val target = File(parentDir, clean)
        require(!target.exists()) { "Bunday papka allaqachon mavjud: $clean" }
        check(target.mkdirs()) { "Papka yaratib bo‘lmadi" }
        target
    }

    fun rename(file: File, newName: String): Result<File> = runCatching {
        val clean = newName.trim().replace(Regex("[/\\\\:*?\"<>|]"), "_")
        require(clean.isNotEmpty()) { "Yangi nom bo‘sh bo‘lishi mumkin emas" }
        val dest = File(file.parentFile ?: rootDir, clean)
        require(!dest.exists()) { "Bu nom band: $clean" }
        check(file.renameTo(dest)) { "Nomini o‘zgartirib bo‘lmadi" }
        dest
    }

    fun duplicate(file: File): Result<File> = runCatching {
        val parent = file.parentFile ?: rootDir
        val base = file.nameWithoutExtension
        val ext = if (file.extension.isNotEmpty()) ".${file.extension}" else ""
        var idx = 1
        var dest = File(parent, "${base}_copy$ext")
        while (dest.exists()) {
            idx++
            dest = File(parent, "${base}_copy$idx$ext")
        }
        if (file.isDirectory) {
            file.copyRecursively(dest, overwrite = false)
        } else {
            file.copyTo(dest, overwrite = false)
        }
        dest
    }

    fun delete(file: File): Result<Unit> = runCatching {
        check(file.deleteRecursively()) { "O‘chirib bo‘lmadi: ${file.name}" }
    }

    fun readFile(file: File): String {
        if (!file.exists() || !file.isFile) return ""
        return runCatching { file.readText(Charsets.UTF_8) }.getOrDefault("")
    }

    fun isBinaryFile(file: File): Boolean {
        if (!file.exists() || !file.isFile) return false
        val knownBinaryExts = setOf(
            "png", "jpg", "jpeg", "gif", "webp", "bmp", "ico", "tiff",
            "pdf", "zip", "gz", "tar", "whl", "7z", "rar", "xz", "bz2",
            "ttf", "otf", "woff", "woff2", "eot",
            "mp3", "mp4", "wav", "ogg", "webm", "avi", "mov",
            "pyc", "pyo", "so", "pyd", "dll", "dylib", "dex", "jar", "apk", "exe", "bin", "db", "sqlite", "sqlite3",
        )
        if (file.extension.lowercase() in knownBinaryExts) return true
        return runCatching {
            file.inputStream().use { ins ->
                val sample = ByteArray(512)
                val n = ins.read(sample)
                if (n <= 0) return@use false
                var suspicious = 0
                for (i in 0 until n) {
                    val b = sample[i].toInt() and 0xFF
                    if (b == 0) return@use true
                    if (b < 0x09 || (b in 0x0E..0x1F && b != 0x1B)) suspicious++
                }
                suspicious > n * 0.2
            }
        }.getOrDefault(false)
    }

    fun writeFile(file: File, content: String): Result<Unit> = runCatching {
        file.parentFile?.mkdirs()
        file.writeText(content, Charsets.UTF_8)
    }

    fun importFromUri(targetDir: File, uri: Uri): Result<File> = runCatching {
        val resolver = context.contentResolver
        var displayName = "imported_${System.currentTimeMillis()}.txt"
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    val found = c.getString(idx)
                    if (!found.isNullOrBlank()) displayName = found
                }
            }
        }
        val clean = displayName.replace(Regex("[/\\\\:*?\"<>|]"), "_")
        var dest = File(targetDir, clean)
        if (dest.exists()) {
            val base = dest.nameWithoutExtension
            val ext = if (dest.extension.isNotEmpty()) ".${dest.extension}" else ""
            dest = File(targetDir, "${base}_${System.currentTimeMillis() % 10000}$ext")
        }
        resolver.openInputStream(uri)?.use { input ->
            dest.outputStream().use { output -> input.copyTo(output) }
        } ?: error("Faylni o‘qib bo‘lmadi")
        dest
    }

    fun templates(): List<FileTemplate> = listOf(
        FileTemplate(
            id = "py_empty",
            title = "Python Skript",
            subtitle = "Oddiy Python 3 fayli",
            defaultFileName = "main.py",
            badge = "PY",
            content = "print(\"Salom, PyTerm!\")\n",
        ),
        FileTemplate(
            id = "py_bot",
            title = "Telegram Bot",
            subtitle = "24/7 ishlaydigan pyTelegramBotAPI shabloni",
            defaultFileName = "my_bot.py",
            badge = "BOT",
            content = DEFAULT_TELEGRAM_BOT_PY,
        ),
        FileTemplate(
            id = "py_flask",
            title = "Flask Veb Sayt",
            subtitle = "Python backend serveri (localhost:5000)",
            defaultFileName = "app.py",
            badge = "WEB",
            content = DEFAULT_WEB_SERVER_PY,
        ),
        FileTemplate(
            id = "py_game",
            title = "Python O‘yin",
            subtitle = "Terminalda o‘ynaladigan interaktiv o‘yin",
            defaultFileName = "game.py",
            badge = "CLI",
            content = DEFAULT_NUMBER_GAME_PY,
        ),
        FileTemplate(
            id = "html_page",
            title = "HTML5 Sahifa",
            subtitle = "CSS va JS bilan to‘liq veb sahifa",
            defaultFileName = "page.html",
            badge = "HTML",
            content = DEFAULT_INDEX_HTML,
        ),
        FileTemplate(
            id = "empty",
            title = "Bo‘sh Fayl",
            subtitle = "Istalgan kengaytmali fayl (.txt, .css, .js, .json)",
            defaultFileName = "notes.txt",
            badge = "TXT",
            content = "",
        ),
    )

    companion object {
        private val DEFAULT_INDEX_HTML = """
            <!DOCTYPE html>
            <html lang="uz">
            <head>
              <meta charset="UTF-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <title>PyTerm Live Preview</title>
              <style>
                * { box-sizing: border-box; margin: 0; padding: 0; }
                body {
                  min-height: 100vh;
                  display: flex;
                  flex-direction: column;
                  align-items: center;
                  justify-content: center;
                  background: radial-gradient(circle at top right, #0f293d, #0b0e14 60%);
                  color: #e6edf3;
                  font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', sans-serif;
                  padding: 24px;
                  text-align: center;
                }
                .card {
                  width: 100%;
                  max-width: 420px;
                  background: rgba(17, 22, 34, 0.92);
                  border: 1px solid #243044;
                  border-radius: 20px;
                  padding: 28px 24px;
                  box-shadow: 0 20px 60px rgba(0, 0, 0, 0.45);
                }
                .badge {
                  display: inline-block;
                  padding: 5px 12px;
                  border-radius: 999px;
                  background: rgba(16, 229, 136, 0.14);
                  color: #10e588;
                  font-size: 12px;
                  font-weight: 700;
                  letter-spacing: 0.6px;
                  margin-bottom: 16px;
                }
                h1 {
                  font-size: 26px;
                  margin-bottom: 10px;
                  background: linear-gradient(90deg, #10e588, #38bdf8);
                  -webkit-background-clip: text;
                  -webkit-text-fill-color: transparent;
                }
                p { color: #94a3b8; font-size: 14px; line-height: 1.5; margin-bottom: 22px; }
                button {
                  width: 100%;
                  padding: 14px;
                  border: none;
                  border-radius: 12px;
                  background: #10e588;
                  color: #0b0e14;
                  font-size: 15px;
                  font-weight: 700;
                  cursor: pointer;
                  transition: transform 0.12s ease;
                }
                button:active { transform: scale(0.97); }
                #count {
                  margin-top: 16px;
                  font-size: 15px;
                  color: #38bdf8;
                  font-weight: 600;
                }
              </style>
            </head>
            <body>
              <div class="card">
                <div class="badge">HTML5 LIVE</div>
                <h1>Salom, PyTerm!</h1>
                <p>Ushbu sahifa alohida to‘liq ekranli oynada ishlayapti. Kodni o‘zgartirib, Ishga tushirish tugmasini bosing.</p>
                <button onclick="inc()">Bosish (+1)</button>
                <div id="count">Hisob: 0</div>
              </div>
              <script>
                let n = 0;
                function inc() {
                  n++;
                  document.getElementById('count').textContent = 'Hisob: ' + n;
                  console.log('Tugma bosildi:', n);
                }
              </script>
            </body>
            </html>
        """.trimIndent()

        private val DEFAULT_HELLO_PY = """
            import sys
            import platform
            from datetime import datetime

            print("=== PyTerm Python 3.11 ===")
            print("Vaqt:", datetime.now().strftime("%Y-%m-%d %H:%M:%S"))
            print("Python:", sys.version.split()[0])
            print("Tizim:", platform.system(), platform.machine())

            # Oddiy misol:
            nums = [1, 2, 3, 4, 5]
            print("Kvadratlar:", [x * x for x in nums])
            print("TAYYOR! Internetga ulanmasdan ham ishlaydi.")
        """.trimIndent()

        private val DEFAULT_TELEGRAM_BOT_PY = """
            # 24/7 Telegram Bot (pyTelegramBotAPI)
            # BotFather dan olgan tokeningizni quyida kiriting:
            import telebot

            TOKEN = "BU_YERGA_BOT_TOKEN_YOZING"
            bot = telebot.TeleBot(TOKEN)

            @bot.message_handler(commands=['start', 'help'])
            def send_welcome(message):
                bot.reply_to(
                    message,
                    "Salom! Men PyTerm orqali telefoningizda 24/7 ishlayotgan botman."
                )

            @bot.message_handler(func=lambda m: True)
            def echo_all(message):
                bot.reply_to(message, f"Siz yozdingiz: {message.text}")

            if __name__ == "__main__":
                if TOKEN == "BU_YERGA_BOT_TOKEN_YOZING":
                    print("DIQQAT: TOKEN ni o'zingizning haqiqiy bot tokeningizga almashtiring!")
                else:
                    print("Bot ishga tushdi... (24/7 polling)")
                    bot.infinity_polling(timeout=20, long_polling_timeout=20)
        """.trimIndent()

        private val DEFAULT_WEB_SERVER_PY = """
            # Python Flask veb sayt serveri
            # Ishga tushganda terminalda "Brauzerda ochish" tugmasi chiqadi!
            from flask import Flask

            app = Flask(__name__)

            @app.route("/")
            def home():
                return '''
                <!DOCTYPE html>
                <html>
                <head>
                  <meta name="viewport" content="width=device-width, initial-scale=1">
                  <title>Flask PyTerm</title>
                  <style>
                    body { background:#0b0e14; color:#e6edf3; font-family:sans-serif; padding:32px; text-align:center; }
                    h1 { color:#10e588; }
                    .box { border:1px solid #243044; background:#111622; border-radius:16px; padding:24px; max-width:420px; margin:24px auto; }
                  </style>
                </head>
                <body>
                  <div class="box">
                    <h1>Flask Ishlayapti!</h1>
                    <p>Bu veb sayt telefoningizdagi haqiqiy Python serveridan uzatilmoqda.</p>
                  </div>
                </body>
                </html>
                '''

            if __name__ == "__main__":
                print("Server manzili: http://127.0.0.1:5000")
                app.run(host="127.0.0.1", port=5000, debug=False, use_reloader=False)
        """.trimIndent()

        private val DEFAULT_NUMBER_GAME_PY = """
            import random

            print("==============================")
            print("  SONNI TOPISH O'YINI (1-50)")
            print("==============================")

            secret = random.randint(1, 50)
            attempts = 0

            while attempts < 7:
                try:
                    raw = input(f"[{attempts + 1}/7] Taxminingizni kiriting: ")
                except (EOFError, KeyboardInterrupt):
                    print("\nO'yin to'xtatildi.")
                    break
                if not raw.strip().isdigit():
                    print("Iltimos, butun son kiriting!")
                    continue
                guess = int(raw.strip())
                attempts += 1
                if guess == secret:
                    print(f"TABRIKLAYMAN! {attempts} urinishda topdingiz!")
                    break
                elif guess < secret:
                    print("Kattaroq son kiriting...")
                else:
                    print("Kichikroq son kiriting...")
            else:
                print(f"Afsus, tugadi. Sirli son: {secret}")
        """.trimIndent()

        private val DEFAULT_README_MD = """
            # PyTerm Workspace

            Bu yerda barcha fayl va papkalaringiz haqiqiy qurilma xotirasida saqlanadi.

            - **HTML fayllar**: "Ishga tushirish" bosilganda toza to'liq ekranli oynada ochiladi.
            - **Python fayllar**: Pastda terminal ochilib, avtomatik ishga tushadi.
            - **Telegram bot / Flask server**: Avtomatik ravishda 24/7 orqa fon bildirishnomasi bilan ishlaydi.
            - **Paketlar**: Terminalda `pip install <paket>` yoki `pkg install <paket>` buyruqlari PyPI serveridan real yuklab oladi.
        """.trimIndent()

        private val DEFAULT_TOKEN_TEMPLATE = """
            # PyPI API Token fayli (workspace/token/token)
            # 1) https://pypi.org/manage/account/token/ sahifasidan API token yarating
            # 2) Quyidagi qatorga '#' belgisiz tokeningizni joylashtiring (masalan: pypi-AgEIcHlwaS5vcmc...)
            # 3) Faylni saqlang (Ctrl+S yoki Saqlash tugmasi)
            # DIQQAT: Tokeningiz faqat shu qurilmada saqlanadi va boshqalarga yuborilmaydi.

        """.trimIndent()

        private val DEFAULT_SMTP_TEMPLATE = """
            # PyTerm SMTP Sozlamalari (workspace/smtp/smtp)
            # Ushbu fayl faqat sizning qurilmangizda saqlanadi — parolingiz ilova kodiga qo‘shilmaydi.
            #
            # Gmail ishlatish uchun:
            # 1) Google akkaunt -> Xavfsizlik -> 2-bosqichli tasdiqlashni yoqing
            # 2) "App passwords" (Ilova parollari) bo‘limidan yangi 16 xonali parol oling
            # 3) Quyidagi qatorlardagi qiymatlarni o‘zingiznikiga almashtirib, saqlang:
            #
            # Namuna:
            # SMTP_HOST=smtp.gmail.com
            # SMTP_PORT=465
            # SENDER_EMAIL=sizning_email@gmail.com
            # SENDER_PASSWORD=xxxx_16_xonali_app_password
            # DEFAULT_SENDER_NAME=PyTerm Cloud

            SMTP_HOST=smtp.gmail.com
            SMTP_PORT=465
            SENDER_EMAIL=
            SENDER_PASSWORD=
            DEFAULT_SENDER_NAME=PyTerm Cloud
        """.trimIndent()

        private val DEFAULT_SMTP_EXAMPLE_PY = """
            # Namuna: workspace/smtp/smtp faylidagi sozlamalar bilan haqiqiy 6 xonali kod yuborish
            import os
            import secrets
            import smtplib
            from email.message import EmailMessage

            SMTP_FILE = os.path.join(os.path.dirname(__file__), "smtp")

            def load_smtp_config(path):
                cfg = {}
                with open(path, "r", encoding="utf-8") as f:
                    for raw in f:
                        line = raw.strip()
                        if not line or line.startswith("#") or "=" not in line:
                            continue
                        key, val = line.split("=", 1)
                        cfg[key.strip()] = val.strip().strip('"').strip("'")
                return cfg

            def send_verification_code(to_email):
                cfg = load_smtp_config(SMTP_FILE)
                host = cfg.get("SMTP_HOST", "smtp.gmail.com")
                port = int(cfg.get("SMTP_PORT", "465"))
                sender = cfg.get("SENDER_EMAIL", "")
                password = cfg.get("SENDER_PASSWORD", "").replace(" ", "")
                sender_name = cfg.get("DEFAULT_SENDER_NAME", "PyTerm Cloud")

                if not sender or not password:
                    raise ValueError("Avval workspace/smtp/smtp faylida SENDER_EMAIL va SENDER_PASSWORD ni to'ldiring!")

                code = f"{secrets.randbelow(900000) + 100000}"
                msg = EmailMessage()
                msg["Subject"] = f"{sender_name} tasdiqlash kodi: {code}"
                msg["From"] = f"{sender_name} <{sender}>"
                msg["To"] = to_email
                msg.set_content(f"Sizning 6 xonali tasdiqlash kodingiz: {code}\n\nKod 5 daqiqa amal qiladi.")

                if port == 465:
                    with smtplib.SMTP_SSL(host, port, timeout=15) as server:
                        server.login(sender, password)
                        server.send_message(msg)
                else:
                    with smtplib.SMTP(host, port, timeout=15) as server:
                        server.starttls()
                        server.login(sender, password)
                        server.send_message(msg)
                print(f"Kod {to_email} manziliga muvaffaqiyatli yuborildi!")

            if __name__ == "__main__":
                target = input("Qabul qiluvchi emailni kiriting: ").strip()
                if target:
                    send_verification_code(target)
        """.trimIndent()
    }
}
