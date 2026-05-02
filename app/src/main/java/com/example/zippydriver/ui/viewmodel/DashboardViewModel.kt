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
    val toastMessage: String? = null,
    val pickupLocation: Position? = null,
    val destinationLocation: Position? = null,
    val isChatOpen: Boolean = false,
    val rideHistory: List<Ride> = emptyList(),
    val isLoadingHistory: Boolean = false,
    val incomeSummary: IncomeSummary? = null,
    val isLoadingEarnings: Boolean = false,
    val isActionInProgress: Boolean = false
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
        recoverActiveRide()
        restorePendingRequest()
        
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
                
                // When socket connects, explicitly check for pending request
                // This handles the case where socket wasn't connected when observeSocket() first collected
                if (connected) {
                    val request = socketManager.rideRequest.value
                    if (request != null && _uiState.value.pendingRequest == null) {
                        Log.d(TAG, "Socket connected, found pending request that was missed")
                        _uiState.update { it.copy(pendingRequest = request) }
                    }
                }
            }
        }

        viewModelScope.launch {
            socketManager.rideRequest.collect { request ->
                Log.d(TAG, ">>> COLLECT: rideRequest = $request")
                
                // Cancel any existing timeout job
                rideRequestTimeoutJob?.cancel()
                
                _uiState.update { it.copy(pendingRequest = request) }
                
                if (request != null) {
                    // Save to DataStore for persistence
                    driverRepository.savePendingRequest(request)
                    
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
                            driverRepository.clearPendingRequest()
                            socketManager.clearPendingRequest()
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
                updateRideState(ride)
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
                    // Clear persisted pending request
                    viewModelScope.launch {
                        driverRepository.clearPendingRequest()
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
                if (errorMsg.contains("you have no access to the resource", ignoreCase = true)) {
                    rideRequestTimeoutJob?.cancel()
                    _uiState.update {
                        it.copy(
                            pendingRequest = null,
                            pickupLocation = null,
                            destinationLocation = null
                        )
                    }
                    viewModelScope.launch {
                        driverRepository.clearPendingRequest()
                    }
                    LocationService.cancelRideRequestNotification(ServiceLocator.context)
                    _uiState.update { it.copy(toastMessage = "Ride is no longer available") }
                } else {
                    _uiState.update { it.copy(toastMessage = errorMsg) }
                }
            }
        }

        viewModelScope.launch {
            socketManager.connectionMessage.collect { message ->
                if (message != null) {
                    _uiState.update { it.copy(toastMessage = message) }
                    socketManager.clearConnectionMessage()
                }
            }
        }
    }

    private fun updateRideState(ride: Ride?) {
        if (ride == null) {
            _uiState.update {
                it.copy(
                    activeRide = null,
                    pendingRequest = null,
                    pickupLocation = null,
                    destinationLocation = null,
                    chatMessages = emptyList(),
                    isChatOpen = false
                )
            }
            return
        }

        val currentDriverId = _uiState.value.driver?.id

        when (ride.status) {
            RideStatus.PENDING, RideStatus.ACCEPTED, RideStatus.ARRIVED, RideStatus.ONPROGRESS -> {
                // A trip assigned to this driver.
                if (ride.driverId == currentDriverId) {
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
                    // Clear persisted pending request since ride was accepted
                    viewModelScope.launch {
                        driverRepository.clearPendingRequest()
                    }
                    val statusText = if (ride.status == RideStatus.ONPROGRESS) "Ongoing Trip" else "To ${ride.destination.placeName}"
                    FloatingOverlayService.updateStatus("Active Ride: $statusText")
                } else {
                    // Not assigned to this driver, clear active ride state
                    _uiState.update { 
                        it.copy(
                            activeRide = null, 
                            pickupLocation = null, 
                            destinationLocation = null 
                        ) 
                    }
                }
            }
            RideStatus.REQUESTED -> {
                // A broadcast request available for everyone. Map to pendingRequest state.
                val request = RideRequest(
                    id = ride.id ?: "",
                    rideId = ride.id ?: "",
                    timestamp = ride.createdAt,
                    fare = ride.fare?.toDouble(),
                    driverId = ride.driverId,
                    riderId = ride.riderId,
                    origin = ride.origin,
                    destination = ride.destination
                )
                _uiState.update { 
                    it.copy(
                        pendingRequest = request,
                        activeRide = null,
                        pickupLocation = null,
                        destinationLocation = null
                    ) 
                }
            }
            else -> {
                // Canceled or Finished
                updateRideState(null)
            }
        }
    }

    private fun recoverActiveRide() {
        viewModelScope.launch {
            // Ensure socket is connected first so we get the most up-to-date state
            val token = ServiceLocator.authRepository.getToken()
            if (token != null && !socketManager.isConnected.value) {
                Log.d(TAG, "Connecting socket before recovery...")
                socketManager.connect(token)
                // Wait for connection and potential ride request from socket
                delay(500)
            }
            
            // If pending request already exists from socket, don't overwrite with recovery logic
            if (_uiState.value.pendingRequest != null) {
                Log.d(TAG, "Pending request already exists from socket, skipping recovery")
                return@launch
            }
            
            val driver = _uiState.value.driver ?: driverRepository.getDriverProfile()
            if (driver != null) {
                _uiState.update { it.copy(driver = driver) }
            }
            val currentDriverId = driver?.id

            when (val result = driverRepository.getRideRecovery()) {
                is Result.Success -> {
                    val rides = result.data
                    
                    // Check if this ride was locally canceled - don't restore it
                    val locallyCanceledRideId = driverRepository.getCanceledRideId()
                    
                    // Priority 1: Ride already assigned to this driver that is pending or in progress
                    val activeForMe = rides.firstOrNull {
                        it.driverId == currentDriverId &&
                        (it.status == RideStatus.ONPROGRESS || it.status == RideStatus.PENDING || it.status == RideStatus.ACCEPTED || it.status == RideStatus.ARRIVED) &&
                        it.id != locallyCanceledRideId  // Skip if this ride was locally canceled
                    }
                    
                    if (activeForMe != null) {
                        Log.d(TAG, "Recovered personal active trip: ${activeForMe.id}")
                        // Clear the locally canceled ride ID since we're restoring a different ride
                        if (locallyCanceledRideId != null) {
                            driverRepository.clearCanceledRideId()
                        }
                        updateRideState(activeForMe)
                    } else {
                        // Clear the locally canceled ride ID since there's no active ride
                        if (locallyCanceledRideId != null) {
                            Log.d(TAG, "Ride was locally canceled, not restoring: $locallyCanceledRideId")
                            driverRepository.clearCanceledRideId()
                        }
                        // Recovery API only returns PENDING/ONPROGRESS rides, not REQUESTED
                        // REQUESTED rides are handled via socket, so we shouldn't clear them here
                        Log.d(TAG, "No rides to recover from API")
                        // Don't call updateRideState(null) - it would clear pendingRequest from socket
                    }
                }
                is Result.Error -> {
                    Log.e(TAG, "Failed to recover rides: ${result.message}")
                }
            }
        }
    }

    fun connectSocket(token: String) {
        if (!socketManager.isConnected.value) {
            socketManager.connect(token)
        }
    }

    private fun restorePendingRequest() {
        viewModelScope.launch {
            // Restore pending request from DataStore if it exists
            val pendingRequest = driverRepository.getPendingRequest()
            if (pendingRequest != null) {
                Log.d(TAG, "Restored pending request from DataStore: ${pendingRequest.rideId}")
                _uiState.update { it.copy(pendingRequest = pendingRequest) }
                
                // Show notification
                LocationService.showRideRequestNotification(
                    ServiceLocator.context,
                    pendingRequest.origin.placeName,
                    pendingRequest.fare.toString()
                )
                
                // Start timeout timer
                rideRequestTimeoutJob?.cancel()
                rideRequestTimeoutJob = viewModelScope.launch {
                    delay(25000)
                    if (_uiState.value.pendingRequest?.rideId == pendingRequest.rideId) {
                        Log.d(TAG, "Restored pending request timeout reached")
                        _uiState.update { it.copy(pendingRequest = null) }
                        driverRepository.clearPendingRequest()
                        LocationService.cancelRideRequestNotification(ServiceLocator.context)
                        FloatingOverlayService.updateStatus("Ride request timed out")
                        delay(3000)
                        FloatingOverlayService.updateStatus("Zippy Captain - On Duty")
                    }
                }
            }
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
            if (_uiState.value.isActionInProgress) return@launch
            
            _uiState.update { it.copy(isActionInProgress = true) }
            val currentState = _uiState.value.isOnDuty
            val newStatus = if (currentState) "stop" else "start"
            
            when (val result = driverRepository.toggleDuty(newStatus)) {
                is Result.Success -> {
                    _uiState.update { 
                        it.copy(
                            isOnDuty = !currentState,
                            driver = result.data,
                            error = "",
                            isActionInProgress = false
                        )
                    }
                }
                is Result.Error -> {
                    _uiState.update { it.copy(error = result.message, isActionInProgress = false) }
                }
            }
        }
    }

    fun acceptRide() {
        val request = _uiState.value.pendingRequest ?: return
        
        _uiState.update { it.copy(isActionInProgress = true) }
        rideRequestTimeoutJob?.cancel()
        
        val pickupCoords = request.origin.location.coordinates
        val destCoords = request.destination.location.coordinates
        
        val pickup = Position(latitude = pickupCoords[1], longitude = pickupCoords[0])
        val destination = Position(latitude = destCoords[1], longitude = destCoords[0])
        
        _uiState.update { 
            it.copy(
                pendingRequest = null,
                pickupLocation = pickup,
                destinationLocation = destination,
                isActionInProgress = false
            )
        }
        
        // Clear persisted pending request
        viewModelScope.launch {
            driverRepository.clearPendingRequest()
        }
        
        LocationService.cancelRideRequestNotification(ServiceLocator.context)
        FloatingOverlayService.updateStatus("Accepting Ride...")
        socketManager.acceptRide(request.rideId)
    }

    fun denyRide() {
        val request = _uiState.value.pendingRequest ?: return

        _uiState.update { it.copy(isActionInProgress = true) }
        rideRequestTimeoutJob?.cancel()
        
        _uiState.update {
            it.copy(
                pendingRequest = null,
                pickupLocation = null,
                destinationLocation = null,
                isActionInProgress = false
            )
        }
        
        // Clear persisted pending request
        viewModelScope.launch {
            driverRepository.clearPendingRequest()
        }
        
        LocationService.cancelRideRequestNotification(ServiceLocator.context)
        FloatingOverlayService.updateStatus("Zippy Captain - On Duty")
        socketManager.denyRide(request.riderId)
    }

    fun startRide() {
        val ride = _uiState.value.activeRide ?: return
        val otp = _uiState.value.rideOtp
        if (otp.isNotBlank()) {
            _uiState.update { it.copy(isActionInProgress = true) }
            socketManager.startRide(ride.id ?: "", otp)
            _uiState.update { it.copy(rideOtp = "", isActionInProgress = false) }
        }
    }

    fun finishRide() {
        _uiState.update { it.copy(isActionInProgress = true) }
        _uiState.value.activeRide?.id?.let { rideId ->
            socketManager.finishRide(rideId)
            _uiState.update { it.copy(isActionInProgress = false) }
        } ?: run {
            _uiState.update { it.copy(isActionInProgress = false) }
        }
    }

    fun cancelActiveRide() {
        val canceledRideId = _uiState.value.activeRide?.id
        _uiState.update { it.copy(isActionInProgress = true) }
        _uiState.value.activeRide?.id?.let { rideId ->
            socketManager.cancelRide(rideId, "Driver canceled")
            _uiState.update {
                it.copy(
                    activeRide = null,
                    rideOtp = "",
                    pickupLocation = null,
                    destinationLocation = null,
                    chatMessages = emptyList(),
                    isChatOpen = false,
                    isActionInProgress = false
                )
            }
            // Save canceled ride ID to prevent recovery on app restart
            viewModelScope.launch {
                driverRepository.saveCanceledRideId(rideId)
            }
            // Clear socket state to prevent stale data on app restart
            socketManager.clearActiveRide()
            socketManager.clearPendingRequest()
            FloatingOverlayService.updateStatus("Zippy Captain - On Duty")
        } ?: run {
            _uiState.update { it.copy(isActionInProgress = false) }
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

    fun fetchRideHistory() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingHistory = true) }
            val driverId = _uiState.value.driver?.id
            Log.d(TAG, "Fetching ride history for driverId: $driverId")
            
            when (val result = driverRepository.getDriverRides(driverId)) {
                is Result.Success -> {
                    Log.d(TAG, "Successfully fetched ${result.data.size} rides")
                    _uiState.update { 
                        it.copy(
                            rideHistory = result.data,
                            isLoadingHistory = false,
                            error = ""
                        )
                    }
                }
                is Result.Error -> {
                    Log.e(TAG, "Error fetching ride history: ${result.message}")
                    _uiState.update { 
                        it.copy(
                            error = result.message,
                            isLoadingHistory = false
                        )
                    }
                }
            }
        }
    }

    fun fetchIncomeSummary() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingEarnings = true) }
            when (val result = driverRepository.getIncomeSummary()) {
                is Result.Success -> {
                    _uiState.update { 
                        it.copy(
                            incomeSummary = result.data,
                            isLoadingEarnings = false,
                            error = ""
                        )
                    }
                }
                is Result.Error -> {
                    _uiState.update { 
                        it.copy(
                            error = result.message,
                            isLoadingEarnings = false
                        )
                    }
                }
            }
        }
    }

    fun clearError() {
        _uiState.update { it.copy(error = "") }
    }

    fun clearToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    fun disconnect() {
    }

    override fun onCleared() {
        super.onCleared()
    }
}
