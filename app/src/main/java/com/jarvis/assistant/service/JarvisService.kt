package com.jarvis.assistant.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.jarvis.assistant.MainActivity
import com.jarvis.assistant.R
import com.jarvis.assistant.core.AssistantBus
import com.jarvis.assistant.core.JarvisEngine
import com.jarvis.assistant.core.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class JarvisService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        createChannel()
        if (!startForegroundWith(buildNotification(AssistantBus.State.LISTENING))) {
            stopSelf()
            return
        }
        JarvisEngine.init(this)
        scope.launch {
            AssistantBus.state.collect { state ->
                updateNotification(state)
            }
        }
        JarvisEngine.start()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                Prefs(this).alwaysOn = false
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_COMMAND -> {
                intent.getStringExtra(EXTRA_TEXT)?.let { JarvisEngine.submit(it) }
            }
            else -> JarvisEngine.start()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        JarvisEngine.stop()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_desc)
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(state: AssistantBus.State): Notification {
        val contentIntent = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, JarvisService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val text = when (state) {
            AssistantBus.State.LISTENING -> getString(R.string.notification_listening)
            AssistantBus.State.AWAKE -> getString(R.string.notification_awake)
            AssistantBus.State.THINKING -> getString(R.string.notification_thinking)
            AssistantBus.State.SPEAKING -> getString(R.string.notification_speaking)
            AssistantBus.State.OFF -> getString(R.string.notification_paused)
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("JARVIS")
            .setContentText(text)
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, getString(R.string.notification_stop), stopIntent)
            .build()
    }

    private fun startForegroundWith(notification: Notification): Boolean {
        val type = if (Build.VERSION.SDK_INT >= 29) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        } else {
            0
        }
        return runCatching {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
            true
        }.getOrDefault(false)
    }
    private fun updateNotification(state: AssistantBus.State) {
        val notification = buildNotification(state)
        runCatching {
            NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val ACTION_STOP = "com.jarvis.assistant.action.STOP"
        const val ACTION_COMMAND = "com.jarvis.assistant.action.COMMAND"
        const val EXTRA_TEXT = "text"
        private const val CHANNEL_ID = "jarvis_listening"
        private const val NOTIFICATION_ID = 42

        fun start(context: Context) {
            val intent = Intent(context, JarvisService::class.java)
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun stop(context: Context) {
            Prefs(context).alwaysOn = false
            runCatching { context.stopService(Intent(context, JarvisService::class.java)) }
        }
    }
}
