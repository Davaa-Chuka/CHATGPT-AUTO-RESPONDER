package mn.auto.responder

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Build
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
    private var pendingUserMessage = ""
    private var pendingSinceMs = 0L
    private var lastDiagnosticReport = ""
    private var hourlyAlertSent = false
    private val pendingReplyAlert = Runnable {
        if (pendingUserMessage.isNotBlank() && !hourlyAlertSent) {
            hourlyAlertSent = true
            StatusNotifications.show(this, "1 цаг хариу илгээгдсэнгүй", "$chatName: шинэ мессежид автомат 3 илгээсэн баталгаа 1 цагийн турш алга. Аппын ажиллагааг шалгана уу.", 8120)
            if (::status.isInitialized) status.append("\nАНХААРУУЛГА: 1 цаг өнгөрсөн ч автомат 3 илгээсэн баталгаа алга.")
        }
    }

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
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(280))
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
        root.addView(Button(this).apply { text = "DOM ОНОШИЛГОО (3 илгээхгүй)"; setOnClickListener { inspectOnce() } })
        root.addView(Button(this).apply {
            text = "ОНОШИЛГОО ХУУЛАХ"
            setOnClickListener {
                if (lastDiagnosticReport.isBlank()) {
                    status.append("\nЭхлээд ЧАТ ШАЛГАХ товчийг дарна уу.")
                } else {
                    val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("ChatGPT DOM diagnostics", lastDiagnosticReport))
                    status.append("\nБүтэн оношилгоог clipboard-д хууллаа.")
                    StatusNotifications.show(this@ChatWebViewActivity, "Оношилгоо хууллаа", "Бүтэн DOM тайлан clipboard-д хадгалагдлаа.", 8104)
                }
            }
        })
        root.addView(Button(this).apply {
            text = "БҮХ ЧАТНЫ МОНИТОРИНГ ЭХЛҮҮЛЭХ / ЗОГСООХ"
            setOnClickListener {
                monitoring = !getSharedPreferences("settings", MODE_PRIVATE).getBoolean("monitor_enabled", false)
                if (monitoring) {
                    getSharedPreferences("settings", MODE_PRIVATE).edit().putBoolean("monitor_enabled", true).apply()
                    val serviceIntent = Intent(this@ChatWebViewActivity, ChatMonitorService::class.java)
                    serviceIntent.putExtra("multi_profile_monitor", true)
                    try {
                        if (Build.VERSION.SDK_INT >= 26) startForegroundService(serviceIntent) else startService(serviceIntent)
                        status.append("\nБүртгэсэн бүх чатны мониторинг эхлүүлэх хүсэлт илгээлээ.")
                    } catch (e: Exception) {
                        monitoring = false
                        getSharedPreferences("settings", MODE_PRIVATE).edit().putBoolean("monitor_enabled", false).apply()
                        status.append("\nАрын үйлчилгээ эхэлсэнгүй: ${e.message}")
                        StatusNotifications.show(this@ChatWebViewActivity, "Мониторинг эхэлсэнгүй", "$chatName: Android үйлчилгээ эхлүүлж чадсангүй.", 8110)
                    }
                } else {
                    getSharedPreferences("settings", MODE_PRIVATE).edit().putBoolean("monitor_enabled", false).apply()
                    stopService(Intent(this@ChatWebViewActivity, ChatMonitorService::class.java))
                    status.append("\nАрын мониторинг зогсоох хүсэлт илгээлээ.")
                    StatusNotifications.show(this@ChatWebViewActivity, "Мониторинг зогслоо", "$chatName: шалгалт зогсоох хүсэлт илгээлээ.", 8110)
                }
            }
        })
        setContentView(root)
        if (ChatUrlPolicy.isValidChatUrl(registeredUrl)) {
            web.loadUrl(registeredUrl)
        } else {
            status.text = "Буруу ChatGPT URL"
            StatusNotifications.show(this, "Холбоосын алдаа", "$chatName: ChatGPT URL буруу байна.", 8102)
        }
    }

    private fun sameConversation(current: String): Boolean =
        ChatUrlPolicy.sameConversation(registeredUrl, current)

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun startBaseline() {
        if (!sameConversation(web.url.orEmpty())) return
        val js = """(function(){${ChatDomScript.helpers};const a=readTurns().assistants;return messageText(a[a.length-1])})()"""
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
        lastDiagnosticReport = "DOM diagnostic started; waiting for WebView callback."
        val js = """(function(){
          const report={ready:document.readyState,counts:{},samples:[],errors:[]};
          try {
            const selectors=['main','article','[data-message-author-role]','[data-turn]','[data-testid*="conversation-turn"]','[data-message-id]','#prompt-textarea','iframe','[role="article"]'];
            selectors.forEach(sel=>{report.counts[sel]=document.querySelectorAll(sel).length;});
            const describe=e=>({tag:e.tagName,role:e.getAttribute('role'),label:e.getAttribute('aria-label'),testid:e.getAttribute('data-testid'),editable:e.getAttribute('contenteditable'),attrs:[...e.attributes].map(a=>a.name),cls:(typeof e.className==='string'?e.className:'').slice(0,180)});
            const chain=e=>{const out=[];for(let i=0;e&&i<12;i++,e=e.parentElement)out.push(describe(e));return out;};
            const nodes=[...document.querySelectorAll('main p')].filter(e=>!e.closest('[contenteditable="true"]'));
            report.samples=[...new Set([...nodes.slice(0,3),...nodes.slice(-3)])].map(chain);
            report.editors=[...document.querySelectorAll('[contenteditable="true"],textarea,[role="textbox"]')].slice(0,5).map(chain);
            report.controls=[...document.querySelectorAll('main button')].slice(-30).map(e=>({control:describe(e),parents:chain(e).slice(1,5)}));
          } catch(e){report.errors.push('structure: '+String(e));}
          try {
            ${ChatDomScript.helpers}
            const t=readTurns();
            report.detected={users:t.users.length,assistants:t.assistants.length,lastRole:t.lastRole,source:t.source};
          } catch(e){report.errors.push('detector: '+String(e));}
          return JSON.stringify(report);
        })()"""
        web.evaluateJavascript(js) { raw ->
            try {
                val o = org.json.JSONObject(decodeJs(raw))
                lastDiagnosticReport = "CHAT DOM DIAGNOSTICS (structure only)\n" + o.toString(2)
                status.text = lastDiagnosticReport
                val detected = o.optJSONObject("detected")
                val counts = "U=" + (detected?.optInt("users") ?: 0) + ", A=" + (detected?.optInt("assistants") ?: 0) + ", role=" + detected?.optString("lastRole").orEmpty()
                StatusNotifications.show(this, "DOM оношилгоо (илгээлт биш)", "$chatName: $counts. Автомат илгээлтийн төлөвийг арын үйлчилгээний мэдэгдлээс харна.", 8103)
            } catch (e: Exception) {
                lastDiagnosticReport = "DOM diagnostic failed: " + e.javaClass.simpleName + "; callback=" + (if (raw == null) "null" else if (raw == "null") "JS null" else "length " + raw.length)
                status.text = lastDiagnosticReport + "\nХариу илгээгээгүй."
                StatusNotifications.show(this, "Шалгалтын алдаа", "$chatName: DOM оношилгоо уншиж чадсангүй; 3 илгээгээгүй.", 8105)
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
        val js = """(function(){
            ${ChatDomScript.helpers}
            const turns=readTurns();
            return JSON.stringify({user:norm(turns.users[turns.users.length-1]),count:turns.users.length+turns.assistants.length});
        })()"""
        web.evaluateJavascript(js) { raw ->
            try {
                val o = org.json.JSONObject(decodeJs(raw))
                val latestUser = o.optString("user").trim()
                if (!baselineReady) {
                    pendingUserMessage = latestUser
                    baselineReady = true
                    return@evaluateJavascript
                }
                if (latestUser.isNotBlank() && latestUser != pendingUserMessage) {
                    pendingUserMessage = latestUser
                    pendingSinceMs = System.currentTimeMillis()
                    hourlyAlertSent = false
                    handler.removeCallbacks(pendingReplyAlert)
                    handler.postDelayed(pendingReplyAlert, 60L * 60L * 1000L)
                    val key = latestUser.hashCode().toString()
                    if (key != lastNoticeKey) {
                        lastNoticeKey = key
                        status.text = "ШИНЭ ХЭРЭГЛЭГЧИЙН МЕССЕЖ ИЛЭРЛЭЭ\n${latestUser.take(300)}\n1 цагийн хариуны хяналт эхэллээ. Автомат 3 одоогоор холбогдоогүй."
                        StatusNotifications.show(this, "Шинэ мессеж илэрлээ", "$chatName: шинэ хэрэглэгчийн мессеж илэрсэн. 1 цагийн дотор автомат хариу баталгаажаагүй бол сануулна.", 8112)
                    }
                }
            } catch (_: Exception) {
                StatusNotifications.show(this, "Мессеж шалгах алдаа", "$chatName: шинэ мессежийн төлөвийг уншиж чадсангүй.", 8114)
            }
        }
    }

    private fun decodeJs(raw: String?): String {
        if (raw.isNullOrBlank() || raw == "null") return ""
        return try { org.json.JSONTokener(raw).nextValue().toString() } catch (_: Exception) { "" }
    }

    override fun onPause() {
        super.onPause()
        // Stop only the Activity's visible diagnostic polling.
        // ChatMonitorService owns background monitoring and must remain running.
        handler.removeCallbacks(poll)
        if (monitoring) {
            status.append("\nАппын дэлгэц далд орлоо. Арын мониторингийн үйлчилгээ тусдаа үргэлжилж байна; мэдэгдлийн төлөвөөр баталгаажуулна уу.")
        }
    }

    override fun onResume() {
        super.onResume()
        if (monitoring) handler.post(poll)
    }

    override fun onDestroy() {
        handler.removeCallbacks(poll)
        handler.removeCallbacks(pendingReplyAlert)
        web.stopLoading()
        web.destroy()
        super.onDestroy()
    }
}
