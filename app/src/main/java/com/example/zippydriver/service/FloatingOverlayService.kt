package com.example.zippydriver.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.util.Log
import android.view.WindowManager
import com.example.zippydriver.MainActivity
import com.example.zippydriver.data.api.DriverSocketManager
import com.example.zippydriver.di.ServiceLocator
import com.example.zippydriver.ui.components.FloatingOverlayView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class FloatingOverlayService : Service() {

    companion object {
        private const val TAG = "OverlayService"
        const val ACTION_SHOW = "ACTION_SHOW"
        const val ACTION_HIDE = "ACTION_HIDE"
        const val ACTION_UPDATE_STATUS = "ACTION_UPDATE_STATUS"
        const val CHANNEL_ID = "overlay_channel"

        private var overlayView: FloatingOverlayView? = null

        fun updateConnectionStatus(connected: Boolean) {
            overlayView?.setConnectionStatus(connected)
        }

        fun updateStatus(status: String) {
            overlayView?.updateStatus(status)
        }
    }

    private val serviceScope = CoroutineScope(Dispatchers.Main + Job())
    private lateinit var windowManager: WindowManager
    private val socketManager: DriverSocketManager by lazy { ServiceLocator.socketManager }
    private val authRepository by lazy { ServiceLocator.authRepository }
    private val driverRepository by lazy { ServiceLocator.driverRepository }

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        createNotificationChannel()
        startForeground(2, createNotification("Zippy Captain - Background Active"))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_SHOW -> {
                showOverlay()
                ensureSocketConnected()
            }
            ACTION_HIDE -> hideOverlay()
            ACTION_UPDATE_STATUS -> {
                val status = intent.getStringExtra("status") ?: "Zippy Captain - On Duty"
                overlayView?.updateStatus(status)
            }
        }
        observeSocketEvents()
        return START_STICKY
    }

    private fun ensureSocketConnected() {
        serviceScope.launch {
            if (!socketManager.isConnected.value) {
                val token = authRepository.getToken()
                if (token != null) {
                    Log.d(TAG, "Ensuring socket connection in background...")
                    socketManager.connect(token)
                }
            }
        }
    }

    private fun observeSocketEvents() {
        // Observe connection status
        serviceScope.launch {
            socketManager.isConnected.collect { connected ->
                overlayView?.setConnectionStatus(connected)
            }
        }

        // Observe ride requests
        serviceScope.launch {
            socketManager.rideRequest.collect { request ->
                request?.let {
                    Log.d(TAG, "Background Ride Request received: ${it.rideId}")
                    overlayView?.updateStatus("New Ride Request: ₹${it.fare}")
                    
                    // Save pending request to DataStore for recovery after app restart
                    serviceScope.launch {
                        driverRepository.savePendingRequest(it)
                    }
                    
                    // Show notification for lockscreen/background visibility
                    LocationService.showRideRequestNotification(
                        this@FloatingOverlayService,
                        it.origin.placeName,
                        it.fare.toString()
                    )
                }
            }
        }

        // Observe ride cancellations
        serviceScope.launch {
            socketManager.rideCanceled.collect {
                overlayView?.updateStatus("Ride Canceled")
                LocationService.cancelRideRequestNotification(this@FloatingOverlayService)
                // Reset status after a delay
                kotlinx.coroutines.delay(5000)
                overlayView?.updateStatus("Zippy Captain - On Duty")
            }
        }

        // Observe errors for specific messages like expired ride
        serviceScope.launch {
            socketManager.error.collect { errorMsg ->
                if (errorMsg.contains("you have no access to the resource", ignoreCase = true)) {
                    overlayView?.updateStatus("Ride is no longer available")
                    kotlinx.coroutines.delay(5000)
                    overlayView?.updateStatus("Zippy Captain - On Duty")
                }
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Overlay Service",
                NotificationManager.IMPORTANCE_LOW
            )
            val notificationManager = getSystemService(NotificationManager::class.java)
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun createNotification(text: String): Notification {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("Zippy Captain")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setContentTitle("Zippy Captain")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .getNotification()
        }
    }

    private fun showOverlay() {
        if (overlayView != null) return

        val view = FloatingOverlayView(this)
        view.onTap = {
            val intent = Intent(this, MainActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                )
            }
            startActivity(intent)
        }
        
        overlayView = view
        view.show(windowManager)
        
        // Set initial status
        view.setConnectionStatus(socketManager.isConnected.value)
    }

    private fun hideOverlay() {
        overlayView?.let { view ->
            view.hide(windowManager)
            overlayView = null
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        hideOverlay()
        serviceScope.cancel()
    }

    override fun onBind(intent: Intent?): IBinder? = null
    
    override fun onTaskRemoved(rootIntent: Intent?) {
        // This is called when the app is swiped away from recents.
        // We do nothing here to allow the foreground service to persist.
        Log.d(TAG, "Task removed, service persisting...")
        super.onTaskRemoved(rootIntent)
    }
}
