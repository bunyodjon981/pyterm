package com.example.core

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

class LocalNotifier(private val context: Context) {

    init {
        ensureChannels()
    }

    private fun ensureChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            val announcements = NotificationChannel(
                CHANNEL_ANNOUNCEMENTS,
                "Yangiliklar va Premium",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Admin xabarlari va Premium tarif bildirishnomalari"
            }
            manager.createNotificationChannel(announcements)
        }
    }

    fun showAnnouncement(id: String, title: String, body: String) {
        postNotification(
            notifId = (id.hashCode() and 0x0FFFFFFF) + 2000,
            title = title.ifBlank { "PyTerm Yangilik" },
            body = body,
        )
    }

    fun showPremiumGranted(label: String) {
        postNotification(
            notifId = 1999,
            title = "Premium faollashtirildi!",
            body = "Tabriklaymiz! Hisobingizga Premium ($label) berildi. Kutubxona yaratish ochildi.",
        )
    }

    private fun postNotification(notifId: Int, title: String, body: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context,
            notifId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notif = NotificationCompat.Builder(context, CHANNEL_ANNOUNCEMENTS)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(notifId, notif)
        }
    }

    companion object {
        private const val CHANNEL_ANNOUNCEMENTS = "pyterm_announcements_v1"
    }
}
