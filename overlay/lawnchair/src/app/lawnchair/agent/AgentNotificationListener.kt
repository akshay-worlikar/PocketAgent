package app.lawnchair.agent

import android.service.notification.NotificationListenerService
import org.json.JSONArray
import org.json.JSONObject

class AgentNotificationListener : NotificationListenerService() {
    companion object {
        @Volatile var instance: AgentNotificationListener? = null
        fun list(): JSONArray {
            val arr = JSONArray()
            instance?.activeNotifications?.forEach {
                val e = it.notification.extras
                arr.put(JSONObject().apply {
                    put("package", it.packageName)
                    put("title", e.getCharSequence("android.title")?.toString())
                    put("text", e.getCharSequence("android.text")?.toString())
                    put("time", it.postTime)
                })
            }
            return arr
        }
    }
    override fun onListenerConnected() { instance = this }
    override fun onListenerDisconnected() { instance = null }
}
