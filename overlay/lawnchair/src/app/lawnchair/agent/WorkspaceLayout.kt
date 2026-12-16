package app.lawnchair.agent

import android.content.Context
import com.android.launcher3.LauncherAppState
import com.android.launcher3.LauncherModel
import com.android.launcher3.LauncherSettings
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.ItemInfo
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

object WorkspaceLayout {
    private fun itemJson(it: ItemInfo): JSONObject {
        val typeName = when (it.itemType) {
            LauncherSettings.Favorites.ITEM_TYPE_APPLICATION -> "app"
            LauncherSettings.Favorites.ITEM_TYPE_FOLDER -> "folder"
            LauncherSettings.Favorites.ITEM_TYPE_APPWIDGET -> "widget"
            LauncherSettings.Favorites.ITEM_TYPE_DEEP_SHORTCUT -> "shortcut"
            else -> "other(${it.itemType})"
        }
        val o = JSONObject()
            .put("id", it.id)
            .put("title", it.title?.toString() ?: "")
            .put("type", typeName)
            .put("cellX", it.cellX).put("cellY", it.cellY)
        if (it is FolderInfo) {
            val contents = JSONArray()
            it.getContents().forEach { c -> contents.put(itemJson(c)) }
            o.put("contents", contents)
        }
        return o
    }

    // Returns JSON: {"screens":[{"screenId":N,"items":[...]}], "hotseat":[...]}
    fun run(ctx: Context): String {
        val app = LauncherAppState.getInstance(ctx)
        val model = app.model
        val latch = CountDownLatch(1)
        var result = "no result"
        model.enqueueModelUpdateTask(LauncherModel.ModelUpdateTask { _, dm, _ ->
            try {
                synchronized(dm) {
                    val byScreen = LinkedHashMap<Int, JSONArray>()
                    val hotseat = JSONArray()
                    dm.itemsIdMap.forEach { it ->
                        // Skip items that live inside a folder; they're emitted as part of the folder's contents.
                        if (it.container == LauncherSettings.Favorites.CONTAINER_DESKTOP) {
                            byScreen.getOrPut(it.screenId) { JSONArray() }.put(itemJson(it))
                        } else if (it.container == LauncherSettings.Favorites.CONTAINER_HOTSEAT) {
                            hotseat.put(itemJson(it))
                        }
                    }
                    val screens = JSONArray()
                    byScreen.toSortedMap().forEach { (sid, items) ->
                        screens.put(JSONObject().put("screenId", sid).put("items", items))
                    }
                    result = JSONObject().put("screens", screens).put("hotseat", hotseat).toString()
                }
            } catch (e: Throwable) { result = "error: ${e.message}" }
            latch.countDown()
        })
        if (!latch.await(10, TimeUnit.SECONDS)) return "timeout"
        return result
    }
}
