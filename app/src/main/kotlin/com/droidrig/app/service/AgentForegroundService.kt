package com.droidrig.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.droidrig.app.MainActivity
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

object AgentKillSwitchBus {
    private val _killSignals = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val killSignals: SharedFlow<Unit> = _killSignals.asSharedFlow()

    fun triggerKill() {
        _killSignals.tryEmit(Unit)
    }
}

class AgentForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_KILL -> {
                AgentKillSwitchBus.triggerKill()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_STOP -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                val statusText = intent?.getStringExtra(EXTRA_STATUS) ?: "Running agent task..."
                startForeground(NOTIFICATION_ID, buildNotification(statusText))
                return START_NOT_STICKY
            }
        }
    }

    private fun buildNotification(statusText: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val killIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, AgentForegroundService::class.java).setAction(ACTION_KILL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_manage)
            .setContentTitle("DroidRig Active")
            .setContentText(statusText)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_media_pause, "STOP ALL", killIntent)
            .build()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Agent Execution",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Active root agent session with emergency stop"
            }
            nm.createNotificationChannel(channel)
        }
    }

    companion object {
        private const val CHANNEL_ID = "droidrig_execution"
        private const val APPROVAL_CHANNEL_ID = "droidrig_approval"
        private const val NOTIFICATION_ID = 7001
        private const val APPROVAL_NOTIFICATION_ID = 7002
        private const val ACTION_START = "com.droidrig.action.START"
        private const val ACTION_STOP = "com.droidrig.action.STOP"
        private const val ACTION_KILL = "com.droidrig.action.KILL"
        private const val EXTRA_STATUS = "extra_status"

        fun notifyApprovalNeeded(context: Context, title: String, command: String) {
            try {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    val ch = NotificationChannel(
                        APPROVAL_CHANNEL_ID,
                        "Root Approvals",
                        NotificationManager.IMPORTANCE_HIGH,
                    ).apply {
                        description = "Alerts when DroidRig needs approval for a privileged command"
                    }
                    nm.createNotificationChannel(ch)
                }
                val openIntent = PendingIntent.getActivity(
                    context,
                    2,
                    Intent(context, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                val notif = NotificationCompat.Builder(context, APPROVAL_CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.ic_dialog_alert)
                    .setContentTitle(title)
                    .setContentText(command.take(120))
                    .setAutoCancel(true)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setContentIntent(openIntent)
                    .build()
                nm.notify(APPROVAL_NOTIFICATION_ID, notif)
            } catch (_: Exception) {
                // Ignore if POST_NOTIFICATIONS was not granted
            }
        }

        fun clearApprovalNotification(context: Context) {
            try {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.cancel(APPROVAL_NOTIFICATION_ID)
            } catch (_: Exception) {
            }
        }

        fun start(context: Context, status: String) {
            val intent = Intent(context, AgentForegroundService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_STATUS, status)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (_: Exception) {
                // Ignore if OS restricts background FGS start
            }
        }

        fun stop(context: Context) {
            try {
                context.startService(
                    Intent(context, AgentForegroundService::class.java).setAction(ACTION_STOP)
                )
            } catch (_: Exception) {
                // Ignore if service was not running
            }
        }
    }
}
