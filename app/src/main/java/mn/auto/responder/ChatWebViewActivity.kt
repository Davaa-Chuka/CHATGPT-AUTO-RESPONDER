package mn.auto.responder

import android.app.Activity
import android.os.Bundle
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
    private var chatName: String = "Бүртгэсэн чат"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent.getStringExtra("chat_url").orEmpty()
        chatName = intent.getStringExtra("chat_name").orEmpty().ifBlank { "Бүртгэсэн чат" }
        StatusNotifications.createChannel(this)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(8,8,8,8) }
        status = TextView(this).apply { text = "ChatGPT WebView оношилгоо"; textSize = 13f; setPadding(4,4,4,4) }
        val statusScroll = ScrollView(this).apply {
            addView(status)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(150))
        }
        root.addView(statusScroll)
        web = WebView(this)
        web.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, pageUrl: String) {
                status.text = "Хуудас ачааллаа. Чат шалгах товч дарна уу.\nURL: $pageUrl"
                StatusNotifications.show(this@ChatWebViewActivity, "Чат нээгдлээ", "$chatName: WebView хуудас ачааллаа. Мессеж шалгах шаардлагатай.", 8101)
            }
        }
        root.addView(web)
        root.addView(Button(this).apply { text = "Чат шалгах"; setOnClickListener { inspect() } })
        setContentView(root)
        if (url.startsWith("https://chatgpt.com/c/") || url.startsWith("https://chat.openai.com/c/")) web.loadUrl(url)
        else {
            status.text = "Буруу ChatGPT URL"
            StatusNotifications.show(this, "Холбоосын алдаа", "$chatName: ChatGPT URL буруу байна.", 8102)
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun inspect() {
        val js = """
            (function() {
              const sels = ['[data-message-author-role]','[data-testid^="conversation-turn-"]',
                '[data-testid*="conversation-turn"]','[data-testid*="message"]','main article'];
              const counts = {};
              sels.forEach(s => { try { counts[s] = document.querySelectorAll(s).length; } catch(e) { counts[s] = -1; } });
              const editors = Array.from(document.querySelectorAll(
                '#prompt-textarea, textarea, [contenteditable="true"], [role="textbox"]'
              )).filter(e => e.getClientRects().length);
              const nodes = Array.from(document.querySelectorAll('[data-message-author-role]'));
              const last = nodes.length ? nodes[nodes.length - 1] : null;
              const main = document.querySelector('main');
              const text = (main || document.body).innerText || '';
              return JSON.stringify({url:location.href,title:document.title,main:!!main,counts:counts,
                editor:editors.length>0,visibleEditors:editors.length,roleCount:nodes.length,
                lastRole:last?last.getAttribute('data-message-author-role'):'',
                lastText:last?(last.innerText||'').slice(0,160):'',pageText:text.slice(-500)});
            })()
        """.trimIndent()
        web.evaluateJavascript(js) { raw ->
            try {
                val o = org.json.JSONObject(org.json.JSONTokener(raw).nextValue().toString())
                val counts = o.optJSONObject("counts")?.toString(2) ?: "{}"
                status.text = "ОНОШИЛГОО\nХуудас: " + o.optString("title") +
                    "\nURL зөв: " + o.optString("url").contains("/c/") +
                    "\nmain: " + o.optBoolean("main") +
                    "\nБичих талбар: " + if(o.optBoolean("editor")) "илэрсэн" else "илрээгүй" +
                    "\nМессежийн тоо: " + o.optInt("roleCount") +
                    "\nСүүлийн үүрэг: " + o.optString("lastRole") +
                    "\nЭлементүүд:\n" + counts +
                    "\nСүүлийн текст:\n" + o.optString("pageText").takeLast(400)
                val count = o.optInt("roleCount")
                if (count > 0) {
                    StatusNotifications.show(this@ChatWebViewActivity, "Мессеж илэрлээ", "$chatName: DOM-оос $count мессеж илэрлээ. Автомат хариу хараахан илгээгээгүй.", 8103)
                } else {
                    StatusNotifications.show(this@ChatWebViewActivity, "Мессеж илрээгүй", "$chatName: мессежийн DOM олдсонгүй. Хариу илгээгээгүй.", 8104)
                }
            } catch (_: Exception) {
                status.text = "DOM оношилгооны хариуг уншиж чадсангүй."
                StatusNotifications.show(this@ChatWebViewActivity, "Шалгалтын алдаа", "$chatName: DOM хариуг уншиж чадсангүй. Хариу илгээгээгүй.", 8105)
            }
        }
    }

    override fun onDestroy() { web.stopLoading(); web.destroy(); super.onDestroy() }
}
