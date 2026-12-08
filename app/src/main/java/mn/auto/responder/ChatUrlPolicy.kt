package mn.auto.responder

import android.net.Uri

/**
 * Strict URL validation and same-conversation comparison for registered ChatGPT chats.
 * Query parameters are ignored when comparing a conversation because they do not identify
 * a different chat; scheme, host, effective HTTPS port, and conversation path must match.
 */
object ChatUrlPolicy {
    private val allowedHosts = setOf("chatgpt.com", "chat.openai.com")

    fun isValidChatUrl(value: String): Boolean {
        return try {
            val uri = Uri.parse(value.trim())
            val host = uri.host?.lowercase()
            host != null &&
                uri.scheme.equals("https", ignoreCase = true) &&
                host in allowedHosts &&
                uri.userInfo == null &&
                (uri.port == -1 || uri.port == 443) &&
                uri.fragment == null &&
                isConversationPath(uri.path)
        } catch (_: Exception) {
            false
        }
    }

    fun sameConversation(expectedUrl: String, actualUrl: String): Boolean {
        if (!isValidChatUrl(expectedUrl) || !isValidChatUrl(actualUrl)) return false
        return try {
            val expected = Uri.parse(expectedUrl.trim())
            val actual = Uri.parse(actualUrl.trim())
            expected.scheme.equals(actual.scheme, ignoreCase = true) &&
                expected.host.equals(actual.host, ignoreCase = true) &&
                effectivePort(expected) == effectivePort(actual) &&
                expected.path?.trimEnd('/') == actual.path?.trimEnd('/')
        } catch (_: Exception) {
            false
        }
    }

    private fun effectivePort(uri: Uri): Int = if (uri.port == -1) 443 else uri.port

    private fun isConversationPath(path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        val segments = path.split('/').filter { it.isNotBlank() }
        return segments.size == 2 && segments[0] == "c" && segments[1].isNotBlank()
    }
}
