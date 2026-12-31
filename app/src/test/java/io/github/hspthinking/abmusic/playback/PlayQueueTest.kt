package io.github.hspthinking.abmusic.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayQueueTest {
    private val queue = PlayQueue(listOf("x", "y", "z"), listOf("y", "z", "x"))

    @Test fun ordinaryModesKeepTrackOrderAndManualSkipping() {
        assertEquals("y", queue.neighbor("x", 1, PlayMode.ORDER))
        assertEquals("y", queue.neighbor("x", 1, PlayMode.ONE))
        assertNull(queue.neighbor("z", 1, PlayMode.ORDER))
        assertEquals("x", queue.neighbor("z", 1, PlayMode.LIST))
        assertEquals("z", queue.neighbor("x", -1, PlayMode.LIST))
    }

    @Test fun shuffleUsesIndependentOrder() {
        assertEquals("z", queue.neighbor("y", 1, PlayMode.SHUFFLE))
        assertEquals("z", queue.neighbor("x", -1, PlayMode.SHUFFLE))
        assertEquals("x", queue.neighbor("y", -1, PlayMode.ORDER))
        assertNull(PlayQueue(listOf("x")).neighbor("x", 1, PlayMode.LIST))
    }
}
