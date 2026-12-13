package mn.auto.responder

import android.app.Activity
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.content.Intent
import android.os.Bundle
import android.net.Uri
import android.provider.Settings
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : Activity() {
    private val notificationPermissionRequest = 7301
    private lateinit var status: TextView
    private lateinit var spinner: Spinner
    private lateinit var nameInput: EditText
    private lateinit var urlInput: EditText
    private val profiles = mutableListOf<JSONObject>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("settings", MODE_PRIVATE)
        loadProfiles()
        if (profiles.isEmpty()) {
            val legacy = prefs.getString("chat_keyword", "PO DUAL ENGINE ANALYZER").orEmpty()
            profiles.add(JSONObject().put("name", legacy).put("url", "").put("archived", false))
            prefs.edit().putString("chat_profiles", encode()).putString("active_chat_name", legacy).apply()
        }
        val root = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(24,24,24,24) }
        root.addView(TextView(this).apply { text="ChatGPT Auto Responder"; textSize=24f })
        root.addView(TextView(this).apply {
            text="Олон ChatGPT чатны холбоос хадгална. Арын үйлчилгээ чатуудыг нэг WebView ашиглан ээлжлэн шалгана. Assistant-ийн хариу дууссаны дараа AUTO асаалттай бөгөөд хүний оролцоо шаардлагагүй бол 3-г илгээнэ. Хуучин профайлыг устгалгүй архивлана."
            textSize=14f; setPadding(0,12,0,12)
        })
        root.addView(TextView(this).apply { text="Хадгалсан чат профайл" })
        spinner=Spinner(this); root.addView(spinner)
        nameInput=EditText(this).apply { hint="Чатын нэр"; setSingleLine(true) }; root.addView(nameInput)
        urlInput=EditText(this).apply { hint="ChatGPT URL (https://chatgpt.com/c/...)"; setSingleLine(true) }; root.addView(urlInput)
        root.addView(Button(this).apply { text="Шинэ чат нэмэх / холбоос солих"; setOnClickListener { saveProfile() } })
        root.addView(Button(this).apply { text="Сонгосон профайлыг идэвхжүүлэх"; setOnClickListener { activate() } })
        root.addView(Button(this).apply {
            text="Сонгосон чатыг ChatGPT дээр нээх"
            setOnClickListener {
                val i=spinner.selectedItemPosition
                val url=if(i in profiles.indices) profiles[i].optString("url") else ""
                if(url.isBlank()) Toast.makeText(this@MainActivity,"Энэ профайлд URL хадгалаагүй байна.",Toast.LENGTH_SHORT).show()
                else try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                catch(_:Exception) { Toast.makeText(this@MainActivity,"Холбоос нээж чадсангүй.",Toast.LENGTH_SHORT).show() }
            }
        })
        root.addView(Button(this).apply {
            text="ChatGPT WebView нээх / нэвтрэх"
            setOnClickListener {
                val i = spinner.selectedItemPosition
                val url = if (i in profiles.indices) profiles[i].optString("url") else ""
                if (url.isBlank()) Toast.makeText(this@MainActivity, "Эхлээд чатын URL хадгална уу.", Toast.LENGTH_SHORT).show()
                else {
                    val intent = Intent(this@MainActivity, ChatWebViewActivity::class.java)
                    intent.putExtra("chat_url", url)
                    intent.putExtra("chat_name", profiles[i].optString("name"))
                    startActivity(intent)
                }
            }
        })
        root.addView(Button(this).apply {
            text="БҮХ ЧАТНЫ МОНИТОРИНГ ЭХЛҮҮЛЭХ"
            setOnClickListener {
                if (profiles.none { !it.optBoolean("archived") && ChatUrlPolicy.isValidChatUrl(it.optString("url")) }) {
                    Toast.makeText(this@MainActivity,"Эхлээд нэг буюу хэд хэдэн чатны холбоос хадгална уу.",Toast.LENGTH_LONG).show()
                } else {
                    prefs.edit().putBoolean("monitor_enabled", true).apply()
                    val serviceIntent=Intent(this@MainActivity,ChatMonitorService::class.java)
                    serviceIntent.putExtra("multi_profile_monitor",true)
                    try {
                        if(Build.VERSION.SDK_INT>=26) startForegroundService(serviceIntent) else startService(serviceIntent)
                        Toast.makeText(this@MainActivity,"Бүх бүртгэлтэй чатны мониторинг эхлүүлэх хүсэлт илгээлээ.",Toast.LENGTH_LONG).show()
                    } catch(e:Exception) {
                        prefs.edit().putBoolean("monitor_enabled", false).apply()
                        Toast.makeText(this@MainActivity,"Мониторинг эхэлсэнгүй: ${e.message}",Toast.LENGTH_LONG).show()
                    }
                    refreshStatus()
                }
            }
        })
        root.addView(Button(this).apply {
            text="АРЫН МОНИТОРИНГ ЗОГСООХ"
            setOnClickListener {
                getSharedPreferences("settings", MODE_PRIVATE).edit().putBoolean("monitor_enabled", false).apply()
                stopService(Intent(this@MainActivity,ChatMonitorService::class.java))
                Toast.makeText(this@MainActivity,"Мониторинг зогсоох хүсэлт илгээлээ.",Toast.LENGTH_SHORT).show()
            }
        })
        root.addView(Button(this).apply { text="Хуучин профайлыг архивлах"; setOnClickListener { archive() } })
        spinner.onItemSelectedListener=object: AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) {}
            override fun onItemSelected(parent: AdapterView<*>?, view: android.view.View?, position:Int, id:Long) {
                if(position in profiles.indices) {
                    nameInput.setText(profiles[position].optString("name"))
                    urlInput.setText(profiles[position].optString("url"))
                }
            }
        }
        val auto=Switch(this).apply { text="AUTO: assistant хариуны дараа 3 илгээх"; isChecked=prefs.getBoolean("enabled",false) }; root.addView(auto)
        auto.setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean("enabled",checked).apply()
            refreshStatus()
        }
        status=TextView(this).apply { textSize=14f; setPadding(0,12,0,12) }; root.addView(status)
        root.addView(Button(this).apply { text="ЧАТ БҮРИЙН ТӨЛӨВ ШИНЭЧЛЭХ"; setOnClickListener { refreshStatus() } })
        root.addView(Button(this).apply {
            text="МЭДЭГДЭЛ ЗӨВШӨӨРӨХ / ШАЛГАХ"
            setOnClickListener { enableStatusNotifications() }
        })
        root.addView(Button(this).apply { text="Батарейн тохиргоо нээх"; setOnClickListener { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } })
        root.addView(Button(this).apply {
            text="AUTO тохиргоог хадгалах"
            setOnClickListener { prefs.edit().putBoolean("enabled",auto.isChecked).apply(); refreshStatus(); Toast.makeText(this@MainActivity,"AUTO төлөв хадгалагдлаа",Toast.LENGTH_SHORT).show() }
        })
        root.addView(TextView(this).apply {
            text="АНХААР: Эхлээд ChatGPT WebView-ийг нээж, энэ аппын WebView дотор ChatGPT-д нэвтэрнэ. Дараа нь арын мониторинг эхлүүлнэ. AUTO асаалттай үед assistant-ийн хариу бүрэн дуусаж, чатны URL баталгаажсан, бичих талбар хоосон бөгөөд APK татах/утсан дээр турших зэрэг хүний оролцоо шаардаагүй тохиолдолд л 3 илгээхийг оролдоно. Илгээсэн үйлдлийг дараа нь чатанд бүртгэгдсэн эсэхээр шалгана. Android батарейн хязгаарлалт, force stop эсвэл утас унтарсан үед тасралтгүй ажиллагаа баталгаагүй."
            textSize=13f; setPadding(0,18,0,0)
        })
        setContentView(ScrollView(this).apply { addView(root) })
        refreshSpinner(); refreshStatus()
    }

    private fun loadProfiles() {
        try { val a=JSONArray(getSharedPreferences("settings",MODE_PRIVATE).getString("chat_profiles","[]")); for(i in 0 until a.length()) profiles.add(a.getJSONObject(i)) } catch(_:Exception) {}
    }
    private fun encode()=JSONArray().apply { profiles.forEach { put(it) } }.toString()
    private fun refreshSpinner() {
        val active=getSharedPreferences("settings",MODE_PRIVATE).getString("active_chat_name","")
        spinner.adapter=ArrayAdapter(this,android.R.layout.simple_spinner_dropdown_item,profiles.map { (if(it.optBoolean("archived")) "АРХИВ · " else "")+it.optString("name") })
        val i=profiles.indexOfFirst { it.optString("name")==active && !it.optBoolean("archived") }; if(i>=0) spinner.setSelection(i)
    }
    private fun saveProfile() {
        val name=nameInput.text.toString().trim(); val url=urlInput.text.toString().trim()
        if(name.isBlank()){nameInput.error="Чатын нэр оруулна уу";return}
        if(url.isNotBlank() && !ChatUrlPolicy.isValidChatUrl(url)){urlInput.error="Зөв HTTPS ChatGPT /c/<id> холбоос оруулна уу";return}
        val i=profiles.indexOfFirst { it.optString("name").equals(name,true) }
        val p=JSONObject().put("name",name).put("url",url).put("archived",false)
        val duplicate = profiles.indices.any { j -> j != i && !profiles[j].optBoolean("archived") &&
            url.isNotBlank() && ChatUrlPolicy.sameConversation(profiles[j].optString("url"), url) }
        if (duplicate) { urlInput.error = "Энэ чат өөр профайлд бүртгэлтэй байна"; return }
        if(i>=0) profiles[i]=p else profiles.add(p)
        getSharedPreferences("settings",MODE_PRIVATE).edit().putString("chat_profiles",encode()).apply()
        refreshSpinner(); refreshStatus()
        Toast.makeText(this,"Профайл хадгаллаа. Ажиллаж буй олон чатны мониторинг дараагийн шалгалтаар шинэчлэгдэнэ.",Toast.LENGTH_LONG).show()
    }
    private fun activate() {
        val i=spinner.selectedItemPosition
        if(i !in profiles.indices || profiles[i].optBoolean("archived")) { Toast.makeText(this,"Архивласан профайлыг идэвхжүүлэхгүй.",Toast.LENGTH_SHORT).show();return }
        val n=profiles[i].optString("name")
        getSharedPreferences("settings",MODE_PRIVATE).edit().putString("active_chat_name",n).putString("chat_keyword",n).apply()
        refreshStatus(); Toast.makeText(this,"Идэвхтэй чат: $n",Toast.LENGTH_LONG).show()
    }
    private fun archive() {
        val i=spinner.selectedItemPosition; if(i !in profiles.indices)return
        val active=getSharedPreferences("settings",MODE_PRIVATE).getString("active_chat_name","")
        profiles[i].put("archived",true)
        val editor = getSharedPreferences("settings",MODE_PRIVATE).edit().putString("chat_profiles",encode())
        if (profiles[i].optString("name")==active) {
            val next = profiles.firstOrNull { !it.optBoolean("archived") && ChatUrlPolicy.isValidChatUrl(it.optString("url")) }
            editor.putString("active_chat_name", next?.optString("name").orEmpty())
        }
        editor.apply()
        refreshSpinner(); refreshStatus()
    }
    override fun onResume(){super.onResume();if(::status.isInitialized)refreshStatus()}
    private fun enableStatusNotifications() {
        StatusNotifications.createChannel(this)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), notificationPermissionRequest)
        } else {
            StatusNotifications.show(this, "Мэдэгдэл идэвхтэй", "Туршилтын мэдэгдэл амжилттай. AUTO нь зөвхөн мониторинг эхэлж, чатны нөхцөл баталгаажсан үед ажиллана.", 7302)
            Toast.makeText(this, "Мэдэгдлийн туршилт илгээгдлээ.", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == notificationPermissionRequest) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                StatusNotifications.show(this, "Мэдэгдэл идэвхтэй", "Туршилтын мэдэгдэл амжилттай. AUTO нь мониторинг эхэлж, чатны нөхцөл баталгаажсан үед ажиллана.", 7302)
                Toast.makeText(this, "Мэдэгдэл зөвшөөрөгдлөө.", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Мэдэгдэл зөвшөөрөөгүй тул төлөвийн мэдэгдэл ирэхгүй.", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun refreshStatus(){
        val p=getSharedPreferences("settings",MODE_PRIVATE)
        val activeCount=profiles.count { !it.optBoolean("archived") && ChatUrlPolicy.isValidChatUrl(it.optString("url")) }
        val reports = try {
            JSONObject(getSharedPreferences("monitor_status", MODE_PRIVATE).getString("reports", "{}") ?: "{}")
        } catch (_: Exception) { JSONObject() }
        val requested = p.getBoolean("monitor_enabled", false)
        val now = System.currentTimeMillis()
        val lines = profiles.filter { !it.optBoolean("archived") && ChatUrlPolicy.isValidChatUrl(it.optString("url")) }.map { profile ->
            val report = reports.optJSONObject(profile.optString("url"))
            val label = report?.optString("status").orEmpty().ifBlank { "Хараахан шалгаагүй" }
            val age = now - (report?.optLong("time") ?: 0L)
            val suffix = if (!requested) " (мониторинг зогссон)" else if (report == null || age > 120000L) " (шинэ баталгаа алга)" else ""
            "• " + profile.optString("name") + ": " + label + suffix
        }
        status.text = "Сонгосон чат: " + p.getString("active_chat_name","Тохируулаагүй") +
            "\nХадгалсан идэвхтэй профайл: $activeCount" +
            "\nАрын мониторинг: нэг WebView-ээр ээлжлэн шалгана." +
            "\nAUTO 3: " + (if (p.getBoolean("enabled", false)) "АСААЛТТАЙ" else "УНТРААЛТТАЙ") +
            "\nAPK татах болон хүний оролцоо шаардсан хүсэлтийг алгасна." +
            "\n\nЧАТ БҮРИЙН СҮҮЛЧИЙН ТӨЛӨВ\n" + lines.joinToString("\n")
    }
}