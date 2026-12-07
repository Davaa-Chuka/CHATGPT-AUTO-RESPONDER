package mn.auto.responder

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageReplyPolicyTest {
    @Test fun ordinaryMessageAllowsAutomaticThree() {
        assertTrue(MessageReplyPolicy.shouldSendAutomaticThree("Сайн байна уу?"))
    }

    @Test fun blankMessageIsSkipped() {
        assertFalse(MessageReplyPolicy.shouldSendAutomaticThree("   "))
    }

    @Test fun directApkUrlIsSkipped() {
        assertFalse(MessageReplyPolicy.shouldSendAutomaticThree("Файл: https://example.com/app.apk"))
    }

    @Test fun apkUrlWithQueryOrFragmentIsSkipped() {
        assertFalse(MessageReplyPolicy.shouldSendAutomaticThree("https://example.com/app.apk?token=abc"))
        assertFalse(MessageReplyPolicy.shouldSendAutomaticThree("https://example.com/app.apk#download"))
    }

    @Test fun apkDownloadPathIsSkipped() {
        assertFalse(MessageReplyPolicy.shouldSendAutomaticThree("https://example.com/apk-download?id=12"))
    }

    @Test fun apkDownloadLabelWithUrlIsSkipped() {
        assertFalse(MessageReplyPolicy.shouldSendAutomaticThree("APK татах: https://example.com/download?id=12"))
    }

    @Test fun ordinaryUrlDoesNotBlockReply() {
        assertTrue(MessageReplyPolicy.shouldSendAutomaticThree("Энэ холбоосыг үзээрэй: https://example.com/help"))
    }
}
