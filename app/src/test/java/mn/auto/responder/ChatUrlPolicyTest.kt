package mn.auto.responder

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatUrlPolicyTest {
    @Test fun acceptsSupportedChatHttpsUrls() {
        assertTrue(ChatUrlPolicy.isValidChatUrl("https://chatgpt.com/c/abc-123"))
        assertTrue(ChatUrlPolicy.isValidChatUrl("https://chat.openai.com/c/abc-123/"))
        assertTrue(ChatUrlPolicy.isValidChatUrl("https://chatgpt.com/c/abc-123?model=x"))
    }

    @Test fun rejectsWrongSchemeHostAndMalformedConversationPaths() {
        assertFalse(ChatUrlPolicy.isValidChatUrl("http://chatgpt.com/c/abc"))
        assertFalse(ChatUrlPolicy.isValidChatUrl("https://evil.example/c/abc"))
        assertFalse(ChatUrlPolicy.isValidChatUrl("https://chatgpt.com/"))
        assertFalse(ChatUrlPolicy.isValidChatUrl("https://chatgpt.com/c/"))
        assertFalse(ChatUrlPolicy.isValidChatUrl("https://chatgpt.com/c/a/extra"))
    }

    @Test fun rejectsCredentialAndNonDefaultPortUrls() {
        assertFalse(ChatUrlPolicy.isValidChatUrl("https://user@chatgpt.com/c/abc"))
        assertFalse(ChatUrlPolicy.isValidChatUrl("https://chatgpt.com:8443/c/abc"))
    }

    @Test fun sameConversationIgnoresQueryButRequiresSameHostAndPath() {
        assertTrue(ChatUrlPolicy.sameConversation(
            "https://chatgpt.com/c/abc?foo=1",
            "https://chatgpt.com/c/abc?foo=2"
        ))
        assertTrue(ChatUrlPolicy.sameConversation(
            "https://chatgpt.com/c/abc",
            "https://chatgpt.com/c/abc/"
        ))
        assertFalse(ChatUrlPolicy.sameConversation(
            "https://chatgpt.com/c/abc",
            "https://chat.openai.com/c/abc"
        ))
        assertFalse(ChatUrlPolicy.sameConversation(
            "https://chatgpt.com/c/abc",
            "https://chatgpt.com:8443/c/abc"
        ))
        assertFalse(ChatUrlPolicy.sameConversation(
            "https://chatgpt.com/c/abc",
            "https://evil.example/c/abc"
        ))
    }
}
