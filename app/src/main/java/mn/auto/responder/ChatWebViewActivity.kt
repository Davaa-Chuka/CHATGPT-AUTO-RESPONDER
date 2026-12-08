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
        root.addView(Button(this).apply { text = "Чат шалгах"; setOnClickListener { inspectOnce() } })
        root.addView(Button(this).apply {
            text = "ОНОШИЛГОО ХУУЛАХ"
            setOnClickListener {
                if (lastDiagnosticReport.isBlank()) {
                    status.append("\\nЭхлээд ЧАТ ШАЛГАХ товчийг дарна уу.")
                } else {
                    val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("ChatGPT DOM diagnostics", lastDiagnosticReport))
                    status.append("\\nБүтэн оношилгоог clipboard-д хууллаа.")
                    StatusNotifications.show(this@ChatWebViewActivity, "Оношилгоо хууллаа", "Бүтэн DOM тайлан clipboard-д хадгалагдлаа.", 8104)
                }
            }
        })
        root.addView(Button(this).apply {
            text = "МОНИТОРИНГ ЭХЛҮҮЛЭХ / ЗОГСООХ"
            setOnClickListener {
                monitoring = !monitoring
                if (monitoring) {
                    getSharedPreferences("settings", MODE_PRIVATE).edit().putBoolean("monitor_enabled", true).apply()
                    val serviceIntent = Intent(this@ChatWebViewActivity, ChatMonitorService::class.java)
                    serviceIntent.putExtra("chat_url", registeredUrl)
                    serviceIntent.putExtra("chat_name", chatName)
                    try {
                        if (Build.VERSION.SDK_INT >= 26) startForegroundService(serviceIntent) else startService(serviceIntent)
                        status.append("\nАрын мониторингийн үйлчилгээ эхлүүлэх хүсэлт илгээлээ.")
                    } catch (e: Exception) {
                        monitoring = false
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
        val js = """(function(){
          const norm=e=>(e?.innerText||e?.textContent||'').replace(/\s+/g,' ').trim();
          const selectors=['[data-message-author-role]','[data-message-id]','[data-testid*="message"]','[data-testid*="conversation"]','[role="article"]','article','main'];
          const counts={}; selectors.forEach(sel=>{try{counts[sel]=document.querySelectorAll(sel).length}catch(e){counts[sel]=-1}});
          const main=document.querySelector('main');
          const editors=[...document.querySelectorAll('#prompt-textarea,textarea,[contenteditable="true"],[role="textbox"]')].filter(x=>x.getClientRects().length);
          const candidates=[...document.querySelectorAll('[data-message-author-role],[data-message-id],[data-testid*="message"],[data-testid*="conversation"],[role="article"],article')];
          const unique=[...new Set(candidates)].filter(e=>norm(e).length>25).slice(-18).map(e=>({
            tag:e.tagName,role:e.getAttribute('data-message-author-role')||e.getAttribute('role')||'',
            testid:e.getAttribute('data-testid')||'',messageId:e.getAttribute('data-message-id')||'',
            cls:(typeof e.className==='string'?e.className:'').slice(0,80),text:norm(e).slice(0,220)
          }));
          const textSamples=main?[...main.querySelectorAll('*')].map(e=>{
            const direct=[...e.childNodes].filter(n=>n.nodeType===Node.TEXT_NODE).map(n=>n.textContent||'').join(' ').replace(/\s+/g,' ').trim();
            const rect=e.getBoundingClientRect();
            return {tag:e.tagName,role:e.getAttribute('role')||'',testid:e.getAttribute('data-testid')||'',
              cls:(typeof e.className==='string'?e.className:'').slice(0,90),direct:direct.slice(0,180),
              textLength:norm(e).length,visible:rect.width>0&&rect.height>0};
          }).filter(x=>x.visible&&x.direct.length>12).slice(-24):[];
          const roots=[document];
          const shadowHosts=[...document.querySelectorAll('*')].filter(e=>e.shadowRoot);
          shadowHosts.forEach(e=>roots.push(e.shadowRoot));
          const frameInfo=[...document.querySelectorAll('iframe')].map(f=>{
            try{return {src:f.src||'',sameOrigin:!!f.contentDocument,body:f.contentDocument?norm(f.contentDocument.body).slice(-500):''}}
            catch(e){return {src:f.src||'',sameOrigin:false,body:'cross-origin'};}
          });
          const deepSamples=[];
          roots.forEach(root=>{
            try{
              [...root.querySelectorAll('*')].forEach(e=>{
                const direct=[...e.childNodes].filter(n=>n.nodeType===Node.TEXT_NODE)
                  .map(n=>n.textContent||'').join(' ').replace(/\s+/g,' ').trim();
                if(direct.length>12){
                  const rect=e.getBoundingClientRect();
                  deepSamples.push({tag:e.tagName,role:e.getAttribute('role')||'',
                    testid:e.getAttribute('data-testid')||'',cls:(typeof e.className==='string'?e.className:'').slice(0,100),
                    direct:direct.slice(0,260),visible:rect.width>0&&rect.height>0});
                }
              });
            }catch(e){}
          });
          const ancestorSamples=[];
          const targets=[...document.querySelectorAll('main p,main [dir="auto"]')].slice(-28);
          targets.forEach((node,idx)=>{
            const chain=[];let cur=node;
            for(let depth=0;cur&&depth<5;depth++,cur=cur.parentElement){
              const direct=[...cur.childNodes].filter(n=>n.nodeType===Node.TEXT_NODE)
                .map(n=>n.textContent||'').join(' ').replace(/\\s+/g,' ').trim();
              chain.push({tag:cur.tagName,role:cur.getAttribute('role')||'',
                testid:cur.getAttribute('data-testid')||'',author:cur.getAttribute('data-message-author-role')||'',
                cls:(typeof cur.className==='string'?cur.className:'').slice(0,180),
                text:norm(cur).slice(0,280),direct:direct.slice(0,160)});
            }
            ancestorSamples.push({index:idx,tag:node.tagName,dir:node.getAttribute('dir')||'',
              text:norm(node).slice(0,280),chain:chain});
          });
          const mainText=norm(main),bodyText=norm(document.body);
          const loading=/loading chatgpt conversation/i.test(mainText+' '+bodyText);
          const extraCounts={conversationTurn:document.querySelectorAll('[data-testid*="conversation-turn"]').length,
            messageClass:document.querySelectorAll('[class*="message"],[class*="markdown"]').length,
            paragraphs:document.querySelectorAll('main p').length,dirAuto:document.querySelectorAll('main [dir="auto"]').length,
            shadowHosts:shadowHosts.length,iframes:frameInfo.length};
          return JSON.stringify({url:location.href,title:document.title,ready:document.readyState,counts:counts,extraCounts:extraCounts,
            loading:loading,editor:editors.length>0,editorCount:editors.length,mainText:mainText.slice(-1800),
            bodyText:bodyText.slice(-2200),candidates:unique,textSamples:textSamples,
            deepSamples:deepSamples.filter(x=>x.visible).slice(-35),ancestorSamples:ancestorSamples,frames:frameInfo});
        })()"""
        web.evaluateJavascript(js) { raw ->
            try {
                val o = org.json.JSONObject(decodeJs(raw))
                val counts = o.optJSONObject("counts")?.toString() ?: "тооллого алга"
                val candidates = o.optJSONArray("candidates")?.toString()?.take(900) ?: "candidate алга"
                val samples = o.optJSONArray("textSamples")?.toString()?.take(1400) ?: "text sample алга"
                val deep = o.optJSONArray("deepSamples")?.toString()?.take(6000) ?: "deep sample алга"
                val frames = o.optJSONArray("frames")?.toString()?.take(1400) ?: "iframe алга"
                val ancestors = o.optJSONArray("ancestorSamples")?.toString()?.take(9000) ?: "ancestor sample алга"
                val extra = o.optJSONObject("extraCounts")?.toString() ?: "нэмэлт тооллого алга"
                lastDiagnosticReport = "CHAT DOM DIAGNOSTICS\\nНэр: $chatName\\nURL: ${o.optString("url")}\\nDOM: ${o.optString("ready")}\\nLoading: ${o.optBoolean("loading")}\\nSelectors: $counts\\nExtra: $extra\\nEditor: ${o.optBoolean("editor")} (${o.optInt("editorCount")})\\nMAIN: ${o.optString("mainText")}\\nBODY: ${o.optString("bodyText")}\\nCANDIDATES: $candidates\\nTEXT SAMPLES: $samples\\nDEEP TEXT: $deep\\nANCESTOR SAMPLES: $ancestors\\nIFRAMES: $frames"
                status.text = "ЧАТ ШАЛГАЛТ\\nНэр: $chatName\\nDOM: ${o.optString("ready")} | Loading: ${o.optBoolean("loading")}\\nSelector: $counts\\nНэмэлт: $extra\\nБичих талбар: ${o.optBoolean("editor")} (${o.optInt("editorCount")})\\nANCESTOR SAMPLE: $ancestors\\nDEEP TEXT: $deep\\nIFRAME: $frames\\nTEXT SAMPLE: $samples\\nCANDIDATE: $candidates\\nMAIN: ${o.optString("mainText").takeLast(400)}\\nОношилгоо: 3 илгээгээгүй."
                StatusNotifications.show(this, "Чат шалгалт дууслаа", "$chatName: DOM бүтэц шалгалаа. Одоогоор 3 илгээгээгүй.", 8103)
            } catch (_: Exception) {
                status.text = "DOM хариу уншигдсангүй. Хариу илгээгээгүй."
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
            const nodes=[...document.querySelectorAll('[data-message-author-role]')];
            const users=nodes.filter(x=>x.getAttribute('data-message-author-role')==='user');
            const u=users.length?users[users.length-1]:null;
            return JSON.stringify({user:u?(u.innerText||'').trim():'',count:nodes.length});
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
