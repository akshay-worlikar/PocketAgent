package app.lawnchair.agent

import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.android.launcher3.R

/** Quick Settings tile (notification shade, like WiFi/Bluetooth) to flip the background-only kill switch. */
class AgentKillSwitchTile : TileService() {

    private fun refresh() {
        val tile = qsTile ?: return
        val on = AgentConfig.backgroundOnly(this)
        tile.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Agent screen lock"
        tile.subtitle = if (on) "Screen tools blocked" else "Screen tools allowed"
        tile.icon = Icon.createWithResource(this, if (on) R.drawable.ic_agent_lock else R.drawable.ic_agent_unlock)
        tile.updateTile()
    }

    override fun onStartListening() {
        super.onStartListening()
        refresh()
    }

    override fun onClick() {
        super.onClick()
        val on = AgentConfig.backgroundOnly(this)
        AgentConfig.setBackgroundOnly(this, !on)
        refresh()
    }
}
