package io.github.hspthinking.abmusic.domain.abloop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AbRangeTest {
    private val ready = AbRange(72_300, 102_800)
    private val active = ready.copy(enabled = true)

    @Test fun settingAOnlyAndBActivatesWithoutResumingPlayback() {
        assertEquals(AbRange(0), changed(AbRange(), AbEdit.SetA(0), 0).range)
        assertEquals(AbResult.Changed(AbRange(0, 500, true), 0, true), changed(AbRange(0), AbEdit.SetB(500), 500))
        assertEquals(AbStatus.ACTIVE, active.status)
        assertEquals(AbStatus.READY, ready.status)
    }

    @Test fun rejectsInvalidChangesAtMillisecondBoundaries() {
        val cases = listOf(
            Triple(AbRange(), AbEdit.SetB(1000), AbProblem.SET_A_FIRST),
            Triple(ready, AbEdit.SetA(-1), AbProblem.A_OUT_OF_RANGE),
            Triple(ready, AbEdit.SetA(239_501), AbProblem.A_OUT_OF_RANGE),
            Triple(ready, AbEdit.SetB(72_300), AbProblem.B_BEFORE_A),
            Triple(ready, AbEdit.SetB(72_799), AbProblem.TOO_SHORT),
            Triple(active, AbEdit.SetB(240_001), AbProblem.B_AFTER_END),
            Triple(AbRange(0), AbEdit.Enable(true), AbProblem.NEED_RANGE),
        )
        cases.forEach { (range, edit, problem) ->
            assertEquals(AbResult.Rejected(problem), editAb(range, edit, 240_000, true, 0, true))
        }
        assertEquals(AbResult.Rejected(AbProblem.UNAVAILABLE), editAb(ready, AbEdit.Enable(true), 0, false, 0, true))
        assertTrue(AbRange(239_500, 240_000, true).validFor(240_000))
        assertFalse(AbRange(239_500, 240_000, true).validFor(239_999))
    }

    @Test fun directAReplacesInvalidBButFineARejectsIt() {
        assertEquals(AbRange(102_500), changed(active, AbEdit.SetA(102_500), 90_000).range)
        assertEquals(AbResult.Rejected(AbProblem.TOO_SHORT), editAb(active, AbEdit.SetA(102_500, true), 240_000, true, 90_000, true))
        val surviving = changed(active, AbEdit.SetA(85_000), 76_000)
        assertEquals(AbRange(85_000, 102_800, true), surviving.range)
        assertEquals(85_000L, surviving.jumpTo)
    }

    @Test fun fineBPreservesDisabledStateAndFirstFineBAutoEnables() {
        assertEquals(AbResult.Changed(AbRange(72_300, 103_900)), changed(ready, AbEdit.SetB(103_900, true), 80_000))
        assertTrue(changed(AbRange(72_300), AbEdit.SetB(103_900, true), 80_000).range.enabled)
    }

    @Test fun enabledStateClampsSeekAndRestoresSavedPositionExclusively() {
        assertEquals(72_300L, active.clamp(30_000))
        assertEquals(102_799L, active.clamp(102_800))
        assertEquals(100_000L, active.clamp(100_000))
        assertEquals(102_800L, ready.clamp(102_800))
        assertEquals(72_300L, active.initialPosition(null, 240_000))
        assertEquals(72_300L, active.initialPosition(102_800, 240_000))
        assertEquals(80_000L, active.initialPosition(80_000, 240_000))
        assertEquals(120_000L, ready.initialPosition(120_000, 240_000))
    }

    @Test fun explicitToggleAndClearHaveSeparateOutcomes() {
        assertEquals(AbResult.Changed(ready, writesEnabled = true), changed(active, AbEdit.Enable(false), 90_000))
        assertEquals(AbResult.Changed(AbRange(), writesEnabled = true), changed(active, AbEdit.Clear, 90_000))
        assertEquals(72_300L, changed(ready, AbEdit.Enable(true), 90_000).jumpTo)
        assertNull(changed(ready, AbEdit.Enable(true), 90_000, false).jumpTo)
        assertEquals(72_300L, changed(ready, AbEdit.Enable(true), 120_000, false).jumpTo)
    }

    @Test fun fineTimeParserUsesExactMilliseconds() {
        assertEquals(72_300L, parseAbTime("01:12.3"))
        assertEquals(102_801L, parseAbTime("01:42.801"))
        assertEquals(3_600_010L, parseAbTime("1:00:00.01"))
        assertNull(parseAbTime("01:63.1"))
        assertNull(parseAbTime("00:03.0000"))
        assertNull(parseAbTime("9223372036854775807:00"))
        assertNull(parseAbTime(" "))
    }

    private fun changed(range: AbRange, edit: AbEdit, position: Long, jump: Boolean = true) =
        editAb(range, edit, 240_000, true, position, jump) as AbResult.Changed
}
