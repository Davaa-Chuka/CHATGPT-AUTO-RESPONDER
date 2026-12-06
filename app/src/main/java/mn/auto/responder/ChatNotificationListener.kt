package mn.auto.responder

import android.app.Notification
import android.app.NotificationManager
import android.app.RemoteInput
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.security.MessageDigest

class ChatNotificationListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName != "com.openai.chatgpt") return
        val prefs = getSharedPreferences("settings", MODE_PRIVATE)
        if (!prefs.getBoolean("enabled", false)) return

        val n = sbn.notification
        val extras = n.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val body = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val big = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val allText = "$title $body $big"
        val keyword = prefs.getString("chat_keyword", "").orEmpty()
        if (keyword.isBlank() || !allText.contains(keyword, ignoreCase = true)) return

        val manualTerms = listOf(
            "apk", "суулга", "суулгах", "утсан дээр турш", "утсандаа турш",
            "татаж турш", "install on your phone", "install the apk", "build the apk",
            "download and install", "device test"
        )
        if (manualTerms.any { allText.contains(it, ignoreCase = true) }) {
            notifyUser("Таны оролцоо шаардлагатай", "APK угсрах/суулгах/утсан дээр турших шаардлагатай. Автомат 3 илгээгээгүй.")
            return
        }

        val digest = sha("$title|$body|$big|${sbn.key}")
        if (prefs.getString("last_reply_hash", "") == digest) return

        val replyAction = n.actions?.firstOrNull { it.remoteInputs?.isNotEmpty() == true }
        if (replyAction == null) {
            notifyUser("Автомат хариу боломжгүй", "Энэ ChatGPT мэдэгдэлд шууд хариулах талбар алга. 3 илгээгээгүй.")
            return
        }

        try {
            val remoteInputs = replyAction.remoteInputs ?: return
            val fillIn = Intent()
            val results = Bundle()
            remoteInputs.forEach { results.putCharSequence(it.resultKey, "3") }
            RemoteInput.addResultsToIntent(remoteInputs, fillIn, results)
            replyAction.actionIntent.send(this, 0, fillIn)
            prefs.edit().putString("last_reply_hash", digest).apply()
        } catch (_: Exception) {
            notifyUser("Хариу илгээгдсэнгүй", "Android хариу илгээх үйлдлийг зөвшөөрсөнгүй. 3 илгээгээгүй.")
        }
    }

    private fun notifyUser(title: String, message: String) {
        val nm = getSystemService(NotificationManager::class.java)
        val channelId = "manual_attention"
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(android.app.NotificationChannel(
                channelId, "Хэрэглэгчийн оролцоо", android.app.NotificationManager.IMPORTANCE_HIGH
            ))
        }
        val notification = Notification.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title).setContentText(message).setAutoCancel(true).build()
        nm.notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notification)
    }

    private fun sha(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
            .joinToString("") { "%02x".format(it) }
}
