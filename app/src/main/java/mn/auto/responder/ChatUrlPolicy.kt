package mn.auto.responder

import java.net.URI
import java.util.Locale

/**
 * Strict URL validation and same-conversation comparison for registered ChatGPT chats.
 * Uses java.net.URI so this policy can be tested by plain JVM unit tests without Android mocks.
 */
object ChatUrlPolicy {
    private val allowedHosts = setOf("chatgpt.com", "chat.openai.com")

    fun isValidChatUrl(value: String): Boolean {
        return try {
            val uri = URI(value.trim())
            val host = uri.host?.lowercase(Locale.ROOT)
            host != null &&
                uri.scheme.equals("https", ignoreCase = true) &&
                host in allowedHosts &&
                uri.rawUserInfo == null &&
                (uri.port == -1 || uri.port == 443) &&
                uri.rawFragment == null &&
                isConversationPath(uri.path)
        } catch (_: Exception) {
            false
        }
    }

    fun sameConversation(expectedUrl: String, actualUrl: String): Boolean {
        if (!isValidChatUrl(expectedUrl) || !isValidChatUrl(actualUrl)) return false
        return try {
            val expected = URI(expectedUrl.trim())
            val actual = URI(actualUrl.trim())
            expected.scheme.equals(actual.scheme, ignoreCase = true) &&
                expected.host.equals(actual.host, ignoreCase = true) &&
                effectivePort(expected) == effectivePort(actual) &&
                expected.path?.trimEnd('/') == actual.path?.trimEnd('/')
        } catch (_: Exception) {
            false
        }
    }

    private fun effectivePort(uri: URI): Int = if (uri.port == -1) 443 else uri.port

    private fun isConversationPath(path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        val segments = path.split('/').filter { it.isNotBlank() }
        return segments.size == 2 && segments[0] == "c" && segments[1].isNotBlank()
    }
}
