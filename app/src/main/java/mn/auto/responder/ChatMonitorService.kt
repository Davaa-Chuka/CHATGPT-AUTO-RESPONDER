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
    private var pendingSince = 0L
    private var oneHourAlerted = false
    private var baselineReady = false

    override fun onCreate() { super.onCreate(); createChannel() }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        chatName = intent?.getStringExtra("chat_name") ?: chatName
        chatUrl = intent?.getStringExtra("chat_url") ?: chatUrl
        if (!chatUrl.startsWith("https://chatgpt.com/c/") && !chatUrl.startsWith("https://chat.openai.com/c/")) {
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
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    if (!sameChat(url)) {
                        notifyUser("Чатны холбоос баталгаажаагүй", "Бүртгэсэн чаттай URL таарахгүй тул шалгалтыг зогсоолоо.")
                        stopSelf()
                    } else {
                        notifyUser("Арын мониторинг эхэллээ", "$chatName: ChatGPT чат ачааллаа.")
                        poll()
                    }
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
        if (!sameChat(view.url.orEmpty())) {
            notifyUser("Мониторинг зогслоо", "$chatName: чатны URL өөрчлөгдсөн.")
            stopSelf(); return
        }
        val js = """(function(){
          const all=[...document.querySelectorAll('[data-message-author-role]')];
          const users=all.filter(e=>e.getAttribute('data-message-author-role')==='user');
          const as=all.filter(e=>e.getAttribute('data-message-author-role')==='assistant');
          const norm=e=>(e?.innerText||e?.textContent||'').trim();
          const turns=[...document.querySelectorAll('[data-testid^="conversation-turn-"]')];
          return JSON.stringify({users:users.length,assistants:as.length,turns:turns.length,
            user:norm(users[users.length-1]),assistant:norm(as[as.length-1]),
            title:document.title,main:!!document.querySelector('main'),ready:document.readyState});
        })()"""
        view.evaluateJavascript(js) { raw ->
            try {
                val o = JSONObject(decode(raw))
                val user = o.optString("user").trim()
                val assistant = o.optString("assistant").trim()
                if (!baselineReady) {
                    lastUserText = user; lastAssistantText = assistant; baselineReady = true
                    if (o.optInt("users") == 0 && o.optInt("turns") == 0)
                        notifyUser("Мессеж илрүүлэгч ажиллахгүй байна", "$chatName: DOM-оос мессеж олдсонгүй. Нэвтрэлт болон чат ачааллыг шалгана уу.")
                    else notifyUser("Арын мониторинг ажиллаж байна", "$chatName: ${o.optInt("users")} хэрэглэгч, ${o.optInt("assistants")} assistant мессеж илэрлээ.")
                } else {
                    if (user.isNotBlank() && user != lastUserText) {
                        lastUserText = user; pendingSince = System.currentTimeMillis(); oneHourAlerted = false
                        notifyUser("Шинэ чат мессеж илэрлээ", "$chatName: шинэ хэрэглэгчийн мессеж олдлоо. Автомат 3 илгээх одоогоор холбогдоогүй.")
                    }
                    if (assistant.isNotBlank() && assistant != lastAssistantText) {
                        lastAssistantText = assistant
                        if (pendingSince > 0L) {
                            pendingSince = 0L; oneHourAlerted = false
                            notifyUser("ChatGPT хариу илэрлээ", "$chatName: шинэ assistant хариу илэрлээ. Энэ нь автомат 3 илгээгдсэнийг батлахгүй.")
                        }
                    }
                    if (pendingSince > 0L && !oneHourAlerted && System.currentTimeMillis()-pendingSince >= 3600000L) {
                        oneHourAlerted = true
                        notifyUser("1 цаг хариу баталгаажаагүй", "$chatName: шинэ мессежээс хойш 1 цаг өнгөрлөө. Автомат 3 илгээгдсэн баталгаа алга.")
                    }
                }
            } catch (_: Exception) {
                notifyUser("Чат уншихад алдаа гарлаа", "$chatName: мессежийн DOM хариуг тайлж чадсангүй.")
            }
            handler.removeCallbacks(pollRunnable); handler.postDelayed(pollRunnable, 15000L)
        }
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
