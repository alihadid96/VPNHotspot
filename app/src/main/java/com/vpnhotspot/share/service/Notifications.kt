package com.vpnhotspot.share.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.vpnhotspot.share.R
import com.vpnhotspot.share.ui.MainActivity

object Notifications {
    const val CHANNEL_SHARING = "sharing"
    const val CHANNEL_ALERTS = "alerts"
    const val ID_SHARING = 1
    const val ID_ALERT = 2

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_SHARING, "Hotspot sharing", NotificationManager.IMPORTANCE_LOW)
                .apply { description = "Shown while the VPN hotspot is running" }
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ALERTS, "VPN protection alerts", NotificationManager.IMPORTANCE_HIGH)
                .apply { description = "Warns when VPN protection is lost" }
        )
    }

    private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 0,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun stopAction(context: Context): PendingIntent = PendingIntent.getService(
        context, 1,
        Intent(context, HotspotService::class.java).setAction(HotspotService.ACTION_STOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun sharing(context: Context, title: String, text: String) =
        NotificationCompat.Builder(context, CHANNEL_SHARING)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp(context))
            .addAction(0, "Stop", stopAction(context))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()

    fun alert(context: Context, title: String, text: String) {
        val n = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openApp(context))
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(ID_ALERT, n) }
    }

    fun update(context: Context, title: String, text: String) {
        runCatching {
            NotificationManagerCompat.from(context).notify(ID_SHARING, sharing(context, title, text))
        }
    }

    fun clearAlert(context: Context) {
        NotificationManagerCompat.from(context).cancel(ID_ALERT)
    }
}
