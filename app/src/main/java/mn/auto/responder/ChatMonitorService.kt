package mn.auto.responder

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONArray
import org.json.JSONObject

/**
 * One authenticated WebView visits registered conversations sequentially.
 * It is deliberately sequential, not simultaneous: one WebView cannot inspect
 * multiple pages at the same instant. State is isolated by exact conversation URL.
 */
class ChatMonitorService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var web: WebView? = null
    private val profiles = mutableListOf<Profile>()
    private val states = mutableMapOf<String, ProfileMessageState>()
    private var index = 0
    private var pageReady = false
    private var active = false
    private var lastDiagnostic = ""

    private data class Profile(val name: String, val url: String)

    override fun onCreate() { super.onCreate(); createChannel() }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.getBooleanExtra("multi_profile_monitor", false) == true) {
            loadRegisteredProfiles()
        } else {
            val url = intent?.getStringExtra("chat_url").orEmpty()
            if (url.isNotBlank()) {
                profiles.clear()
                profiles.add(Profile(intent.getStringExtra("chat_name").orEmpty().ifBlank { "Бүртгэсэн чат" }, url))
            } else if (profiles.isEmpty()) {
                loadRegisteredProfiles()
            }
        }
        if (profiles.isEmpty()) {
            notifyUser("Мониторинг эхэлсэнгүй", "Идэвхтэй, зөв URL-тай чат профайл олдсонгүй.")
            stopSelf(); return START_NOT_STICKY
        }
        startForeground(9200, ongoingNotification("Чат профайлуудыг ээлжлэн шалгаж байна"))
        active = true
        restoreStates()
        if (web == null) createMonitorWebView()
        else if (!pageReady) visitCurrentProfile()
        return START_STICKY
    }

    private fun loadRegisteredProfiles() {
        profiles.clear()
        val raw = getSharedPreferences("settings", MODE_PRIVATE).getString("chat_profiles", "[]")
        try {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val p = array.getJSONObject(i)
                val url = p.optString("url").trim()
                val name = p.optString("name").ifBlank { "Чат ${i + 1}" }
                val valid = url.startsWith("https://chatgpt.com/c/") || url.startsWith("https://chat.openai.com/c/")
                if (!p.optBoolean("archived") && valid && profiles.none { it.url == url }) {
                    profiles.add(Profile(name, url))
                }
            }
        } catch (_: Exception) { }
    }

    private fun restoreStates() {
        val prefs = getSharedPreferences("monitor_state", MODE_PRIVATE)
        val all = try { JSONObject(prefs.getString("profile_states", "{}")) } catch (_: Exception) { JSONObject() }
        profiles.forEach { p ->
            val o = all.optJSONObject(p.url)
            if (o != null) states[p.url] = ProfileMessageState(
                lastUserText = o.optString("user"),
                lastAssistantText = o.optString("assistant"),
                lastUserCount = o.optInt("count"),
                pendingSinceMs = o.optLong("pending"),
                oneHourAlerted = o.optBoolean("alerted"),
                baselineReady = o.optBoolean("baseline")
            ) else states[p.url] = ProfileMessageState()
        }
    }

    private fun persistStates() {
        val all = JSONObject()
        states.forEach { (url, s) ->
            all.put(url, JSONObject()
                .put("user", s.lastUserText)
                .put("assistant", s.lastAssistantText)
                .put("count", s.lastUserCount)
                .put("pending", s.pendingSinceMs)
                .put("alerted", s.oneHourAlerted)
                .put("baseline", s.baselineReady))
        }
        getSharedPreferences("monitor_state", MODE_PRIVATE).edit()
            .putString("profile_states", all.toString()).apply()
    }

    private fun createMonitorWebView() {
        web = WebView(applicationContext).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    val p = currentProfile() ?: return
                    pageReady = sameChat(p.url, url)
                    if (pageReady) {
                        inspectCurrentProfile()
                    } else {
                        val key = p.url + "->" + url
                        if (key != lastDiagnostic) {
                            lastDiagnostic = key
                            notifyUser("Чат нэвтрэлт баталгаажаагүй", "${p.name}: бүртгэсэн чат нээгдсэнгүй. URL шалгахгүй, дараагийн профайл руу шилжинэ.")
                        }
                        moveToNextProfile()
                    }
                }
            }
        }
        visitCurrentProfile()
    }

    private fun currentProfile(): Profile? = profiles.getOrNull(index)

    private fun sameChat(expectedUrl: String, actualUrl: String): Boolean = try {
        val a = android.net.Uri.parse(expectedUrl)
        val b = android.net.Uri.parse(actualUrl)
        a.host == b.host && a.path?.trimEnd('/') == b.path?.trimEnd('/')
    } catch (_: Exception) { false }

    private fun visitCurrentProfile() {
        if (!active || profiles.isEmpty()) return
        if (index !in profiles.indices) index = 0
        pageReady = false
        val p = currentProfile() ?: return
        notifyUser("Чат шалгаж байна", "${p.name}: ээлжит шалгалт эхэллээ.")
        web?.loadUrl(p.url)
    }

    private fun inspectCurrentProfile() {
        val p = currentProfile() ?: return
        val view = web ?: return
        val js = """(function(){
          const all=[...document.querySelectorAll('[data-message-author-role]')];
          const users=all.filter(e=>e.getAttribute('data-message-author-role')==='user');
          const assistants=all.filter(e=>e.getAttribute('data-message-author-role')==='assistant');
          const norm=e=>(e?.innerText||e?.textContent||'').trim();
          return JSON.stringify({users:users.length,user:norm(users[users.length-1]),assistant:norm(assistants[assistants.length-1])});
        })()"""
        view.evaluateJavascript(js) { raw ->
            if (!active || currentProfile()?.url != p.url || !sameChat(p.url, view.url.orEmpty())) return@evaluateJavascript
            try {
                val o = JSONObject(decode(raw))
                val old = states[p.url] ?: ProfileMessageState()
                val now = System.currentTimeMillis()
                val result = ProfileMessageTracker.observe(
                    old, o.optString("user"), o.optString("assistant"), o.optInt("users"), now
                )
                states[p.url] = result.state
                when (result.event) {
                    ProfileMessageEvent.BASELINE ->
                        notifyUser("Чатны эхний төлөв хадгаллаа", "${p.name}: мессежийн эхний төлөв хадгалагдлаа.")
                    ProfileMessageEvent.NEW_USER_MESSAGE ->
                        notifyUser("Шинэ чат мессеж илэрлээ", "${p.name}: шинэ хэрэглэгчийн мессеж илэрлээ. Автомат 3 илгээгээгүй.")
                    ProfileMessageEvent.ASSISTANT_REPLY ->
                        notifyUser("ChatGPT хариу илэрлээ", "${p.name}: assistant-ийн хариу илэрлээ.")
                    ProfileMessageEvent.NO_CHANGE -> Unit
                }
                if (ProfileMessageTracker.shouldAlertOneHour(result.state, now)) {
                    states[p.url] = result.state.copy(oneHourAlerted = true)
                    notifyUser("1 цаг хариу баталгаажаагүй", "${p.name}: шинэ мессежээс хойш 1 цаг өнгөрлөө. Автомат 3 илгээсэн баталгаа алга.")
                }
                persistStates()
            } catch (_: Exception) {
                notifyUser("Чат DOM уншихад алдаа гарлаа", "${p.name}: мессежийн мэдээллийг тайлж чадсангүй.")
            }
            moveToNextProfile()
        }
    }

    private fun moveToNextProfile() {
        if (!active) return
        index = if (profiles.isEmpty()) 0 else (index + 1) % profiles.size
        handler.removeCallbacks(nextVisit)
        handler.postDelayed(nextVisit, 5000L)
    }

    private val nextVisit = Runnable { visitCurrentProfile() }

    private fun decode(raw: String?): String = if (raw.isNullOrBlank() || raw == "null") "" else
        try { org.json.JSONTokener(raw).nextValue().toString() } catch (_: Exception) { "" }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(NotificationChannel("chat_monitor_service", "Чат мониторинг", NotificationManager.IMPORTANCE_LOW))
        }
    }

    private fun ongoingNotification(message: String): Notification {
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "chat_monitor_service")
            else @Suppress("DEPRECATION") Notification.Builder(this)
        return b.setSmallIcon(android.R.drawable.ic_popup_sync).setContentTitle("ChatGPT Auto Responder")
            .setContentText(message).setOngoing(true).build()
    }

    private fun notifyUser(title: String, message: String) {
        StatusNotifications.show(this, title, message, 9300 + (title.hashCode() and 0x3ff))
    }

    override fun onDestroy() {
        active = false
        handler.removeCallbacksAndMessages(null)
        web?.stopLoading()
        web?.destroy()
        web = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
