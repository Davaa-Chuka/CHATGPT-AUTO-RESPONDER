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
        status = TextView(this).apply { text = "ChatGPT WebView оношилгоо"; textSize = 14f }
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
        val js = """
            (function() {
              const sels = [
                '[data-message-author-role]',
                '[data-testid^="conversation-turn-"]',
                '[data-testid*="conversation-turn"]',
                '[data-testid*="message"]',
                'main article',
                'main [data-testid]'
              ];
              const counts = {};
              sels.forEach(s => { try { counts[s] = document.querySelectorAll(s).length; } catch(e) { counts[s] = -1; } });
              const editors = Array.from(document.querySelectorAll(
                '#prompt-textarea, textarea, [contenteditable="true"], [role="textbox"]'
              )).filter(e => e.getClientRects().length);
              const roleNodes = Array.from(document.querySelectorAll('[data-message-author-role]'));
              const last = roleNodes.length ? roleNodes[roleNodes.length - 1] : null;
              const main = document.querySelector('main');
              const bodyText = (main || document.body).innerText || '';
              return JSON.stringify({
                url: location.href,
                title: document.title,
                main: !!main,
                counts: counts,
                editor: editors.length > 0,
                visibleEditors: editors.length,
                roleCount: roleNodes.length,
                lastRole: last ? last.getAttribute('data-message-author-role') : '',
                lastText: last ? (last.innerText || '').slice(0, 180) : '',
                pageText: bodyText.slice(-700)
              });
            })()
        """.trimIndent()
        web.evaluateJavascript(js) { raw ->
            try {
                val decoded = org.json.JSONObject(org.json.JSONTokener(raw).nextValue().toString())
                val counts = decoded.optJSONObject("counts")?.toString(2) ?: "{}"
                status.text = "Хуудас: " + decoded.optString("title") +
                    "\nURL зөв: " + decoded.optString("url").contains("/c/") +
                    "\nmain хэсэг: " + decoded.optBoolean("main") +
                    "\nБичих талбар: " + if(decoded.optBoolean("editor")) "илэрсэн" else "илрээгүй" +
                    "\nМессежийн тоо: " + decoded.optInt("roleCount") +
                    "\nСүүлийн үүрэг: " + decoded.optString("lastRole") +
                    "\nЭлементүүдийн тоо:\n" + counts +
                    "\nСүүлийн текстийн хэсэг:\n" + decoded.optString("pageText").takeLast(500)
            } catch (_: Exception) {
                status.text = "DOM оношилгооны хариуг уншиж чадсангүй. Дахин шалгана уу."
            }
        }
    }

    override fun onDestroy() { web.stopLoading(); web.destroy(); super.onDestroy() }
}
