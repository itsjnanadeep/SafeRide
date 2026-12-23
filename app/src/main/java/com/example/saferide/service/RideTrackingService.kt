package com.example.saferide.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.saferide.MainActivity
import com.example.saferide.R
import com.example.saferide.SafeRideApplication
import com.example.saferide.data.model.GpsTrackingStatus
import com.example.saferide.data.model.RawLocationSample
import com.example.saferide.data.repository.RideTrackingManager
import com.example.saferide.utils.LocationPermissionHelper
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationAvailability
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Foreground service that collects GPS location updates only while a SafeRide ride is active.
 */
class RideTrackingService : Service() {

    private lateinit var rideTrackingManager: RideTrackingManager
    private lateinit var activeRideAlertController: ActiveRideAlertController
    private lateinit var roadConditionMonitor: RoadConditionMonitor
    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var isLocationRegistered = false
    private var rideStartElapsedMs = 0L
    private var timerJob: Job? = null

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val location = result.lastLocation ?: return
            val sample = RawLocationSample(
                latitude = location.latitude,
                longitude = location.longitude,
                accuracyMeters = if (location.hasAccuracy()) location.accuracy else null,
                speedMetersPerSecond = if (location.hasSpeed()) location.speed else null,
                timestampMillis = location.time,
                elapsedRealtimeNanos = location.elapsedRealtimeNanos
            )
            rideTrackingManager.onLocationSample(
                sample = sample,
                nowElapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos(),
                nowEpochMillis = System.currentTimeMillis()
            )
            updateNotification()
        }

        override fun onLocationAvailability(availability: LocationAvailability) {
            rideTrackingManager.onGpsAvailabilityChanged(availability.isLocationAvailable)
            updateNotification()
        }
    }

    override fun onCreate() {
        super.onCreate()
        val container = (application as SafeRideApplication).container
        rideTrackingManager = container.rideTrackingManager
        activeRideAlertController = container.activeRideAlertController
        roadConditionMonitor = container.roadConditionMonitor
        activeRideAlertController.preloadDataset()
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_RIDE -> {
                stopTrackingAndService("Ride ended. Location tracking stopped.")
                return START_NOT_STICKY
            }
            ACTION_START_RIDE -> {
                if (!LocationPermissionHelper.hasAnyLocationPermission(this)) {
                    rideTrackingManager.endRideSession("Location permission is required to track a ride.")
                    stopSelf()
                    return START_NOT_STICKY
                }
                if (!LocationPermissionHelper.isLocationEnabled(this)) {
                    rideTrackingManager.endRideSession("Device GPS is turned off.")
                    stopSelf()
                    return START_NOT_STICKY
                }

                startForegroundAndLocationUpdates()
                return START_NOT_STICKY
            }
            else -> {
                stopSelf()
                return START_NOT_STICKY
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopLocationUpdates()
        timerJob?.cancel()
        serviceScope.cancel()
        roadConditionMonitor.onRideStopped()
        activeRideAlertController.onRideStopped()
        if (rideTrackingManager.uiState.value.isRideActive) {
            rideTrackingManager.endRideSession("Ride tracking stopped.")
        }
        super.onDestroy()
    }

    private fun startForegroundAndLocationUpdates() {
        // Ensure RideTrackingManager, voice alerts, and road-condition monitoring are active (no-op if already initialized).
        if (!rideTrackingManager.uiState.value.isRideActive) {
            rideTrackingManager.beginRideSession()
        }
        activeRideAlertController.onRideStarted()
        roadConditionMonitor.onRideStarted()

        try {
            val notification = buildNotification()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: SecurityException) {
            rideTrackingManager.endRideSession("Unable to start location service: permission missing.")
            stopSelf()
            return
        } catch (e: Exception) {
            rideTrackingManager.endRideSession(
                e.localizedMessage ?: "Unable to start foreground ride tracking."
            )
            stopSelf()
            return
        }

        if (!isLocationRegistered) {
            rideStartElapsedMs = SystemClock.elapsedRealtime()
            registerLocationUpdates()
            startDurationTicker()
        }
    }

    @SuppressLint("MissingPermission")
    private fun registerLocationUpdates() {
        if (!LocationPermissionHelper.hasAnyLocationPermission(this)) {
            stopTrackingAndService("Location permission missing.")
            return
        }

        val locationRequest = LocationRequest.Builder(
            Priority.PRIORITY_HIGH_ACCURACY,
            UPDATE_INTERVAL_MS
        )
            .setMinUpdateIntervalMillis(MIN_UPDATE_INTERVAL_MS)
            .setMaxUpdateDelayMillis(MAX_UPDATE_DELAY_MS)
            .build()

        isLocationRegistered = true
        fusedLocationClient
            .requestLocationUpdates(locationRequest, locationCallback, Looper.getMainLooper())
            .addOnFailureListener { exception ->
                isLocationRegistered = false
                rideTrackingManager.onLocationError(
                    exception.localizedMessage ?: "Failed to request GPS updates."
                )
                updateNotification()
            }
    }

    private fun startDurationTicker() {
        timerJob?.cancel()
        timerJob = serviceScope.launch {
            while (isActive && rideTrackingManager.uiState.value.isRideActive) {
                val elapsedSeconds = (SystemClock.elapsedRealtime() - rideStartElapsedMs) / 1_000L
                rideTrackingManager.updateElapsedSeconds(elapsedSeconds)
                if (elapsedSeconds >= SEARCH_TIMEOUT_SECONDS &&
                    rideTrackingManager.uiState.value.latestFix == null
                ) {
                    rideTrackingManager.onGpsSearchTimedOut()
                }
                updateNotification()
                delay(1_000L)
            }
        }
    }

    private fun stopLocationUpdates() {
        if (isLocationRegistered) {
            fusedLocationClient.removeLocationUpdates(locationCallback)
            isLocationRegistered = false
        }
    }

    private fun stopTrackingAndService(statusMessage: String) {
        stopLocationUpdates()
        timerJob?.cancel()
        roadConditionMonitor.onRideStopped()
        activeRideAlertController.onRideStopped()
        rideTrackingManager.endRideSession(statusMessage)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Active Ride Tracking",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Displays live GPS tracking status while a SafeRide trip is active."
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    private fun updateNotification() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val state = rideTrackingManager.uiState.value
        val formattedTime = formatElapsed(state.elapsedSeconds)
        val statusText = when (state.gpsStatus) {
            GpsTrackingStatus.ACTIVE -> {
                val acc = state.latestFix?.accuracyMeters?.let { "±${it.toInt()} m" } ?: ""
                "GPS Active $acc • $formattedTime".trim()
            }
            GpsTrackingStatus.SEARCHING -> "Searching for GPS • $formattedTime"
            GpsTrackingStatus.UNAVAILABLE -> "GPS Unavailable • $formattedTime"
            else -> "Ride active • $formattedTime"
        }

        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val endRideIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, RideTrackingService::class.java).apply {
                action = ACTION_STOP_RIDE
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("SafeRide • Ride Active")
            .setContentText(statusText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setContentIntent(openAppIntent)
            .addAction(0, "End Ride", endRideIntent)
            .build()
    }

    private fun formatElapsed(totalSeconds: Long): String {
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    companion object {
        const val ACTION_START_RIDE = "com.example.saferide.action.START_RIDE"
        const val ACTION_STOP_RIDE = "com.example.saferide.action.STOP_RIDE"
        private const val CHANNEL_ID = "saferide_active_ride"
        private const val NOTIFICATION_ID = 1001
        private const val UPDATE_INTERVAL_MS = 4_000L
        private const val MIN_UPDATE_INTERVAL_MS = 3_000L
        private const val MAX_UPDATE_DELAY_MS = 5_000L
        private const val SEARCH_TIMEOUT_SECONDS = 15L

        fun start(context: Context) {
            val intent = Intent(context, RideTrackingService::class.java).apply {
                action = ACTION_START_RIDE
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, RideTrackingService::class.java))
        }
    }
}
