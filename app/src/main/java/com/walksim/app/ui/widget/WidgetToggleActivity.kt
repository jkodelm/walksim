package com.walksim.app.ui.widget

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import com.walksim.app.MainActivity
import com.walksim.app.R
import com.walksim.app.WalkSimApp

class WidgetToggleActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val c = (application as WalkSimApp).container
        val running = !c.settings.current.trackingPaused && c.tracking.running.value
        c.tracking.refreshGps()
        when {
            running -> {
                c.tracking.pauseByUser()
                Toast.makeText(this, R.string.widget_tracking_off, Toast.LENGTH_SHORT).show()
            }
            c.settings.current.backgroundTracking && c.tracking.canTrack() && c.tracking.gpsEnabled.value &&
                c.tracking.resumeByUser(this) ->
                Toast.makeText(this, R.string.widget_tracking_on, Toast.LENGTH_SHORT).show()
            else -> {
                c.settings.update { it.copy(trackingPaused = false) }
                startActivity(
                    Intent(this, MainActivity::class.java)
                        .putExtra(MainActivity.EXTRA_OPEN_TAB, MainActivity.TAB_MAP)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                )
            }
        }
        TrackingWidgetProvider.updateAll(this)
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}
