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

    @Test fun ownAutomaticThreeEchoStartsNextWorkCycleWithoutDuplicateSend() {
        val sent = ProfileMessageState(
            lastUserText = "question", lastAssistantText = "assistant answer",
            lastUserCount = 2, baselineReady = true,
            lastAutoReplyAssistantText = "assistant answer"
        )
        val echo = ProfileMessageTracker.observe(sent, "3", "assistant answer", 3, 15000L)
        assertEquals(ProfileMessageEvent.NEW_USER_MESSAGE, echo.event)
        assertEquals(15000L, echo.state.pendingSinceMs)
        assertTrue(echo.state.pendingAutoReplyText.isEmpty())
        assertTrue(echo.state.lastAutoReplyAssistantText.isEmpty())
        val unchanged = ProfileMessageTracker.observe(echo.state, "3", "assistant answer", 3, 16000L)
        assertTrue(unchanged.state.pendingAutoReplyText.isEmpty())
        val first = ProfileMessageTracker.observe(unchanged.state, "3", "next completed work", 3, 20000L)
        assertTrue(first.state.pendingAutoReplyText.isEmpty())
        val second = ProfileMessageTracker.observe(first.state, "3", "next completed work", 3, 25000L)
        assertEquals(ProfileMessageEvent.ASSISTANT_REPLY, second.event)
        assertEquals("next completed work", second.state.pendingAutoReplyText)
    }

    @Test fun automaticEchoAndNewAnswerBetweenPollsRemainDetectable() {
        val sent = ProfileMessageState("3", "old work", 2, baselineReady = true,
            lastAutoReplyAssistantText = "old work")
        val echo = ProfileMessageTracker.observe(sent, "3", "next work", 3, 15000L)
        val stable = ProfileMessageTracker.observe(echo.state, "3", "next work", 3, 20000L)
        assertEquals(ProfileMessageEvent.ASSISTANT_REPLY, stable.event)
        assertEquals("next work", stable.state.pendingAutoReplyText)
    }

    @Test fun independentChatsContinueTheirOwnCycles() {
        val a = ProfileMessageState("3", "A old", 2, baselineReady = true,
            lastAutoReplyAssistantText = "A old")
        val b = ProfileMessageState("3", "B old", 7, baselineReady = true,
            lastAutoReplyAssistantText = "B old")
        val aEcho = ProfileMessageTracker.observe(a, "3", "A new", 3, 10000L)
        val bEcho = ProfileMessageTracker.observe(b, "3", "B new", 8, 11000L)
        val aDone = ProfileMessageTracker.observe(aEcho.state, "3", "A new", 3, 15000L)
        val bDone = ProfileMessageTracker.observe(bEcho.state, "3", "B new", 8, 16000L)
        assertEquals("A new", aDone.state.pendingAutoReplyText)
        assertEquals("B new", bDone.state.pendingAutoReplyText)
        assertEquals(3, aDone.state.lastUserCount)
        assertEquals(8, bDone.state.lastUserCount)
    }

    @Test fun newManualMessageInvalidatesPreviouslyQueuedSend() {
        val queued = ProfileMessageState("3", "old answer", 2, baselineReady = true,
            pendingAutoReplyText = "old answer")
        val updated = ProfileMessageTracker.observe(queued, "manual message", "old answer", 3, 20000L)
        assertTrue(updated.state.pendingAutoReplyText.isEmpty())
        assertEquals(ProfileMessageEvent.NEW_USER_MESSAGE, updated.event)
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

    @Test fun streamingFirstObservationArmsNextCompletedAnswer() {
        val streaming = ProfileMessageTracker.observeStreaming(ProfileMessageState(), "3", 4, 1000L)
        assertEquals(1000L, streaming.state.pendingSinceMs)
        assertTrue(streaming.state.pendingAutoReplyText.isEmpty())
        val first = ProfileMessageTracker.observe(streaming.state, "3", "done", 4, 5000L)
        val second = ProfileMessageTracker.observe(first.state, "3", "done", 4, 8000L)
        assertEquals(ProfileMessageEvent.ASSISTANT_REPLY, second.event)
    }

    @Test fun streamingCannotQueuePartialOrPreviouslyQueuedReply() {
        val old = ProfileMessageState("3", "old answer", 4, baselineReady = true,
            pendingAutoReplyText = "old answer", assistantCandidateText = "partial")
        val result = ProfileMessageTracker.observeStreaming(old, "3", 5, 1000L)
        assertEquals(ProfileMessageEvent.NEW_USER_MESSAGE, result.event)
        assertTrue(result.state.pendingAutoReplyText.isEmpty())
        assertTrue(result.state.assistantCandidateText.isEmpty())
    }

    @Test fun truncatedDomDoesNotRewindUserCountOrQueueReply() {
        val old = ProfileMessageState("3", "old", 8, 1000L, baselineReady = true,
            assistantCandidateText = "partial")
        val truncated = ProfileMessageTracker.observe(old, "earlier", "partial", 3, 2000L)
        assertEquals(8, truncated.state.lastUserCount)
        assertEquals("3", truncated.state.lastUserText)
        assertTrue(truncated.state.pendingAutoReplyText.isEmpty())
        assertTrue(truncated.state.assistantCandidateText.isEmpty())
    }

    @Test fun newUserTurnCannotReusePreviousAssistantCandidate() {
        val old = ProfileMessageState("3", "old answer", 4, 1000L,
            baselineReady = true, assistantCandidateText = "candidate")
        val next = ProfileMessageTracker.observe(old, "new question", "candidate", 5, 2000L)
        assertEquals(ProfileMessageEvent.NEW_USER_MESSAGE, next.event)
        assertTrue(next.state.pendingAutoReplyText.isEmpty())
        assertEquals(2000L, next.state.pendingSinceMs)
    }

    @Test fun identicalNewAssistantTextIsDetectedByIncreasedTurnCount() {
        val baseline = ProfileMessageTracker.observe(ProfileMessageState(), "3", "done", 1, 1000L, 1).state
        val pending = ProfileMessageTracker.observeStreaming(baseline, "3", 2, 2000L).state
        val first = ProfileMessageTracker.observe(pending, "3", "done", 2, 3000L, 2)
        assertTrue(first.state.pendingAutoReplyText.isEmpty())
        val second = ProfileMessageTracker.observe(first.state, "3", "done", 2, 4000L, 2)
        assertEquals(ProfileMessageEvent.ASSISTANT_REPLY, second.event)
        assertEquals(2, second.state.lastAssistantCount)
        assertEquals("done", second.state.pendingAutoReplyText)
    }

    @Test fun truncatedAssistantCountDoesNotQueueReply() {
        val pending = ProfileMessageState("3", "done", 4, 1000L, baselineReady = true, lastAssistantCount = 3)
        val r = ProfileMessageTracker.observe(pending, "3", "old answer", 4, 2000L, 2)
        assertTrue(r.state.pendingAutoReplyText.isEmpty())
        assertEquals(3, r.state.lastAssistantCount)
    }

    @Test fun changingAssistantCountRequiresAnotherStableObservation() {
        val pending = ProfileMessageState("3", "old", 4, 1000L, baselineReady = true, lastAssistantCount = 2)
        val first = ProfileMessageTracker.observe(pending, "3", "done", 4, 2000L, 3)
        val second = ProfileMessageTracker.observe(first.state, "3", "done", 4, 3000L, 4)
        assertTrue(second.state.pendingAutoReplyText.isEmpty())
        val third = ProfileMessageTracker.observe(second.state, "3", "done", 4, 4000L, 4)
        assertEquals(ProfileMessageEvent.ASSISTANT_REPLY, third.event)
    }

    @Test fun completedAssistantDoesNotCancelUnconfirmedAutomaticReplyClock() {
        val pending = ProfileMessageState("3", "old", 2, 1000L, baselineReady = true)
        val first = ProfileMessageTracker.observe(pending, "3", "done", 2, 2000L)
        val done = ProfileMessageTracker.observe(first.state, "3", "done", 2, 3000L).state
        assertEquals(0L, done.pendingSinceMs)
        assertEquals(1000L, done.autoReplyDueSinceMs)
        assertFalse(ProfileMessageTracker.shouldAlertOneHour(done, 3600999L))
        assertTrue(ProfileMessageTracker.shouldAlertOneHour(done, 3601000L))
    }

    @Test fun unconfirmedSendSurvivesRestartForAlertButNotReplay() {
        val s = ProfileMessageState("3", "done", 2, baselineReady = true,
            pendingAutoReplyText = "done", autoReplyDueSinceMs = 1000L)
        val restored = ProfileMessageTracker.afterServiceRestart(s)
        assertTrue(restored.pendingAutoReplyText.isEmpty())
        assertTrue(ProfileMessageTracker.shouldAlertOneHour(restored, 3601000L))
    }

    @Test fun confirmedEchoStartsNewClockAndClearsPreviousReplyDue() {
        val sent = ProfileMessageState("3", "done", 2, baselineReady = true,
            lastAutoReplyAssistantText = "done", autoReplyDueSinceMs = 1000L)
        val echo = ProfileMessageTracker.observeStreaming(sent, "3", 3, 5000L).state
        assertEquals(0L, echo.autoReplyDueSinceMs)
        assertEquals(5000L, echo.pendingSinceMs)
        assertFalse(ProfileMessageTracker.shouldAlertOneHour(echo, 3601000L))
    }

    @Test fun intentionalSkipDoesNotTriggerFailureAlert() {
        val due = ProfileMessageState("3", "done", 2, baselineReady = true,
            pendingAutoReplyText = "done", autoReplyDueSinceMs = 1000L)
        val skipped = ProfileMessageTracker.skipAutomaticReply(due)
        assertTrue(skipped.pendingAutoReplyText.isEmpty())
        assertFalse(ProfileMessageTracker.shouldAlertOneHour(skipped, 9999999L))
    }

    @Test fun alertBeforeCompletionIsNotRepeatedAfterCompletion() {
        val pending = ProfileMessageState("3", "old", 2, 1000L, true, true)
        val first = ProfileMessageTracker.observe(pending, "3", "done", 2, 3601000L)
        val done = ProfileMessageTracker.observe(first.state, "3", "done", 2, 3602000L).state
        assertFalse(ProfileMessageTracker.shouldAlertOneHour(done, 9999999L))
    }
}