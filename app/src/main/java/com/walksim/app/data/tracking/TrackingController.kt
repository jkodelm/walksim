package com.walksim.app.data.tracking

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.core.content.ContextCompat
import com.walksim.app.core.geo.LatLon
import com.walksim.app.data.prefs.SettingsStore
import com.walksim.app.ui.widget.TrackingWidgetProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class TrackingController(
    private val app: Context,
    private val settings: SettingsStore,
    private val center: StateFlow<LatLon?>,
) {
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    private val _gpsEnabled = MutableStateFlow(true)
    val gpsEnabled: StateFlow<Boolean> = _gpsEnabled.asStateFlow()

    init {
        runCatching {
            ContextCompat.registerReceiver(
                app,
                object : BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) = refreshGps()
                },
                IntentFilter(LocationManager.PROVIDERS_CHANGED_ACTION),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }
        refreshGps()
    }

    internal fun setRunning(v: Boolean) {
        _running.value = v
        TrackingWidgetProvider.updateAll(app)
    }

    internal fun setGpsEnabled(v: Boolean) {
        _gpsEnabled.value = v
    }

    fun hasFineLocation(): Boolean =
        ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun hasCoarseOnly(): Boolean = !hasFineLocation() &&
        ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun refreshGps() {
        val lm = app.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        _gpsEnabled.value = runCatching { lm.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)
    }

    fun canTrack(): Boolean = center.value != null && settings.current.onboarded && hasFineLocation()

    fun startIfAllowed(activity: Context): Boolean {
        refreshGps()
        if (_running.value) return true
        if (settings.current.trackingPaused || !canTrack() || !_gpsEnabled.value) return false
        return runCatching { ContextCompat.startForegroundService(activity, Intent(activity, TrackingService::class.java)) }.isSuccess
    }

    fun refreshPermissions(activity: Context) {
        if (!_running.value) return
        runCatching { activity.startService(Intent(activity, TrackingService::class.java).setAction(TrackingService.ACTION_REFRESH)) }
    }

    fun onAppBackground() {
        if (!settings.current.backgroundTracking) stopService()
    }

    fun pauseByUser() {
        settings.update { it.copy(trackingPaused = true, lastSessionEndedByUser = true) }
        stopService()
        TrackingWidgetProvider.updateAll(app)
    }

    fun resumeByUser(activity: Context): Boolean {
        settings.update { it.copy(trackingPaused = false) }
        val started = startIfAllowed(activity)
        TrackingWidgetProvider.updateAll(app)
        return started
    }

    fun stopForLogout() {
        settings.update { it.copy(lastSessionEndedByUser = true) }
        stopService()
    }

    private fun stopService() {
        app.stopService(Intent(app, TrackingService::class.java))
    }
}
