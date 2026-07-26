package com.example.zippydriver.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import com.example.zippydriver.MainActivity
import com.example.zippydriver.data.model.Position
import com.google.android.gms.location.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class LocationService : Service() {

    companion object {
        private const val TAG = "LocationService"
        const val CHANNEL_ID = "location_channel"
        const val NOTIFICATION_ID = 1
        const val ACTION_START = "ACTION_START"
        const val ACTION_STOP = "ACTION_STOP"
        
        const val RIDE_REQUEST_CHANNEL_ID = "ride_request_channel_v8"
        const val RIDE_REQUEST_NOTIFICATION_ID = 2

        private val _position = MutableStateFlow<Position?>(null)
        val position: StateFlow<Position?> = _position.asStateFlow()

        private val _isTracking = MutableStateFlow(false)
        val isTracking: StateFlow<Boolean> = _isTracking.asStateFlow()

        private val _error = MutableStateFlow<String?>(null)
        val error: StateFlow<String?> = _error.asStateFlow()

        private val _shouldCenterMap = MutableStateFlow(false)
        val shouldCenterMap: StateFlow<Boolean> = _shouldCenterMap.asStateFlow()

        fun updatePosition(position: Position?) {
            _position.value = position
            if (position != null) {
                _shouldCenterMap.value = true
            }
        }

        fun clearCenterMapRequest() {
            _shouldCenterMap.value = false
        }

        private var ringtone: Ringtone? = null
        private var activeVibrator: Vibrator? = null

        private fun getVibrator(context: Context): Vibrator {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vibratorManager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vibratorManager.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
        }

        fun showRideRequestNotification(context: Context, pickupLocation: String, fare: String?) {
            Log.d(TAG, "showRideRequestNotification called")
            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            
            // ALWAYS stop existing before starting new one to avoid overlapping vibrations/sounds
            stopRingtone()
            stopVibration(context)

            val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE) 
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

            // 1. Start Ringtone manually
            try {
                ringtone = RingtoneManager.getRingtone(context.applicationContext, soundUri)?.apply {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        isLooping = true
                    }
                    play()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to play ringtone", e)
            }

            // 2. Start Vibration manually (Looping)
            try {
                val vibrator = getVibrator(context.applicationContext)
                activeVibrator = vibrator
                val pattern = longArrayOf(0, 1000, 500, 1000)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(VibrationEffect.createWaveform(pattern, 0))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(pattern, 0)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start vibration", e)
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    RIDE_REQUEST_CHANNEL_ID,
                    "Ride Requests",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "New ride requests"
                    enableVibration(false)
                    setSound(null, null)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
                notificationManager.createNotificationChannel(channel)
            }

            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra("action", "open_ride_request")
            }
            val pendingIntent = PendingIntent.getActivity(
                context, 0, intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )

            val notification = NotificationCompat.Builder(context, RIDE_REQUEST_CHANNEL_ID)
                .setContentTitle("New Ride Request!")
                .setContentText("Pickup: $pickupLocation${fare?.let { " | Fare: ₹$it" } ?: ""}")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setFullScreenIntent(pendingIntent, true)
                .setAutoCancel(true)
                .setOngoing(true)
                .setSilent(true)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .build()

            notificationManager.notify(RIDE_REQUEST_NOTIFICATION_ID, notification)
        }

        private fun stopRingtone() {
            try {
                ringtone?.let {
                    if (it.isPlaying) it.stop()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error stopping ringtone", e)
            } finally {
                ringtone = null
            }
        }

        private fun stopVibration(context: Context) {
            try {
                // Try to stop via the stored instance first
                activeVibrator?.cancel()
                // Also explicitly cancel via a fresh instance just to be double-sure
                getVibrator(context).cancel()
            } catch (e: Exception) {
                Log.e(TAG, "Error stopping vibration", e)
            } finally {
                activeVibrator = null
            }
        }

        fun cancelRideRequestNotification(context: Context) {
            Log.d(TAG, "cancelRideRequestNotification called")
            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.cancel(RIDE_REQUEST_NOTIFICATION_ID)
            
            stopRingtone()
            stopVibration(context)
        }
    }

    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private lateinit var locationCallback: LocationCallback

    override fun onCreate() {
        super.onCreate()
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)
        createNotificationChannel()
        setupLocationCallback()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startLocationTracking()
            ACTION_STOP -> stopLocationTracking()
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Location Service",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Tracking driver location"
            }
            val notificationManager = getSystemService(NotificationManager::class.java)
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun createNotification(): Notification {
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Zippy Captain")
            .setContentText("Location tracking is active")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }

    @SuppressLint("MissingPermission")
    private fun setupLocationCallback() {
        locationCallback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.lastLocation?.let { location ->
                    _position.value = Position(
                        latitude = location.latitude,
                        longitude = location.longitude,
                        altitude = location.altitude,
                        accuracy = location.accuracy.toDouble(),
                        altitudeAccuracy = null,
                        heading = location.bearing.toDouble(),
                        speed = location.speed.toDouble()
                    )
                    _error.value = null
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startLocationTracking() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) 
            != PackageManager.PERMISSION_GRANTED) {
            _error.value = "Location permission not granted"
            return
        }

        _isTracking.value = true
        startForeground(NOTIFICATION_ID, createNotification())

        val locationRequest = LocationRequest.Builder(
            Priority.PRIORITY_HIGH_ACCURACY,
            5000L
        ).apply {
            setMinUpdateIntervalMillis(3000L)
            setWaitForAccurateLocation(false)
        }.build()

        fusedLocationClient.requestLocationUpdates(
            locationRequest,
            locationCallback,
            Looper.getMainLooper()
        )

        fusedLocationClient.lastLocation.addOnSuccessListener { location ->
            location?.let {
                _position.value = Position(
                    latitude = it.latitude,
                    longitude = it.longitude,
                    altitude = it.altitude,
                    accuracy = it.accuracy.toDouble(),
                    altitudeAccuracy = null,
                    heading = it.bearing.toDouble(),
                    speed = it.speed.toDouble()
                )
            }
        }
    }

    private fun stopLocationTracking() {
        _isTracking.value = false
        if (::locationCallback.isInitialized) {
            fusedLocationClient.removeLocationUpdates(locationCallback)
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (_isTracking.value && ::locationCallback.isInitialized) {
            fusedLocationClient.removeLocationUpdates(locationCallback)
        }
    }
}
