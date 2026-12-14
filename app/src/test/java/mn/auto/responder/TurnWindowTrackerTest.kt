package mn.auto.responder

import org.junit.Assert.*
import org.junit.Test

class TurnWindowTrackerTest {
    private fun observe(s: ProfileMessageState, u: List<String>, a: List<String>, order: List<String>,
                        streaming: Boolean = false, text: String = "done", now: Long = 1000L) =
        TurnWindowTracker.observe(s, "3", text, u, a, order, streaming, now)

    @Test fun shrinkingWindowStillCompletesPendingUserTurn() {
        val before = observe(ProfileMessageState(), listOf("u1","u2","u3"), listOf("a1","a2","a3"),
            listOf("u1","a1","u2","a2","u3","a3"))!!.state
        val pending = observe(before, listOf("u1","u2","u3","u4"), listOf("a1","a2","a3"),
            listOf("u1","a1","u2","a2","u3","a3","u4"), true)!!.state
        val first = observe(pending, listOf("u3","u4"), listOf("a3","a4"),
            listOf("u3","a3","u4","a4"), text = "next")!!
        assertTrue(first.state.pendingAutoReplyText.isEmpty())
        val done = observe(first.state, listOf("u4"), listOf("a4"),
            listOf("u4","a4"), text = "next")!!
        assertEquals(ProfileMessageEvent.ASSISTANT_REPLY, done.event)
        assertEquals(4, done.state.lastUserCount)
        assertEquals(4, done.state.lastAssistantCount)
        assertEquals("a4", done.state.lastAssistantKey)
        val same = observe(done.state.copy(pendingAutoReplyText = ""), listOf("u4"), listOf("a4"),
            listOf("u4","a4"), text = "next")!!
        assertEquals(ProfileMessageEvent.NO_CHANGE, same.event)
        assertTrue(same.state.pendingAutoReplyText.isEmpty())
    }

    @Test fun disconnectedOrDuplicateKeysCannotAuthorizeSend() {
        val old = observe(ProfileMessageState(), listOf("u1"), listOf("a1"), listOf("u1","a1"))!!.state
        assertNull(observe(old, listOf("u9"), listOf("a9"), listOf("u9","a9")))
        assertNull(observe(old, listOf("u1","u1"), listOf("a1"), listOf("u1","a1","u1")))
    }

    @Test fun migrationDoesNotReplayExistingCompletedResponse() {
        val old = ProfileMessageState("3","old",200,baselineReady=true,lastAssistantCount=200)
        val next = observe(old,listOf("u1"),listOf("a1"),listOf("u1","a1"))!!
        assertEquals(ProfileMessageEvent.BASELINE,next.event)
        assertTrue(next.state.pendingAutoReplyText.isEmpty())
    }

    @Test fun previousAssistantAnchorsNewUserAfterOldUserDisappears() {
        val old = observe(ProfileMessageState(),listOf("u1"),listOf("a1"),listOf("u1","a1"))!!.state
        val next = observe(old,listOf("u2"),listOf("a1"),listOf("a1","u2"),true)!!
        assertEquals(2,next.state.lastUserCount)
        assertEquals("u2",next.state.lastUserKey)
    }

    @Test fun oldKeyMigrationNeverReplaysCompletedResponse() {
        val old = ProfileMessageState("3","old",50,baselineReady=true,lastAssistantCount=50,
            lastUserKey="old-u",lastAssistantKey="old-a")
        val u="v2:user:data-content-search-unit-key:u1"
        val a="v2:assistant:data-content-search-unit-key:a1"
        val migrated=TurnWindowTracker.migrateKeys(old,listOf(u,a))
        val result=observe(migrated,listOf(u),listOf(a),listOf(u,a))!!
        assertEquals(ProfileMessageEvent.BASELINE,result.event)
        assertTrue(result.state.pendingAutoReplyText.isEmpty())
        assertEquals(u,result.state.lastUserKey)
    }

    @Test fun failureReasonsDistinguishMissingDuplicateAndDisconnectedKeys() {
        val old=ProfileMessageState(lastUserKey="u1",lastAssistantKey="a1")
        assertEquals("missing_keys=1",TurnWindowTracker.failureReason(old,listOf(""),listOf("a2"),listOf("","a2")))
        assertEquals("duplicate_keys=1",TurnWindowTracker.failureReason(old,listOf("x"),listOf("x"),listOf("x","x")))
        assertEquals("anchor_missing",TurnWindowTracker.failureReason(old,listOf("u2"),listOf("a2"),listOf("u2","a2")))
        assertEquals("order_mismatch",TurnWindowTracker.failureReason(old,listOf("u1"),listOf("a1"),listOf("u1")))
    }
}
