package app.lawnchair.agent

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import org.json.JSONArray
import org.json.JSONObject

class Tools(private val ctx: Context) {
    private fun schema(props: JSONObject = JSONObject(), req: List<String> = emptyList()) =
        JSONObject().put("type", "object").put("properties", props).put("required", JSONArray(req))
    private fun p(type: String, desc: String) = JSONObject().put("type", type).put("description", desc)
    private fun tool(name: String, desc: String, s: JSONObject) =
        JSONObject().put("name", name).put("description", desc).put("inputSchema", s)

    fun list(): JSONArray = JSONArray().apply {
        put(tool("device_info", "Model, Android version, battery/screen state, accessibility/notification access status.", schema()))
        put(tool("list_apps", "List launchable apps (label + package).", schema()))
        put(tool("launch_app", "Launch an app by package name or label.", schema(JSONObject().put("app", p("string", "package name or app label")), listOf("app"))))
        put(tool("screenshot", "Take a screenshot (JPEG). Needs the accessibility service enabled.", schema()))
        put(tool("read_screen", "Dump visible UI elements (text, desc, id, bounds, center, clickable) of the active window. Filtered on-device before leaving the phone.",
            schema(JSONObject().put("interactive_only", p("boolean", "drop plain text/labels, keep only clickable/editable/scrollable/checked nodes (default false)"))
                .put("text_contains", p("string", "only return nodes whose text/desc/id contains this (case-insensitive)"))
                .put("max_nodes", p("number", "hard cap on nodes returned, default 200")))))
        put(tool("tap", "Tap at screen pixel coordinates.", schema(JSONObject().put("x", p("number", "x px")).put("y", p("number", "y px")), listOf("x", "y"))))
        put(tool("long_press", "Long press at coordinates.", schema(JSONObject().put("x", p("number", "x px")).put("y", p("number", "y px")), listOf("x", "y"))))
        put(tool("swipe", "Swipe between two points.", schema(JSONObject().put("x1", p("number", "")).put("y1", p("number", "")).put("x2", p("number", "")).put("y2", p("number", "")).put("duration_ms", p("number", "default 300")), listOf("x1", "y1", "x2", "y2"))))
        put(tool("workspace_layout", "Lawnchair only: read the current home-screen layout directly from the launcher's own data (no screenshot, no screen-reading) — every screen, its apps/folders/widgets, folder contents, titles and grid position.", schema()))
        put(tool("drag", "Press-and-hold at (x1,y1) then drag to (x2,y2) in one continuous touch (moves icons/widgets in launchers).", schema(JSONObject().put("x1", p("number", "")).put("y1", p("number", "")).put("x2", p("number", "")).put("y2", p("number", "")).put("hold_ms", p("number", "default 700")).put("move_ms", p("number", "default 800")), listOf("x1", "y1", "x2", "y2"))))
        put(tool("group_apps", "Lawnchair only: create a home-screen folder from apps by NAME (no dragging). Apps already on the home screen are moved into it.", schema(JSONObject().put("name", p("string", "folder name")).put("apps", JSONObject().put("type", "array").put("items", JSONObject().put("type", "string")).put("description", "app labels")).put("new_page", p("boolean", "put the folder on a brand-new home page")), listOf("name", "apps"))))
        put(tool("click_text", "Click the first element whose text/description matches.", schema(JSONObject().put("text", p("string", "text to find")).put("exact", p("boolean", "exact match, default false")), listOf("text"))))
        put(tool("type_text", "Type into the focused (or first) editable field.", schema(JSONObject().put("text", p("string", "text")).put("append", p("boolean", "append instead of replace")), listOf("text"))))
        put(tool("press", "Press a system key: back, home, recents, notifications, quick_settings, lock, power_dialog.", schema(JSONObject().put("key", p("string", "back|home|recents|notifications|quick_settings|lock|power_dialog")), listOf("key"))))
        put(tool("get_notifications", "List active notifications. Needs notification access.", schema()))
        put(tool("run_script", "Run a batch of steps in one call (tap, wait, type_text, etc.) instead of one round-trip per step. Stops at the first step that errors unless stop_on_error is false.",
            schema(JSONObject().put("steps", JSONObject().put("type", "array").put("description", "each: {tool, args, wait_ms} — wait_ms sleeps AFTER this step")
                .put("items", JSONObject().put("type", "object"))).put("stop_on_error", p("boolean", "default true")), listOf("steps"))))
    }

    // Tools that touch the screen/gestures/UI tree or capture pixels — blocked entirely when background-only mode is on.
    private val SCREEN_TOOLS = setOf("tap", "long_press", "swipe", "drag", "click_text", "type_text", "screenshot", "read_screen", "press")

    private fun text(s: String, err: Boolean = false) =
        JSONObject().put("content", JSONArray().put(JSONObject().put("type", "text").put("text", s))).put("isError", err)

    fun call(name: String, a: JSONObject): JSONObject {
        if (name in SCREEN_TOOLS && AgentConfig.backgroundOnly(ctx)) {
            return text("Blocked: background-only mode is on (toggled on the phone itself). Screen tools are disabled; turn it off on the phone to resume.", true)
        }
        val acc = AgentAccessibilityService.instance
        fun needAcc(): JSONObject? = if (acc == null) text("Accessibility service not enabled on the phone (Settings > Accessibility > Hermes Agent).", true) else null
        return try { when (name) {
            "device_info" -> {
                val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
                val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as android.os.BatteryManager
                text(JSONObject().put("model", Build.MODEL).put("manufacturer", Build.MANUFACTURER).put("android", Build.VERSION.RELEASE)
                    .put("sdk", Build.VERSION.SDK_INT).put("battery_pct", bm.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY))
                    .put("screen_on", pm.isInteractive).put("accessibility_enabled", acc != null)
                    .put("notification_access", AgentNotificationListener.instance != null)
                    .put("screen_w", ctx.resources.displayMetrics.widthPixels).put("screen_h", ctx.resources.displayMetrics.heightPixels).toString())
            }
            "list_apps" -> text(apps().toString())
            "launch_app" -> {
                val q = a.getString("app"); val pm = ctx.packageManager
                var pkg = apps().let { l -> (0 until l.length()).map { l.getJSONObject(it) }.firstOrNull { it.getString("package") == q }?.getString("package")
                    ?: (0 until l.length()).map { l.getJSONObject(it) }.firstOrNull { it.getString("label").equals(q, true) }?.getString("package")
                    ?: (0 until l.length()).map { l.getJSONObject(it) }.firstOrNull { it.getString("label").contains(q, true) }?.getString("package") }
                val i = pkg?.let { pm.getLaunchIntentForPackage(it) }
                if (i == null) text("app not found: $q", true) else {
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                    (acc ?: ctx).startActivity(i); text("launched $pkg")
                }
            }
            "screenshot" -> needAcc() ?: run {
                val b64 = acc!!.screenshotJpeg()
                if (b64 == null) text("screenshot failed", true)
                else JSONObject().put("content", JSONArray().put(JSONObject().put("type", "image").put("data", b64).put("mimeType", "image/jpeg"))).put("isError", false)
            }
            "read_screen" -> needAcc() ?: text(acc!!.readScreen(a.optBoolean("interactive_only", false), a.optString("text_contains", null).takeIf { !it.isNullOrEmpty() }, a.optInt("max_nodes", 200)).toString())
            "tap" -> needAcc() ?: text(if (acc!!.tap(a.getDouble("x").toFloat(), a.getDouble("y").toFloat())) "ok" else "gesture failed")
            "long_press" -> needAcc() ?: text(if (acc!!.tap(a.getDouble("x").toFloat(), a.getDouble("y").toFloat(), 800)) "ok" else "gesture failed")
            "swipe" -> needAcc() ?: text(if (acc!!.swipe(a.getDouble("x1").toFloat(), a.getDouble("y1").toFloat(), a.getDouble("x2").toFloat(), a.getDouble("y2").toFloat(), a.optLong("duration_ms", 300))) "ok" else "gesture failed")
            "workspace_layout" -> text(WorkspaceLayout.run(ctx))
            "drag" -> needAcc() ?: text(if (acc!!.drag(a.getDouble("x1").toFloat(), a.getDouble("y1").toFloat(), a.getDouble("x2").toFloat(), a.getDouble("y2").toFloat(), a.optLong("hold_ms", 700), a.optLong("move_ms", 800))) "ok" else "gesture failed")
            "group_apps" -> {
                val arr = a.getJSONArray("apps")
                text(GroupApps.run(ctx, a.getString("name"), (0 until arr.length()).map { arr.getString(it) }, a.optBoolean("new_page", false)))
            }
            "click_text" -> needAcc() ?: text(acc!!.clickText(a.getString("text"), a.optBoolean("exact", false)))
            "type_text" -> needAcc() ?: text(if (acc!!.typeText(a.getString("text"), a.optBoolean("append", false))) "ok" else "no editable field found")
            "press" -> needAcc() ?: run {
                val act = when (a.getString("key")) {
                    "back" -> AccessibilityService.GLOBAL_ACTION_BACK
                    "home" -> AccessibilityService.GLOBAL_ACTION_HOME
                    "recents" -> AccessibilityService.GLOBAL_ACTION_RECENTS
                    "notifications" -> AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
                    "quick_settings" -> AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS
                    "lock" -> AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN
                    "power_dialog" -> AccessibilityService.GLOBAL_ACTION_POWER_DIALOG
                    else -> -1
                }
                if (act < 0) text("unknown key", true) else text(if (acc!!.performGlobalAction(act)) "ok" else "failed")
            }
            "get_notifications" -> if (AgentNotificationListener.instance == null) text("Notification access not granted.", true) else text(AgentNotificationListener.list().toString())
            "run_script" -> {
                val steps = a.getJSONArray("steps")
                val stopOnError = a.optBoolean("stop_on_error", true)
                val results = JSONArray()
                for (i in 0 until steps.length()) {
                    val step = steps.getJSONObject(i)
                    val stepTool = step.getString("tool")
                    val stepArgs = step.optJSONObject("args") ?: JSONObject()
                    val r = call(stepTool, stepArgs)
                    val textOut = r.optJSONArray("content")?.optJSONObject(0)?.optString("text", "")
                    results.put(JSONObject().put("tool", stepTool).put("ok", !r.optBoolean("isError", false)).put("result", textOut ?: ""))
                    if (step.optLong("wait_ms", 0) > 0) Thread.sleep(step.optLong("wait_ms"))
                    if (r.optBoolean("isError", false) && stopOnError) break
                }
                text(results.toString())
            }
            else -> text("unknown tool $name", true)
        } } catch (e: Exception) { text("error: ${e.message}", true) }
    }

    private fun apps(): JSONArray {
        val pm = ctx.packageManager
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val arr = JSONArray()
        pm.queryIntentActivities(i, 0).sortedBy { it.loadLabel(pm).toString().lowercase() }.forEach {
            arr.put(JSONObject().put("label", it.loadLabel(pm).toString()).put("package", it.activityInfo.packageName))
        }
        return arr
    }
}
