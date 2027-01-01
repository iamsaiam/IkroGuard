package com.aroet.ikroguard.util

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.aroet.ikroguard.MainActivity
import com.aroet.ikroguard.R

object NotificationHelper {

    const val CHANNEL_ID = "ikroguard_protection_channel"
    const val NOTIFICATION_ID = 1001
    private const val REVOKED_NOTIFICATION_ID = 1002
    private const val PRIVATE_DNS_NOTIFICATION_ID = 1003

    fun createNotificationChannel(context: Context) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.notification_channel_name),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = context.getString(R.string.notification_channel_desc)
                    setShowBadge(false)
                }
                context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun openAppIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun buildProtectionNotification(context: Context, blockedToday: Long): Notification {
        createNotificationChannel(context)
        val text = if (blockedToday > 0) {
            context.getString(R.string.notification_blocked_today, blockedToday)
        } else {
            context.getString(R.string.notification_active_text)
        }
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setContentTitle(context.getString(R.string.notification_active))
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(openAppIntent(context))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
    }

    fun updateProtectionNotification(context: Context, blockedToday: Long) {
        try {
            context.getSystemService(NotificationManager::class.java)
                ?.notify(NOTIFICATION_ID, buildProtectionNotification(context, blockedToday))
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    /** Shown when Android revokes the VPN permission (for example another VPN app took over). */
    fun showRevokedNotification(context: Context) {
        showAlertNotification(
            context = context,
            id = REVOKED_NOTIFICATION_ID,
            title = context.getString(R.string.notification_revoked_title),
            text = context.getString(R.string.notification_vpn_revoked)
        )
    }

    /** Shown when strict Private DNS forces protection to pause so internet access is preserved. */
    fun showPrivateDnsConflictNotification(context: Context) {
        showAlertNotification(
            context = context,
            id = PRIVATE_DNS_NOTIFICATION_ID,
            title = context.getString(R.string.notification_private_dns_title),
            text = context.getString(R.string.notification_private_dns_text)
        )
    }

    fun cancelPrivateDnsConflictNotification(context: Context) {
        try {
            context.getSystemService(NotificationManager::class.java)?.cancel(PRIVATE_DNS_NOTIFICATION_ID)
        } catch (_: Exception) {
        }
    }

    private fun showAlertNotification(context: Context, id: Int, title: String, text: String) {
        try {
            createNotificationChannel(context)
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setSmallIcon(R.drawable.ic_notification)
                .setContentIntent(openAppIntent(context))
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()
            context.getSystemService(NotificationManager::class.java)?.notify(id, notification)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}
