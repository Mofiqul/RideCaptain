package com.example.zippydriver

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.zippydriver.di.ServiceLocator
import com.example.zippydriver.service.FloatingOverlayService
import com.example.zippydriver.service.LocationService
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.example.zippydriver.ui.screens.auth.NameScreen
import com.example.zippydriver.ui.screens.auth.OtpScreen
import com.example.zippydriver.ui.screens.auth.PhoneScreen
import com.example.zippydriver.ui.screens.dashboard.DashboardScreen
import com.example.zippydriver.ui.screens.dashboard.ProfileScreen
import com.example.zippydriver.ui.screens.dashboard.RideHistoryScreen
import com.example.zippydriver.ui.screens.dashboard.EarningsScreen
import com.example.zippydriver.ui.theme.ZippyDriverTheme
import com.example.zippydriver.ui.viewmodel.AuthStep
import com.example.zippydriver.ui.viewmodel.AuthViewModel
import com.example.zippydriver.ui.viewmodel.DashboardViewModel

class MainActivity : ComponentActivity() {

    private val permissionRequest = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val fineLocationGranted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] ?: (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED)
        val coarseLocationGranted = permissions[Manifest.permission.ACCESS_COARSE_LOCATION] ?: (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED)
        
        if (fineLocationGranted || coarseLocationGranted) {
            // Check for background location if on Q+
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_BACKGROUND_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                    showBackgroundLocationDialog()
                }
            }
        } else {
            Toast.makeText(this, "Location permission is required for Zippy Captain to function.", Toast.LENGTH_LONG).show()
        }
    }

    private val overlayPermissionRequest = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (Settings.canDrawOverlays(this)) {
            pendingOverlayAction?.invoke()
        }
        pendingOverlayAction = null
    }

    private var pendingOverlayAction: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        ServiceLocator.initialize(this)
        requestPermissions()

        setContent {
            ZippyDriverTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    MainScreen(
                        onStartLocationService = { startLocationService() },
                        onStopLocationService = { stopLocationService() },
                        onStartOverlay = { startOverlay() },
                        onStopOverlay = { stopOverlay() },
                        checkPermissions = { requestPermissions() }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        DutyManager.setOnDuty(DutyManager.isOnDuty.value)

        if (hasLocationPermission()) {
            val fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)

            fusedLocationClient.lastLocation.addOnSuccessListener { lastLocation ->
                lastLocation?.let {
                    LocationService.updatePosition(convertToPosition(it))
                }
            }

            val oneTimeRequest = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 5000L)
                .setMaxUpdates(1)
                .setWaitForAccurateLocation(false)
                .build()

            val oneTimeCallback = object : com.google.android.gms.location.LocationCallback() {
                override fun onLocationResult(result: com.google.android.gms.location.LocationResult) {
                    result.lastLocation?.let { location ->
                        LocationService.updatePosition(convertToPosition(location))
                    }
                    fusedLocationClient.removeLocationUpdates(this)
                }
            }

            try {
                fusedLocationClient.requestLocationUpdates(oneTimeRequest, oneTimeCallback, Looper.getMainLooper())
                Log.e("MainActivity", "Location updated")
            } catch (e: SecurityException) {
                Log.e("MainActivity", "Location permission error: ${e.message}")
            }
        }
    }

    private fun convertToPosition(location: Location): com.example.zippydriver.data.model.Position {
        return com.example.zippydriver.data.model.Position(
            latitude = location.latitude,
            longitude = location.longitude,
            altitude = location.altitude,
            accuracy = location.accuracy.toDouble(),
            altitudeAccuracy = null,
            heading = location.bearing.toDouble(),
            speed = location.speed.toDouble()
        )
    }

    private fun hasLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
               ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestPermissions() {
        val permissions = mutableListOf<String>()
        
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            permissions.add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            permissions.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                permissions.add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        if (permissions.isNotEmpty()) {
            permissionRequest.launch(permissions.toTypedArray())
        } else {
            // Main permissions granted, check background
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_BACKGROUND_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                    showBackgroundLocationDialog()
                }
            }
        }
    }

    private fun showBackgroundLocationDialog() {
        android.app.AlertDialog.Builder(this)
            .setTitle("Background Location Access")
            .setMessage("Zippy Captain needs to access your location even when the app is in the background to track your position during rides and ensure you receive nearby requests. Please select 'Allow all the time' in the next screen.")
            .setPositiveButton("Settings") { _, _ ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    permissionRequest.launch(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION))
                }
            }
            .setNegativeButton("Deny", null)
            .show()
    }

    private fun startLocationService() {
        if (!hasLocationPermission()) {
            requestPermissions()
            return
        }

        val intent = Intent(this, LocationService::class.java).apply {
            action = LocationService.ACTION_START
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
    }

    private fun stopLocationService() {
        val intent = Intent(this, LocationService::class.java).apply {
            action = LocationService.ACTION_STOP
        }
        startService(intent)
    }

    private fun startOverlay() {
        if (Settings.canDrawOverlays(this)) {
            val intent = Intent(this, FloatingOverlayService::class.java).apply {
                action = FloatingOverlayService.ACTION_SHOW
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }
        } else {
            showOverlayPermissionDialog {
                openOverlaySettings()
            }
        }
    }

    private fun stopOverlay() {
        val intent = Intent(this, FloatingOverlayService::class.java).apply {
            action = FloatingOverlayService.ACTION_HIDE
        }
        startService(intent)
    }

    private fun showOverlayPermissionDialog(onGrant: () -> Unit) {
        android.app.AlertDialog.Builder(this)
            .setTitle("Overlay Permission Required")
            .setMessage("Zippy Captain needs overlay permission to keep the app active in the background. This ensures you receive ride requests even when the app is minimized.")
            .setPositiveButton("Grant Permission") { _, _ ->
                onGrant()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun openOverlaySettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        overlayPermissionRequest.launch(intent)
    }
}

@Composable
fun MainScreen(
    onStartLocationService: () -> Unit,
    onStopLocationService: () -> Unit,
    onStartOverlay: () -> Unit,
    onStopOverlay: () -> Unit,
    checkPermissions: () -> Unit
) {
    val authViewModel = remember { AuthViewModel(ServiceLocator.authRepository, ServiceLocator.driverRepository) }
    val authState by authViewModel.uiState.collectAsStateWithLifecycle()

    when (val step = authState.step) {
        is AuthStep.Phone -> {
            PhoneScreen(
                mobile = authState.mobile,
                onMobileChange = authViewModel::updateMobile,
                onRequestOtp = authViewModel::requestOtp,
                loading = authState.loading,
                error = authState.error
            )
        }
        is AuthStep.Otp -> {
            OtpScreen(
                otp = authState.otp,
                onOtpChange = authViewModel::updateOtp,
                onVerify = authViewModel::verifyOtp,
                onBack = authViewModel::goBack,
                loading = authState.loading,
                error = authState.error
            )
        }
        is AuthStep.Name -> {
            NameScreen(
                name = authState.name,
                onNameChange = authViewModel::updateName,
                onRegister = authViewModel::register,
                loading = authState.loading,
                error = authState.error
            )
        }
        is AuthStep.Dashboard -> {
            DashboardScreenWrapper(
                token = authState.token,
                onLogout = {
                    onStopLocationService()
                    onStopOverlay()
                    authViewModel.logout()
                },
                onStartLocationService = onStartLocationService,
                onStopLocationService = onStopLocationService,
                onStartOverlay = onStartOverlay,
                onStopOverlay = onStopOverlay,
                checkPermissions = checkPermissions
            )
        }
    }
}

enum class DashboardScreens {
    MAP, PROFILE, RIDE_HISTORY, EARNINGS
}

@Composable
fun DashboardScreenWrapper(
    token: String?,
    onLogout: () -> Unit,
    onStartLocationService: () -> Unit,
    onStopLocationService: () -> Unit,
    onStartOverlay: () -> Unit,
    onStopOverlay: () -> Unit,
    checkPermissions: () -> Unit
) {
    val dashboardViewModel = remember(token) { DashboardViewModel(ServiceLocator.driverRepository, ServiceLocator.socketManager) }
    val uiState by dashboardViewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    
    var currentScreen by remember { mutableStateOf(DashboardScreens.MAP) }

    LaunchedEffect(uiState.isOnDuty) {
        DutyManager.setOnDuty(uiState.isOnDuty)
        if (uiState.isOnDuty) {
            onStartLocationService()
            onStartOverlay()
        }
    }

    val position by LocationService.position.collectAsStateWithLifecycle()
    val isTracking by LocationService.isTracking.collectAsStateWithLifecycle()
    val locationError by LocationService.error.collectAsStateWithLifecycle()
    val shouldCenterMap by LocationService.shouldCenterMap.collectAsStateWithLifecycle()

    LaunchedEffect(token) {
        if (token.isNullOrEmpty()) {
            Log.w("SocketManager", ">>> DashboardScreenWrapper: token is null/empty, skipping socket connect")
            return@LaunchedEffect
        }
        Log.d("SocketManager", ">>> DashboardScreenWrapper: token changed, isConnected=${ServiceLocator.socketManager.isConnected.value}")
        if (!ServiceLocator.socketManager.isConnected.value) {
            Log.d("SocketManager", ">>> DashboardScreenWrapper: connecting socket...")
            dashboardViewModel.connectSocket(token)
        }
    }

    LaunchedEffect(position) {
        position?.let { dashboardViewModel.setPosition(it) }
    }

    LaunchedEffect(isTracking) {
        dashboardViewModel.setTracking(isTracking)
    }

    LaunchedEffect(locationError) {
        locationError?.let { dashboardViewModel.setLocationError(it) }
    }

    BackHandler(enabled = currentScreen != DashboardScreens.MAP) {
        currentScreen = DashboardScreens.MAP
    }

    when (currentScreen) {
        DashboardScreens.MAP -> {
            DashboardScreen(
                uiState = uiState,
                shouldCenterMap = shouldCenterMap,
                onMapCentered = { LocationService.clearCenterMapRequest() },
                onToggleDuty = {
                    if (!uiState.isOnDuty) {
                        onStartLocationService()
                        onStartOverlay()
                        DutyManager.setOnDuty(true)
                    } else {
                        onStopLocationService()
                        onStopOverlay()
                        DutyManager.setOnDuty(false)
                    }
                    dashboardViewModel.toggleDuty()
                },
                onAcceptRide = dashboardViewModel::acceptRide,
                onDenyRide = dashboardViewModel::denyRide,
                onStartRide = dashboardViewModel::startRide,
                onFinishRide = dashboardViewModel::finishRide,
                onCancelRide = dashboardViewModel::cancelActiveRide,
                onUpdateRideOtp = dashboardViewModel::updateRideOtp,
                onSendChatMessage = dashboardViewModel::sendChatMessage,
                onToggleChat = dashboardViewModel::toggleChat,
                onLogout = {
                    onStopLocationService()
                    onStopOverlay()
                    DutyManager.setOnDuty(false)
                    dashboardViewModel.disconnect()
                    onLogout()
                },
                onNavigateToProfile = { currentScreen = DashboardScreens.PROFILE },
                onNavigateToHistory = { 
                    dashboardViewModel.fetchRideHistory()
                    currentScreen = DashboardScreens.RIDE_HISTORY 
                },
                onNavigateToEarnings = { 
                    dashboardViewModel.fetchIncomeSummary()
                    currentScreen = DashboardScreens.EARNINGS 
                },
                onClearToast = dashboardViewModel::clearToast
            )
        }
        DashboardScreens.PROFILE -> {
            ProfileScreen(
                driver = uiState.driver,
                onBack = { currentScreen = DashboardScreens.MAP }
            )
        }
        DashboardScreens.RIDE_HISTORY -> {
            RideHistoryScreen(
                rides = uiState.rideHistory,
                isLoading = uiState.isLoadingHistory,
                onBack = { currentScreen = DashboardScreens.MAP }
            )
        }
        DashboardScreens.EARNINGS -> {
            EarningsScreen(
                summary = uiState.incomeSummary,
                isLoading = uiState.isLoadingEarnings,
                onBack = { currentScreen = DashboardScreens.MAP }
            )
        }
    }
}
