package mn.auto.responder

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Build
import android.content.pm.PackageManager
import android.provider.Settings
import android.widget.*

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val p = getSharedPreferences("settings", MODE_PRIVATE)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 32, 28, 24)
        }
        root.addView(TextView(this).apply { text = "ChatGPT Auto Responder"; textSize = 24f })
        root.addView(TextView(this).apply {
            text = "Сонгосон хөгжүүлэлтийн чатны мэдэгдэлд л ажиллана. APK угсрах/суулгах/утсан дээр турших шаардлагатай бол 3 илгээхгүй, танд мэдэгдэнэ."
            textSize = 15f
            setPadding(0, 16, 0, 16)
        })
        val chat = EditText(this).apply {
            hint = "Чат таних үг (жишээ: PO DUAL ENGINE ANALYZER)"
            setText(p.getString("chat_keyword", "PO DUAL ENGINE ANALYZER"))
        }
        root.addView(chat)
        val enabled = Switch(this).apply {
            text = "Автомат хариу (AUTO)"
            isChecked = p.getBoolean("enabled", false)
        }
        root.addView(enabled)
        root.addView(Button(this).apply {
            text = "Мэдэгдэл унших зөвшөөрөл нээх"
            setOnClickListener { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        })
        root.addView(Button(this).apply {
            text = "Тохиргоо хадгалах"
            setOnClickListener {
                p.edit().putString("chat_keyword", chat.text.toString().trim())
                    .putBoolean("enabled", enabled.isChecked).apply()
                Toast.makeText(this@MainActivity, "Хадгаллаа", Toast.LENGTH_SHORT).show()
            }
        })
        root.addView(TextView(this).apply {
            text = "Android дээр ChatGPT мэдэгдэлд шууд хариулах талбар (RemoteInput) ирсэн үед л 3 илгээнэ. Тийм талбар байхгүй бол танд мэдэгдэнэ."
            textSize = 13f
            setPadding(0, 22, 0, 0)
        })
        setContentView(root)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1001)
        }
    }
}
