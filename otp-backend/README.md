# PyTerm OTP Backend (Email + Firebase Auth Custom Token)

Bu server Email orqali yuborilgan 6 xonali SMTP kodni tekshirib, haqiqiy **Firebase Auth Custom Token** qaytaradi. Natijada Email bilan kirgan foydalanuvchilar ham Google orqali kirganlar kabi avtomatik **Firebase Firestore** bazasiga, **Admin panel** statistikasiga va **Premium** tizimiga saqlanadi.

## 1. Bepul joylashtirish (masalan, Render / Railway)
1. Shu `otp-backend` papkasini (yoki shu GitHub repo'ning `otp-backend` Root Directory qismini) Render yoki Railway'ga ulang.
2. Start command: `npm start`
3. Quyidagi **Environment Variables** ni kiriting:
   - `SMTP_HOST` = `smtp.gmail.com`
   - `SMTP_PORT` = `465`
   - `SMTP_SENDER_EMAIL` = sizning Gmail manzilingiz
   - `SMTP_SENDER_PASSWORD` = Gmail App Password (16 belgili)
   - `SMTP_SENDER_NAME` = `PyTerm Cloud`
   - `FIREBASE_SERVICE_ACCOUNT_JSON` = Firebase Console -> **Project settings -> Service accounts -> Generate new private key** dan olingan JSON fayl matni.

## 2. Ilovaga ulash
Server bergan manzilni (masalan: `https://pyterm-otp.onrender.com`) GitHub repository -> **Settings -> Secrets and variables -> Actions** bo‘limida yangi secret qilib qo‘shing:
- Name: `OTP_BACKEND_URL`
- Value: `https://pyterm-otp.onrender.com`

Shundan so‘ng GitHub Actions orqali APK ni qayta yig‘ing — Email orqali kirgan har bir foydalanuvchi avtomatik Firebase’ga saqlanadi.
