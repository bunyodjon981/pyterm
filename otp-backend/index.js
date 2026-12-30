const crypto = require("crypto");
const express = require("express");
const admin = require("firebase-admin");
const nodemailer = require("nodemailer");

function initFirebaseAdmin() {
  if (admin.apps.length > 0) return;
  const serviceAccountJson = process.env.FIREBASE_SERVICE_ACCOUNT_JSON;
  if (serviceAccountJson && serviceAccountJson.trim().startsWith("{")) {
    const cert = JSON.parse(serviceAccountJson);
    admin.initializeApp({
      credential: admin.credential.cert(cert),
    });
  } else {
    // Uses Application Default Credentials on Google Cloud / Firebase Functions
    admin.initializeApp();
  }
}

initFirebaseAdmin();

const app = express();
app.use(express.json({ limit: "32kb" }));

const OTP_TTL_MS = 5 * 60 * 1000;
const RESEND_COOLDOWN_MS = 60 * 1000;
const MAX_ATTEMPTS = 5;
const EMAIL_REGEX = /^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}$/;

// In-memory store (for single-instance hosts like Render/Railway; swap for Firestore/Redis if scaling horizontally)
const otpStore = new Map();

function normalizePort(raw) {
  const n = Number.parseInt(String(raw || "465"), 10);
  if (n === 456) return 465; // Common typo guard
  if (Number.isInteger(n) && n >= 1 && n <= 65535) return n;
  return 465;
}

function getSmtpSettings() {
  const host = (process.env.SMTP_HOST || "smtp.gmail.com").trim();
  const port = normalizePort(process.env.SMTP_PORT || "465");
  const user = (process.env.SMTP_SENDER_EMAIL || "").trim();
  const pass = (process.env.SMTP_SENDER_PASSWORD || "").replace(/\s+/g, "").trim();
  const name = (process.env.SMTP_SENDER_NAME || "PyTerm Cloud").trim();
  return { host, port, user, pass, name };
}

function hashOtp(email, code) {
  return crypto.createHash("sha256").update(`${email}:${code}`).digest("hex");
}

function timingSafeHexEqual(a, b) {
  const ba = Buffer.from(a, "hex");
  const bb = Buffer.from(b, "hex");
  if (ba.length !== bb.length) return false;
  return crypto.timingSafeEqual(ba, bb);
}

function sanitizeHeader(val) {
  return String(val || "").replace(/[\r\n"]/g, "").trim();
}

async function sendEmailWithFallback(toEmail, code) {
  const cfg = getSmtpSettings();
  if (!cfg.user || !cfg.pass) {
    throw new Error("Serverda SMTP_SENDER_EMAIL yoki SMTP_SENDER_PASSWORD sozlanmagan.");
  }
  const ports = [cfg.port];
  if (cfg.port === 465) ports.push(587);
  else if (cfg.port === 587) ports.push(465);

  const safeName = sanitizeHeader(cfg.name) || "PyTerm Cloud";
  let lastErr;
  for (const port of ports) {
    try {
      const transporter = nodemailer.createTransport({
        host: cfg.host,
        port,
        secure: port === 465,
        auth: { user: cfg.user, pass: cfg.pass },
        connectionTimeout: 8000,
        greetingTimeout: 8000,
        socketTimeout: 15000,
      });
      await transporter.sendMail({
        from: `"${safeName}" <${cfg.user}>`,
        to: toEmail,
        subject: `${safeName} tasdiqlash kodi: ${code}`,
        text: `Assalomu alaykum!\n\nSizning 6 xonali tasdiqlash kodingiz: ${code}\n\nBu kod 5 daqiqa amal qiladi. Agar bu siz bo'lmasangiz, ushbu xabarni e'tiborsiz qoldiring.`,
      });
      return;
    } catch (err) {
      lastErr = err;
      // Fail fast on wrong SMTP credentials
      if (err && (err.responseCode === 534 || err.responseCode === 535)) {
        throw new Error("SMTP login yoki App Password noto'g'ri.");
      }
    }
  }
  throw lastErr || new Error("SMTP serveriga ulanib bo'lmadi.");
}

// Cleanup expired entries periodically
setInterval(() => {
  const now = Date.now();
  for (const [email, entry] of otpStore.entries()) {
    if (now > entry.expiresAtMs + 60_000) {
      otpStore.delete(email);
    }
  }
}, 5 * 60 * 1000).unref();

app.get("/health", (_req, res) => {
  res.json({ ok: true, service: "pyterm-otp-backend" });
});

app.post("/sendOtp", async (req, res) => {
  try {
    const email = sanitizeHeader(req.body?.email).toLowerCase();
    if (!email || email.length > 160 || !EMAIL_REGEX.test(email)) {
      return res.status(400).json({ error: "To'g'ri email manzilini kiriting." });
    }

    const now = Date.now();
    const existing = otpStore.get(email);
    if (existing && now - existing.lastSentAtMs < RESEND_COOLDOWN_MS) {
      const waitSec = Math.ceil((RESEND_COOLDOWN_MS - (now - existing.lastSentAtMs)) / 1000);
      return res.status(429).json({ error: `Qayta yuborish uchun ${waitSec} soniya kuting.` });
    }

    const code = String(crypto.randomInt(100000, 1000000));
    await sendEmailWithFallback(email, code);

    otpStore.set(email, {
      hash: hashOtp(email, code),
      expiresAtMs: now + OTP_TTL_MS,
      lastSentAtMs: now,
      attempts: 0,
    });

    return res.json({ ok: true });
  } catch (err) {
    console.error("sendOtp error:", err.message);
    return res.status(500).json({ error: "Tasdiqlash kodini yuborib bo'lmadi." });
  }
});

app.post("/verifyOtp", async (req, res) => {
  try {
    const email = sanitizeHeader(req.body?.email).toLowerCase();
    const code = String(req.body?.code || "").trim();

    if (!EMAIL_REGEX.test(email)) {
      return res.status(400).json({ error: "To'g'ri email manzilini kiriting." });
    }
    if (!/^[0-9]{6}$/.test(code)) {
      return res.status(400).json({ error: "6 xonali raqam kiriting." });
    }

    const record = otpStore.get(email);
    if (!record) {
      return res.status(400).json({ error: "Avval tasdiqlash kodini yuboring." });
    }
    if (Date.now() > record.expiresAtMs) {
      otpStore.delete(email);
      return res.status(400).json({ error: "Kod muddati tugagan. Yangi kod so'rang." });
    }
    if (record.attempts >= MAX_ATTEMPTS) {
      otpStore.delete(email);
      return res.status(429).json({ error: "Juda ko'p noto'g'ri urinish. Yangi kod so'rang." });
    }

    const candidateHash = hashOtp(email, code);
    if (!timingSafeHexEqual(candidateHash, record.hash)) {
      record.attempts += 1;
      const left = Math.max(0, MAX_ATTEMPTS - record.attempts);
      return res.status(400).json({ error: `Kod noto'g'ri. Qolgan urinishlar: ${left}` });
    }

    otpStore.delete(email);

    // Get or create the real Firebase Auth user so request.auth.token.email matches firestore.rules
    let userRecord;
    try {
      userRecord = await admin.auth().getUserByEmail(email);
      if (!userRecord.emailVerified) {
        userRecord = await admin.auth().updateUser(userRecord.uid, { emailVerified: true });
      }
    } catch (e) {
      if (e && e.code === "auth/user-not-found") {
        userRecord = await admin.auth().createUser({
          email,
          emailVerified: true,
          displayName: email.split("@")[0].slice(0, 100),
        });
      } else {
        throw e;
      }
    }

    // Standard email & email_verified claims are automatically included in the ID token from userRecord
    const customToken = await admin.auth().createCustomToken(userRecord.uid);

    return res.json({
      customToken,
      uid: userRecord.uid,
      email: userRecord.email,
    });
  } catch (err) {
    console.error("verifyOtp error:", err.message);
    return res.status(500).json({ error: "Firebase tasdiqlashda xatolik yuz berdi." });
  }
});

// Export for Firebase Cloud Functions OR start standalone HTTP server (Render/Railway/Fly.io/VPS)
exports.otpApi = app;

if (require.main === module) {
  const port = Number.parseInt(process.env.PORT || "8080", 10);
  app.listen(port, () => {
    console.log(`PyTerm OTP backend listening on port ${port}`);
  });
}
