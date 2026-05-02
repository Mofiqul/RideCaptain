package com.example.zippydriver.data.api

import android.util.Log
import com.example.zippydriver.data.model.*
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.util.concurrent.TimeUnit

class DriverSocketManager {
    
    companion object {
        private const val BASE_URL = "https://api.zippyapi.net/ws"
        private const val TAG = "SocketManager"
        private const val RECONNECT_INITIAL_DELAY_MS = 2000L
        private const val RECONNECT_MAX_DELAY_MS = 20000L
        private const val MAX_RECONNECT_ATTEMPTS = 50
    }

    private val json = Json { ignoreUnknownKeys = true }

    private var webSocket: WebSocket? = null
    private val client = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS) 
        .pingInterval(20, TimeUnit.SECONDS)
        .connectTimeout(15, TimeUnit.SECONDS)
        .build()

    private var authToken: String? = null
    private var sessionToken: String? = null
    
    private var isConnecting = false
    private var reconnectAttempts = 0
    private var isManualDisconnect = false

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val _rideRequest = MutableStateFlow<RideRequest?>(null)
    val rideRequest: StateFlow<RideRequest?> = _rideRequest.asStateFlow()

    private val _rideDetails = MutableStateFlow<Ride?>(null)
    val rideDetails: StateFlow<Ride?> = _rideDetails.asStateFlow()

    private val _isRidePending = MutableStateFlow(false)
    val isRidePending: StateFlow<Boolean> = _isRidePending.asStateFlow()

    private val _rideCanceled = MutableSharedFlow<RideCanceledData>(replay = 0, extraBufferCapacity = 64)
    val rideCanceled: SharedFlow<RideCanceledData> = _rideCanceled.asSharedFlow()

    private val _liveChat = MutableSharedFlow<ChatMessage>(replay = 0, extraBufferCapacity = 64)
    val liveChat: SharedFlow<ChatMessage> = _liveChat.asSharedFlow()

    private val _ack = MutableSharedFlow<AckData>(replay = 0, extraBufferCapacity = 64)
    val ack: SharedFlow<AckData> = _ack.asSharedFlow()

    private val _error = MutableSharedFlow<String>(replay = 0, extraBufferCapacity = 64)
    val error: SharedFlow<String> = _error.asSharedFlow()

    private val _sessionCreated = MutableSharedFlow<SessionData>(replay = 0, extraBufferCapacity = 64)
    val sessionCreated: SharedFlow<SessionData> = _sessionCreated.asSharedFlow()

    private val _connectionMessage = MutableStateFlow<String?>(null)
    val connectionMessage: StateFlow<String?> = _connectionMessage.asStateFlow()

    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val reconnectRunnable = Runnable { 
        Log.d(TAG, "Executing scheduled reconnect...")
        doConnect() 
    }

    fun connect(token: String) {
        if (_isConnected.value && authToken == token) {
            Log.d(TAG, "Already connected with same token, skipping")
            return
        }
        
        Log.d(TAG, ">>> CONNECT: token: ${token.take(10)}...")
        authToken = token
        reconnectAttempts = 0
        isManualDisconnect = false
        
        doConnect()
    }

    private fun doConnect() {
        val token = authToken ?: return
        
        // If already connected or connecting, don't start another one
        if (_isConnected.value) {
            Log.d(TAG, "doConnect: Already connected, skipping")
            return
        }

        if (isConnecting) {
            Log.d(TAG, "doConnect: Connection attempt already in progress, skipping")
            return
        }

        isConnecting = true
        Log.d(TAG, ">>> doConnect: token=${token.take(8)}... sessionToken=${sessionToken?.take(8)}")

        // We DON'T cancel here anymore to avoid triggering onFailure loops
        // The previous socket should have been cleaned up by onClosed/onFailure

        val urlBuilder = BASE_URL.toHttpUrl().newBuilder()
            .addQueryParameter("token", token)
        
        sessionToken?.let { 
            urlBuilder.addQueryParameter("session_token", it) 
        }

        val url = urlBuilder.build()

        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $token")
            .build()
            
        webSocket = client.newWebSocket(request, createListener())
    }

    private fun scheduleReconnect() {
        if (isManualDisconnect) return
        if (authToken == null) return

        handler.removeCallbacks(reconnectRunnable)
        
        reconnectAttempts++
        val delay = minOf(RECONNECT_INITIAL_DELAY_MS * (1 shl (reconnectAttempts - 1)), RECONNECT_MAX_DELAY_MS)
        Log.d(TAG, "Scheduling reconnect in ${delay}ms (attempt $reconnectAttempts)")
        
        handler.postDelayed(reconnectRunnable, delay)
    }

    private fun createListener(): WebSocketListener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            Log.d(TAG, ">>> WEBSOCKET OPENED")
            _isConnected.value = true
            isConnecting = false
            reconnectAttempts = 0
            handler.removeCallbacks(reconnectRunnable)
            _connectionMessage.value = null
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            Log.d(TAG, ">>> RAW: $text")
            if (!_isConnected.value) {
                _isConnected.value = true
                isConnecting = false
                handler.removeCallbacks(reconnectRunnable)
            }
            try {
                handleTextMessage(text)
            } catch (e: Exception) {
                Log.e(TAG, "Parse error", e)
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            Log.d(TAG, ">>> WEBSOCKET CLOSING: $code / $reason")
            _isConnected.value = false
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            Log.d(TAG, ">>> WEBSOCKET CLOSED: $code / $reason")
            _isConnected.value = false
            isConnecting = false
            if (code != 1000 && !isManualDisconnect) {
                scheduleReconnect()
            }
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            Log.e(TAG, ">>> FAILURE: ${t.message}")
            _isConnected.value = false
            isConnecting = false
            
            if (isManualDisconnect) {
                Log.d(TAG, "Ignoring failure due to manual disconnect")
                return
            }

            if (response?.code == 401 || response?.code == 403) {
                Log.e(TAG, "Authentication failed (401/403), scheduling reconnect")
                sessionToken = null
                _connectionMessage.value = "Session expired. Reconnecting..."
                scheduleReconnect()
                return
            }
            
            // If it was canceled intentionally (not by us calling cancel() but by some other logic)
            // we still want to reconnect.
            // The loop was likely caused by doConnect calling cancel() while a reconnect was scheduled.
            scheduleReconnect()
        }
    }

    private fun handleTextMessage(text: String) {
        when {
            text.contains("\"event\":\"ride-request\"") -> {
                try {
                    val data = json.decodeFromString<SocketEvent<RideRequest>>(text)
                    if (_isRidePending.value) {
                        Log.d(TAG, "Ride already pending/in-progress, auto-declining: ${data.body.rideId}")
                        sendMessage("ride-denied", """{"rider_id":"${data.body.riderId}"}""")
                    } else if (_rideRequest.value != null) {
                        Log.d(TAG, "Ride request already present, auto-declining: ${data.body.rideId}")
                        sendMessage("ride-denied", """{"rider_id":"${data.body.riderId}"}""")
                    } else {
                        _rideRequest.value = data.body
                    }
                } catch (e: Exception) { Log.e(TAG, "Error parsing ride-request", e) }
            }
            text.contains("\"event\":\"ride-details\"") -> {
                try {
                    val data = json.decodeFromString<SocketEvent<Ride>>(text)
                    _rideDetails.value = data.body
                    // Only clear pending request if this ride-details is for the SAME ride as pending request
                    // and if the ride is NOT in REQUESTED (broadcast) status
                    if (data.body.status != RideStatus.REQUESTED) {
                        if (_rideRequest.value?.rideId == data.body.id) {
                            _rideRequest.value = null
                        }
                    }
                    // DO NOT change isRidePending here - let ride-canceled or ride-finished ack handle it
                } catch (e: Exception) { Log.e(TAG, "Error parsing ride-details", e) }
            }
            text.contains("\"event\":\"ride-canceled\"") -> {
                try {
                    val data = json.decodeFromString<SocketEvent<RideCanceledData>>(text)
                    _rideCanceled.tryEmit(data.body)
                    if (_rideRequest.value?.rideId == data.body.rideId) _rideRequest.value = null
                    if (_rideDetails.value?.id == data.body.rideId) _rideDetails.value = null
                    _isRidePending.value = false
                } catch (e: Exception) { Log.e(TAG, "Error parsing ride-canceled", e) }
            }
            text.contains("\"event\":\"live-chat\"") -> {
                try {
                    val data = json.decodeFromString<SocketEvent<ChatMessage>>(text)
                    _liveChat.tryEmit(data.body)
                } catch (e: Exception) { }
            }
            text.contains("\"event\":\"ack\"") -> {
                try {
                    val data = json.decodeFromString<SocketEvent<AckData>>(text)
                    _ack.tryEmit(data.body)
                    if (data.body.ackFor == "ride-finished" && data.body.status == "OK") {
                        _rideDetails.value = null
                        _isRidePending.value = false
                    }
                } catch (e: Exception) { }
            }
            text.contains("\"event\":\"error\"") || text.contains("\"event\":\"bad-message\"") -> {
                try {
                    val data = json.decodeFromString<SocketEvent<ErrorBody>>(text)
                    val message = data.body.message
                    _error.tryEmit(message)
                } catch (e: Exception) { }
            }
            text.contains("\"event\":\"session-created\"") || text.contains("\"event\":\"session-resumed\"") -> {
                try {
                    val data = json.decodeFromString<SocketEvent<SessionData>>(text)
                    sessionToken = data.body.sessionToken
                    _sessionCreated.tryEmit(data.body)
                    Log.d(TAG, "Session updated: $sessionToken")
                } catch (e: Exception) { }
            }
            text.contains("\"event\":\"ping\"") -> sendMessage("pong", null)
        }
    }

    fun clearPendingRequest() {
        _rideRequest.value = null
        _isRidePending.value = false
    }

    fun clearActiveRide() {
        _rideDetails.value = null
        _isRidePending.value = false
    }

    fun clearConnectionMessage() {
        _connectionMessage.value = null
    }

    fun sendMessage(event: String, body: Any?) {
        val bodyJson = when (body) {
            null -> "null"
            is String -> body
            is Position -> json.encodeToString(Position.serializer(), body)
            else -> "\"${body}\""
        }
        val message = """{"event":"$event","body":$bodyJson}"""
        Log.d(TAG, ">>> SENDING: $message")
        val currentSocket = webSocket
        if (currentSocket == null) {
            Log.e(TAG, "Socket is null, cannot send message: $event")
            if (!_isConnected.value) scheduleReconnect()
            return
        }
        val success = currentSocket.send(message)
        if (!success) {
            Log.e(TAG, "Failed to send message: $event")
            _isConnected.value = false
            scheduleReconnect()
        }
    }

    fun updateLocation(position: Position) {
        sendMessage("location-update", position)
    }

    fun acceptRide(rideId: String) {
        _isRidePending.value = true
        Log.d(TAG, "Ride accepted, isRidePending set to true")
        sendMessage("ride-accepted", """{"ride_id":"$rideId"}""")
    }

    fun denyRide(riderId: String) {
        sendMessage("ride-denied", """{"rider_id":"$riderId"}""")
        clearPendingRequest()
    }

    fun cancelRide(rideId: String, reason: String? = null) {
        val body = if (reason != null) """{"ride_id":"$rideId","cancel_reason":"$reason"}""" else """{"ride_id":"$rideId"}"""
        sendMessage("ride-canceled", body)
    }

    fun startRide(rideId: String, token: String) {
        sendMessage("ride-started", """{"ride_id":"$rideId","token":"$token"}""")
    }

    fun finishRide(rideId: String) {
        sendMessage("ride-finished", """{"ride_id":"$rideId"}""")
    }

    fun sendChatMessage(rideId: String, content: String) {
        sendMessage("live-chat", """{"ride_id":"$rideId","content":"$content"}""")
    }

    fun disconnect() {
        Log.d(TAG, ">>> DISCONNECTING")
        isManualDisconnect = true
        authToken = null
        sessionToken = null
        handler.removeCallbacks(reconnectRunnable)
        webSocket?.close(1000, "User disconnected")
        webSocket = null
        _isConnected.value = false
        isConnecting = false
    }
}

@Serializable
data class SocketEvent<T>(val event: String, val body: T)

@Serializable
data class ErrorBody(val message: String)
