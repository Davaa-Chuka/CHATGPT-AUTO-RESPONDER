package mn.auto.responder

import org.junit.Assert.*
import org.junit.Test

class ProfileMessageTrackerTest {
    @Test fun firstObservationOnlyCreatesBaseline() {
        val r = ProfileMessageTracker.observe(ProfileMessageState(), "old question", "old answer", 2, 1000L)
        assertEquals(ProfileMessageEvent.BASELINE, r.event)
        assertEquals(0L, r.state.pendingSinceMs)
    }

    @Test fun newUserMessageStartsItsOwnPendingClock() {
        val baseline = ProfileMessageState("old", "answer", 1, baselineReady = true)
        val r = ProfileMessageTracker.observe(baseline, "new question", "answer", 2, 5000L)
        assertEquals(ProfileMessageEvent.NEW_USER_MESSAGE, r.event)
        assertEquals(5000L, r.state.pendingSinceMs)
        assertFalse(r.state.oneHourAlerted)
    }

    @Test fun assistantReplyClearsPendingState() {
        val pending = ProfileMessageState("question", "old answer", 1, 5000L, false, true)
        val r = ProfileMessageTracker.observe(pending, "question", "new answer", 1, 6000L)
        assertEquals(ProfileMessageEvent.ASSISTANT_REPLY, r.event)
        assertEquals(0L, r.state.pendingSinceMs)
    }

    @Test fun identicalTextWithHigherCountIsNewMessage() {
        val previous = ProfileMessageState("same", "answer", 1, baselineReady = true)
        val r = ProfileMessageTracker.observe(previous, "same", "answer", 2, 7000L)
        assertEquals(ProfileMessageEvent.NEW_USER_MESSAGE, r.event)
    }

    @Test fun oneHourAlertIsPerProfileState() {
        val a = ProfileMessageState("a", "", 1, 1000L, false, true)
        val b = ProfileMessageState("b", "", 1, 2000L, false, true)
        assertTrue(ProfileMessageTracker.shouldAlertOneHour(a, 3601000L))
        assertFalse(ProfileMessageTracker.shouldAlertOneHour(b, 3601000L))
    }

    @Test fun alertedStateDoesNotAlertTwice() {
        val s = ProfileMessageState("q", "", 1, 1000L, true, true)
        assertFalse(ProfileMessageTracker.shouldAlertOneHour(s, 9999999L))
    }
}
