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

    @Test fun manualPhoneInstallOrTestRequestIsSkipped() {
        assertFalse(MessageReplyPolicy.shouldSendAutomaticThree("APK татаж аваад утсандаа суулгаад шалгаарай."))
        assertFalse(MessageReplyPolicy.shouldSendAutomaticThree("Утсан дээрээ туршаад надад хэлээрэй."))
        assertFalse(MessageReplyPolicy.shouldSendAutomaticThree("Please test the app on your phone before continuing."))
    }

    @Test fun screenshotRequestIsSkipped() {
        assertFalse(MessageReplyPolicy.shouldSendAutomaticThree("Please upload a screenshot so I can verify the issue."))
        assertFalse(MessageReplyPolicy.shouldSendAutomaticThree("Дэлгэцийн зураг илгээнэ үү."))
    }

    @Test fun ordinaryUrlDoesNotBlockReply() {
        assertTrue(MessageReplyPolicy.shouldSendAutomaticThree("Энэ холбоосыг үзээрэй: https://example.com/help"))
    }

    @Test fun sandboxApkAttachmentStopsAutomaticThree() {
        assertFalse(MessageReplyPolicy.shouldSendAutomaticThree("Бэлэн файл: sandbox:/mnt/data/app-release.apk"))
        assertFalse(MessageReplyPolicy.shouldSendAutomaticThree("sandbox:/mnt/data/app.apk?token=test"))
    }

    @Test fun nonApkSandboxFileDoesNotStopReply() {
        assertTrue(MessageReplyPolicy.shouldSendAutomaticThree("Тайлан: sandbox:/mnt/data/report.txt"))
    }
}