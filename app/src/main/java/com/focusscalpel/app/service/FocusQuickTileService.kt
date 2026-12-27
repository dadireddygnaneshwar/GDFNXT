package com.focusscalpel.app.service

import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.focusscalpel.app.R
import com.focusscalpel.app.core.FocusProfile
import com.focusscalpel.app.data.FocusStore
import com.focusscalpel.app.widget.FocusStatusWidgetProvider

/**
 * Lightweight Quick Settings Tile to toggle Study / Deep Work Mode from anywhere
 * and display today's blocked redirect count.
 */
class FocusQuickTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        val store = FocusStore.get(this)
        val schedule = store.loadFocusSchedule()
        val nextProfile = if (schedule.activeProfile == FocusProfile.STUDY_DEEP_WORK) {
            FocusProfile.BALANCED
        } else {
            FocusProfile.STUDY_DEEP_WORK
        }
        store.saveFocusSchedule(schedule.copy(activeProfile = nextProfile))
        if (nextProfile == FocusProfile.STUDY_DEEP_WORK) {
            val rules = store.loadRuleConfig()
            store.saveRuleConfig(
                rules.copy(
                    intentCheckEnabled = true,
                    velocityGuardEnabled = true
                )
            )
        }
        FocusStatusWidgetProvider.updateAll(this)
        refreshTile()
    }

    private fun refreshTile() {
        val tile = qsTile ?: return
        val store = FocusStore.get(this)
        val schedule = store.loadFocusSchedule()
        val blocked = store.getTodayBlockedCount()
        val isDeepWork = schedule.activeProfile == FocusProfile.STUDY_DEEP_WORK

        tile.state = if (isDeepWork) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = if (isDeepWork) "Study Guard" else "FocusScalpel"
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            tile.subtitle = "$blocked blocked today"
        }
        tile.icon = Icon.createWithResource(this, R.drawable.ic_stat_scalpel)
        tile.updateTile()
    }
}
