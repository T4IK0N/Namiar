package app.namiar.tracking

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.os.PowerManager
import android.location.LocationManager
import android.content.IntentFilter
import android.content.BroadcastReceiver
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import app.namiar.MainActivity
import app.namiar.NamiarApp
import app.namiar.protocol.Activity
import app.namiar.protocol.LocationPoint
import app.namiar.shared.TrackMode
import app.namiar.shared.TrackingPolicy
import com.google.android.gms.location.*
import kotlinx.coroutines.*

/* foreground service with the type "location"
 * traffic: FusedLocationProvider with speed-dependent parameters (TrackingPolicy)
 * idle: IDLE_AFTER_MS stop: GPS off, waiting to exit the geofence (0 wear)
 * shipping only at a new point (no timers, no additional wake-ups).
 */
class TrackingService : Service() {
    private val app get() = application as NamiarApp
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var fused: FusedLocationProviderClient
    private lateinit var geofencing: GeofencingClient

    private var mode = TrackMode.WALKING
    private var idle = false
    private var anchor: Location? = null
    private var stillSince = 0L
    private var lastFlush = 0L
    private var started = false

    // phone shutting down or location switched on/off
    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SHUTDOWN) {
                report(false)
                return
            }
            if (locationEnabled() && started) { // the system may have dropped the geofence meanwhile
                idle = false
                anchor = null
                removeGeofence()
                startUpdates()
            }
            report(locationEnabled())
        }
    }

    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.locations.forEach(::onLocation)
        }
    }

    override fun onCreate() {
        super.onCreate()
        fused = LocationServices.getFusedLocationProviderClient(this)
        geofencing = LocationServices.getGeofencingClient(this)
        ContextCompat.registerReceiver(
            this, systemReceiver,
            IntentFilter(Intent.ACTION_SHUTDOWN).apply { addAction(LocationManager.MODE_CHANGED_ACTION) },
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Udostępnianie lokalizacji", NotificationManager.IMPORTANCE_LOW)
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopTracking()
            return START_NOT_STICKY
        }
        ServiceCompat.startForeground(
            this, NOTIF_ID, notification("Udostępniam lokalizację"),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        )
        scheduleHeartbeat()
        if (intent?.action == ACTION_PING && started) { // heartbeat only, tracking stays as it is
            report(locationEnabled())
            return START_STICKY
        }
        started = true
        report(locationEnabled())
        if (intent?.action == ACTION_RESUME) { // wyjście z geofence'a
            anchor = null
            mode = TrackMode.WALKING
        }
        idle = false
        removeGeofence()
        startUpdates()
        requestFirstFix() // pierwszy punkt od razu, bez czekania na interwał
        return START_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun startUpdates() {
        val p = TrackingPolicy.paramsFor(mode, canIdle())
        val req = LocationRequest.Builder(
            if (p.highAccuracy) Priority.PRIORITY_HIGH_ACCURACY else Priority.PRIORITY_BALANCED_POWER_ACCURACY,
            p.intervalMs
        )
            .setMinUpdateIntervalMillis(p.intervalMs / 2)
            .setMinUpdateDistanceMeters(p.minDistanceM)
            .setWaitForAccurateLocation(false)
            .build()
        fused.removeLocationUpdates(callback) // bez podwójnej rejestracji
        fused.requestLocationUpdates(req, callback, Looper.getMainLooper())
    }

    @SuppressLint("MissingPermission")
    private fun requestFirstFix() {
        val req = CurrentLocationRequest.Builder()
            .setPriority(Priority.PRIORITY_HIGH_ACCURACY)
            .setMaxUpdateAgeMillis(10_000)
            .setDurationMillis(15_000)
            .build()
        fused.getCurrentLocation(req, null).addOnSuccessListener { loc -> loc?.let(::onLocation) }
    }

    private fun canIdle() =
        Build.VERSION.SDK_INT < 29 ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_BACKGROUND_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    private fun restartUpdates() {
        fused.removeLocationUpdates(callback)
        startUpdates()
    }

    private fun onLocation(loc: Location) {
        if (idle) return
        if (loc.hasAccuracy() && loc.accuracy > TrackingPolicy.MAX_ACCURACY_M) return

        val speed = TrackingPolicy.cleanSpeed(if (loc.hasSpeed()) loc.speed else 0f)
        val newMode = TrackingPolicy.next(mode, speed)
        if (newMode != mode) {
            mode = newMode
            restartUpdates()
        }

        val point = LocationPoint(
            ts = loc.time,
            lat = loc.latitude,
            lon = loc.longitude,
            speed = speed,
            bearing = if (loc.hasBearing()) loc.bearing else 0f,
            accuracy = if (loc.hasAccuracy()) loc.accuracy else 0f,
            battery = batteryPercent(),
            activity = when (mode) {
                TrackMode.DRIVING -> Activity.DRIVING
                TrackMode.WALKING -> Activity.WALKING
                TrackMode.STILL -> Activity.STILL
            },
        )

        val now = SystemClock.elapsedRealtime()
        val a = anchor
        val goIdle: Boolean
        if (a == null || speed >= 1f || loc.distanceTo(a) > TrackingPolicy.ANCHOR_RADIUS_M) {
            anchor = loc
            stillSince = now
            goIdle = false
        } else {
            goIdle = canIdle() && now - stillSince >= TrackingPolicy.IDLE_AFTER_MS
        }

        scope.launch {
            app.buffer.add(point)
            val due = now - lastFlush >= TrackingPolicy.FLUSH_INTERVAL_MS
            if (goIdle || app.uploader.liveRequested || due) {
                lastFlush = now
                app.uploader.flush()
            }
        }
        if (goIdle) enterIdle(loc)
    }

    @SuppressLint("MissingPermission")
    private fun enterIdle(at: Location) {
        idle = true
        fused.removeLocationUpdates(callback)
        val fence = Geofence.Builder()
            .setRequestId("idle")
            .setCircularRegion(at.latitude, at.longitude, TrackingPolicy.GEOFENCE_RADIUS_M)
            .setExpirationDuration(Geofence.NEVER_EXPIRE)
            .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_EXIT)
            .build()
        val request = GeofencingRequest.Builder().setInitialTrigger(0).addGeofence(fence).build()
        geofencing.addGeofences(request, geofencePendingIntent())
        notify("Postój: GPS uśpiony")
    }

    private fun locationEnabled() =
        LocationManagerCompat.isLocationEnabled(getSystemService(LocationManager::class.java))

    // short wake lock, so the phone does not fall asleep in the middle of the request
    private fun report(sharing: Boolean) {
        val lock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "namiar:status")
        lock.acquire(15_000)
        scope.launch {
            try {
                app.uploader.flush()
                withTimeoutOrNull(10_000) { runCatching { app.client.status(sharing) } }
            } finally {
                if (lock.isHeld) lock.release()
            }
        }
    }

    private fun heartbeatIntent(): PendingIntent = PendingIntent.getForegroundService(
        this, 2, Intent(this, TrackingService::class.java).setAction(ACTION_PING), PendingIntent.FLAG_IMMUTABLE
    )

    private fun scheduleHeartbeat() {
        getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(
            AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + HEARTBEAT_MS, heartbeatIntent()
        )
    }

    private fun stopTracking() {
        started = false
        getSystemService(AlarmManager::class.java).cancel(heartbeatIntent())
        fused.removeLocationUpdates(callback)
        removeGeofence()
        app.store.put("sharing", "0")
        scope.launch {
            app.uploader.flush()
            withTimeoutOrNull(10_000) { runCatching { app.client.status(false) } }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun geofencePendingIntent(): PendingIntent = PendingIntent.getBroadcast(
        this, 0, Intent(this, GeofenceReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
    )

    private fun removeGeofence() { geofencing.removeGeofences(geofencePendingIntent()) }

    private fun batteryPercent(): Int =
        getSystemService(BatteryManager::class.java)
            .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)

    private fun notification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, TrackingService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("Namiar")
            .setContentText(text)
            .setContentIntent(open)
            .addAction(0, "Zatrzymaj", stop)
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    private fun notify(text: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, notification(text))
    }

    override fun onDestroy() {
        unregisterReceiver(systemReceiver)
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_STOP = "app.namiar.STOP"
        const val ACTION_RESUME = "app.namiar.RESUME"
        const val ACTION_PING = "app.namiar.PING"
        private const val HEARTBEAT_MS = 10 * 60_000L
        private const val CHANNEL = "tracking"
        private const val NOTIF_ID = 1
    }
}
