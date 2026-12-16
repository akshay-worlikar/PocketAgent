package app.lawnchair.agent
object AgentDefaults {
    // SECURITY: no secrets or personal endpoints are compiled into this binary.
    // This APK is safe to share/forward — every device must be paired once via
    // AgentSetupActivity, which stores the real URL/token/secret only in this
    // app's private SharedPreferences (never in the APK, never in source control).
    const val URL = ""
    const val TOKEN = ""
    const val CF_ID = ""
    const val CF_SECRET = ""
}
