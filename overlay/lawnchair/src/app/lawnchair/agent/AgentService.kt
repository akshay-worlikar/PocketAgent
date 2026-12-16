package app.lawnchair.agent

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Keeps one outbound WebSocket to the PC bridge; executes tool calls sent by Hermes. */
class AgentService : Service() {
    companion object {
        @Volatile var status: String = "stopped"
        fun start(c: Context) {
            if (!AgentConfig.enabled(c) || !AgentConfig.isPaired(c)) return
            runCatching { c.startForegroundService(Intent(c, AgentService::class.java)) }
        }
        fun stop(c: Context) { c.stopService(Intent(c, AgentService::class.java)) }
    }

    private val client = OkHttpClient.Builder().pingInterval(20, TimeUnit.SECONDS).readTimeout(0, TimeUnit.SECONDS).build()
    private val worker = Executors.newSingleThreadExecutor()
    private val sched = Executors.newSingleThreadScheduledExecutor()
    private var ws: WebSocket? = null
    @Volatile private var running = false
    private var backoff = 2L

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm?.createNotificationChannel(NotificationChannel("hermes_agent", "Hermes agent", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "hermes_agent").setContentTitle("Hermes agent connected mode")
            .setContentText("Linked to your PC").setSmallIcon(android.R.drawable.ic_menu_manage).setOngoing(true).build()
        try { startForeground(4711, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) } catch (e: Throwable) { stopSelf(); return START_NOT_STICKY }
        if (!running) { running = true; connect() }
        return START_STICKY
    }

    private fun connect() {
        if (!running) return
        status = "connecting"
        if (!AgentConfig.isPaired(this)) { status = "not paired"; stopSelf(); return }
        val b = Request.Builder().url(AgentConfig.url(this)).header("Authorization", "Bearer " + AgentConfig.token(this))
        // Cloudflare Access headers are only sent when configured (off-WiFi / tunnel setups).
        // Local-network-only setups leave cfId blank and skip these entirely.
        if (AgentConfig.cfId(this).isNotBlank()) {
            b.header("CF-Access-Client-Id", AgentConfig.cfId(this)).header("CF-Access-Client-Secret", AgentConfig.cfSecret(this))
        }
        val req = b.build()
        ws = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(w: WebSocket, r: Response) {
                backoff = 2; status = "connected"
                val tools = Tools(applicationContext)
                val info = JSONObject().put("model", Build.MODEL).put("android", Build.VERSION.RELEASE)
                w.send(JSONObject().put("type", "hello").put("tools", tools.list()).put("info", info).toString())
            }
            override fun onMessage(w: WebSocket, text: String) {
                worker.execute {
                    val d = JSONObject(text)
                    if (d.optString("type") != "call") return@execute
                    val res = Tools(applicationContext).call(d.getString("name"), d.optJSONObject("args") ?: JSONObject())
                    w.send(JSONObject().put("type", "result").put("id", d.get("id")).put("result", res).toString())
                }
            }
            override fun onClosed(w: WebSocket, code: Int, reason: String) = retry()
            override fun onFailure(w: WebSocket, t: Throwable, r: Response?) { status = "error: ${t.message}"; retry() }
        })
    }

    private fun retry() {
        if (!running) return
        status = "reconnecting"
        sched.schedule({ connect() }, backoff, TimeUnit.SECONDS)
        backoff = (backoff * 2).coerceAtMost(60)
    }

    override fun onDestroy() { running = false; ws?.close(1000, "bye"); status = "stopped"; super.onDestroy() }
    override fun onBind(i: Intent?): IBinder? = null
}
