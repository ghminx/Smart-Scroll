package com.smartscroll.probe

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

class ScrollTile : TileService() {
    companion object {
        fun refresh(context: Context) {
            requestListeningState(context, ComponentName(context, ScrollTile::class.java))
        }
    }

    override fun onStartListening() {
        val service = ProbeService.current
        val enabled = service?.running ?: getSharedPreferences("reels", MODE_PRIVATE).getBoolean("enabled", false)
        qsTile?.apply {
            state = if (enabled && service != null) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            subtitle = when {
                service == null -> "접근성 확인"
                enabled -> "켜짐"
                else -> "꺼짐"
            }
            updateTile()
        }
    }

    override fun onClick() {
        if (isLocked) unlockAndRun { toggle() } else toggle()
    }

    private fun toggle() {
        val service = ProbeService.current
        if (service == null) {
            val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (Build.VERSION.SDK_INT >= 34) {
                startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
            } else {
                // Android 13 이하에서만 제공되는 Intent 방식 사용
                @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
                startActivityAndCollapse(intent)
            }
        } else {
            service.setEnabled(!service.running)
            onStartListening()
        }
    }
}
