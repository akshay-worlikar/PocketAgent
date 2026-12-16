package app.lawnchair.agent

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class AgentBootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) { AgentService.start(c) }
}
