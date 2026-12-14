package mn.auto.responder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * Best-effort restart after device reboot when the user previously enabled monitoring.
 * Android/OEM background restrictions may still prevent automatic startup.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return

        val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("monitor_enabled", false)) return

        val serviceIntent = Intent(context, ChatMonitorService::class.java)
            .putExtra("multi_profile_monitor", true)

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(serviceIntent)
            } else {
                context.startService(serviceIntent)
            }
        } catch (error: Exception) {
            // Do not leave a false "enabled" state after Android rejects the restart.
            prefs.edit()
                .putBoolean("monitor_enabled", false)
                .putString("boot_restart_error", error.javaClass.simpleName)
                .apply()
        }
    }
}