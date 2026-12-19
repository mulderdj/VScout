package com.example.data.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

data class AlertResult(
    val ok: Boolean,
    val needsPermission: Boolean = false,
    val message: String,
)

/**
 * Native Android notification dispatcher replacing ntfy.
 * Sends local bargain and rate-limiter notifications directly on the device with zero external services or tokens.
 */
class LocalAlertNotifier(private val context: Context) {

    companion object {
        const val CHANNEL_BARGAINS = "vinted_scout_bargains"
        const val CHANNEL_STATUS = "vinted_scout_status"
    }

    init {
        ensureChannels()
    }

    private fun ensureChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val bargains = NotificationChannel(
            CHANNEL_BARGAINS,
            "Bargain Alerts",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Alerts for Vinted listings and price drops"
        }
        val status = NotificationChannel(
            CHANNEL_STATUS,
            "Scout Limiter & Status",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Alerts when rate limiting pauses traffic"
        }
        nm.createNotificationChannel(bargains)
        nm.createNotificationChannel(status)
    }

    fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun send(
        title: String,
        body: String,
        clickUrl: String? = null,
        channelId: String = CHANNEL_BARGAINS,
        notificationId: Int = (System.currentTimeMillis() % Int.MAX_VALUE).toInt(),
    ): AlertResult {
        if (!hasNotificationPermission()) {
            return AlertResult(
                ok = false,
                needsPermission = true,
                message = "Allow notification permission to receive alerts on this device.",
            )
        }
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) {
            return AlertResult(
                ok = false,
                needsPermission = false,
                message = "Notifications are turned off for Vinted Scout in Android settings.",
            )
        }

        val targetIntent = if (!clickUrl.isNullOrBlank()) {
            Intent(Intent.ACTION_VIEW, Uri.parse(clickUrl))
        } else {
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            targetIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val priority = if (channelId == CHANNEL_BARGAINS) {
            NotificationCompat.PRIORITY_HIGH
        } else {
            NotificationCompat.PRIORITY_DEFAULT
        }

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(priority)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        return try {
            manager.notify(notificationId, notification)
            AlertResult(ok = true, message = "Notification sent to this device")
        } catch (e: SecurityException) {
            AlertResult(
                ok = false,
                needsPermission = true,
                message = "Notification permission required.",
            )
        }
    }
}
