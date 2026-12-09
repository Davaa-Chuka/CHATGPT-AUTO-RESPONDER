package mn.auto.responder

import org.junit.Assert.*
import org.junit.Test

class ProfileMessageTrackerTest {
    @Test fun firstObservationOnlyCreatesBaseline() {
        val r = ProfileMessageTracker.observe(ProfileMessageState(), "old question", "old answer", 2, 1000L)
        assertEquals(ProfileMessageEvent.BASELINE, r.event)
        assertEquals(0L, r.state.pendingSinceMs)
        assertTrue(r.state.pendingAutoReplyText.isEmpty())
    }

    @Test fun newUserMessageStartsItsOwnPendingClock() {
        val baseline = ProfileMessageState("old", "answer", 1, baselineReady = true)
        val r = ProfileMessageTracker.observe(baseline, "new question", "answer", 2, 5000L)
        assertEquals(ProfileMessageEvent.NEW_USER_MESSAGE, r.event)
        assertEquals(5000L, r.state.pendingSinceMs)
        assertFalse(r.state.oneHourAlerted)
    }

    @Test fun assistantReplyRequiresTwoStableObservations() {
        val pending = ProfileMessageState("question", "old answer", 1, 5000L, false, true)
        val first = ProfileMessageTracker.observe(pending, "question", "new answer", 1, 6000L)
        assertEquals(ProfileMessageEvent.NO_CHANGE, first.event)
        assertEquals("new answer", first.state.assistantCandidateText)
        assertTrue(first.state.pendingAutoReplyText.isEmpty())

        val second = ProfileMessageTracker.observe(first.state, "question", "new answer", 1, 11000L)
        assertEquals(ProfileMessageEvent.ASSISTANT_REPLY, second.event)
        assertEquals(0L, second.state.pendingSinceMs)
        assertEquals("new answer", second.state.pendingAutoReplyText)
        assertTrue(second.state.assistantCandidateText.isEmpty())
    }

    @Test fun assistantReplyIsNotLostWhenBothTurnsChangeBetweenPolls() {
        val previous = ProfileMessageState("old question", "old answer", 1, baselineReady = true)
        val first = ProfileMessageTracker.observe(previous, "new question", "new answer", 2, 9000L)
        assertEquals(ProfileMessageEvent.NEW_USER_MESSAGE, first.event)
        assertEquals("new question", first.state.lastUserText)
        assertEquals("new answer", first.state.assistantCandidateText)

        val second = ProfileMessageTracker.observe(first.state, "new question", "new answer", 2, 14000L)
        assertEquals(ProfileMessageEvent.ASSISTANT_REPLY, second.event)
        assertEquals("new answer", second.state.pendingAutoReplyText)
    }

    @Test fun assistantChangeWithoutPendingUserTurnNeverQueuesAutoReply() {
        val baseline = ProfileMessageState("question", "old answer", 1, baselineReady = true)
        val first = ProfileMessageTracker.observe(baseline, "question", "rehydrated answer", 1, 6000L)
        assertEquals(ProfileMessageEvent.NO_CHANGE, first.event)
        val second = ProfileMessageTracker.observe(first.state, "question", "rehydrated answer", 1, 11000L)
        assertEquals(ProfileMessageEvent.NO_CHANGE, second.event)
        assertTrue(second.state.pendingAutoReplyText.isEmpty())
        assertEquals("rehydrated answer", second.state.lastAssistantText)
    }

    @Test fun changingPartialAssistantTextResetsStabilityCandidate() {
        val baseline = ProfileMessageState("question", "old answer", 1, baselineReady = true)
        val first = ProfileMessageTracker.observe(baseline, "question", "partial", 1, 6000L)
        val second = ProfileMessageTracker.observe(first.state, "question", "partial plus more", 1, 9000L)
        assertEquals(ProfileMessageEvent.NO_CHANGE, second.event)
        assertEquals("partial plus more", second.state.assistantCandidateText)
        assertTrue(second.state.pendingAutoReplyText.isEmpty())
    }

    @Test fun identicalTextWithHigherCountIsNewMessage() {
        val previous = ProfileMessageState("same", "answer", 1, baselineReady = true)
        val r = ProfileMessageTracker.observe(previous, "same", "answer", 2, 7000L)
        assertEquals(ProfileMessageEvent.NEW_USER_MESSAGE, r.event)
    }

    @Test fun ownAutomaticThreeEchoDoesNotStartAnotherReplyCycle() {
        val afterAutomaticSend = ProfileMessageState(
            lastUserText = "question",
            lastAssistantText = "assistant answer",
            lastUserCount = 2,
            baselineReady = true,
            lastAutoReplyAssistantText = "assistant answer"
        )

        val echo = ProfileMessageTracker.observe(
            afterAutomaticSend, "3", "assistant answer", 3, 15000L
        )
        assertEquals(ProfileMessageEvent.NO_CHANGE, echo.event)
        assertEquals("3", echo.state.lastUserText)
        assertEquals(3, echo.state.lastUserCount)
        assertEquals(0L, echo.state.pendingSinceMs)
        assertTrue(echo.state.lastAutoReplyAssistantText.isEmpty())

        // ChatGPT may acknowledge the automatic "3". With no pending user turn,
        // that acknowledgement must not queue another automatic "3".
        val acknowledgement = ProfileMessageTracker.observe(
            echo.state, "3", "acknowledgement", 3, 20000L
        )
        assertEquals(ProfileMessageEvent.NO_CHANGE, acknowledgement.event)
        assertTrue(acknowledgement.state.pendingAutoReplyText.isEmpty())
    }

    @Test fun serviceRestartClearsUnsentAutomaticReplyToPreventStaleReplay() {
        val saved = ProfileMessageState(
            lastUserText = "question", lastAssistantText = "answer", lastUserCount = 2,
            pendingSinceMs = 0L, baselineReady = true, pendingAutoReplyText = "answer",
            autoReplyAttempts = 2, assistantCandidateText = "partial"
        )
        val restored = ProfileMessageTracker.afterServiceRestart(saved)
        assertTrue(restored.pendingAutoReplyText.isEmpty())
        assertEquals(0, restored.autoReplyAttempts)
        assertTrue(restored.assistantCandidateText.isEmpty())
        assertEquals("answer", restored.lastAssistantText)
        assertTrue(restored.baselineReady)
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