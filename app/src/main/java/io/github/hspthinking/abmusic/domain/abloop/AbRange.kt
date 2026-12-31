package io.github.hspthinking.abmusic.domain.abloop

const val MIN_AB_MS = 500L

enum class AbStatus { EMPTY, A_ONLY, READY, ACTIVE }
enum class AbProblem { UNAVAILABLE, SET_A_FIRST, A_OUT_OF_RANGE, B_BEFORE_A, TOO_SHORT, B_AFTER_END, NEED_RANGE }

data class AbRange(val aMs: Long? = null, val bMs: Long? = null, val enabled: Boolean = false) {
    val status: AbStatus get() = when {
        aMs == null -> AbStatus.EMPTY
        bMs == null -> AbStatus.A_ONLY
        enabled -> AbStatus.ACTIVE
        else -> AbStatus.READY
    }

    fun contains(position: Long) = aMs != null && bMs != null && position >= aMs && position < bMs

    fun validFor(duration: Long): Boolean = when {
        aMs == null -> bMs == null && !enabled
        aMs < 0 || duration < MIN_AB_MS || aMs > duration - MIN_AB_MS -> false
        bMs == null -> !enabled
        else -> bMs <= duration && bMs >= aMs + MIN_AB_MS
    }

    fun clamp(position: Long): Long = if (enabled && aMs != null && bMs != null) {
        position.coerceIn(aMs, bMs - 1)
    } else position

    fun initialPosition(savedPosition: Long?, duration: Long): Long {
        val position = (savedPosition ?: 0L).coerceIn(0, duration.coerceAtLeast(0))
        if (!enabled) return position
        return position.takeIf { savedPosition != null && contains(it) } ?: checkNotNull(aMs)
    }
}

sealed interface AbEdit {
    data class SetA(val position: Long, val fine: Boolean = false) : AbEdit
    data class SetB(val position: Long, val fine: Boolean = false) : AbEdit
    data class Enable(val enabled: Boolean) : AbEdit
    data object Clear : AbEdit
}

sealed interface AbResult {
    data class Changed(val range: AbRange, val jumpTo: Long? = null, val writesEnabled: Boolean = false) : AbResult
    data class Rejected(val problem: AbProblem) : AbResult
}

fun editAb(
    current: AbRange,
    edit: AbEdit,
    duration: Long,
    seekable: Boolean,
    position: Long,
    jumpOnEnable: Boolean,
): AbResult {
    if (edit == AbEdit.Clear) return AbResult.Changed(AbRange(), writesEnabled = true)
    if (edit == AbEdit.Enable(false)) return AbResult.Changed(current.copy(enabled = false), writesEnabled = true)
    if (!seekable || duration <= 0) return AbResult.Rejected(AbProblem.UNAVAILABLE)
    val candidate: AbRange
    val activation: Boolean
    val writesEnabled: Boolean

    when (edit) {
        AbEdit.Clear -> error("Clear handled before media validation")
        is AbEdit.SetA -> {
            if (duration < MIN_AB_MS || edit.position !in 0..duration - MIN_AB_MS) {
                return AbResult.Rejected(AbProblem.A_OUT_OF_RANGE)
            }
            val changed = current.copy(aMs = edit.position)
            val droppedB = current.bMs != null && !changed.validFor(duration)
            if (droppedB && edit.fine) return AbResult.Rejected(bProblem(edit.position, current.bMs, duration) ?: AbProblem.TOO_SHORT)
            candidate = if (droppedB) AbRange(aMs = edit.position) else changed
            activation = false
            writesEnabled = droppedB
        }
        is AbEdit.SetB -> {
            bProblem(current.aMs, edit.position, duration)?.let { return AbResult.Rejected(it) }
            activation = !edit.fine || current.bMs == null
            candidate = current.copy(bMs = edit.position, enabled = activation || current.enabled)
            writesEnabled = activation
        }
        is AbEdit.Enable -> {
            if (current.bMs == null || !current.validFor(duration)) return AbResult.Rejected(AbProblem.NEED_RANGE)
            candidate = current.copy(enabled = true)
            activation = !current.enabled
            writesEnabled = true
        }
    }

    val jump = if (candidate.enabled && ((activation && jumpOnEnable) || !candidate.contains(position))) candidate.aMs else null
    return AbResult.Changed(candidate, jump, writesEnabled)
}

private fun bProblem(a: Long?, b: Long?, duration: Long): AbProblem? = when {
    a == null -> AbProblem.SET_A_FIRST
    b == null -> AbProblem.NEED_RANGE
    b <= a -> AbProblem.B_BEFORE_A
    b > duration -> AbProblem.B_AFTER_END
    b - a < MIN_AB_MS -> AbProblem.TOO_SHORT
    else -> null
}

fun parseAbTime(input: String): Long? {
    val parts = input.trim().split(':')
    if (parts.size !in 2..3 || parts.any { it.isEmpty() }) return null
    val seconds = parts.last().split('.')
    if (seconds.size !in 1..2 || seconds.any { segment -> segment.isEmpty() || segment.any { it !in '0'..'9' } }) return null
    val secondPart = seconds[0].toLongOrNull()?.takeIf { it < 60 } ?: return null
    val fraction = seconds.getOrNull(1)?.let { if (it.length > 3) return null else it.padEnd(3, '0').toLong() } ?: 0
    val minutes = parts[parts.lastIndex - 1].toLongOrNull()?.takeIf { it >= 0 && (parts.size == 2 || it < 60) } ?: return null
    val hours = if (parts.size == 3) parts[0].toLongOrNull()?.takeIf { it >= 0 } ?: return null else 0
    return runCatching {
        val whole = Math.addExact(Math.multiplyExact(hours, 3_600L), Math.multiplyExact(minutes, 60L))
        Math.addExact(Math.multiplyExact(Math.addExact(whole, secondPart), 1_000L), fraction)
    }.getOrNull()
}
