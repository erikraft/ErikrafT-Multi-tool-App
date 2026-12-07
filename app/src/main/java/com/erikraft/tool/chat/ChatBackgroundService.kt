package com.erikraft.tool.chat

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.erikraft.tool.MainActivity
import com.erikraft.tool.R

class ChatBackgroundService : Service() {
    private var manager: DolphyChatManager? = null
    override fun onCreate() {
        super.onCreate()
        if (!hasBluetoothPermissions()) { stopSelf(); return }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL, "ErikrafT Chat", NotificationManager.IMPORTANCE_DEFAULT)
            channel.description = "Mensagens recebidas em segundo plano"
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        startForeground(ONGOING_ID, notification("ErikrafT Chat ativo", "Recebendo mensagens em segundo plano", true))
        GlobalChatData.onReceivedMessage = { message ->
            if (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
                NotificationManagerCompat.from(this).notify(message.id.hashCode(), notification(message.userName.take(64), message.message.take(2000), false))
            }
        }
        manager = DolphyChatManager(applicationContext).also { if (!it.startWithSavedName()) it.start(Build.MODEL) }
    }
    private fun hasBluetoothPermissions(): Boolean {
        val bluetoothRequired = if (Build.VERSION.SDK_INT >= 31) arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE) else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        val bluetoothGranted = bluetoothRequired.all { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }
        val notificationsGranted = Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return bluetoothGranted && notificationsGranted
    }
    private fun notification(title: String, body: String, ongoing: Boolean): Notification {
        val pending = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.mipmap.ic_launcher).setContentTitle(title).setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body)).setContentIntent(pending)
            .setOngoing(ongoing).setAutoCancel(!ongoing)
            .setCategory(if (ongoing) NotificationCompat.CATEGORY_SERVICE else NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(if (ongoing) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_DEFAULT).build()
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY
    override fun onDestroy() { GlobalChatData.onReceivedMessage = null; manager?.close(); manager = null; super.onDestroy() }
    override fun onBind(intent: Intent?): IBinder? = null
    companion object { private const val CHANNEL = "erikraft_chat_background"; private const val ONGOING_ID = 7401 }
}
