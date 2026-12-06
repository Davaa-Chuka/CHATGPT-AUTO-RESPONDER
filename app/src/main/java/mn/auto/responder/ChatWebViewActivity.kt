package mn.auto.responder

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class ChatWebViewActivity : Activity() {
    private lateinit var web: WebView
    private lateinit var status: TextView
    private var chatName = "Бүртгэсэн чат"
    private var registeredUrl = ""
    private val handler = Handler(Looper.getMainLooper())
    private var monitoring = false
    private var baselineReady = false
    private var lastAssistantText = ""
    private var lastNoticeKey = ""

    private val poll = object : Runnable {
        override fun run() {
            if (!monitoring || !::web.isInitialized) return
            inspectForChanges()
            handler.postDelayed(this, 5000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        registeredUrl = intent.getStringExtra("chat_url").orEmpty()
        chatName = intent.getStringExtra("chat_name").orEmpty().ifBlank { "Бүртгэсэн чат" }
        StatusNotifications.createChannel(this)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(8,8,8,8) }
        status = TextView(this).apply { text = "ChatGPT WebView оношилгоо"; textSize = 13f; setPadding(4,4,4,4) }
        root.addView(ScrollView(this).apply {
            addView(status)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(145))
        })
        web = WebView(this)
        web.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, pageUrl: String) {
                status.text = "Хуудас ачааллаа. Чат шалгах эсвэл мониторинг эхлүүлэх боломжтой.\nURL: $pageUrl"
                if (sameConversation(pageUrl)) {
                    StatusNotifications.show(this@ChatWebViewActivity, "Чат нээгдлээ", "$chatName: бүртгэсэн чат нээгдсэн.", 8101)
                    if (monitoring) startBaseline()
                } else {
                    StatusNotifications.show(this@ChatWebViewActivity, "Чатын холбоос зөрлөө", "$chatName: нээгдсэн URL бүртгэсэн чаттай таарахгүй. Хариу илгээхгүй.", 8102)
                }
            }
        }
        root.addView(web)
        root.addView(Button(this).apply { text = "Чат шалгах"; setOnClickListener { inspectOnce() } })
        root.addView(Button(this).apply {
            text = "МОНИТОРИНГ ЭХЛҮҮЛЭХ / ЗОГСООХ"
            setOnClickListener {
                monitoring = !monitoring
                if (monitoring) {
                    baselineReady = false
                    lastAssistantText = ""
                    startBaseline()
                    handler.removeCallbacks(poll)
                    handler.post(poll)
                    status.append("\nМониторинг эхэллээ: 5 секунд тутам шалгана. Зөвхөн энэ дэлгэц нээлттэй үед.")
                    StatusNotifications.show(this@ChatWebViewActivity, "Мониторинг эхэллээ", "$chatName: энэ дэлгэц нээлттэй үед 5 секунд тутам шалгана.", 8110)
                } else {
                    handler.removeCallbacks(poll)
                    status.append("\nМониторинг зогслоо.")
                    StatusNotifications.show(this@ChatWebViewActivity, "Мониторинг зогслоо", "$chatName: шалгалт зогссон.", 8110)
                }
            }
        })
        setContentView(root)
        if (registeredUrl.startsWith("https://chatgpt.com/c/") || registeredUrl.startsWith("https://chat.openai.com/c/")) {
            web.loadUrl(registeredUrl)
        } else {
            status.text = "Буруу ChatGPT URL"
            StatusNotifications.show(this, "Холбоосын алдаа", "$chatName: ChatGPT URL буруу байна.", 8102)
        }
    }

    private fun sameConversation(current: String): Boolean {
        return try {
            val expected = android.net.Uri.parse(registeredUrl)
            val actual = android.net.Uri.parse(current)
            expected.host == actual.host && expected.path?.trimEnd('/') == actual.path?.trimEnd('/')
        } catch (_: Exception) { false }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun startBaseline() {
        if (!sameConversation(web.url.orEmpty())) return
        val js = """(function(){const a=[...document.querySelectorAll('[data-message-author-role="assistant"]')];return a.length?a[a.length-1].innerText||'':''})()"""
        web.evaluateJavascript(js) { raw ->
            lastAssistantText = decodeJs(raw)
            baselineReady = true
            status.append("\nЭхний төлөв хадгаллаа. Шинэ assistant мессежийг хүлээнэ.")
        }
    }

    private fun inspectOnce() {
        if (!sameConversation(web.url.orEmpty())) {
            status.text = "Бүртгэсэн чаттай URL таарахгүй. Хариу илгээхгүй."
            StatusNotifications.show(this, "Чат баталгаажаагүй", "$chatName: URL таарахгүй байна.", 8102)
            return
        }
        val js = """(function(){const n=[...document.querySelectorAll('[data-message-author-role]')];const e=[...document.querySelectorAll('#prompt-textarea,textarea,[contenteditable="true"],[role="textbox"]')].filter(x=>x.getClientRects().length);const l=n.length?n[n.length-1]:null;return JSON.stringify({count:n.length,role:l?l.getAttribute('data-message-author-role'):'',text:l?(l.innerText||'').slice(0,300):'',editor:e.length>0,title:document.title})})()"""
        web.evaluateJavascript(js) { raw ->
            try {
                val o = org.json.JSONObject(decodeJs(raw))
                status.text = "ЧАТ ШАЛГАЛТ\nНэр: $chatName\nURL таарсан: тийм\nМессежийн тоо: ${o.optInt("count")}\nСүүлийн үүрэг: ${o.optString("role")}\nБичих талбар: ${o.optBoolean("editor")}\nСүүлийн текст: ${o.optString("text")}\nАвтомат хариу: илгээгээгүй."
                StatusNotifications.show(this, "Чат шалгалт дууслаа", "$chatName: ${o.optInt("count")} мессеж илэрлээ. Одоогоор 3 илгээгээгүй.", 8103)
            } catch (_: Exception) {
                status.text = "DOM хариу уншигдсангүй."
                StatusNotifications.show(this, "Шалгалтын алдаа", "$chatName: мессеж уншиж чадсангүй; 3 илгээгээгүй.", 8105)
            }
        }
    }

    private fun inspectForChanges() {
        if (!sameConversation(web.url.orEmpty())) {
            monitoring = false
            handler.removeCallbacks(poll)
            StatusNotifications.show(this, "Мониторинг зогслоо", "$chatName: чатны URL өөрчлөгдсөн тул аюулгүй байдлаар зогсоолоо.", 8111)
            return
        }
        val js = """(function(){const a=[...document.querySelectorAll('[data-message-author-role="assistant"]')];return a.length?a[a.length-1].innerText||'':''})()"""
        web.evaluateJavascript(js) { raw ->
            val latest = decodeJs(raw).trim()
            if (!baselineReady) {
                lastAssistantText = latest
                baselineReady = true
                return@evaluateJavascript
            }
            if (latest.isNotBlank() && latest != lastAssistantText) {
                lastAssistantText = latest
                val key = latest.hashCode().toString()
                if (key != lastNoticeKey) {
                    lastNoticeKey = key
                    status.text = "ШИНЭ МЕССЕЖ ИЛЭРЛЭЭ\n${latest.take(350)}\nТөлөв: зөвхөн илрүүлсэн; 3 автоматаар илгээгээгүй."
                    StatusNotifications.show(this, "Шинэ хариу илэрлээ", "$chatName: шинэ assistant мессеж илэрлээ. 3 хараахан илгээгээгүй.", 8112)
                }
            }
        }
    }

    private fun decodeJs(raw: String?): String {
        if (raw.isNullOrBlank() || raw == "null") return ""
        return try { org.json.JSONTokener(raw).nextValue().toString() } catch (_: Exception) { "" }
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(poll)
        if (monitoring) StatusNotifications.show(this, "Мониторинг түр зогслоо", "$chatName: дэлгэцээс гарахад WebView мониторинг түр зогсдог.", 8113)
    }

    override fun onResume() {
        super.onResume()
        if (monitoring) handler.post(poll)
    }

    override fun onDestroy() {
        handler.removeCallbacks(poll)
        web.stopLoading()
        web.destroy()
        super.onDestroy()
    }
}
