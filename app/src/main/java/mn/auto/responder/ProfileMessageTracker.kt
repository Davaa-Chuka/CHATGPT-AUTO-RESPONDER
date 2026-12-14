package mn.auto.responder

/**
 * Independent message state for one registered conversation.
 * A separate instance must be retained for every profile URL.
 */
data class ProfileMessageState(
    val lastUserText: String = "",
    val lastAssistantText: String = "",
    val lastUserCount: Int = 0,
    val pendingSinceMs: Long = 0L,
    val oneHourAlerted: Boolean = false,
    val baselineReady: Boolean = false,
    val pendingAutoReplyText: String = "",
    val lastAutoReplyAssistantText: String = "",
    val autoReplyAttempts: Int = 0,
    val assistantCandidateText: String = "",
    val lastAssistantCount: Int = -1,
    val assistantCandidateCount: Int = -1,
    val autoReplyDueSinceMs: Long = 0L,
    val lastUserKey: String = "",
    val lastAssistantKey: String = "",
    val assistantCandidateKey: String = ""
)

enum class ProfileMessageEvent { BASELINE, NEW_USER_MESSAGE, ASSISTANT_REPLY, NO_CHANGE }

/** Pure state transition; safe to unit-test without Android/WebView. */
object ProfileMessageTracker {
    data class Result(val state: ProfileMessageState, val event: ProfileMessageEvent)

    fun observe(
        previous: ProfileMessageState,
        userText: String,
        assistantText: String,
        userCount: Int,
        nowMs: Long,
        assistantCount: Int = -1
    ): Result {
        val user = userText.trim()
        val assistant = assistantText.trim()

        // A truncated or temporarily empty DOM is not a new conversation turn.
        if (userCount <= 0 || user.isBlank() ||
            (previous.baselineReady && userCount < previous.lastUserCount) ||
            (assistantCount >= 0 && previous.lastAssistantCount >= 0 && assistantCount < previous.lastAssistantCount)) {
            return Result(previous.copy(assistantCandidateText = "", pendingAutoReplyText = "", autoReplyAttempts = 0),
                ProfileMessageEvent.NO_CHANGE)
        }

        if (!previous.baselineReady) {
            return Result(
                previous.copy(
                    lastUserText = user,
                    lastAssistantText = assistant,
                    lastAssistantCount = assistantCount,
                    lastUserCount = userCount,
                    baselineReady = true,
                    assistantCandidateText = ""
                ),
                ProfileMessageEvent.BASELINE
            )
        }

        val newAssistantTurn = assistantCount >= 0 && previous.lastAssistantCount >= 0 &&
            assistantCount > previous.lastAssistantCount
        val assistantChanged = assistant.isNotBlank() &&
            (assistant != previous.lastAssistantText || newAssistantTurn)

        // A confirmed new automatic 3 is a new work cycle, not a duplicate of
        // the previous assistant response. Do not queue a send for the echo itself.
        val isAutomaticThreeEcho =
            previous.lastAutoReplyAssistantText.isNotBlank() &&
            user == "3" &&
            userCount == previous.lastUserCount + 1
        if (isAutomaticThreeEcho) {
            return Result(
                previous.copy(
                    lastUserText = user,
                    lastUserCount = userCount,
                    pendingSinceMs = nowMs,
                    autoReplyDueSinceMs = 0L,
                    oneHourAlerted = false,
                    pendingAutoReplyText = "",
                    autoReplyAttempts = 0,
                    lastAutoReplyAssistantText = "",
                    assistantCandidateText = if (assistantChanged) assistant else "",
                    assistantCandidateCount = if (assistantChanged) assistantCount else -1
                ),
                ProfileMessageEvent.NEW_USER_MESSAGE
            )
        }

        val newUser = user.isNotBlank() &&
            (user != previous.lastUserText || userCount > previous.lastUserCount)

        if (assistantChanged) {
            // Require the exact same completed assistant text on two separate polls.
            // This protects against sending "3" in response to a still-growing answer
            // if the site's streaming indicator is absent or changes.
            if (!newUser && assistant == previous.assistantCandidateText &&
                assistantCount == previous.assistantCandidateCount) {
                // Never queue an automatic reply to a changed/rehydrated assistant
                // message unless a new user message is currently awaiting a reply.
                if (previous.pendingSinceMs <= 0L) {
                    return Result(
                        previous.copy(
                            lastUserText = user.ifBlank { previous.lastUserText },
                            lastAssistantText = assistant,
                            lastAssistantCount = if (assistantCount >= 0) assistantCount else previous.lastAssistantCount,
                            lastUserCount = userCount,
                            assistantCandidateText = ""
                        ),
                        ProfileMessageEvent.NO_CHANGE
                    )
                }
                return Result(
                    previous.copy(
                        lastUserText = user.ifBlank { previous.lastUserText },
                        lastAssistantText = assistant,
                        lastAssistantCount = if (assistantCount >= 0) assistantCount else previous.lastAssistantCount,
                        lastUserCount = userCount,
                        pendingSinceMs = 0L,
                        autoReplyDueSinceMs = previous.pendingSinceMs,
                        pendingAutoReplyText = assistant,
                        autoReplyAttempts = 0,
                        assistantCandidateText = ""
                    ),
                    ProfileMessageEvent.ASSISTANT_REPLY
                )
            }

            return Result(
                previous.copy(
                    lastUserText = user.ifBlank { previous.lastUserText },
                    lastUserCount = userCount,
                    pendingSinceMs = if (newUser) nowMs else previous.pendingSinceMs,
                    autoReplyDueSinceMs = if (newUser) 0L else previous.autoReplyDueSinceMs,
                    oneHourAlerted = if (newUser) false else previous.oneHourAlerted,
                    pendingAutoReplyText = "",
                    autoReplyAttempts = 0,
                    lastAutoReplyAssistantText = if (newUser) "" else previous.lastAutoReplyAssistantText,
                    assistantCandidateText = assistant,
                    assistantCandidateCount = assistantCount
                ),
                if (newUser) ProfileMessageEvent.NEW_USER_MESSAGE else ProfileMessageEvent.NO_CHANGE
            )
        }

        if (newUser) {
            return Result(
                previous.copy(
                    lastUserText = user,
                    lastUserCount = userCount,
                    pendingSinceMs = nowMs,
                    autoReplyDueSinceMs = 0L,
                    oneHourAlerted = false,
                    pendingAutoReplyText = "",
                    autoReplyAttempts = 0,
                    lastAutoReplyAssistantText = "",
                    assistantCandidateText = ""
                ),
                ProfileMessageEvent.NEW_USER_MESSAGE
            )
        }

        return Result(
            previous.copy(
                lastUserCount = userCount,
                lastAssistantCount = if (assistantCount >= 0 && previous.lastAssistantCount < 0) assistantCount else previous.lastAssistantCount,
                assistantCandidateText = if (assistant == previous.lastAssistantText) "" else previous.assistantCandidateText
            ),
            ProfileMessageEvent.NO_CHANGE
        )
    }

    /** Record the new user turn while the assistant is still generating.
     * Partial assistant text is never a completed response candidate. */
    fun observeStreaming(previous: ProfileMessageState, userText: String, userCount: Int, nowMs: Long): Result {
        if (userText.isBlank() || userCount <= 0 ||
            (previous.baselineReady && userCount < previous.lastUserCount)) {
            return Result(previous.copy(assistantCandidateText = "", pendingAutoReplyText = "", autoReplyAttempts = 0), ProfileMessageEvent.NO_CHANGE)
        }
        if (!previous.baselineReady) {
            return Result(previous.copy(lastUserText = userText.trim(), lastUserCount = userCount,
                baselineReady = true, pendingSinceMs = nowMs, assistantCandidateText = ""),
                ProfileMessageEvent.NEW_USER_MESSAGE)
        }
        val result = observe(previous, userText, previous.lastAssistantText, userCount, nowMs, previous.lastAssistantCount)
        return result.copy(state = result.state.copy(assistantCandidateText = "", pendingAutoReplyText = "", autoReplyAttempts = 0))
    }

    /** A process restart invalidates an unsent action: re-checking the chat must create a fresh reply decision. */
    fun afterServiceRestart(state: ProfileMessageState): ProfileMessageState = state.copy(
        pendingAutoReplyText = "",
        autoReplyAttempts = 0,
        assistantCandidateText = ""
    )

    /** Intentional skip is not a failed automatic reply. */
    fun skipAutomaticReply(state: ProfileMessageState): ProfileMessageState =
        state.copy(pendingAutoReplyText = "", autoReplyAttempts = 0, autoReplyDueSinceMs = 0L)

    fun shouldAlertOneHour(state: ProfileMessageState, nowMs: Long): Boolean {
        val since = state.pendingSinceMs.takeIf { it > 0L } ?: state.autoReplyDueSinceMs
        return since > 0L && !state.oneHourAlerted && nowMs - since >= 60L * 60L * 1000L
    }
}