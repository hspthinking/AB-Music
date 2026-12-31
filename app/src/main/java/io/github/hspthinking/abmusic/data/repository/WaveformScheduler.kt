package io.github.hspthinking.abmusic.data.repository

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import io.github.hspthinking.abmusic.BuildConfig
import io.github.hspthinking.abmusic.data.local.MusicDao
import io.github.hspthinking.abmusic.data.local.Song
import io.github.hspthinking.abmusic.data.local.SongSource
import io.github.hspthinking.abmusic.playback.PlayMode
import io.github.hspthinking.abmusic.playback.PlaybackState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal data class WaveformWorkStatus(
    val ready: Int = 0, val pending: Int = 0, val failed: Int = 0, val limited: Boolean = false,
)

internal fun waveformQueueNeighbors(queue: List<String>, current: String, mode: PlayMode): List<String> {
    val index = queue.indexOf(current)
    if (index < 0) return emptyList()
    return (1..2).mapNotNull { offset ->
        val next = index + offset
        if (mode == PlayMode.LIST && queue.size > 1) queue[next % queue.size] else queue.getOrNull(next)
    }.filter { it != current }.distinct()
}

internal class WaveformScheduler(
    private val context: Context,
    private val repository: WaveformRepository,
    dao: MusicDao,
    playback: StateFlow<PlaybackState>,
    settings: SettingsRepository,
    scope: CoroutineScope,
) {
    private val mutableFrames = MutableStateFlow<Map<String, WaveformFrame>>(emptyMap())
    val frames: StateFlow<Map<String, WaveformFrame>> = mutableFrames
    private val mutableStatus = MutableStateFlow(WaveformWorkStatus())
    val status: StateFlow<WaveformWorkStatus> = mutableStatus

    private val power = context.getSystemService(PowerManager::class.java)
    private val permitted = MutableStateFlow(backgroundAllowed())
    private val refresh = MutableStateFlow(0)
    private val completed = mutableMapOf<String, IndexedSong>()
    private val failed = mutableMapOf<String, FailedWork>()
    private var lastRefresh = -1

    init {
        ContextCompat.registerReceiver(context, object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                permitted.value = backgroundAllowed()
            }
        }, IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_DEVICE_STORAGE_LOW)
            addAction(Intent.ACTION_DEVICE_STORAGE_OK)
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        }, ContextCompat.RECEIVER_NOT_EXPORTED)
        scope.launch {
            while (isActive) {
                delay(RETRY_DELAY_MS)
                recheck()
            }
        }
        val catalog = combine(dao.observeSongs().distinctUntilChanged(), dao.observeAvailableSources().distinctUntilChanged()) { songs, sources ->
            val indexed = sources.groupBy(SongSource::songId)
            songs.associate { song -> song.songId to IndexedSong(song, indexed[song.songId].orEmpty()) }
        }.distinctUntilChanged()
        val focus = playback.map { state ->
            state.song?.let { song ->
                Focus(song.songId, state.sourceUri, state.durationMs,
                    waveformQueueNeighbors(state.queue.map(Song::songId), song.songId, state.mode))
            }
        }.distinctUntilChanged()
        val policy = combine(settings.settings.map { it.detailSeekbarStyle }.distinctUntilChanged(), permitted, refresh, ::Policy)
        scope.launch {
            combine(catalog, focus, policy, ::Plan).collectLatest { plan -> execute(plan) }
        }
    }

    fun recheck() {
        permitted.value = backgroundAllowed()
        refresh.update { it + 1 }
    }

    private suspend fun execute(plan: Plan) {
        if (lastRefresh != plan.policy.refresh) {
            lastRefresh = plan.policy.refresh
            repository.refreshBudget()
            failed.entries.removeAll { it.value.reason == WaveformFailure.ACCESS }
        }
        completed.entries.removeAll { (id, entry) -> plan.catalog[id] != entry }
        failed.entries.removeAll { (id, entry) -> plan.catalog[id] != entry.song }
        mutableFrames.update { frames ->
            frames.filter { (id, frame) ->
                plan.catalog[id]?.let { it.song.fingerprint == frame.fingerprint && frame.source in it.sources } == true
            }
        }

        val focus = plan.focus
        val priority = listOfNotNull(focus?.id) + focus?.next.orEmpty()
        var limited = plan.policy.style == SeekbarStyle.LINEAR || !plan.policy.permitted
        fun publishStatus() {
            mutableStatus.value = WaveformWorkStatus(
                completed.size, (plan.catalog.size - completed.size - failed.size).coerceAtLeast(0), failed.size, limited,
            )
        }
        publishStatus()

        for ((index, id) in priority.withIndex()) {
            val item = plan.catalog[id] ?: continue
            val current = focus?.takeIf { it.id == id }
            val wave = runWork(item, current, background = false, priority = index.coerceAtMost(1))
            if (wave != null) {
                mutableFrames.update { frames ->
                    (frames - id + (id to wave)).entries.toList().takeLast(8).associate { it.toPair() }
                }
            } else if (failed[id]?.reason == WaveformFailure.ACCESS) {
                mutableFrames.update { it - id }
            }
            publishStatus()
        }
        if (limited) return
        for ((id, item) in plan.catalog) {
            currentCoroutineContext().ensureActive()
            if (id in priority || completed[id] == item) continue
            if (!backgroundAllowed()) {
                limited = true
                break
            }
            runWork(item, null, background = true, priority = 3) { limited = true }
            publishStatus()
        }
        publishStatus()
    }

    private suspend fun runWork(
        item: IndexedSong, focus: Focus?, background: Boolean, priority: Int, deferred: () -> Unit = {},
    ): WaveformFrame? {
        val id = item.song.songId
        val existingFailure = failed[id]
        if (existingFailure != null && existingFailure.uri == focus?.uri &&
            SystemClock.elapsedRealtime() < existingFailure.retryAt
        ) return null
        failed.remove(id)
        val sources = if (focus?.uri == null) item.sources else item.sources.filter { it.uri == focus.uri }
        val indexedDuration = item.song.durationMs
        val actualDuration = focus?.duration ?: 0
        val duration = when {
            actualDuration <= 0 || similarWaveDuration(indexedDuration, actualDuration) -> indexedDuration
            else -> actualDuration
        }
        if (duration <= 0 || sources.isEmpty()) {
            failed[id] = FailedWork(item, focus?.uri, WaveformFailure.ACCESS)
            return null
        }
        val memory = mutableFrames.value[id]
        var reason = WaveformFailure.ACCESS
        var postponed = false
        for (source in sources) {
            val result = repository.prepare(item.song, source, duration, background)
            currentCoroutineContext().ensureActive()
            when (result) {
                is WaveformResult.Ready -> {
                    if (result.persistent) completed[id] = item
                    if (BuildConfig.DEBUG) Log.d("ABWaveSchedule", "priority=$priority ready persisted=${result.persistent}")
                    return memory?.takeIf { it.source == source && it.durationMs == duration &&
                        it.fingerprint == item.song.fingerprint && it.rms.contentEquals(result.frame.rms)
                    } ?: result.frame
                }
                is WaveformResult.Failed -> reason = result.reason
                WaveformResult.Deferred -> postponed = true
            }
        }
        completed.remove(id)
        if (postponed) deferred() else failed[id] = FailedWork(item, focus?.uri, reason)
        return null
    }

    private fun backgroundAllowed(): Boolean {
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val status = battery?.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, 100)?.coerceAtLeast(1) ?: 100
        return (charging || level < 0 || level * 100 / scale > 15) && power?.isPowerSaveMode != true &&
            (power?.currentThermalStatus ?: 0) < PowerManager.THERMAL_STATUS_SEVERE &&
            context.cacheDir.usableSpace >= MIN_BACKGROUND_STORAGE_BYTES
    }

    private data class IndexedSong(val song: Song, val sources: List<SongSource>)
    private data class Focus(val id: String, val uri: String?, val duration: Long, val next: List<String>)
    private data class Policy(val style: SeekbarStyle, val permitted: Boolean, val refresh: Int)
    private data class Plan(val catalog: Map<String, IndexedSong>, val focus: Focus?, val policy: Policy)
    private data class FailedWork(val song: IndexedSong, val uri: String?, val reason: WaveformFailure) {
        val retryAt = SystemClock.elapsedRealtime() + RETRY_DELAY_MS
    }

    private companion object { const val RETRY_DELAY_MS = 5 * 60_000L }
}
