package mn.auto.responder

import android.content.Intent
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.TextView
import android.view.View
import android.view.ViewGroup
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.json.JSONTokener
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class AndroidSmokeTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun launch(): MainActivity =
        instrumentation.startActivitySync(Intent(instrumentation.targetContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity

    private fun containsText(view: View, wanted: String): Boolean {
        if (view is TextView && view.text.toString().contains(wanted)) return true
        if (view is ViewGroup) for (i in 0 until view.childCount) {
            if (containsText(view.getChildAt(i), wanted)) return true
        }
        return false
    }

    @Test fun appLaunchesAndShowsMultiChatControls() {
        val activity = launch()
        try {
            instrumentation.waitForIdleSync()
            instrumentation.runOnMainSync {
                assertFalse(activity.isFinishing)
                assertTrue(containsText(activity.window.decorView, "ChatGPT Auto Responder"))
                assertTrue(containsText(activity.window.decorView, "БҮХ ЧАТНЫ МОНИТОРИНГ ЭХЛҮҮЛЭХ"))
            }
        } finally { instrumentation.runOnMainSync { activity.finish() } }
    }

    @Test fun androidWebViewReadsExplicitRolesAndIgnoresHiddenMessages() {
        val activity = launch()
        val ready = CountDownLatch(1)
        val reply = CountDownLatch(1)
        val raw = AtomicReference<String?>()
        val web = AtomicReference<WebView>()
        try {
            instrumentation.runOnMainSync {
                val view = WebView(activity)
                web.set(view)
                activity.setContentView(view)
                view.settings.javaScriptEnabled = true
                view.settings.blockNetworkLoads = true
                view.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String) { ready.countDown() }
                }
                view.loadDataWithBaseURL(null, """
                    <!doctype html><html><body><main>
                    <div data-message-author-role="user">3</div>
                    <div data-message-author-role="assistant">done</div>
                    <div data-message-author-role="user" hidden>hidden</div>
                    </main></body></html>
                """.trimIndent(), "text/html", "UTF-8", null)
            }
            assertTrue("WebView did not load local fixture", ready.await(20, TimeUnit.SECONDS))
            instrumentation.runOnMainSync {
                val js = """(function(){
                    ${ChatDomScript.helpers}
                    const t=readTurns();
                    return JSON.stringify({users:t.users.length,assistants:t.assistants.length,role:t.lastRole,text:messageText(t.assistants[0])});
                })()"""
                web.get().evaluateJavascript(js) { value -> raw.set(value); reply.countDown() }
            }
            assertTrue("WebView JavaScript did not return", reply.await(15, TimeUnit.SECONDS))
            val o = JSONObject(JSONTokener(raw.get() ?: "null").nextValue().toString())
            assertEquals(1, o.getInt("users"))
            assertEquals(1, o.getInt("assistants"))
            assertEquals("assistant", o.getString("role"))
            assertEquals("done", o.getString("text"))
        } finally {
            instrumentation.runOnMainSync { web.get()?.destroy(); activity.finish() }
        }
    }

    /** Local HTML exercises the exact production send script, with network disabled. */
    @Test fun androidWebViewSendsOnceAndRejectsStaleDecisionAcrossCycles() {
        val activity = launch()
        val ready = CountDownLatch(1)
        val web = AtomicReference<WebView>()
        val url = "https://fixture.invalid/c/local-test"
        try {
            instrumentation.runOnMainSync {
                val view = WebView(activity)
                web.set(view)
                activity.setContentView(view)
                view.settings.javaScriptEnabled = true
                view.settings.blockNetworkLoads = true
                view.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String) { ready.countDown() }
                }
                view.loadDataWithBaseURL(url, """
                    <!doctype html><html><body><main>
                    <div data-message-author-role="user">3</div>
                    <div data-message-author-role="assistant">done</div>
                    </main><form>
                    <div id="prompt-textarea" contenteditable="true" style="min-height:30px"></div>
                    <button type="button" data-testid="send-button">Send</button>
                    </form><script>
                    window.clicks=0;
                    const editor=document.querySelector('#prompt-textarea');
                    const button=document.querySelector('[data-testid="send-button"]');
                    window.addTurn=(role,text)=>{
                        const node=document.createElement('div');
                        node.setAttribute('data-message-author-role',role);
                        node.textContent=text;
                        document.querySelector('main').appendChild(node);
                    };
                    button.addEventListener('click',()=>{
                        window.clicks++;
                        window.addTurn('user',editor.innerText.trim());
                        editor.textContent='';
                    });
                    </script></body></html>
                """.trimIndent(), "text/html", "UTF-8", null)
            }
            assertTrue("Local WebView did not load", ready.await(20, TimeUnit.SECONDS))
            fun evaluate(js: String): JSONObject {
                val latch = CountDownLatch(1)
                val raw = AtomicReference<String?>()
                instrumentation.runOnMainSync {
                    web.get().evaluateJavascript(js) { value -> raw.set(value); latch.countDown() }
                }
                assertTrue("WebView did not return JS result", latch.await(15, TimeUnit.SECONDS))
                return JSONObject(JSONTokener(raw.get() ?: "null").nextValue().toString())
            }
            fun snapshot(): JSONObject = evaluate("""(function(){
                ${ChatDomScript.helpers}
                const t=readTurns();
                return JSON.stringify({clicks:window.clicks,users:t.users.length,
                    text:norm(t.users[t.users.length-1]),draft:document.querySelector('#prompt-textarea').innerText});
            })()""")
            val first = ProfileMessageState("3","done",1,baselineReady=true,lastAssistantCount=1)
            val firstScript = ChatSendScript.build(url,first,"done")
            assertEquals("clicked",evaluate(firstScript).getString("status"))
            val echo = snapshot()
            assertEquals(1,echo.getInt("clicks"))
            assertEquals(2,echo.getInt("users"))
            assertEquals("3",echo.getString("text"))
            assertEquals("response_changed",evaluate(firstScript).getString("status"))
            assertEquals(1,snapshot().getInt("clicks"))

            evaluate("""(function(){window.addTurn('assistant','next');return JSON.stringify({ok:true});})()""")
            val next = ProfileMessageState("3","next",2,baselineReady=true,lastAssistantCount=2)
            val nextScript = ChatSendScript.build(url,next,"next")
            assertEquals("conversation_changed",evaluate(ChatSendScript.build(
                "https://fixture.invalid/c/other",next,"next")).getString("status"))
            evaluate("""(function(){document.querySelector('#prompt-textarea').textContent='manual draft';
                return JSON.stringify({ok:true});})()""")
            assertEquals("draft_present",evaluate(nextScript).getString("status"))
            assertEquals("manual draft",snapshot().getString("draft"))
            evaluate("""(function(){document.querySelector('#prompt-textarea').textContent='';
                return JSON.stringify({ok:true});})()""")
            assertEquals("clicked",evaluate(nextScript).getString("status"))
            val finalEcho = snapshot()
            assertEquals(2,finalEcho.getInt("clicks"))
            assertEquals(3,finalEcho.getInt("users"))
            assertEquals("3",finalEcho.getString("text"))
        } finally {
            instrumentation.runOnMainSync { web.get()?.destroy(); activity.finish() }
        }
    }
}
