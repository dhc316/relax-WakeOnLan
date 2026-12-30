package com.quickwake.app.core

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@RequiresApi(Build.VERSION_CODES.N)
class QuickWakeTileService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var wakeJob: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        if (wakeJob?.isActive != true) update()
    }

    private fun update(active: Boolean = false, message: String? = null) {
        val tile = qsTile ?: return
        val target = LocalStorage(this).resolveQuickTarget()
        val name = target?.device?.name ?: "Relax WoL"
        tile.label = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && message != null) message else name
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = message ?: target?.subtitle() ?: "请先保存设备"
        }
        tile.state = when {
            active -> Tile.STATE_ACTIVE
            target != null -> Tile.STATE_INACTIVE
            else -> Tile.STATE_UNAVAILABLE
        }
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        if (wakeJob?.isActive == true) return
        wakeJob = scope.launch {
            update(active = true, message = "正在唤醒...")
            val result = withContext(Dispatchers.IO) {
                WakeExecutor(LocalStorage(this@QuickWakeTileService)).wakeQuickTarget()
            }
            update(active = true, message = result.fold({ it.second }, { it.message ?: "唤醒失败" }))
            delay(2000)
            update()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
