package mn.auto.responder

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.os.Build
import android.content.pm.PackageManager
import android.provider.Settings
import android.widget.*

class MainActivity : Activity() {
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val p = getSharedPreferences("settings", MODE_PRIVATE)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 28, 28, 24)
        }
        root.addView(TextView(this).apply { text = "ChatGPT Auto Responder"; textSize = 24f })
        root.addView(TextView(this).apply {
            text = "Зөвхөн мэдэгдэл дээрх чатны нэр таарсан үед хариулахыг оролдоно. Чатны нэр танигдахгүй бол 3 илгээхгүй."
            textSize = 15f
            setPadding(0, 14, 0, 16)
        })
        val chat = EditText(this).apply {
            hint = "Зорилтот чатны нэр (PO DUAL ENGINE ANALYZER)"
            setSingleLine(true)
            setText(p.getString("chat_keyword", "PO DUAL ENGINE ANALYZER"))
        }
        root.addView(chat)
        val enabled = Switch(this).apply {
            text = "Автомат хариу (AUTO)"
            isChecked = p.getBoolean("enabled", false)
        }
        root.addView(enabled)
        status = TextView(this).apply { textSize = 14f; setPadding(0, 12, 0, 12) }
        root.addView(status)
        root.addView(Button(this).apply {
            text = "Мэдэгдэл унших зөвшөөрөл нээх"
            setOnClickListener { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        })
        root.addView(Button(this).apply {
            text = "Батарейн хязгаарлалтын тохиргоо"
            setOnClickListener { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        })
        root.addView(Button(this).apply {
            text = "Тохиргоо хадгалах"
            setOnClickListener {
                p.edit().putString("chat_keyword", chat.text.toString().trim())
                    .putBoolean("enabled", enabled.isChecked).apply()
                Toast.makeText(this@MainActivity, "Тохиргоо хадгалагдлаа", Toast.LENGTH_SHORT).show()
                refreshStatus()
            }
        })
        root.addView(TextView(this).apply {
            text = "АРЫН ГОРИМ: Зөвшөөрөл өгч AUTO-г асаасны дараа аппын цонхыг хаасан ч Android мэдэгдлийн үйлчилгээг ажиллуулж чадна. Аппыг Force stop хийхгүй байх, батарейн тохиргоонд хязгаарлахгүй болгохыг зөвлөе. Утасны үйлдвэрлэгчээс шалтгаалан арын ажиллагааг тусад нь зөвшөөрөх шаардлагатай байж болно.\n\nАЮУЛГҮЙ ГОРИМ: APK угсрах, суулгах, утсан дээр турших шаардлагатай мессежид 3 илгээхгүй; танд мэдэгдэнэ."
            textSize = 13f
            setPadding(0, 18, 0, 0)
        })
        setContentView(ScrollView(this).apply { addView(root) })
        refreshStatus()
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1001)
        }
    }

    override fun onResume() {
        super.onResume()
        if (::status.isInitialized) refreshStatus()
    }

    private fun refreshStatus() {
        val enabledListeners = Settings.Secure.getString(contentResolver, "enabled_notification_listeners").orEmpty()
        val component = ComponentName(this, ChatNotificationListener::class.java)
        val hasAccess = enabledListeners.contains(component.flattenToString())
        val auto = getSharedPreferences("settings", MODE_PRIVATE).getBoolean("enabled", false)
        status.text = "Мэдэгдэл унших эрх: " + (if (hasAccess) "ОЛГОГДСОН" else "ОЛГООГҮЙ") +
            "\nAUTO: " + (if (auto) "АСААЛТТАЙ" else "УНТРААЛТТАЙ") +
            "\nЧат таних: зөвхөн мэдэгдлийн гарчиг/дэд гарчигт шалгана."
    }
}
