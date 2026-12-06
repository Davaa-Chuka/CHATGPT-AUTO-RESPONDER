package mn.auto.responder

import android.app.Notification
import android.app.NotificationManager
import android.app.RemoteInput
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.security.MessageDigest
import java.util.Locale

class ChatNotificationListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName != "com.openai.chatgpt") return
        val prefs = getSharedPreferences("settings", MODE_PRIVATE)
        if (!prefs.getBoolean("enabled", false)) return

        val notification = sbn.notification
        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val sub = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty()
        val conversation = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val summary = extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)?.toString().orEmpty()
        val active = prefs.getString("active_chat_name", prefs.getString("chat_keyword", "")).orEmpty().trim()

        if (active.isBlank()) {
            diagnostic("Идэвхтэй чатны нэр хоосон байна.")
            return
        }
        if (!matchesConversation(active, title, sub, conversation, text, bigText, summary)) return
        diagnostic("Зорилтот мэдэгдэл танигдлаа: " + active)

        val allText = "$title $sub $conversation $text $bigText $summary"
        val manualTerms = listOf(
            "apk", "суулга", "суулгах", "утсан дээр турш", "утсандаа турш",
            "татаж турш", "install on your phone", "install the apk",
            "build the apk", "download and install", "device test",
            "apk угсрах", "апп угсрах", "утсан дээрээ шалга", "утсан дээр шалгах"
        )
        if (manualTerms.any { allText.contains(it, ignoreCase = true) }) {
            diagnostic("Хэрэглэгчийн оролцоо шаардлагатай. Автомат 3 илгээгээгүй.")
            alert("Таны оролцоо шаардлагатай", "APK угсрах/суулгах/утсан дээр турших шаардлагатай. Автомат 3 илгээгээгүй.")
            return
        }

        val hash = sha(active + "|" + title + "|" + sub + "|" + conversation + "|" + text + "|" + bigText + "|" + summary + "|" + sbn.key)
        if (prefs.getString("last_reply_hash", "") == hash) return

        val action = notification.actions?.firstOrNull { candidate ->
            candidate.remoteInputs?.any { it.allowFreeFormInput } == true
        }
        if (action == null) {
            diagnostic("Чат танигдсан боловч мэдэгдэлд шууд хариулах талбар алга.")
            val alertHash = sha("no-reply|" + hash)
            if (prefs.getString("last_alert_hash", "") != alertHash) {
                prefs.edit().putString("last_alert_hash", alertHash).apply()
                alert("Автомат хариу боломжгүй", "Чат танигдлаа. Гэхдээ энэ мэдэгдэлд шууд хариулах талбар алга. 3 илгээгээгүй.")
            }
            return
        }

        try {
            val inputs = action.remoteInputs ?: run {
                diagnostic("Хариу бичих талбар олдсонгүй.")
                return
            }
            val fillInIntent = Intent()
            val results = Bundle()
            inputs.filter { it.allowFreeFormInput }.forEach { results.putCharSequence(it.resultKey, "3") }
            RemoteInput.addResultsToIntent(inputs, fillInIntent, results)
            action.actionIntent.send(this, 0, fillInIntent)
            prefs.edit().putString("last_reply_hash", hash).apply()
            diagnostic("3 хариуг Android мэдэгдлийн үйлдэлд илгээв. ChatGPT хүлээн авсныг тусад нь баталгаажуулах шаардлагатай.")
        } catch (_: Exception) {
            diagnostic("Android мэдэгдлээр хариу илгээхэд алдаа гарлаа.")
            alert("Хариу илгээгдсэнгүй", "Android хариу илгээхийг зөвшөөрсөнгүй. 3 илгээгдээгүй.")
        }
    }

    private fun matchesConversation(
        active: String,
        title: String,
        sub: String,
        conversation: String,
        text: String,
        bigText: String,
        summary: String
    ): Boolean {
        val target = normalize(active)
        val metadata = listOf(title, sub, conversation).map { normalize(it) }
        if (metadata.any { it == target || it.contains(target) }) return true

        // Match only the first non-empty content line, not the assistant message body.
        return listOf(text, bigText, summary).any { candidate ->
            val firstLine = candidate.lineSequence().map { normalize(it) }.firstOrNull { it.isNotBlank() }.orEmpty()
            firstLine == target || firstLine.startsWith("$target ")
        }
    }

    private fun normalize(value: String): String =
        value.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")

    private fun diagnostic(message: String) {
        getSharedPreferences("settings", MODE_PRIVATE).edit()
            .putString("last_diagnostic", message)
            .putLong("last_diagnostic_time", System.currentTimeMillis())
            .apply()
    }

    private fun alert(title: String, message: String) {
        val manager = getSystemService(NotificationManager::class.java)
        val channelId = "manual_attention"
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                android.app.NotificationChannel(channelId, "Хэрэглэгчийн оролцоо", NotificationManager.IMPORTANCE_HIGH)
            )
        }
        manager.notify(
            (System.currentTimeMillis() % Int.MAX_VALUE).toInt(),
            Notification.Builder(this, channelId)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title)
                .setContentText(message)
                .setAutoCancel(true)
                .build()
        )
    }

    private fun sha(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString("") { "%02x".format(it) }
}
