package com.example.zippydriver.ui.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.zippydriver.data.api.DriverSocketManager
import com.example.zippydriver.data.model.*
import com.example.zippydriver.data.repository.DriverRepository
import com.example.zippydriver.data.repository.Result
import com.example.zippydriver.di.ServiceLocator
import com.example.zippydriver.service.FloatingOverlayService
import com.example.zippydriver.service.LocationService
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

data class ChatMessageItem(
    val content: String,
    val sender: String,
    val timestamp: String
)

data class DashboardUiState(
    val isOnDuty: Boolean = false,
    val isConnected: Boolean = false,
    val position: Position? = null,
    val locationError: String? = null,
    val isTracking: Boolean = false,
    val activeRide: Ride? = null,
    val pendingRequest: RideRequest? = null,
    val chatMessages: List<ChatMessageItem> = emptyList(),
    val rideOtp: String = "",
    val driver: Driver? = null,
    val error: String = "",
    val pickupLocation: Position? = null,
    val destinationLocation: Position? = null,
    val isChatOpen: Boolean = false
)

class DashboardViewModel(
    private val driverRepository: DriverRepository,
    private val socketManager: DriverSocketManager
) : ViewModel() {

    companion object {
        const val TAG = "DashboardViewModel"
        
        val factory: ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return DashboardViewModel(
                    ServiceLocator.driverRepository,
                    ServiceLocator.socketManager
                ) as T
            }
        }
    }

    private val _uiState = MutableStateFlow(DashboardUiState())
    val uiState: StateFlow<DashboardUiState> = _uiState.asStateFlow()

    private var locationUpdateJob: Job? = null
    private var rideRequestTimeoutJob: Job? = null
    private var positionRef: Position? = null

    init {
        loadDriverProfile()
        observeSocket()
        
        // Automatically manage location updates based on duty status
        viewModelScope.launch {
            _uiState.map { it.isOnDuty }.distinctUntilChanged().collect { isOnDuty ->
                if (isOnDuty) {
                    startLocationUpdates()
                } else {
                    stopLocationUpdates()
                }
            }
        }
    }

    private fun loadDriverProfile() {
        viewModelScope.launch {
            val driver = driverRepository.getDriverProfile()
            _uiState.update { it.copy(driver = driver, isOnDuty = driver?.onDuty ?: false) }
        }
    }

    private fun observeSocket() {
        viewModelScope.launch {
            socketManager.isConnected.collect { connected ->
                Log.d(TAG, ">>> COLLECT: isConnected = $connected")
                _uiState.update { it.copy(isConnected = connected) }
            }
        }

        viewModelScope.launch {
            socketManager.rideRequest.collect { request ->
                Log.d(TAG, ">>> COLLECT: rideRequest = $request")
                
                // Cancel any existing timeout job
                rideRequestTimeoutJob?.cancel()
                
                _uiState.update { it.copy(pendingRequest = request) }
                
                if (request != null) {
                    LocationService.showRideRequestNotification(
                        ServiceLocator.context,
                        request.origin.placeName,
                        request.fare.toString()
                    )
                    
                    // Start 25-second timeout
                    rideRequestTimeoutJob = viewModelScope.launch {
                        delay(25000)
                        if (_uiState.value.pendingRequest?.id == request.id) {
                            Log.d(TAG, "Ride request timeout reached")
                            _uiState.update { it.copy(pendingRequest = null) }
                            LocationService.cancelRideRequestNotification(ServiceLocator.context)
                            FloatingOverlayService.updateStatus("Ride request timed out")
                            delay(3000)
                            FloatingOverlayService.updateStatus("Zippy Captain - On Duty")
                        }
                    }
                }
            }
        }

        viewModelScope.launch {
            socketManager.rideDetails.collect { ride ->
                Log.d(TAG, ">>> COLLECT: rideDetails = $ride")
                
                if (ride != null) {
                    val pickupCoords = ride.origin.location.coordinates
                    val destCoords = ride.destination.location.coordinates
                    
                    val pickup = Position(latitude = pickupCoords[1], longitude = pickupCoords[0])
                    val destination = Position(latitude = destCoords[1], longitude = destCoords[0])
                    
                    _uiState.update { 
                        it.copy(
                            activeRide = ride, 
                            pendingRequest = null,
                            pickupLocation = pickup,
                            destinationLocation = destination
                        ) 
                    }
                    FloatingOverlayService.updateStatus("Active Ride: To ${ride.destination.placeName}")
                } else {
                    _uiState.update { 
                        it.copy(
                            activeRide = null, 
                            pickupLocation = null,
                            destinationLocation = null,
                            chatMessages = emptyList(),
                            isChatOpen = false
                        ) 
                    }
                }
            }
        }

        viewModelScope.launch {
            socketManager.rideCanceled.collect { data ->
                if (_uiState.value.activeRide?.id == data.rideId || _uiState.value.pendingRequest?.rideId == data.rideId) {
                    rideRequestTimeoutJob?.cancel()
                    _uiState.update { 
                        it.copy(
                            activeRide = null, 
                            pendingRequest = null,
                            pickupLocation = null,
                            destinationLocation = null,
                            chatMessages = emptyList(),
                            isChatOpen = false,
                            error = "Ride canceled: ${data.cancelReason ?: "No reason"}"
                        )
                    }
                    FloatingOverlayService.updateStatus("Zippy Captain - On Duty")
                    LocationService.cancelRideRequestNotification(ServiceLocator.context)
                }
            }
        }

        viewModelScope.launch {
            socketManager.liveChat.collect { message ->
                val sender = if (message.sender == ChatSender.DRIVER) "driver" else "rider"
                _uiState.update { 
                    it.copy(chatMessages = it.chatMessages + ChatMessageItem(message.content, sender, message.createdAt)) 
                }
            }
        }

        viewModelScope.launch {
            socketManager.ack.collect { data ->
                when (data.ackFor) {
                    "ride-finished" -> {
                        if (data.status == "OK") {
                            _uiState.update { 
                                it.copy(
                                    activeRide = null, 
                                    chatMessages = emptyList(),
                                    isChatOpen = false,
                                    pickupLocation = null,
                                    destinationLocation = null
                                ) 
                            }
                            FloatingOverlayService.updateStatus("Zippy Captain - On Duty")
                        }
                    }
                    "ride-started" -> {
                        if (data.status == "OK" && data.ride != null) {
                            _uiState.update { it.copy(activeRide = data.ride) }
                            FloatingOverlayService.updateStatus("Ride Started")
                        }
                    }
                }
            }
        }

        viewModelScope.launch {
            socketManager.error.collect { errorMsg ->
                val displayError = if (errorMsg.contains("you have no access to the resource", ignoreCase = true)) {
                    rideRequestTimeoutJob?.cancel()
                    _uiState.update { 
                        it.copy(
                            pendingRequest = null,
                            pickupLocation = null,
                            destinationLocation = null
                        ) 
                    }
                    LocationService.cancelRideRequestNotification(ServiceLocator.context)
                    "Ride is no longer available"
                } else {
                    errorMsg
                }
                _uiState.update { it.copy(error = displayError) }
            }
        }
    }

    fun connectSocket(token: String) {
        if (!socketManager.isConnected.value) {
            socketManager.connect(token)
        }
    }

    fun setPosition(position: Position) {
        positionRef = position
        _uiState.update { it.copy(position = position, locationError = null) }
    }

    fun setLocationError(error: String) {
        _uiState.update { it.copy(locationError = error) }
    }

    fun setTracking(tracking: Boolean) {
        _uiState.update { it.copy(isTracking = tracking) }
    }

    private fun startLocationUpdates() {
        if (locationUpdateJob?.isActive == true) return
        
        locationUpdateJob = viewModelScope.launch {
            while (true) {
                positionRef?.let { pos ->
                    if (_uiState.value.isConnected) {
                        socketManager.updateLocation(pos)
                    }
                }
                delay(5000)
            }
        }
    }

    private fun stopLocationUpdates() {
        locationUpdateJob?.cancel()
        locationUpdateJob = null
    }

    fun toggleDuty() {
        viewModelScope.launch {
            val currentState = _uiState.value.isOnDuty
            val newStatus = if (currentState) "stop" else "start"
            
            when (val result = driverRepository.toggleDuty(newStatus)) {
                is Result.Success -> {
                    _uiState.update { 
                        it.copy(
                            isOnDuty = !currentState,
                            driver = result.data,
                            error = ""
                        )
                    }
                }
                is Result.Error -> {
                    _uiState.update { it.copy(error = result.message) }
                }
            }
        }
    }

    fun acceptRide() {
        val request = _uiState.value.pendingRequest ?: return
        
        rideRequestTimeoutJob?.cancel()
        
        val pickupCoords = request.origin.location.coordinates
        val destCoords = request.destination.location.coordinates
        
        val pickup = Position(latitude = pickupCoords[1], longitude = pickupCoords[0])
        val destination = Position(latitude = destCoords[1], longitude = destCoords[0])
        
        _uiState.update { 
            it.copy(
                pendingRequest = null,
                pickupLocation = pickup,
                destinationLocation = destination
            )
        }
        
        LocationService.cancelRideRequestNotification(ServiceLocator.context)
        FloatingOverlayService.updateStatus("Accepting Ride...")
        socketManager.acceptRide(request.rideId)
    }

    fun denyRide() {
        val request = _uiState.value.pendingRequest ?: return
        
        rideRequestTimeoutJob?.cancel()
        
        _uiState.update { 
            it.copy(
                pendingRequest = null,
                pickupLocation = null,
                destinationLocation = null
            )
        }
        
        LocationService.cancelRideRequestNotification(ServiceLocator.context)
        FloatingOverlayService.updateStatus("Zippy Captain - On Duty")
        socketManager.denyRide(request.riderId)
    }

    fun startRide() {
        val ride = _uiState.value.activeRide ?: return
        val otp = _uiState.value.rideOtp
        if (otp.isNotBlank()) {
            socketManager.startRide(ride.id ?: "", otp)
            _uiState.update { it.copy(rideOtp = "") }
        }
    }

    fun finishRide() {
        _uiState.value.activeRide?.id?.let { rideId ->
            socketManager.finishRide(rideId)
        }
    }

    fun cancelActiveRide() {
        _uiState.value.activeRide?.id?.let { rideId ->
            socketManager.cancelRide(rideId, "Driver canceled")
            _uiState.update { 
                it.copy(
                    activeRide = null, 
                    rideOtp = "",
                    pickupLocation = null,
                    destinationLocation = null,
                    chatMessages = emptyList(),
                    isChatOpen = false
                ) 
            }
            FloatingOverlayService.updateStatus("Zippy Captain - On Duty")
        }
    }

    fun updateRideOtp(otp: String) {
        _uiState.update { it.copy(rideOtp = otp) }
    }

    fun sendChatMessage(content: String) {
        val rideId = _uiState.value.activeRide?.id ?: return
        if (content.isBlank()) return
        
        // Optimistically update UI
        val timestamp = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).format(Date())
        _uiState.update { 
            it.copy(chatMessages = it.chatMessages + ChatMessageItem(content, "driver", timestamp)) 
        }

        socketManager.sendChatMessage(rideId, content)
    }

    fun toggleChat(open: Boolean) {
        _uiState.update { it.copy(isChatOpen = open) }
    }

    fun clearError() {
        _uiState.update { it.copy(error = "") }
    }

    fun disconnect() {
    }

    override fun onCleared() {
        super.onCleared()
    }
}
