package io.github.hspthinking.abmusic.playback

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.Player
import androidx.media3.common.util.Log
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import io.github.hspthinking.abmusic.ABMusicApplication
import io.github.hspthinking.abmusic.MainActivity
import io.github.hspthinking.abmusic.domain.abloop.AbEdit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

internal enum class MusicCommand {
    SELECT, QUEUE_ITEM, CYCLE_MODE, SEEK, AB_A, AB_B, AB_ENABLE, AB_CLEAR, AB_RETRY;

    val command: SessionCommand get() = SessionCommand("io.github.hspthinking.abmusic.$name", Bundle.EMPTY)
}

@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var player: ExoPlayer
    private lateinit var coordinator: PlaybackCoordinator
    private lateinit var session: MediaSession

    override fun onCreate() {
        super.onCreate()
        Log.setLogLevel(Log.LOG_LEVEL_OFF)
        val app = application as ABMusicApplication
        player = ExoPlayer.Builder(this)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        coordinator = PlaybackCoordinator(player, PlaybackRepository(this, app.database), app.snapshots, app.settings, app.playback, scope)
        val sessionPlayer = SessionPlayer(player, coordinator, app.playback)
        coordinator.onStateChanged = sessionPlayer::refresh
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(MainActivity.OPEN_PLAYER, true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, sessionPlayer)
            .setSessionActivity(openApp)
            .setCallback(SessionCallback())
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession = session

    override fun onDestroy() {
        coordinator.close()
        scope.cancel()
        session.release()
        player.release()
        super.onDestroy()
    }

    private inner class SessionCallback : MediaSession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
            if (controller.uid == applicationInfo.uid && controller.packageName == packageName) {
                MusicCommand.entries.forEach { commands.add(it.command) }
            }
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(commands.build())
                .setAvailablePlayerCommands(transportCommands)
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession, controller: MediaSession.ControllerInfo, customCommand: SessionCommand, args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (controller.uid != applicationInfo.uid || controller.packageName != packageName) {
                return Futures.immediateFuture(SessionResult(SessionError.ERROR_PERMISSION_DENIED))
            }
            when (customCommand.customAction) {
                MusicCommand.SELECT.command.customAction -> {
                    val songId = args.getString("song") ?: return badValue()
                    val ids = args.getStringArrayList("ids") ?: return badValue()
                    if (songId !in ids) return badValue()
                    coordinator.select(ids, songId)
                }
                MusicCommand.QUEUE_ITEM.command.customAction -> coordinator.jumpTo(args.getString("song") ?: return badValue())
                MusicCommand.CYCLE_MODE.command.customAction -> coordinator.cycleMode()
                MusicCommand.SEEK.command.customAction -> coordinator.seek(args.getLong("ms"), args.getString("song") ?: return badValue())
                MusicCommand.AB_A.command.customAction, MusicCommand.AB_B.command.customAction -> {
                    val song = args.getString("song") ?: return badValue()
                    val fine = args.getBoolean("fine")
                    val time = if (fine) args.getLong("ms", -1L) else player.currentPosition
                    val edit = if (customCommand.customAction == MusicCommand.AB_A.command.customAction) {
                        AbEdit.SetA(time, fine)
                    } else AbEdit.SetB(time, fine)
                    coordinator.edit(song, edit)
                }
                MusicCommand.AB_ENABLE.command.customAction ->
                    coordinator.edit(args.getString("song") ?: return badValue(), AbEdit.Enable(args.getBoolean("enabled")))
                MusicCommand.AB_CLEAR.command.customAction ->
                    coordinator.edit(args.getString("song") ?: return badValue(), AbEdit.Clear)
                MusicCommand.AB_RETRY.command.customAction ->
                    coordinator.retryAbSave(args.getString("song") ?: return badValue())
                else -> return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        private fun badValue() = Futures.immediateFuture(SessionResult(SessionError.ERROR_BAD_VALUE))
    }

    private companion object {
        val transportCommands = Player.Commands.Builder().addAll(
            Player.COMMAND_PLAY_PAUSE, Player.COMMAND_PREPARE, Player.COMMAND_STOP,
            Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, Player.COMMAND_SEEK_BACK, Player.COMMAND_SEEK_FORWARD,
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            Player.COMMAND_GET_CURRENT_MEDIA_ITEM, Player.COMMAND_GET_TIMELINE, Player.COMMAND_GET_METADATA,
            Player.COMMAND_GET_AUDIO_ATTRIBUTES,
        ).build()
    }
}

@OptIn(UnstableApi::class)
private class SessionPlayer(
    player: ExoPlayer,
    private val coordinator: PlaybackCoordinator,
    private val source: PlaybackStateSource,
) : ForwardingSimpleBasePlayer(player) {
    override fun getState(): State {
        val base = super.getState()
        val state = source.state.value
        val commands = base.availableCommands.buildUpon()
            .remove(Player.COMMAND_CHANGE_MEDIA_ITEMS)
            .remove(Player.COMMAND_SET_MEDIA_ITEM)
            .remove(Player.COMMAND_SEEK_TO_MEDIA_ITEM)
            .remove(Player.COMMAND_SEEK_TO_DEFAULT_POSITION)
        if (state.canNext) commands.add(Player.COMMAND_SEEK_TO_NEXT).add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
        else commands.remove(Player.COMMAND_SEEK_TO_NEXT).remove(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
        if (state.canPrevious) commands.add(Player.COMMAND_SEEK_TO_PREVIOUS).add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
        else commands.remove(Player.COMMAND_SEEK_TO_PREVIOUS).remove(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
        val repeat = when (state.mode) {
            PlayMode.LIST -> Player.REPEAT_MODE_ALL
            PlayMode.ONE -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        return base.buildUpon()
            .setAvailableCommands(commands.build())
            .setRepeatMode(repeat)
            .setShuffleModeEnabled(state.mode == PlayMode.SHUFFLE)
            .build()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        when (seekCommand) {
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> coordinator.skip(1)
            Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> coordinator.skip(-1)
            else -> if (positionMs != C.TIME_UNSET) coordinator.seek(positionMs)
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        coordinator.playWhenReady(playWhenReady)
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        coordinator.stop()
        return Futures.immediateVoidFuture()
    }

    fun refresh() = invalidateState()
}
