package app.lawnchair.agent

import android.content.Context

object AgentConfig {
    // Defaults are generated at build time into res/raw-less constants (see AgentDefaults.kt, git-ignored).
    private fun sp(c: Context) = c.getSharedPreferences("hermes_agent", Context.MODE_PRIVATE)
    fun url(c: Context) = sp(c).getString("url", AgentDefaults.URL)!!
    fun token(c: Context) = sp(c).getString("token", AgentDefaults.TOKEN)!!
    fun cfId(c: Context) = sp(c).getString("cf_id", AgentDefaults.CF_ID)!!
    fun cfSecret(c: Context) = sp(c).getString("cf_secret", AgentDefaults.CF_SECRET)!!
    // Credentials are considered unset until the user pairs this device via AgentSetupActivity.
    // Cloudflare Access (cfId/cfSecret) is OPTIONAL — only required when the bridge is exposed
    // through a Cloudflare Tunnel for off-WiFi access. Pure local-network setups leave it blank.
    fun isPaired(c: Context) = url(c).isNotBlank() && token(c).isNotBlank() && (cfId(c).isBlank() || cfSecret(c).isNotBlank())
    // SECURITY: default OFF. The agent must never auto-activate on a fresh/rebuilt APK;
    // the user has to flip this explicitly after pairing (and can kill it instantly via the QS tile).
    fun enabled(c: Context) = sp(c).getBoolean("enabled", false)
    fun setEnabled(c: Context, v: Boolean) = sp(c).edit().putBoolean("enabled", v).apply()
    // Background-only mode: blocks every tool that touches the screen (tap/swipe/drag/type/click/screenshot/read_screen/press).
    // Only toggleable from the phone's own setup screen — never from the agent link itself.
    fun backgroundOnly(c: Context) = sp(c).getBoolean("background_only", false)
    fun setBackgroundOnly(c: Context, v: Boolean) = sp(c).edit().putBoolean("background_only", v).apply()
    fun set(c: Context, url: String, token: String, cfId: String, cfSecret: String) =
        sp(c).edit().putString("url", url).putString("token", token).putString("cf_id", cfId).putString("cf_secret", cfSecret).apply()
}
