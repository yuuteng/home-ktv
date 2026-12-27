package homektv.app

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import homektv.core.Player
import homektv.core.PlayerListener
import homektv.core.PreparedMedia
import java.io.File
import kotlin.math.pow

/**
 * Plays a song's video file and audio file together. The engine calls in from its own thread,
 * while ExoPlayer may only be touched on the main thread, so every call is posted there.
 */
@OptIn(UnstableApi::class)
class ExoPlayerAdapter(context: Context) : Player {
    private val main = Handler(Looper.getMainLooper())
    private val sources = ProgressiveMediaSource.Factory(DefaultDataSource.Factory(context))
    private var listener: PlayerListener? = null
    private var currentId: String? = null

    val exo: ExoPlayer = ExoPlayer.Builder(context).build().apply {
        addListener(object : androidx.media3.common.Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == androidx.media3.common.Player.STATE_ENDED) currentId?.let { listener?.onEnded(it) }
            }

            override fun onPlayerError(error: PlaybackException) {
                android.util.Log.e("ExoPlayerAdapter", "playback failed for $currentId: ${error.errorCodeName}", error)
                currentId?.let { listener?.onError(it, error.errorCodeName) }
            }
        })
    }

    private val ticker = object : Runnable {
        override fun run() {
            val id = currentId
            val duration = exo.duration
            if (id != null && duration != C.TIME_UNSET) listener?.onProgress(id, exo.currentPosition, duration)
            main.postDelayed(this, 500)
        }
    }

    override fun setListener(listener: PlayerListener) { this.listener = listener }

    override fun play(media: PreparedMedia, pitch: Int, volume: Int) = onMain {
        currentId = media.videoId
        val video = source(media.videoPath)
        val audio = media.audioPath?.let(::source)
        exo.setMediaSource(if (audio == null) video else MergingMediaSource(video, audio))
        exo.playbackParameters = parametersFor(pitch)
        exo.volume = volume / 100f
        exo.prepare()
        exo.playWhenReady = true
        main.removeCallbacks(ticker)
        main.post(ticker)
    }

    override fun pause() = onMain { exo.playWhenReady = false }
    override fun resume() = onMain { exo.playWhenReady = true }

    override fun restart() = onMain {
        exo.seekTo(0)
        exo.playWhenReady = true
    }

    override fun seek(positionMs: Long) = onMain { exo.seekTo(positionMs) }

    override fun stop() = onMain {
        currentId = null
        main.removeCallbacks(ticker)
        exo.stop()
        exo.clearMediaItems()
    }

    override fun setPitch(semitones: Int) = onMain { exo.playbackParameters = parametersFor(semitones) }
    override fun setVolume(percent: Int) = onMain { exo.volume = percent / 100f }

    fun release() = onMain {
        main.removeCallbacks(ticker)
        exo.release()
    }

    private fun source(path: String): MediaSource = sources.createMediaSource(MediaItem.fromUri(Uri.fromFile(File(path))))

    /** Shifts the key without changing the tempo: each semitone multiplies the pitch by 2^(1/12). */
    private fun parametersFor(semitones: Int) = PlaybackParameters(1f, 2.0.pow(semitones / 12.0).toFloat())

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }
}
