package mn.auto.responder

import android.app.Activity
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.view.ViewGroup

class ChatWebViewActivity : Activity() {
    private lateinit var web: WebView
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent.getStringExtra("chat_url").orEmpty()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(8,8,8,8) }
        status = TextView(this).apply { text = "ChatGPT WebView туршилт"; textSize = 14f }
        root.addView(status)
        web = WebView(this)
        web.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, pageUrl: String) {
                status.text = "Хуудас ачааллаа. Чат шалгах товч дарна уу."
            }
        }
        root.addView(web)
        root.addView(Button(this).apply { text = "Чат шалгах"; setOnClickListener { inspect() } })
        setContentView(root)
        if (url.startsWith("https://chatgpt.com/c/") || url.startsWith("https://chat.openai.com/c/")) web.loadUrl(url)
        else status.text = "Буруу ChatGPT URL"
    }

    private fun inspect() {
        val js = "(function(){const m=document.querySelector('main');const a=m?m.querySelectorAll('[data-message-author-role]'):[];const e=document.querySelector('#prompt-textarea,textarea,[contenteditable=true]');const x=a.length?a[a.length-1]:null;return JSON.stringify({url:location.href,count:a.length,role:x?x.getAttribute('data-message-author-role'):'',text:x?(x.innerText||'').slice(0,250):'',editor:!!e});})()"
        web.evaluateJavascript(js) { raw ->
            try {
                val o = org.json.JSONObject(org.json.JSONTokener(raw).nextValue().toString())
                status.text = "URL: " + o.optString("url") + "\nМессеж: " + o.optInt("count") +
                    "\nСүүлийн үүрэг: " + o.optString("role") +
                    "\nБичих талбар: " + if(o.optBoolean("editor")) "илэрсэн" else "илрээгүй" +
                    "\nТекст: " + o.optString("text")
            } catch (_: Exception) { status.text = "Хуудасны бүтцийг уншиж чадсангүй." }
        }
    }

    override fun onDestroy() { web.stopLoading(); web.destroy(); super.onDestroy() }
}
