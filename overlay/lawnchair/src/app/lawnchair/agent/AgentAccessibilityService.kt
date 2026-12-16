package app.lawnchair.agent

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.os.Bundle
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class AgentAccessibilityService : AccessibilityService() {
    companion object { @Volatile var instance: AgentAccessibilityService? = null }
    private val exec = Executors.newSingleThreadExecutor()

    override fun onServiceConnected() { instance = this }
    override fun onUnbind(intent: android.content.Intent?): Boolean { instance = null; return super.onUnbind(intent) }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    fun gesture(path: Path, durationMs: Long): Boolean {
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, durationMs.coerceAtLeast(1))).build()
        val latch = CountDownLatch(1); var ok = false
        val sent = dispatchGesture(g, object : GestureResultCallback() {
            override fun onCompleted(d: GestureDescription?) { ok = true; latch.countDown() }
            override fun onCancelled(d: GestureDescription?) { latch.countDown() }
        }, null)
        if (!sent) return false
        latch.await(durationMs + 3000, TimeUnit.MILLISECONDS)
        return ok
    }

    fun drag(x1: Float, y1: Float, x2: Float, y2: Float, holdMs: Long, moveMs: Long): Boolean {
        fun run(g: GestureDescription): Boolean {
            val latch = CountDownLatch(1); var ok = false
            val sent = dispatchGesture(g, object : GestureResultCallback() {
                override fun onCompleted(d: GestureDescription?) { ok = true; latch.countDown() }
                override fun onCancelled(d: GestureDescription?) { latch.countDown() }
            }, null)
            if (!sent) return false
            latch.await(holdMs + moveMs + 3000, TimeUnit.MILLISECONDS)
            return ok
        }
        val s1 = GestureDescription.StrokeDescription(Path().apply { moveTo(x1, y1) }, 0, holdMs.coerceAtLeast(1), true)
        if (!run(GestureDescription.Builder().addStroke(s1).build())) return false
        val s2 = s1.continueStroke(Path().apply { moveTo(x1, y1); lineTo(x2, y2) }, 0, moveMs.coerceAtLeast(1), false)
        return run(GestureDescription.Builder().addStroke(s2).build())
    }

    fun tap(x: Float, y: Float, durationMs: Long = 50): Boolean {
        val p = Path().apply { moveTo(x, y) }
        return gesture(p, durationMs)
    }

    fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long): Boolean {
        val p = Path().apply { moveTo(x1, y1); lineTo(x2, y2) }
        return gesture(p, durationMs)
    }

    fun typeText(text: String, append: Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        val node = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: findFirst(root) { it.isEditable } ?: return false
        val cur = if (append) (node.text?.toString() ?: "") else ""
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, cur + text) }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun clickText(text: String, exact: Boolean): String {
        val root = rootInActiveWindow ?: return "no active window"
        val t = text.lowercase()
        val n = findFirst(root) {
            val s = (it.text?.toString() ?: it.contentDescription?.toString() ?: "").lowercase()
            s.isNotEmpty() && (if (exact) s == t else s.contains(t))
        } ?: return "not found"
        var c: AccessibilityNodeInfo? = n
        while (c != null && !c.isClickable) c = c.parent
        if (c != null && c.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return "clicked"
        val r = Rect(); n.getBoundsInScreen(r)
        return if (tap(r.exactCenterX(), r.exactCenterY())) "tapped at center" else "failed"
    }

    private fun findFirst(n: AccessibilityNodeInfo, pred: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (pred(n)) return n
        for (i in 0 until n.childCount) { val c = n.getChild(i) ?: continue; findFirst(c, pred)?.let { return it } }
        return null
    }

    /**
     * Reads the visible UI tree, filtered on-device BEFORE it ever leaves the phone — the point
     * being to send the model the least personal data needed to act, not a raw screen dump.
     * interactiveOnly: drop plain static text/labels, keep only clickable/editable/scrollable/checked nodes.
     * textContains: keep only nodes whose text/desc/id contains this (case-insensitive) substring.
     * maxNodes: hard cap on nodes returned (stops the walk early once reached).
     */
    fun readScreen(interactiveOnly: Boolean = false, textContains: String? = null, maxNodes: Int = 200): JSONObject {
        val out = JSONObject(); val arr = JSONArray()
        val root = rootInActiveWindow
        out.put("package", root?.packageName?.toString() ?: JSONObject.NULL)
        if (root != null) walk(root, arr, 0, interactiveOnly, textContains?.lowercase(), maxNodes)
        out.put("nodes", arr)
        out.put("truncated", arr.length() >= maxNodes)
        return out
    }

    private fun walk(n: AccessibilityNodeInfo, arr: JSONArray, depth: Int, interactiveOnly: Boolean, textContains: String?, maxNodes: Int) {
        if (arr.length() >= maxNodes) return
        val text = n.text?.toString(); val desc = n.contentDescription?.toString(); val id = n.viewIdResourceName
        val interactive = n.isClickable || n.isEditable || n.isScrollable || n.isChecked
        val hasLabel = !text.isNullOrEmpty() || !desc.isNullOrEmpty()
        var include = n.isVisibleToUser && (hasLabel || interactive)
        if (include && interactiveOnly) include = interactive
        if (include && textContains != null) {
            val hay = ((text ?: "") + " " + (desc ?: "") + " " + (id ?: "")).lowercase()
            include = hay.contains(textContains)
        }
        if (include) {
            val r = Rect(); n.getBoundsInScreen(r)
            val o = JSONObject()
            if (!text.isNullOrEmpty()) o.put("text", text)
            if (!desc.isNullOrEmpty()) o.put("desc", desc)
            id?.let { o.put("id", it) }
            o.put("bounds", "${r.left},${r.top},${r.right},${r.bottom}")
            o.put("center", "${r.centerX()},${r.centerY()}")
            if (n.isClickable) o.put("clickable", true)
            if (n.isEditable) o.put("editable", true)
            if (n.isScrollable) o.put("scrollable", true)
            if (n.isChecked) o.put("checked", true)
            arr.put(o)
        }
        for (i in 0 until n.childCount) {
            if (arr.length() >= maxNodes) return
            val c = n.getChild(i) ?: continue
            walk(c, arr, depth + 1, interactiveOnly, textContains, maxNodes)
        }
    }

    /** Returns base64 JPEG or null. */
    fun screenshotJpeg(quality: Int = 60, maxWidth: Int = 720): String? {
        val latch = CountDownLatch(1); var result: String? = null
        takeScreenshot(Display.DEFAULT_DISPLAY, exec, object : TakeScreenshotCallback {
            override fun onSuccess(s: ScreenshotResult) {
                try {
                    val hw = Bitmap.wrapHardwareBuffer(s.hardwareBuffer, s.colorSpace)
                    if (hw != null) {
                        var bmp = hw.copy(Bitmap.Config.ARGB_8888, false)
                        if (bmp.width > maxWidth) bmp = Bitmap.createScaledBitmap(bmp, maxWidth, bmp.height * maxWidth / bmp.width, true)
                        val bos = ByteArrayOutputStream()
                        bmp.compress(Bitmap.CompressFormat.JPEG, quality, bos)
                        result = Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP)
                    }
                    s.hardwareBuffer.close()
                } catch (e: Exception) {}
                latch.countDown()
            }
            override fun onFailure(code: Int) { latch.countDown() }
        })
        latch.await(5, TimeUnit.SECONDS)
        return result
    }
}
