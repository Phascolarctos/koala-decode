package top.monkeyfans.music.playback

import android.content.ComponentName
import android.content.Context
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/**
 * Process-wide player shared by the session service and the UI. The service owns the
 * MediaSession; the player itself only needs one instance so state survives UI recreation.
 */
@OptIn(UnstableApi::class)
internal object PlayerHolder {

    @Volatile
    private var player: ExoPlayer? = null

    @Volatile
    private var controllerFuture: ListenableFuture<MediaController>? = null

    fun player(context: Context): ExoPlayer {
        player?.let { return it }
        return synchronized(this) {
            player ?: build(context.applicationContext).also { created ->
                created.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                        .build(),
                    true,
                )
                created.setHandleAudioBecomingNoisy(true)
                runCatching { created.setWakeMode(C.WAKE_MODE_LOCAL) }
                player = created
            }
        }
    }

    /**
     * Connects the media controller used to drive playback. A connected controller is what makes
     * the session service publish the system media card, so playback always waits for it.
     * Returns null if the session cannot be reached; the caller may then use the raw player.
     */
    suspend fun connect(context: Context): MediaController? = withContext(Dispatchers.Main) {
        val appContext = context.applicationContext
        val future = controllerFuture ?: synchronized(this@PlayerHolder) {
            controllerFuture ?: MediaController.Builder(
                appContext,
                SessionToken(
                    appContext,
                    ComponentName(appContext, PlaybackService::class.java),
                ),
            ).buildAsync().also { controllerFuture = it }
        }
        if (!future.isDone) {
            suspendCancellableCoroutine { continuation ->
                future.addListener(
                    { continuation.resume(Unit) },
                    ContextCompat.getMainExecutor(appContext),
                )
            }
        }
        runCatching { future.get() }
            .onFailure { Log.e("PlayerHolder", "media controller unavailable", it) }
            .getOrNull()
    }

    /**
     * Float PCM output keeps high resolution sources from being truncated to 16 bit before the
     * mixer. It is not supported everywhere, so the plain pipeline stays as a fallback.
     */
    private fun build(context: Context): ExoPlayer = runCatching {
        ExoPlayer.Builder(
            context,
            DefaultRenderersFactory(context).setEnableAudioFloatOutput(true),
        ).build()
    }.getOrElse { error ->
        Log.w("PlayerHolder", "float output unavailable, using default", error)
        ExoPlayer.Builder(context).build()
    }

    /** Only used when the process really wants to drop playback resources. */
    fun release() {
        synchronized(this) {
            player?.release()
            player = null
        }
    }
}
