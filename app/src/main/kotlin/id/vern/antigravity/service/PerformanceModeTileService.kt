package id.vern.antigravity.service

import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import id.vern.antigravity.R
import id.vern.antigravity.nativebridge.CpuTopologyInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Android Quick Settings Tile for 1-tap Performance Mode toggling.
 * Shows live subtitle on Android 10+ (e.g. "Active · CPU 4-7", "Cooling", or "Off").
 */
class PerformanceModeTileService : TileService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartListening() {
        super.onStartListening()
        syncTileFromCurrentState()
    }

    override fun onClick() {
        super.onClick()
        val appCtx = applicationContext
        val nextEnabled = !PerformanceModeController.isEnabled(appCtx)

        // Optimistic immediate feedback so the tile feels instant
        applyTileVisual(
            enabled = nextEnabled,
            cooling = false,
            topology = PerformanceModeController.getCpuTopology()
        )

        scope.launch {
            val snap = PerformanceModeController.setEnabled(appCtx, nextEnabled)
            withContext(Dispatchers.Main) {
                applySnapshotToTile(snap)
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun syncTileFromCurrentState() {
        val appCtx = applicationContext
        val current = PerformanceModeController.status.value
        val enabled = PerformanceModeController.isEnabled(appCtx)
        applyTileVisual(
            enabled = enabled,
            cooling = enabled && (current.thermal.isCoolingDown || PerformanceModeController.isThermallyCoolingDown()),
            topology = if (current.cpuTopology.totalCpus > 0) current.cpuTopology else PerformanceModeController.getCpuTopology()
        )

        scope.launch {
            val snap = PerformanceModeController.refreshStatus(appCtx, includeShizukuReadback = false)
            withContext(Dispatchers.Main) {
                applySnapshotToTile(snap)
            }
        }
    }

    private fun applySnapshotToTile(snap: PerformanceStatusSnapshot) {
        applyTileVisual(
            enabled = snap.enabled,
            cooling = snap.enabled && snap.thermal.isCoolingDown,
            topology = snap.cpuTopology
        )
    }

    private fun applyTileVisual(
        enabled: Boolean,
        cooling: Boolean,
        topology: CpuTopologyInfo
    ) {
        val tile = qsTile ?: return
        tile.label = getString(R.string.qs_tile_performance_label)
        tile.state = if (enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = when {
                !enabled -> getString(R.string.qs_tile_performance_sub_off)
                cooling -> getString(R.string.qs_tile_performance_sub_cooling)
                topology.hasBigCluster -> getString(
                    R.string.qs_tile_performance_sub_active_cpu,
                    CpuTopologyInfo.formatCoreRange(topology.bigCoreIds)
                )
                else -> getString(R.string.qs_tile_performance_sub_active)
            }
        }

        tile.updateTile()
    }

    companion object {
        fun requestTileUpdate(context: Context) {
            try {
                val appCtx = context.applicationContext
                requestListeningState(
                    appCtx,
                    ComponentName(appCtx, PerformanceModeTileService::class.java)
                )
            } catch (_: Exception) {
                // Ignore if Quick Settings tile is unavailable on this device
            }
        }
    }
}
