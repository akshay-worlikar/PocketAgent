package app.lawnchair.agent

import android.content.Context
import com.android.launcher3.LauncherAppState
import com.android.launcher3.LauncherModel
import com.android.launcher3.LauncherSettings
import com.android.launcher3.model.BgDataModel
import com.android.launcher3.model.WorkspaceItemSpaceFinder
import com.android.launcher3.model.data.AppInfo
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.model.data.WorkspaceItemInfo
import com.android.launcher3.util.IntArray
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

object GroupApps {
    fun run(ctx: Context, name: String, labels: List<String>, newPage: Boolean): String {
        val app = LauncherAppState.getInstance(ctx)
        val model = app.model
        val latch = CountDownLatch(1)
        var result = "no result"
        model.enqueueModelUpdateTask(LauncherModel.ModelUpdateTask { ctrl, dm, apps ->
            try {
                val writer = ctrl.getModelWriter()
                val found = ArrayList<ItemInfo>(); val missing = ArrayList<String>()
                synchronized(dm) {
                    val ws = dm.itemsIdMap.toList().filterIsInstance<WorkspaceItemInfo>()
                    for (l in labels) {
                        val onWs = ws.filter { it.title?.toString().equals(l, true) }.ifEmpty { ws.filter { it.title?.toString()?.contains(l, true) == true } }.firstOrNull()
                        if (onWs != null) { if (found.none { it.id == onWs.id }) found.add(onWs); continue }
                        val all = apps.data
                        val ai: AppInfo? = all.firstOrNull { it.title?.toString().equals(l, true) } ?: all.firstOrNull { it.title?.toString()?.contains(l, true) == true }
                        if (ai == null) missing.add(l) else found.add(ai.makeWorkspaceItem(ctx))
                    }
                    if (found.isEmpty()) { result = "no apps matched: $missing"; return@synchronized }
                    val screens = dm.collectWorkspaceScreens()
                    val added = IntArray()
                    val coords = if (newPage) intArrayOf((0 until screens.size()).maxOfOrNull { screens.get(it) }?.plus(1) ?: 0, 0, 0)
                        else WorkspaceItemSpaceFinder().findSpaceForItem(app, dm, screens, added, 1, 1)
                    val folder = FolderInfo(); folder.title = name
                    writer.addItemToDatabase(folder, LauncherSettings.Favorites.CONTAINER_DESKTOP, coords[0], coords[1], coords[2])
                    found.forEachIndexed { i, it ->
                        if (it.id == ItemInfo.NO_ID) writer.addItemToDatabase(it, folder.id, i, i % 3, i / 3)
                        else writer.moveItemInDatabase(it, folder.id, i, i % 3, i / 3)
                    }
                    result = "folder '$name' on screen ${coords[0]} with ${found.size} apps; missing=$missing"
                }
            } catch (e: Throwable) { result = "error: ${e.message}" }
            latch.countDown()
        })
        if (!latch.await(10, TimeUnit.SECONDS)) return "timeout"
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ model.forceReload() }, 1500)
        return result
    }
}
