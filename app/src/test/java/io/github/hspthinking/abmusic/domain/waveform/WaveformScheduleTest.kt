package io.github.hspthinking.abmusic.domain.waveform

import io.github.hspthinking.abmusic.data.repository.waveformQueueNeighbors
import io.github.hspthinking.abmusic.playback.PlayMode
import org.junit.Assert.assertEquals
import org.junit.Test

class WaveformScheduleTest {
    @Test fun warmsTheNextTwoInEffectiveOrderAndWrapsOnlyListRepeat() {
        val order = listOf("a", "b", "c", "d")
        assertEquals(listOf("b", "c"), waveformQueueNeighbors(order, "a", PlayMode.ORDER))
        assertEquals(listOf("d"), waveformQueueNeighbors(order, "c", PlayMode.ORDER))
        assertEquals(listOf("a", "b"), waveformQueueNeighbors(order, "d", PlayMode.LIST))
        assertEquals(listOf("d", "a"), waveformQueueNeighbors(listOf("b", "d", "a", "c"), "b", PlayMode.SHUFFLE))
        assertEquals(listOf("b"), waveformQueueNeighbors(listOf("a", "b"), "a", PlayMode.LIST))
        assertEquals(emptyList<String>(), waveformQueueNeighbors(listOf("a"), "a", PlayMode.LIST))
        assertEquals(emptyList<String>(), waveformQueueNeighbors(order, "missing", PlayMode.ORDER))
    }
}
