package io.github.hspthinking.abmusic.playback

import android.os.Handler
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.PlayerMessage
import io.github.hspthinking.abmusic.BuildConfig
import io.github.hspthinking.abmusic.domain.abloop.AbRange

@OptIn(UnstableApi::class)
internal class AbLoopEngine(private val player: ExoPlayer) {
    private val handler = Handler(player.applicationLooper)
    private var trackId: String? = null
    private var range = AbRange()
    private var generation = 0L
    private var message: PlayerMessage? = null
    private var retry: Runnable? = null
    private var seekPending = false

    fun replace(track: String?, range: AbRange) {
        cancelTrigger()
        trackId = track
        this.range = range
        seekPending = false
        sync()
    }

    fun sync() {
        if (!player.isPlaying || seekPending || !matches()) {
            if (message != null || retry != null) cancelTrigger()
            return
        }
        val b = checkNotNull(range.bMs)
        if (b == player.duration || message != null || retry != null) return
        val track = checkNotNull(trackId)
        val token = generation
        if (player.currentPosition >= b) {
            // An external discontinuity can land beyond the position message.
            trigger(track, token, false)
            return
        }
        message = player.createMessage { _, _ ->
            if (isCurrent(track, token)) {
                message = null
                trigger(track, token, false)
            }
        }
            .setLooper(player.applicationLooper)
            .setPosition(player.currentMediaItemIndex, b)
            .send()
    }

    fun afterSeek() {
        seekPending = false
        cancelTrigger()
        sync()
    }

    fun atEnd(): Boolean {
        val track = trackId ?: return false
        if (!matches() || !player.playWhenReady || player.playbackState != Player.STATE_ENDED) return false
        trigger(track, generation, true)
        return true
    }

    private fun trigger(track: String, token: Long, eof: Boolean) {
        if (!isCurrent(track, token) || seekPending || (!eof && !player.isPlaying)) return
        val b = checkNotNull(range.bMs)
        val actual = player.currentPosition
        if (!eof && actual < b) {
            // The render position can reach the message before public position catches up.
            val wait = (b - actual).coerceIn(5, 25)
            val callback = Runnable {
                if (isCurrent(track, token)) {
                    retry = null
                    trigger(track, token, false)
                }
            }
            retry = callback
            handler.postDelayed(callback, wait)
            return
        }
        val a = checkNotNull(range.aMs)
        cancelTrigger()
        seekPending = true
        if (BuildConfig.DEBUG) Log.d("ABLoop", "track=$track b=$b position=$actual target=$a eof=$eof")
        player.seekTo(a)
    }

    private fun isCurrent(track: String, token: Long) = generation == token && trackId == track && matches()

    private fun matches() = range.enabled && trackId != null && player.currentMediaItem?.mediaId == trackId &&
        player.isCurrentMediaItemSeekable && range.validFor(player.duration)

    private fun cancelTrigger() {
        generation++
        message?.cancel()
        message = null
        retry?.let(handler::removeCallbacks)
        retry = null
    }

    fun close() = replace(null, AbRange())
}
