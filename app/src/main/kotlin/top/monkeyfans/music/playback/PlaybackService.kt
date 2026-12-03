package top.monkeyfans.music.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.media.session.MediaSession
import android.os.IBinder
import top.monkeyfans.music.MainActivity
import top.monkeyfans.music.R

/** Notification state the player pushes to the service. */
data class PlaybackNotificationState(
    val title: String,
    val artist: String,
    val isPlaying: Boolean,
    val hasTrack: Boolean,
    val coverPath: String?,
    val sessionToken: MediaSession.Token?,
)

/** Notification actions forwarded back to the player in the same process. */
object PlaybackBridge {
    @Volatile
    var onTogglePlay: (() -> Unit)? = null

    @Volatile
    var onPrevious: (() -> Unit)? = null

    @Volatile
    var onNext: (() -> Unit)? = null

    @Volatile
    var onStop: (() -> Unit)? = null
}

/**
 * Foreground service that owns the media card. The player still lives in the view model; this
 * service keeps the process alive while playing and renders the MediaStyle notification.
 */
class PlaybackService : Service() {

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> PlaybackBridge.onTogglePlay?.invoke()
            ACTION_PREVIOUS -> PlaybackBridge.onPrevious?.invoke()
            ACTION_NEXT -> PlaybackBridge.onNext?.invoke()
            ACTION_STOP -> {
                PlaybackBridge.onStop?.invoke()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
        }
        val state = current
        if (state == null || !state.hasTrack) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        val notification = buildNotification(state)
        // Always enter the foreground first: a startForegroundService() call must be answered
        // within five seconds even if the state changed to paused in the meantime.
        startForeground(
            NOTIFICATION_ID,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
        )
        if (!state.isPlaying) {
            // Keep the card after pausing, but drop the foreground state.
            stopForeground(STOP_FOREGROUND_DETACH)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_playback),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                setShowBadge(false)
                setSound(null, null)
            },
        )
    }

    private fun buildNotification(state: PlaybackNotificationState): Notification {
        val previousIntent = PendingIntent.getService(
            this,
            3,
            Intent(this, PlaybackService::class.java).setAction(ACTION_PREVIOUS),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val toggleIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, PlaybackService::class.java).setAction(ACTION_TOGGLE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val nextIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, PlaybackService::class.java).setAction(ACTION_NEXT),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopIntent = PendingIntent.getService(
            this,
            4,
            Intent(this, PlaybackService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val toggleIcon = if (state.isPlaying) {
            android.R.drawable.ic_media_pause
        } else {
            android.R.drawable.ic_media_play
        }
        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(state.title)
            .setContentText(state.artist)
            .setContentIntent(contentIntent)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setOngoing(state.isPlaying)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, android.R.drawable.ic_media_previous),
                    getString(R.string.notification_previous),
                    previousIntent,
                ).build(),
            )
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, toggleIcon),
                    getString(
                        if (state.isPlaying) R.string.notification_pause else R.string.notification_play,
                    ),
                    toggleIntent,
                ).build(),
            )
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, android.R.drawable.ic_media_next),
                    getString(R.string.notification_next),
                    nextIntent,
                ).build(),
            )
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel),
                    getString(R.string.notification_close),
                    stopIntent,
                ).build(),
            )
        coverBitmap(state.coverPath)?.let { builder.setLargeIcon(it) }
        state.sessionToken?.let { token ->
            builder.setStyle(
                Notification.MediaStyle()
                    .setMediaSession(token)
                    .setShowActionsInCompactView(0, 1, 2),
            )
        }
        return builder.build()
    }

    /** Small downsampled cover for the card, reusing the last decode. */
    private fun coverBitmap(path: String?): Bitmap? {
        if (path.isNullOrBlank()) return null
        if (path == lastCoverPath) return lastCover
        val bitmap = runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            var sample = 1
            while (bounds.outWidth > 0 && bounds.outWidth / (sample * 2) >= 256) sample *= 2
            BitmapFactory.decodeFile(
                path,
                BitmapFactory.Options().apply { inSampleSize = sample },
            )
        }.getOrNull()
        lastCoverPath = path
        lastCover = bitmap
        return bitmap
    }

    companion object {
        private const val CHANNEL_ID = "playback"
        private const val NOTIFICATION_ID = 1001
        private const val ACTION_UPDATE = "top.monkeyfans.music.playback.UPDATE"
        private const val ACTION_TOGGLE = "top.monkeyfans.music.playback.TOGGLE"
        private const val ACTION_PREVIOUS = "top.monkeyfans.music.playback.PREVIOUS"
        private const val ACTION_NEXT = "top.monkeyfans.music.playback.NEXT"
        private const val ACTION_STOP = "top.monkeyfans.music.playback.STOP"

        @Volatile
        private var current: PlaybackNotificationState? = null

        @Volatile
        private var lastCoverPath: String? = null

        @Volatile
        private var lastCover: Bitmap? = null

        /** Starts or updates the media card. */
        fun update(context: Context, state: PlaybackNotificationState) {
            current = state
            val intent = Intent(context, PlaybackService::class.java).setAction(ACTION_UPDATE)
            runCatching {
                if (state.isPlaying) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        /** Removes the media card. */
        fun stop(context: Context) {
            current = null
            runCatching {
                context.startService(
                    Intent(context, PlaybackService::class.java).setAction(ACTION_STOP),
                )
            }
        }
    }
}
