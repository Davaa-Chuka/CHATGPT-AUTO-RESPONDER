package mn.auto.responder

import android.app.Notification
import android.app.NotificationManager
import android.app.RemoteInput
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.security.MessageDigest

class ChatNotificationListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if(sbn.packageName!="com.openai.chatgpt") return
        val prefs=getSharedPreferences("settings",MODE_PRIVATE)
        if(!prefs.getBoolean("enabled",false)) return
        val n=sbn.notification; val e=n.extras
        val title=e.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val sub=e.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty()
        val conv=e.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString().orEmpty()
        val active=prefs.getString("active_chat_name",prefs.getString("chat_keyword","")).orEmpty().trim()
        // Stored URLs cannot identify notifications: Android does not reliably expose conversation URL/ID.
        val identity="$title $sub $conv"
        if(active.isBlank() || !identity.contains(active,ignoreCase=true)) return
        val body=e.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val big=e.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val all="$title $sub $conv $body $big"
        val manual=listOf("apk","суулга","суулгах","утсан дээр турш","утсандаа турш","татаж турш","install on your phone","install the apk","build the apk","download and install","device test","apk угсрах","апп угсрах","утсан дээрээ шалга","утсан дээр шалгах")
        if(manual.any{all.contains(it,ignoreCase=true)}){
            alert("Таны оролцоо шаардлагатай","APK угсрах/суулгах/утсан дээр турших шаардлагатай. Автомат 3 илгээгээгүй.");return
        }
        val hash=sha("$active|$title|$sub|$conv|$body|$big|"+sbn.key)
        if(prefs.getString("last_reply_hash","")==hash)return
        val action=n.actions?.firstOrNull{it.remoteInputs?.any{ri->ri.allowFreeFormInput}==true}
        if(action==null){alert("Автомат хариу боломжгүй","Мэдэгдэлд шууд хариулах талбар алга. 3 илгээгээгүй.");return}
        try{
            val inputs=action.remoteInputs?:return; val fill=Intent(); val results=Bundle()
            inputs.filter{it.allowFreeFormInput}.forEach{results.putCharSequence(it.resultKey,"3")}
            RemoteInput.addResultsToIntent(inputs,fill,results); action.actionIntent.send(this,0,fill)
            prefs.edit().putString("last_reply_hash",hash).apply()
        }catch(_:Exception){alert("Хариу илгээгдсэнгүй","Android хариу илгээхийг зөвшөөрсөнгүй. 3 илгээгээгүй.")}
    }
    private fun alert(title:String,message:String){
        val nm=getSystemService(NotificationManager::class.java); val id="manual_attention"
        if(android.os.Build.VERSION.SDK_INT>=26)nm.createNotificationChannel(android.app.NotificationChannel(id,"Хэрэглэгчийн оролцоо",NotificationManager.IMPORTANCE_HIGH))
        nm.notify((System.currentTimeMillis()%Int.MAX_VALUE).toInt(),Notification.Builder(this,id).setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle(title).setContentText(message).setAutoCancel(true).build())
    }
    private fun sha(s:String)=MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString(""){"%02x".format(it)}
}