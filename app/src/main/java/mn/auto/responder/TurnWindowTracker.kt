package mn.auto.responder

/**
 * Converts a virtualized window into monotonic logical counts using explicit
 * turn keys. Never infer progress from changing visible counts or text alone.
 * A disconnected window cannot authorize a send.
 */
object TurnWindowTracker {
    /** Structural diagnostics only: never expose raw conversation identifiers. */
    fun failureReason(previous: ProfileMessageState, userKeys: List<String>,
                      assistantKeys: List<String>, order: List<String>): String {
        val all = userKeys + assistantKeys
        return when {
            userKeys.isEmpty() -> "no_users"
            all.any { it.isBlank() } -> "missing_keys=" + all.count { it.isBlank() }
            all.toSet().size != all.size -> "duplicate_keys=" + (all.size - all.toSet().size)
            order.size != all.size || order.toSet() != all.toSet() ||
                order.filter { it in userKeys } != userKeys ||
                order.filter { it in assistantKeys } != assistantKeys -> "order_mismatch"
            previous.lastUserKey.isNotBlank() && previous.lastUserKey !in userKeys &&
                previous.lastAssistantKey !in assistantKeys -> "anchor_missing"
            else -> "turn_relationship_unverified"
        }
    }

    /** Upgrade old unqualified keys only through a fresh, non-sending baseline. */
    fun migrateKeys(previous: ProfileMessageState, keys: List<String>): ProfileMessageState =
        if (previous.lastUserKey.isNotBlank() && !previous.lastUserKey.startsWith("v2:") &&
            keys.isNotEmpty() && keys.all { it.startsWith("v2:") })
            previous.copy(lastUserKey = "", lastAssistantKey = "", assistantCandidateKey = "")
        else previous

    fun observe(
        previous: ProfileMessageState, userText: String, assistantText: String,
        userKeys: List<String>, assistantKeys: List<String>, order: List<String>,
        streaming: Boolean, nowMs: Long
    ): ProfileMessageTracker.Result? {
        val all = userKeys + assistantKeys
        if (userKeys.isEmpty() || all.any { it.isBlank() } ||
            all.toSet().size != all.size || order.size != all.size ||
            order.toSet() != all.toSet()) return null
        if (order.filter { it in userKeys } != userKeys ||
            order.filter { it in assistantKeys } != assistantKeys) return null
        val userKey = userKeys.last()
        val assistantKey = assistantKeys.lastOrNull().orEmpty()
        if (!streaming && (assistantKey.isBlank() || order.last() != assistantKey ||
                order.indexOf(userKey) >= order.indexOf(assistantKey))) return null
        if (userText.isBlank()) return null

        // First keyed observation (including upgrade from a count-only build)
        // is a baseline; do not replay an already completed historic response.
        if (previous.lastUserKey.isBlank()) {
            val fresh = ProfileMessageState(
                autoReplyDueSinceMs = previous.autoReplyDueSinceMs,
                oneHourAlerted = previous.oneHourAlerted
            )
            val first = if (streaming)
                ProfileMessageTracker.observeStreaming(fresh, userText, userKeys.size, nowMs)
            else ProfileMessageTracker.observe(fresh, userText, assistantText, userKeys.size,
                nowMs, assistantKeys.size)
            return first.copy(state = first.state.copy(lastUserKey = userKey,
                lastAssistantKey = if (streaming) "" else assistantKey))
        }

        val userAnchor = userKeys.indexOf(previous.lastUserKey)
        val assistantAnchor = order.indexOf(previous.lastAssistantKey)
        val newUsers = when {
            userAnchor >= 0 -> userKeys.size - userAnchor - 1
            assistantAnchor >= 0 -> userKeys.count { order.indexOf(it) > assistantAnchor }
            else -> return null
        }
        if (userAnchor < 0 && newUsers == 0) return null
        val logicalUsers = previous.lastUserCount + newUsers
        if (streaming) {
            val result = ProfileMessageTracker.observeStreaming(previous, userText, logicalUsers, nowMs)
            return result.copy(state = result.state.copy(lastUserKey = userKey,
                assistantCandidateKey = ""))
        }

        val assistantIndex = assistantKeys.indexOf(previous.lastAssistantKey)
        val logicalAssistants = when {
            assistantIndex >= 0 -> previous.lastAssistantCount + assistantKeys.size - assistantIndex - 1
            previous.lastAssistantKey.isBlank() -> previous.lastAssistantCount.coerceAtLeast(0) + 1
            (previous.pendingSinceMs > 0L || newUsers > 0) &&
                order.indexOf(userKey) < order.indexOf(assistantKey) -> previous.lastAssistantCount + 1
            else -> return null
        }
        val adjusted = if (previous.assistantCandidateKey.isNotBlank() &&
            previous.assistantCandidateKey != assistantKey)
            previous.copy(assistantCandidateText = "", assistantCandidateCount = -1)
        else previous
        val result = ProfileMessageTracker.observe(adjusted, userText, assistantText,
            logicalUsers, nowMs, logicalAssistants)
        val committed = result.state.lastAssistantCount == logicalAssistants &&
            result.state.lastAssistantText == assistantText.trim()
        return result.copy(state = result.state.copy(lastUserKey = userKey,
            lastAssistantKey = if (committed) assistantKey else previous.lastAssistantKey,
            assistantCandidateKey = if (result.state.assistantCandidateText.isNotBlank()) assistantKey else ""))
    }
}
