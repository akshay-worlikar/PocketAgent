package app.lawnchair.agent

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class AgentSetupActivity : Activity() {
    private lateinit var info: TextView
    private lateinit var urlField: EditText
    private lateinit var tokenField: EditText
    private lateinit var cfIdField: EditText
    private lateinit var cfSecretField: EditText
    private lateinit var enableSwitch: Switch

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val l = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 96, 48, 48) }

        fun field(label: String, value: String, secret: Boolean) = EditText(this).apply {
            hint = label; setText(value)
            if (secret) inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        urlField = field("Server URL (ws://PC-IP:8790/ws local, or wss://your-tunnel/ws)", AgentConfig.url(this), false)
        tokenField = field("Bearer token (from bridge .env)", AgentConfig.token(this), true)
        cfIdField = field("CF-Access-Client-Id (optional, only for remote/tunnel setups)", AgentConfig.cfId(this), false)
        cfSecretField = field("CF-Access-Client-Secret (optional, only for remote/tunnel setups)", AgentConfig.cfSecret(this), true)

        info = TextView(this).apply { textSize = 16f }
        enableSwitch = Switch(this).apply {
            text = "Hermes agent link"; isChecked = AgentConfig.enabled(this@AgentSetupActivity)
            setOnCheckedChangeListener { _, on ->
                if (on && !AgentConfig.isPaired(this@AgentSetupActivity)) {
                    isChecked = false
                    Toast.makeText(this@AgentSetupActivity, "Enter and save pairing credentials first", Toast.LENGTH_LONG).show()
                    return@setOnCheckedChangeListener
                }
                AgentConfig.setEnabled(this@AgentSetupActivity, on)
                if (on) AgentService.start(this@AgentSetupActivity) else AgentService.stop(this@AgentSetupActivity)
            }
        }
        val bg = Switch(this).apply {
            text = "Background only (block tap/swipe/type/screenshot/read_screen)"
            isChecked = AgentConfig.backgroundOnly(this@AgentSetupActivity)
            setOnCheckedChangeListener { _, on -> AgentConfig.setBackgroundOnly(this@AgentSetupActivity, on) }
        }
        val saveBtn = Button(this).apply {
            text = "Save pairing credentials"
            setOnClickListener {
                AgentConfig.set(
                    this@AgentSetupActivity,
                    urlField.text.toString().trim(),
                    tokenField.text.toString().trim(),
                    cfIdField.text.toString().trim(),
                    cfSecretField.text.toString().trim(),
                )
                Toast.makeText(this@AgentSetupActivity, "Saved. Paired: ${AgentConfig.isPaired(this@AgentSetupActivity)}", Toast.LENGTH_SHORT).show()
                if (AgentConfig.enabled(this@AgentSetupActivity)) AgentService.start(this@AgentSetupActivity)
            }
        }
        fun btn(t: String, a: String) = Button(this).apply { text = t; setOnClickListener { startActivity(Intent(a)) } }
        l.addView(TextView(this).apply { text = "Hermes Agent"; textSize = 24f; gravity = Gravity.START })
        l.addView(TextView(this).apply { text = "Pairing (stored only on this device, never in the app binary)"; textSize = 14f })
        l.addView(urlField); l.addView(tokenField); l.addView(cfIdField); l.addView(cfSecretField); l.addView(saveBtn)
        l.addView(enableSwitch); l.addView(bg); l.addView(info)
        l.addView(btn("1. Enable Accessibility (Hermes Agent)", Settings.ACTION_ACCESSIBILITY_SETTINGS))
        l.addView(btn("2. Enable Notification access", "android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))
        setContentView(l)
    }
    override fun onResume() {
        super.onResume(); AgentService.start(this)
        info.postDelayed(ticker, 200)
    }
    private val ticker: Runnable = object : Runnable { override fun run() {
            info.text = "Paired: ${AgentConfig.isPaired(this@AgentSetupActivity)}\nLink: ${AgentService.status}\nAccessibility: ${AgentAccessibilityService.instance != null}\nNotifications: ${AgentNotificationListener.instance != null}"
            info.postDelayed(this, 1000) } }
    override fun onPause() { super.onPause(); info.removeCallbacks(ticker) }
}
