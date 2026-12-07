package com.erikraft.tool.smartplug

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.erikraft.tool.R

/**
 * Notifications for the Smart Plug. A scheduled event changes the plug state even when the
 * app is in the background, so the alarm receiver reports it through this helper.
 */
object NotificationHelper {
    private const val CHANNEL_ID = "smart_plug_status"
    private const val NOTIFICATION_ID = 7401

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.smart_plug_notification_channel),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.smart_plug_notification_channel_desc)
            enableVibration(true)
        }
        manager.createNotificationChannel(channel)
    }

    fun notifyStateChanged(context: Context, state: SmartPlugState) {
        ensureChannel(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val title = if (state.isOn) {
            context.getString(R.string.smart_plug_notification_on)
        } else {
            context.getString(R.string.smart_plug_notification_off)
        }
        val detail = if (state.lastSource == "schedule") {
            context.getString(R.string.smart_plug_notification_schedule)
        } else {
            context.getString(R.string.smart_plug_notification_manual)
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(detail)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .build()
        post(context, notification)
    }

    @SuppressLint("MissingPermission")
    private fun post(context: Context, notification: android.app.Notification) {
        runCatching { NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification) }
    }
}
