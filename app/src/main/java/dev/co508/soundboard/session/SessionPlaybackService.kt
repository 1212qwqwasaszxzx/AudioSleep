package dev.co508.soundboard.session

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
import androidx.core.app.ServiceCompat
import dev.co508.soundboard.MainActivity
import dev.co508.soundboard.R
import dev.co508.soundboard.SoundboardApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** Mirrors application-owned session transport, including silence before delayed starts. */
class SessionPlaybackService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val controller by lazy { (application as SoundboardApp).sessions }
    private val manager get() = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        manager.createNotificationChannel(
            NotificationChannel("sessions", "AudioSleep sessions", NotificationManager.IMPORTANCE_LOW),
        )
        scope.launch {
            combine(controller.transport.state, controller.previewTransport.state) { main, preview ->
                val state = if (preview.mode != SessionTransport.Mode.STOPPED) preview else main
                state.mode to state.positionMs / 1000
            }.distinctUntilChanged().collect { (mode, second) ->
                if (mode == SessionTransport.Mode.STOPPED) {
                    stopSelf()
                } else {
                    manager.notify(2, notification(mode, second))
                }
            }
        }
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        ServiceCompat.startForeground(
            this,
            2,
            notification(
                controller.transport.state.value.mode,
                controller.transport.state.value.positionMs / 1000,
            ),
            if (Build.VERSION.SDK_INT >=
                Build.VERSION_CODES.Q
            ) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            } else {
                0
            },
        )
        when (intent?.action) {
            "pause" -> {
                controller.transport.pause()
                controller.previewTransport.pause()
            }
            "resume" -> {
                controller.previewTransport.stop()
                controller.play()
            }
            "stop" -> {
                controller.stop()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun notification(
        mode: SessionTransport.Mode,
        second: Long,
    ): Notification {
        val open =
            PendingIntent.getActivity(
                this,
                10,
                Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE,
            )

        fun action(
            name: String,
            code: Int,
        ) = PendingIntent.getService(
            this,
            code,
            Intent(this, SessionPlaybackService::class.java).setAction(name),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val paused = mode == SessionTransport.Mode.PAUSED
        return NotificationCompat
            .Builder(this, "sessions")
            .setSmallIcon(R.drawable.ic_stat_playing)
            .setContentTitle(
                controller.session.value.name,
            ).setContentText("${mode.name.lowercase()} • ${second / 60}:${(second % 60).toString().padStart(2, '0')}")
            .setContentIntent(open)
            .setOngoing(!paused)
            .setOnlyAlertOnce(true)
            .addAction(0, if (paused) "Resume" else "Pause", action(if (paused) "resume" else "pause", 11))
            .addAction(
                0,
                "Stop and rewind",
                action("stop", 12),
            ).setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .build()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        fun start(context: Context) {
            context.startForegroundService(Intent(context, SessionPlaybackService::class.java))
        }
    }
}
