package com.walksim.app.data.tracking

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.walksim.app.AppContainer
import com.walksim.app.WalkSimApp
import com.walksim.app.core.tracking.FilterConfig
import com.walksim.app.data.Alerts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class TrackingService : Service() {
    private lateinit var c: AppContainer
    private var started = false
    private var sensorsStarted = false
    private var counterRegistered = false
    private var detectorRegistered = false
    private var wakeLock: PowerManager.WakeLock? = null
    private var centerJob: Job? = null
    private var sessionJob: Job? = null
    private var gpsJob: Job? = null
    private val lm by lazy { getSystemService(Context.LOCATION_SERVICE) as LocationManager }
    private val sm by lazy { getSystemService(Context.SENSOR_SERVICE) as SensorManager }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        c = (application as WalkSimApp).container
        c.alerts.createChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            c.tracking.pauseByUser()
            stopSelf()
            return START_NOT_STICKY
        }
        if (started) {
            if (sensorsStarted) registerStepSensors()
            return START_STICKY
        }
        if (!c.tracking.hasFineLocation()) {
            stopSelf()
            return START_NOT_STICKY
        }
        c.tracking.refreshGps()
        try {
            ServiceCompat.startForeground(
                this, Alerts.ID_TRACKING, c.alerts.trackingNotification(stopIntent(), c.tracking.gpsEnabled.value),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0,
            )
        } catch (e: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }
        val center = c.center.value
        if (center == null || c.settings.current.trackingPaused) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        started = true
        c.tracking.setRunning(true)
        wakeLock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "walksim:tracking")
            .apply { setReferenceCounted(false); acquire() }

        sessionJob = c.scope.launch {
            c.recorder.startSession(center, detector = false, counter = false)
            withContext(Dispatchers.Main) { if (started) startSensors() }
        }
        gpsJob = c.scope.launch {
            c.tracking.gpsEnabled.drop(1).collect { on ->
                withContext(Dispatchers.Main) { if (started) c.alerts.updateTracking(stopIntent(), on) }
            }
        }
        centerJob = c.scope.launch {
            c.center.drop(1).collect { new ->
                if (new == null) withContext(Dispatchers.Main) { stopSelf() } else c.recorder.restartForCenter(new)
            }
        }
        return START_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun startSensors() {
        try {
            lm.requestLocationUpdates(
                LocationManager.GPS_PROVIDER, FilterConfig.GPS_INTERVAL_MS, FilterConfig.GPS_MIN_DISTANCE_M, listener, Looper.getMainLooper(),
            )
        } catch (e: Exception) {
            stopSelf()
            return
        }
        sensorsStarted = true
        c.tracking.refreshGps()
        registerStepSensors()
    }

    private fun registerStepSensors() {
        if (!hasStepPermission()) return
        if (!counterRegistered) {
            sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)?.let { counterRegistered = sm.registerListener(sensors, it, SensorManager.SENSOR_DELAY_NORMAL) }
        }
        if (!detectorRegistered) {
            sm.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)?.let { detectorRegistered = sm.registerListener(sensors, it, SensorManager.SENSOR_DELAY_NORMAL) }
        }
        c.recorder.setStepSources(detector = detectorRegistered, counter = counterRegistered)
    }

    override fun onDestroy() {
        runCatching { lm.removeUpdates(listener) }
        sm.unregisterListener(sensors)
        centerJob?.cancel()
        gpsJob?.cancel()
        val wasStarted = started
        started = false
        sensorsStarted = false
        counterRegistered = false
        detectorRegistered = false
        val session = sessionJob
        if (wasStarted) c.scope.launch {
            session?.join()
            c.recorder.endSession()
        }
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        c.tracking.setRunning(false)
        super.onDestroy()
    }

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) = c.recorder.onLocation(location)

        @Deprecated("Deprecated in API 29")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        override fun onProviderEnabled(provider: String) = c.tracking.setGpsEnabled(true)
        override fun onProviderDisabled(provider: String) = c.tracking.setGpsEnabled(false)
    }

    private val sensors = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            when (event.sensor.type) {
                Sensor.TYPE_STEP_COUNTER -> c.recorder.onStepCounter(event.values[0])
                Sensor.TYPE_STEP_DETECTOR -> c.recorder.onStepDetected()
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    private fun hasStepPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(this, android.Manifest.permission.ACTIVITY_RECOGNITION) == android.content.pm.PackageManager.PERMISSION_GRANTED

    private fun stopIntent(): PendingIntent = PendingIntent.getService(
        this, 1, Intent(this, TrackingService::class.java).setAction(ACTION_STOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        const val ACTION_STOP = "com.walksim.app.action.STOP_TRACKING"
        const val ACTION_REFRESH = "com.walksim.app.action.REFRESH_TRACKING"
    }
}
