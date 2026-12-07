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
import org.json.JSONObject

class ChatMonitorService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var web: WebView? = null
    private var chatName = "Бүртгэсэн чат"
    private var chatUrl = ""
    private var lastUserText = ""
    private var lastAssistantText = ""
    private var lastUserCount = 0
    private var pendingSince = 0L
    private var oneHourAlerted = false
    private var baselineReady = false
    private var lastDiagnostic = ""

    override fun onCreate() { super.onCreate(); createChannel() }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val state = getSharedPreferences("monitor_state", MODE_PRIVATE)
        val suppliedUrl = intent?.getStringExtra("chat_url").orEmpty()
        val suppliedName = intent?.getStringExtra("chat_name").orEmpty()
        if (suppliedUrl.isNotBlank()) {
            chatUrl = suppliedUrl
            chatName = suppliedName.ifBlank { "Бүртгэсэн чат" }
            // Keep the exact active target so Android can recreate this sticky service.
            state.edit().putString("chat_url", chatUrl).putString("chat_name", chatName).apply()
        } else {
            chatUrl = state.getString("chat_url", "").orEmpty()
            chatName = state.getString("chat_name", "Бүртгэсэн чат").orEmpty()
            lastUserText = state.getString("last_user_text", "").orEmpty()
            lastAssistantText = state.getString("last_assistant_text", "").orEmpty()
            lastUserCount = state.getInt("last_user_count", 0)
            pendingSince = state.getLong("pending_since", 0L)
            oneHourAlerted = state.getBoolean("one_hour_alerted", false)
            baselineReady = state.getBoolean("baseline_ready", false)
        }
        if (!chatUrl.startsWith("https://chatgpt.com/c/") && !chatUrl.startsWith("https://chat.openai.com/c/")) {
            notifyUser("Мониторинг эхэлсэнгүй", "ChatGPT conversation URL буруу байна.")
            stopSelf(); return START_NOT_STICKY
        }
        startForeground(9200, ongoingNotification("Чатны арын мониторинг идэвхтэй"))
        if (web == null) loadMonitorWebView()
        return START_STICKY
    }

    private fun loadMonitorWebView() {
        web = WebView(applicationContext).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    if (sameChat(url)) {
                        notifyUser("Арын мониторинг чат ачааллаа", "$chatName: чатны хуудас ачааллаа. Мессежийн DOM шалгаж байна.")
                    } else {
                        notifyUser("ChatGPT нэвтрэлт шаардлагатай", "$chatName: арын WebView бүртгэсэн чатанд хүрсэнгүй. Апп доторх WebView-г нээж нэвтрэлтийг шалгана уу.")
                    }
                    handler.removeCallbacks(pollRunnable)
                    handler.postDelayed(pollRunnable, 3000L)
                }
            }
            loadUrl(chatUrl)
        }
    }

    private fun sameChat(url: String): Boolean = try {
        val a = android.net.Uri.parse(chatUrl); val b = android.net.Uri.parse(url)
        a.host == b.host && a.path?.trimEnd('/') == b.path?.trimEnd('/')
    } catch (_: Exception) { false }

    private val pollRunnable = object : Runnable { override fun run() { poll() } }

    private fun poll() {
        val view = web ?: return
        val currentUrl = view.url.orEmpty()
        if (!sameChat(currentUrl)) {
            val key = "redirect:" + currentUrl
            if (key != lastDiagnostic) {
                lastDiagnostic = key
                notifyUser("Чат нэвтрэлт баталгаажаагүй", "$chatName: ChatGPT өөр хуудас руу шилжсэн. URL=$currentUrl. Мессеж шалгахгүй.")
            }
            scheduleNext(); return
        }
        val js = """(function(){
          const norm=e=>(e?.innerText||e?.textContent||'').trim();
          const all=[...document.querySelectorAll('[data-message-author-role]')];
          const users=all.filter(e=>e.getAttribute('data-message-author-role')==='user');
          const assistants=all.filter(e=>e.getAttribute('data-message-author-role')==='assistant');
          const turns=[...document.querySelectorAll('[data-testid^="conversation-turn-"]')];
          const candidates=[...document.querySelectorAll('main [data-testid], main article, main [class*="message"], main [class*="Message"]')];
          const body=norm(document.body).slice(0,500);
          const editor=[...document.querySelectorAll('#prompt-textarea,textarea,[contenteditable="true"],[role="textbox"]')].some(e=>e.getClientRects().length);
          return JSON.stringify({
            href:location.href,title:document.title,ready:document.readyState,main:!!document.querySelector('main'),
            users:users.length,assistants:assistants.length,turns:turns.length,candidates:candidates.length,editor:editor,
            user:norm(users[users.length-1]),assistant:norm(assistants[assistants.length-1]),body:body
          });
        })()"""
        view.evaluateJavascript(js) { raw ->
            try {
                val o = JSONObject(decode(raw))
                val user = o.optString("user").trim()
                val assistant = o.optString("assistant").trim()
                val users = o.optInt("users")
                val turns = o.optInt("turns")
                if (!baselineReady) {
                    lastUserText = user; lastAssistantText = assistant; lastUserCount = users
                    baselineReady = true
                    persistMonitorState()
                    if (users == 0 && turns == 0) {
                        notifyUser("Мессеж DOM-оос илрээгүй", "$chatName: main=${o.optBoolean("main")}, editor=${o.optBoolean("editor")}, title=${o.optString("title")}, body=${o.optString("body").take(180)}. Мессеж илрүүлэлт баталгаажаагүй.")
                    } else {
                        notifyUser("Арын мониторинг ажиллаж байна", "$chatName: $users хэрэглэгч, ${o.optInt("assistants")} assistant мессеж илэрлээ.")
                    }
                } else {
                    val newUser = user.isNotBlank() && (user != lastUserText || users > lastUserCount)
                    if (newUser) {
                        lastUserText = user; lastUserCount = users
                        pendingSince = System.currentTimeMillis(); oneHourAlerted = false
                        persistMonitorState()
                        notifyUser("Шинэ чат мессеж илэрлээ", "$chatName: шинэ хэрэглэгчийн мессеж илэрлээ. Автомат 3 илгээх хараахан холбогдоогүй.")
                    }
                    if (assistant.isNotBlank() && assistant != lastAssistantText) {
                        lastAssistantText = assistant
                        if (pendingSince > 0L) {
                            pendingSince = 0L; oneHourAlerted = false
                            persistMonitorState()
                            notifyUser("ChatGPT хариу илэрлээ", "$chatName: assistant-ийн шинэ хариу илэрлээ. Энэ нь автомат 3 илгээгдсэнийг батлахгүй.")
                        }
                    }
                    lastUserCount = users
                    if (pendingSince > 0L && !oneHourAlerted && System.currentTimeMillis()-pendingSince >= 3600000L) {
                        oneHourAlerted = true
                        persistMonitorState()
                        notifyUser("1 цаг хариу баталгаажаагүй", "$chatName: шинэ мессежээс хойш 1 цаг өнгөрлөө. Автомат 3 илгээсэн баталгаа алга.")
                    }
                }
            } catch (_: Exception) {
                notifyUser("Чат DOM уншихад алдаа гарлаа", "$chatName: WebView-ийн мессежийн мэдээллийг тайлж чадсангүй.")
            }
            scheduleNext()
        }
    }

    private fun persistMonitorState() {
        getSharedPreferences("monitor_state", MODE_PRIVATE).edit()
            .putString("chat_url", chatUrl)
            .putString("chat_name", chatName)
            .putString("last_user_text", lastUserText)
            .putString("last_assistant_text", lastAssistantText)
            .putInt("last_user_count", lastUserCount)
            .putLong("pending_since", pendingSince)
            .putBoolean("one_hour_alerted", oneHourAlerted)
            .putBoolean("baseline_ready", baselineReady)
            .apply()
    }

    private fun scheduleNext() {
        handler.removeCallbacks(pollRunnable)
        handler.postDelayed(pollRunnable, 15000L)
    }

    private fun decode(raw: String?): String = if (raw.isNullOrBlank() || raw == "null") "" else
        try { org.json.JSONTokener(raw).nextValue().toString() } catch (_: Exception) { "" }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm=getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(NotificationChannel("chat_monitor_service","Чат мониторинг",NotificationManager.IMPORTANCE_LOW))
        }
    }
    private fun ongoingNotification(message: String): Notification {
        val b=if (Build.VERSION.SDK_INT>=26) Notification.Builder(this,"chat_monitor_service")
            else @Suppress("DEPRECATION") Notification.Builder(this)
        return b.setSmallIcon(android.R.drawable.ic_popup_sync).setContentTitle("ChatGPT Auto Responder")
            .setContentText(message).setOngoing(true).build()
    }
    private fun notifyUser(title:String,message:String) { StatusNotifications.show(this,title,message,9300+(title.hashCode() and 0x3ff)) }
    override fun onDestroy() { handler.removeCallbacksAndMessages(null); web?.stopLoading(); web?.destroy(); web=null; super.onDestroy() }
    override fun onBind(intent:Intent?):IBinder?=null
}