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
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONArray
import org.json.JSONObject

/**
 * A foreground service that checks registered ChatGPT conversations one at a time.
 * It only sends "3" after a completed assistant response, when AUTO is enabled and
 * the response does not require a human action or contain an APK download.
 */
class ChatMonitorService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var web: WebView? = null
    private val profiles = mutableListOf<Profile>()
    private val states = mutableMapOf<String, ProfileMessageState>()
    private var index = 0
    private var pageReady = false
    private var visitId = 0L
    private var visitOpen = false
    private var inspecting = false
    private var hydrationChecks = 0
    private var visitPhase = VisitPhase.LOADING
    private enum class VisitPhase(val label: String, val timeoutMs: Long) {
        LOADING("Хуудас ачаалах", 45000L),
        INSPECTING("DOM унших", 15000L),
        SENDING("Илгээх үйлдэл", 15000L),
        VERIFYING("Илгээлт баталгаажуулах", 15000L)
    }
    private var active = false
    private var registrySnapshot = ""
    private var monitorAll = true
    private val loadingRetries = mutableMapOf<String, Int>()

    private data class Profile(val name: String, val url: String)

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(9200, ongoingNotification("Чат мониторинг эхэлж байна"))
        monitorAll = intent?.getBooleanExtra("multi_profile_monitor", false) == true ||
            intent?.getStringExtra("chat_url").isNullOrBlank()
        if (monitorAll) {
            loadRegisteredProfiles()
        } else {
            val url = intent?.getStringExtra("chat_url").orEmpty()
            if (url.isNotBlank()) {
                profiles.clear()
                if (ChatUrlPolicy.isValidChatUrl(url)) {
                    profiles.add(Profile(intent?.getStringExtra("chat_name").orEmpty().ifBlank { "Бүртгэсэн чат" }, url))
                } else {
                    notifyUser("Мониторинг эхэлсэнгүй", "Өгсөн ChatGPT URL зөвшөөрөгдсөн /c/<id> холбоос биш байна. Аюулгүй байдлын үүднээс хариу илгээхгүй.")
                }
            } else if (profiles.isEmpty()) {
                loadRegisteredProfiles()
            }
        }

        if (profiles.isEmpty()) {
            getSharedPreferences("settings", MODE_PRIVATE).edit().putBoolean("monitor_enabled", false).apply()
            notifyUser("Мониторинг эхэлсэнгүй", "Идэвхтэй, зөв URL-тай чат профайл олдсонгүй.")
            stopSelf()
            return START_NOT_STICKY
        }

        getSharedPreferences("settings", MODE_PRIVATE).edit().putBoolean("monitor_enabled", true).apply()
        startForeground(9200, ongoingNotification("Чат профайлуудыг ээлжлэн шалгаж байна"))
        handler.removeCallbacksAndMessages(null)
        visitId++
        visitOpen = false
        inspecting = false
        active = true
        index = 0
        restoreStates()
        if (web == null) {
            createMonitorWebView()
        } else {
            pageReady = false
            visitCurrentProfile()
        }
        return START_STICKY
    }

    private fun loadRegisteredProfiles() {
        profiles.clear()
        val raw = getSharedPreferences("settings", MODE_PRIVATE).getString("chat_profiles", "[]")
        registrySnapshot = raw.orEmpty()
        try {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val p = array.getJSONObject(i)
                val url = p.optString("url").trim()
                val name = p.optString("name").ifBlank { "Чат ${i + 1}" }
                val valid = ChatUrlPolicy.isValidChatUrl(url)
                if (!p.optBoolean("archived") && valid && profiles.none { ChatUrlPolicy.sameConversation(it.url, url) }) {
                    profiles.add(Profile(name, url))
                }
            }
        } catch (_: Exception) {
            notifyUser("Профайл унших алдаа", "Хадгалсан чатны жагсаалтыг уншиж чадсангүй.")
        }
    }

    private fun restoreStates(keepLive: Boolean = false) {
        if (!keepLive) states.clear()
        val prefs = getSharedPreferences("monitor_state", MODE_PRIVATE)
        val rawStates = prefs.getString("profile_states", "{}") ?: "{}"
        val all = try { JSONObject(rawStates) } catch (_: Exception) { JSONObject() }
        profiles.forEach { p ->
            if (keepLive && states.containsKey(p.url)) return@forEach
            val o = all.optJSONObject(p.url)
            states[p.url] = if (o != null) {
                ProfileMessageState(
                    lastUserText = o.optString("user"),
                    lastAssistantText = o.optString("assistant"),
                    lastUserCount = o.optInt("count"),
                    pendingSinceMs = o.optLong("pending"),
                    oneHourAlerted = o.optBoolean("alerted"),
                    baselineReady = o.optBoolean("baseline"),
                    pendingAutoReplyText = o.optString("pending_auto_reply"),
                    lastAutoReplyAssistantText = o.optString("last_auto_reply"),
                    autoReplyAttempts = o.optInt("auto_reply_attempts"),
                    assistantCandidateText = o.optString("assistant_candidate"),
                    lastAssistantCount = o.optInt("assistant_count", -1),
                    assistantCandidateCount = o.optInt("assistant_candidate_count", -1),
                    autoReplyDueSinceMs = o.optLong("auto_reply_due_since"),
                    lastUserKey = o.optString("last_user_key"),
                    lastAssistantKey = o.optString("last_assistant_key"),
                    assistantCandidateKey = o.optString("assistant_candidate_key")
                )
            } else ProfileMessageState()
            // Never replay a queued send after Android kills/restarts the service.
            // The live chat must be re-observed before a new automatic reply can be queued.
            states[p.url] = ProfileMessageTracker.afterServiceRestart(states[p.url]!!)
        }
    }

    private fun persistStates(durable: Boolean = false): Boolean {
        val pref = getSharedPreferences("monitor_state", MODE_PRIVATE)
        val all = try { JSONObject(pref.getString("profile_states", "{}") ?: "{}") }
            catch (_: Exception) { JSONObject() }
        states.forEach { (url, s) ->
            all.put(url, JSONObject()
                .put("user", s.lastUserText)
                .put("assistant", s.lastAssistantText)
                .put("count", s.lastUserCount)
                .put("pending", s.pendingSinceMs)
                .put("alerted", s.oneHourAlerted)
                .put("baseline", s.baselineReady)
                .put("pending_auto_reply", s.pendingAutoReplyText)
                .put("last_auto_reply", s.lastAutoReplyAssistantText)
                .put("auto_reply_attempts", s.autoReplyAttempts)
                .put("assistant_candidate", s.assistantCandidateText)
                .put("assistant_count", s.lastAssistantCount)
                .put("assistant_candidate_count", s.assistantCandidateCount)
                .put("auto_reply_due_since", s.autoReplyDueSinceMs)
                .put("last_user_key", s.lastUserKey)
                .put("last_assistant_key", s.lastAssistantKey)
                .put("assistant_candidate_key", s.assistantCandidateKey))
        }
        val editor = pref.edit().putString("profile_states", all.toString())
        return if (durable) editor.commit() else { editor.apply(); true }
    }

    private fun createMonitorWebView() {
        web = WebView(applicationContext).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            val width = resources.displayMetrics.widthPixels.coerceAtLeast(1)
            val height = resources.displayMetrics.heightPixels.coerceAtLeast(1)
            measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
            )
            layout(0, 0, width, height)
            onResume()
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    val p = currentProfile() ?: return
                    // Ignore late callbacks; a bounded watchdog handles redirects and failed loads.
                    if (!active || !visitOpen || inspecting || !sameChat(p.url, url) ||
                        !sameChat(p.url, view.url.orEmpty())) return
                    pageReady = true
                    inspectCurrentProfile()
                }
            }
        }
        visitCurrentProfile()
    }

    private fun currentProfile(): Profile? = profiles.getOrNull(index)

    private fun sameChat(expectedUrl: String, actualUrl: String): Boolean =
        ChatUrlPolicy.sameConversation(expectedUrl, actualUrl)

    private fun visitCurrentProfile() {
        if (!active) return
        if (monitorAll) {
            val raw = getSharedPreferences("settings", MODE_PRIVATE).getString("chat_profiles", "[]").orEmpty()
            if (raw != registrySnapshot) {
                val nextUrl = currentProfile()?.url
                persistStates()
                loadRegisteredProfiles()
                states.keys.retainAll(profiles.map { it.url }.toSet())
                restoreStates(keepLive = true)
                index = profiles.indexOfFirst { it.url == nextUrl }.coerceAtLeast(0)
            }
        }
        if (profiles.isEmpty()) {
            getSharedPreferences("settings", MODE_PRIVATE).edit().putBoolean("monitor_enabled", false).apply()
            notifyUser("Мониторинг зогслоо", "Хянах идэвхтэй чат үлдээгүй.")
            stopSelf()
            return
        }
        alertOverdueProfiles()
        if (index !in profiles.indices) index = 0
        val p = currentProfile() ?: return
        // Retain the last completed observation while the next visit loads.
        visitId++
        visitOpen = true
        inspecting = false
        hydrationChecks = 0
        armVisitTimeout(VisitPhase.LOADING)
        val currentUrl = web?.url.orEmpty()
        if (pageReady && sameChat(p.url, currentUrl)) {
            inspectCurrentProfile()
            return
        }
        pageReady = false
        web?.loadUrl(p.url)
        // Some SPA navigations do not deliver onPageFinished for the final URL.
        // Check only the exact registered URL and completed WebView progress.
        scheduleLoadProbe(visitId, p)
    }

    private fun scheduleLoadProbe(ticket: Long, profile: Profile) {
        handler.postDelayed({
            val view = web ?: return@postDelayed
            if (!active || !visitOpen || ticket != visitId || visitPhase != VisitPhase.LOADING ||
                currentProfile()?.url != profile.url || inspecting) return@postDelayed
            if (sameChat(profile.url, view.url.orEmpty()) && view.progress == 100) {
                pageReady = true
                inspectCurrentProfile()
            } else scheduleLoadProbe(ticket, profile)
        }, 1500L)
    }

    private fun inspectCurrentProfile() {
        val p = currentProfile() ?: return
        val view = web ?: return
        if (!active || !visitOpen || inspecting || !sameChat(p.url, view.url.orEmpty())) return
        inspecting = true
        armVisitTimeout(VisitPhase.INSPECTING)
        val ticket = visitId
        val js = """(function(){
          ${ChatDomScript.helpers}
          const {users,assistants,ordered,lastRole,source}=readTurns();
          const mainText=norm(document.querySelector('main'));
          const bodyText=norm(document.body);
          const loading=/loading chatgpt conversation/i.test(mainText+' '+bodyText);
          const buttons=[...document.querySelectorAll('button')];
          const streaming=buttons.some(b=>{
            const label=[b.getAttribute('aria-label'),b.getAttribute('title'),b.innerText,b.getAttribute('data-testid')].join(' ').toLowerCase();
            return label.includes('stop generating') || label.includes('stop streaming') || label.includes('stop-button');
          });
          return JSON.stringify({
            users:users.length,
            assistants:assistants.length,
            user:users.length?norm(users[users.length-1]):'',
            assistant:messageText(assistants[assistants.length-1]),
            lastRole:lastRole,
            source:source,
            userKeys:users.map(turnKey), assistantKeys:assistants.map(turnKey), order:ordered.map(turnKey),
            loading:loading,
            mainText:mainText.slice(-900),
            streaming:streaming,
            alerts:[...document.querySelectorAll('[role="alert"],[data-testid="error-message"]')]
              .filter(visible).map(norm).join(' ').slice(0,3000)
          });
        })()"""
        view.evaluateJavascript(js) { raw ->
            if (!validVisit(ticket, p, view)) return@evaluateJavascript
            try {
                val o = JSONObject(decode(raw))
                if (MessageReplyPolicy.hasBlockingNotice(o.optString("alerts"))) {
                    val previous = states[p.url] ?: ProfileMessageState()
                    states[p.url] = previous.copy(pendingSinceMs = 0L, pendingAutoReplyText = "", autoReplyDueSinceMs = 0L,
                        assistantCandidateText = "", assistantCandidateCount = -1, autoReplyAttempts = 0)
                    persistStates()
                    val reports = getSharedPreferences("monitor_status", MODE_PRIVATE)
                    val saved = try { JSONObject(reports.getString("reports", "{}") ?: "{}") }
                        catch (_: Exception) { JSONObject() }
                    val lastStatus = saved.optJSONObject(p.url)?.optString("status").orEmpty()
                    val title = "Үйлчилгээний хязгаар эсвэл зөвшөөрөл шаардлагатай"
                    if (lastStatus != title) {
                        notifyUser(title, "${p.name}: үйлчилгээний анхааруулга илэрсэн тул автомат 3 илгээхгүй.")
                    }
                    moveToNextProfile()
                    return@evaluateJavascript
                }
                val retryCount = loadingRetries[p.url] ?: 0
                val counts = "U=" + o.optInt("users") + ", A=" + o.optInt("assistants") + ", role=" + o.optString("lastRole").ifBlank { "-" }
                val loading = o.optBoolean("loading") || o.optInt("users") == 0
                if (loading && hydrationChecks < 2) {
                    hydrationChecks++
                    handler.postDelayed({
                        if (validVisit(ticket, p, view)) {
                            inspecting = false
                            inspectCurrentProfile()
                        }
                    }, 1500L)
                    return@evaluateJavascript
                }
                if (!loading && (o.optBoolean("streaming") || o.optString("lastRole") == "user")) {
                    val previous = states[p.url] ?: ProfileMessageState()
                    val result = observeWindow(previous, o, true)
                    if (result == null) {
                        recordProfileStatus(p.url, "DOM түлхүүр баталгаагүй; " + windowFailureReason(previous, o) + "; $counts")
                        moveToNextProfile()
                        return@evaluateJavascript
                    }
                    states[p.url] = result.state
                    recordProfileStatus(p.url, "Хариу хүлээж байна; $counts")
                    persistStates()
                    // Do not block other profiles or report normal generation as a DOM failure.
                    moveToNextProfile()
                    return@evaluateJavascript
                }
                if (loading) {
                    recordProfileStatus(p.url, "Мессеж илрээгүй; $counts")
                    if (retryCount < 12) {
                        loadingRetries[p.url] = retryCount + 1
                        if (retryCount == 0) notifyUser("Чатын агуулга ачаалж байна", "${p.name}: чатны мессеж хараахан DOM-д ороогүй. Дараагийн тойрогт дахин шалгана; автомат 3 илгээхгүй.")
                        // Yield to other registered chats rather than blocking the whole queue.
                        moveToNextProfile()
                    } else {
                        loadingRetries.remove(p.url)
                        notifyUser("Чатын агуулга илрээгүй", "${p.name}: 12 удаа шалгасан ч мессежийн бүтэц илрээгүй. Профайлыг алгаслаа; автомат 3 илгээхгүй.")
                        moveToNextProfile()
                    }
                    return@evaluateJavascript
                }
                loadingRetries.remove(p.url)
                if (o.optString("lastRole") != "assistant") {
                    recordProfileStatus(p.url, "Сүүлийн мессежийн төрөл тодорхойгүй; $counts")
                    moveToNextProfile()
                    return@evaluateJavascript
                }

                val old = states[p.url] ?: ProfileMessageState()
                val result = observeWindow(old, o, false)
                if (result == null) {
                    recordProfileStatus(p.url, "DOM түлхүүр баталгаагүй; " + windowFailureReason(old, o) + "; $counts")
                    moveToNextProfile()
                    return@evaluateJavascript
                }
                states[p.url] = result.state
                recordProfileStatus(p.url, when {
                    !getSharedPreferences("settings", MODE_PRIVATE).getBoolean("enabled", false) -> "AUTO унтраалттай; $counts"
                    old.lastUserKey.isBlank() && result.state.lastUserKey.isBlank() && old.baselineReady && (o.optInt("users") < old.lastUserCount ||
                        (old.lastAssistantCount >= 0 && o.optInt("assistants") < old.lastAssistantCount)) -> "DOM хэсэгчлэн харагдаж байна; $counts"
                    result.state.pendingAutoReplyText.isNotBlank() -> "Шинэ хариу илэрсэн; $counts"
                    result.event == ProfileMessageEvent.BASELINE -> "Эхний төлөв; шинэ хариу хүлээнэ; $counts"
                    result.state.assistantCandidateText.isNotBlank() -> "Хариу тогтвортой эсэхийг шалгана; $counts"
                    result.state.pendingSinceMs > 0L -> "Хариу хүлээж байна; $counts"
                    result.state.lastAutoReplyAssistantText.isNotBlank() -> "Өмнөх илгээлтийг давтахгүй; $counts"
                    else -> "Шинэ хариу алга; $counts"
                })
                when (result.event) {
                    ProfileMessageEvent.BASELINE -> Unit // Detailed baseline status is retained above.
                    ProfileMessageEvent.NEW_USER_MESSAGE -> notifyUser("Шинэ мессеж илэрлээ", "${p.name}: шинэ хэрэглэгчийн мессеж илэрлээ. Assistant-ийн хариуг хүлээж байна.")
                    ProfileMessageEvent.ASSISTANT_REPLY -> notifyUser("ChatGPT хариу дууслаа", "${p.name}: шинэ assistant хариу илэрлээ.")
                    ProfileMessageEvent.NO_CHANGE -> Unit
                }

                if (getSharedPreferences("settings", MODE_PRIVATE).getBoolean("enabled", false) &&
                    result.state.pendingAutoReplyText.isBlank() &&
                    ProfileMessageTracker.shouldAlertOneHour(result.state, System.currentTimeMillis())) {
                    states[p.url] = result.state.copy(oneHourAlerted = true)
                    notifyUser("1 цаг хариу баталгаажаагүй", "${p.name}: шинэ мессежээс хойш 1 цаг өнгөрлөө. Автомат хариу баталгаажаагүй.")
                }
                persistStates()

                if (states[p.url]?.pendingAutoReplyText?.isNotBlank() == true) {
                    attemptAutomaticThree(p, view)
                } else {
                    moveToNextProfile()
                }
            } catch (_: Exception) {
                notifyUser("Чат DOM уншихад алдаа гарлаа", "${p.name}: мессежийн мэдээллийг тайлж чадсангүй.")
                moveToNextProfile()
            }
        }
    }

    private fun keys(o: JSONObject, name: String): List<String> {
        val a = o.optJSONArray(name) ?: return emptyList()
        return (0 until a.length()).map { a.optString(it) }
    }

    private fun windowFailureReason(previous: ProfileMessageState, o: JSONObject): String =
        TurnWindowTracker.failureReason(previous, keys(o, "userKeys"),
            keys(o, "assistantKeys"), keys(o, "order"))

    private fun observeWindow(previous: ProfileMessageState, o: JSONObject, streaming: Boolean): ProfileMessageTracker.Result? {
        val users = keys(o, "userKeys")
        val assistants = keys(o, "assistantKeys")
        val order = keys(o, "order")
        val now = System.currentTimeMillis()
        if (previous.lastUserKey.isNotBlank() || (users + assistants).any { it.isNotBlank() }) {
            return TurnWindowTracker.observe(TurnWindowTracker.migrateKeys(previous, users + assistants), o.optString("user"), o.optString("assistant"),
                users, assistants, order, streaming, now)
        }
        return if (streaming) ProfileMessageTracker.observeStreaming(previous, o.optString("user"), o.optInt("users"), now)
        else ProfileMessageTracker.observe(previous, o.optString("user"), o.optString("assistant"),
            o.optInt("users"), now, o.optInt("assistants", -1))
    }

    private fun attemptAutomaticThree(profile: Profile, view: WebView) {
        val ticket = visitId
        if (!validVisit(ticket, profile, view)) return
        val state = states[profile.url] ?: run { moveToNextProfile(); return }
        val assistantText = state.pendingAutoReplyText
        if (assistantText.isBlank()) {
            moveToNextProfile()
            return
        }

        val prefs = getSharedPreferences("settings", MODE_PRIVATE)
        if (monitorAll && prefs.getString("chat_profiles", "[]").orEmpty() != registrySnapshot) {
            // A profile may have been edited/archived during the current visit.
            // Rebuild the registry before any further send.
            moveToNextProfile()
            return
        }
        if (!prefs.getBoolean("enabled", false)) {
            states[profile.url] = ProfileMessageTracker.skipAutomaticReply(state)
            persistStates()
            notifyUser("AUTO унтраалттай", "${profile.name}: хариуг илрүүлсэн боловч AUTO унтраалттай тул 3 илгээгээгүй.")
            moveToNextProfile()
            return
        }

        if (!MessageReplyPolicy.shouldSendAutomaticThree(assistantText)) {
            states[profile.url] = ProfileMessageTracker.skipAutomaticReply(state)
            persistStates()
            notifyUser("Автомат 3 алгаслаа", "${profile.name}: APK, хүний оролцоо эсвэл үйлчилгээний хязгаар илэрсэн тул 3 илгээгээгүй.")
            moveToNextProfile()
            return
        }

        if (!sameChat(profile.url, view.url.orEmpty())) {
            moveToNextProfile()
            return
        }

        val js = ChatSendScript.build(profile.url, state, assistantText)
        // Persist a send reservation before calling JS. If the result is lost,
        // never replay the same click just because the WebView timed out.
        states[profile.url] = state.copy(pendingAutoReplyText = "", lastAutoReplyAssistantText = assistantText)
        if (!persistStates(durable = true)) {
            notifyUser("Автомат 3 зогслоо", "${profile.name}: илгээлтийн төлөвийг хадгалж чадсангүй. 3 илгээгээгүй.")
            moveToNextProfile()
            return
        }
        armVisitTimeout(VisitPhase.SENDING)
        view.evaluateJavascript(js) { raw ->
            if (!validVisit(ticket, profile, view)) return@evaluateJavascript
            val status = try { JSONObject(decode(raw)).optString("status") } catch (_: Exception) { "unknown" }
            recordProfileStatus(profile.url, "Илгээлтийн үр дүн: " + status.ifBlank { "unknown" })
            if (status == "clicked") {
                states[profile.url] = state.copy(
                    pendingAutoReplyText = "",
                    lastAutoReplyAssistantText = assistantText,
                    autoReplyAttempts = 0
                )
                persistStates()
                notifyUser("Автомат 3 илгээх үйлдэл хийгдлээ", "${profile.name}: 3 илгээх товч дарагдлаа. Чатанд бүртгэгдсэнийг баталгаажуулж байна.")
                armVisitTimeout(VisitPhase.VERIFYING)
                handler.postDelayed({
                    if (validVisit(ticket, profile, view)) verifyAutomaticThree(profile, view, state.lastUserCount)
                }, 1500L)
            } else if (status !in setOf("streaming", "no_editor", "draft_present", "response_changed",
                    "conversation_changed", "safety_check_failed", "editor_input_failed")) {
                notifyUser("3 илгээлт баталгаажаагүй", "${profile.name}: үйлдлийн үр дүн тодорхойгүй. Давхар илгээхгүй.")
                moveToNextProfile()
            } else if (status in setOf("draft_present", "response_changed", "conversation_changed")) {
                // A changed conversation or a manual draft invalidates this send decision.
                states[profile.url] = ProfileMessageTracker.skipAutomaticReply(state)
                persistStates()
                notifyUser("Автомат 3 алгаслаа", "${profile.name}: чат эсвэл ноорог өөрчлөгдсөн тул илгээгээгүй.")
                moveToNextProfile()
            } else {
                val attempts = state.autoReplyAttempts + 1
                if (attempts >= 3) {
                    states[profile.url] = state.copy(pendingAutoReplyText = "", autoReplyAttempts = 0)
                    notifyUser("Автомат 3 илгээгдсэнгүй", "${profile.name}: бичих талбар бэлэн биш эсвэл ноорог текст байсан тул 3 илгээгээгүй. Давхар илгээхээс сэргийлж зогслоо.")
                } else {
                    states[profile.url] = state.copy(autoReplyAttempts = attempts)
                    if (attempts == 1) notifyUser("Автомат хариуг дахин шалгана ($status)", "${profile.name}: илгээлтийн нөхцөл хангагдаагүй.")
                }
                persistStates()
                moveToNextProfile()
            }
        }
    }

    private fun verifyAutomaticThree(profile: Profile, view: WebView, previousUserCount: Int, check: Int = 1) {
        val ticket = visitId
        if (!validVisit(ticket, profile, view)) return
        val js = """(function(){
          ${ChatDomScript.helpers}
          const {users,assistants,ordered}=readTurns();
          return JSON.stringify({users:users.length,user:norm(users[users.length-1]),
            userKeys:users.map(turnKey),assistantKeys:assistants.map(turnKey),order:ordered.map(turnKey)});
        })()"""
        view.evaluateJavascript(js) { raw ->
            if (!validVisit(ticket, profile, view)) return@evaluateJavascript
            val result = try { JSONObject(decode(raw)) } catch (_: Exception) { JSONObject() }
            val latest = result.optString("user").trim()
            val currentUserCount = result.optInt("users")
            val state = states[profile.url] ?: ProfileMessageState()
            val echo = observeWindow(state, result, true)
            val confirmed = if (state.lastUserKey.isNotBlank())
                echo != null && echo.state.lastUserKey != state.lastUserKey &&
                    echo.state.lastUserCount == previousUserCount + 1
                else currentUserCount == previousUserCount + 1
            if (latest == "3" && confirmed && echo != null) {
                states[profile.url] = echo.state
                persistStates()
                notifyUser("Автомат 3 баталгаажлаа", "${profile.name}: хэрэглэгчийн 3 мессеж чатанд бүртгэгдлээ.")
            } else if (check < 3 && (state.lastUserKey.isNotBlank() || currentUserCount <= previousUserCount)) {
                // Read only: a slow DOM update is not a reason to click Send again.
                handler.postDelayed({
                    if (validVisit(ticket, profile, view)) verifyAutomaticThree(profile, view, previousUserCount, check + 1)
                }, 1200L)
                return@evaluateJavascript
            } else {
                notifyUser("3 илгээлт баталгаажаагүй", "${profile.name}: товч дарагдсан ч 3 мессеж чатанд бүртгэгдсэнийг баталж чадсангүй. Давхар илгээхгүй.")
            }
            moveToNextProfile()
        }
    }

    private fun alertOverdueProfiles() {
        if (!getSharedPreferences("settings", MODE_PRIVATE).getBoolean("enabled", false)) return
        var changed = false
        val now = System.currentTimeMillis()
        profiles.forEach { p ->
            val state = states[p.url] ?: return@forEach
            if (ProfileMessageTracker.shouldAlertOneHour(state, now)) {
                states[p.url] = state.copy(oneHourAlerted = true)
                notifyUser("1 цаг хариу баталгаажаагүй", "${p.name}: нэг цагийн дотор хариу баталгаажаагүй.", p.url)
                changed = true
            }
        }
        if (changed) persistStates()
    }

    private fun validVisit(ticket: Long, profile: Profile, view: WebView): Boolean =
        active && visitOpen && ticket == visitId && web === view &&
            currentProfile()?.url == profile.url && sameChat(profile.url, view.url.orEmpty())

    private fun armVisitTimeout(phase: VisitPhase) {
        visitPhase = phase
        handler.removeCallbacks(visitTimeout)
        handler.postDelayed(visitTimeout, phase.timeoutMs)
    }

    private val visitTimeout = Runnable {
        if (active && visitOpen) {
            val p = currentProfile()
            val phase = visitPhase
            notifyUser("Чат шалгах хугацаа хэтэрлээ: ${phase.label}",
                "${p?.name.orEmpty()}: ${phase.label} шатанд хугацаа хэтэрлээ. Илгээлт баталгаагүй бол давтаж илгээхгүй.")
            // A timeout must invalidate all callbacks and queued work for this visit.
            // The persisted send reservation is deliberately retained.
            pageReady = false
            web?.stopLoading()
            moveToNextProfile()
        }
    }

    private fun moveToNextProfile() {
        if (!active || !visitOpen) return
        visitOpen = false
        inspecting = false
        visitId++
        handler.removeCallbacks(visitTimeout)
        index = if (profiles.isEmpty()) 0 else (index + 1) % profiles.size
        handler.removeCallbacks(nextVisit)
        handler.postDelayed(nextVisit, 2000L)
    }

    private val nextVisit = Runnable { visitCurrentProfile() }

    private fun decode(raw: String?): String =
        if (raw.isNullOrBlank() || raw == "null") "" else
            try { org.json.JSONTokener(raw).nextValue().toString() } catch (_: Exception) { "" }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(
                NotificationChannel("chat_monitor_service", "Чат мониторинг", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun ongoingNotification(message: String): Notification {
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "chat_monitor_service")
            else @Suppress("DEPRECATION") Notification.Builder(this)
        return b.setSmallIcon(android.R.drawable.ic_popup_sync)
            .setContentTitle("ChatGPT Auto Responder")
            .setContentText(message)
            .setStyle(Notification.BigTextStyle().bigText(message))
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .build()
    }

    private fun recordProfileStatus(url: String, label: String) {
        if (url.isBlank()) return
        val prefs = getSharedPreferences("monitor_status", MODE_PRIVATE)
        val reports = try { JSONObject(prefs.getString("reports", "{}") ?: "{}") } catch (_: Exception) { JSONObject() }
        reports.put(url, JSONObject().put("status", label).put("time", System.currentTimeMillis()))
        prefs.edit().putString("reports", reports.toString()).apply()
        if (active) {
            val name = profiles.firstOrNull { it.url == url }?.name.orEmpty()
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager)
                .notify(9200, ongoingNotification("$name: $label"))
        }
    }

    private fun notifyUser(title: String, message: String, profileKey: String = currentProfile()?.url.orEmpty()) {
        recordProfileStatus(profileKey, title)
        // Preserve separate notifications for different chats and event types.
        StatusNotifications.show(this, title, message, 9300 + ((title + "|" + profileKey).hashCode() and 0x3ffff))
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