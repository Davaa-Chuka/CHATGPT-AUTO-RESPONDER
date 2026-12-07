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
    val baselineReady: Boolean = false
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
        nowMs: Long
    ): Result {
        val user = userText.trim()
        val assistant = assistantText.trim()

        if (!previous.baselineReady) {
            return Result(
                previous.copy(
                    lastUserText = user,
                    lastAssistantText = assistant,
                    lastUserCount = userCount,
                    baselineReady = true
                ),
                ProfileMessageEvent.BASELINE
            )
        }

        val newUser = user.isNotBlank() &&
            (user != previous.lastUserText || userCount > previous.lastUserCount)
        if (newUser) {
            return Result(
                previous.copy(
                    lastUserText = user,
                    lastAssistantText = assistant.ifBlank { previous.lastAssistantText },
                    lastUserCount = userCount,
                    pendingSinceMs = nowMs,
                    oneHourAlerted = false
                ),
                ProfileMessageEvent.NEW_USER_MESSAGE
            )
        }

        val assistantChanged = assistant.isNotBlank() && assistant != previous.lastAssistantText
        if (assistantChanged) {
            return Result(
                previous.copy(
                    lastAssistantText = assistant,
                    lastUserCount = userCount,
                    pendingSinceMs = 0L,
                    oneHourAlerted = false
                ),
                ProfileMessageEvent.ASSISTANT_REPLY
            )
        }

        return Result(
            previous.copy(lastUserCount = userCount),
            ProfileMessageEvent.NO_CHANGE
        )
    }

    fun shouldAlertOneHour(state: ProfileMessageState, nowMs: Long): Boolean =
        state.pendingSinceMs > 0L &&
            !state.oneHourAlerted &&
            nowMs - state.pendingSinceMs >= 60L * 60L * 1000L
}
