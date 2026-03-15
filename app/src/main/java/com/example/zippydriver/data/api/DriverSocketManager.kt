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
        private const val RECONNECT_MAX_DELAY_MS = 30000L
        private const val MAX_RECONNECT_ATTEMPTS = 15 // Increased
    }

    private val json = Json { ignoreUnknownKeys = true }

    private var webSocket: WebSocket? = null
    private val client = OkHttpClient.Builder()
        .readTimeout(30, TimeUnit.SECONDS)
        .pingInterval(30, TimeUnit.SECONDS)
        .connectTimeout(15, TimeUnit.SECONDS) // Added explicit connect timeout
        .build()

    private var authToken: String? = null
    private var sessionToken: String? = null
    
    private var isConnecting = false
    private var isReconnecting = false
    private var reconnectAttempts = 0

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val _rideRequest = MutableStateFlow<RideRequest?>(null)
    val rideRequest: StateFlow<RideRequest?> = _rideRequest.asStateFlow()

    private val _rideDetails = MutableStateFlow<Ride?>(null)
    val rideDetails: StateFlow<Ride?> = _rideDetails.asStateFlow()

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

    fun connect(token: String) {
        if (_isConnected.value && authToken == token) {
            Log.d(TAG, "Already connected with same token, skipping")
            return
        }
        
        Log.d(TAG, ">>> CONNECT: fresh connect with token: ${token.take(10)}...")
        authToken = token
        // We don't clear sessionToken here to allow session resumption if doConnect uses it
        reconnectAttempts = 0
        isReconnecting = false
        isConnecting = false
        
        doConnect()
    }

    private fun doConnect() {
        val token = authToken ?: return
        
        if (isConnecting) {
            Log.d(TAG, "Already in connecting state, waiting...")
            return
        }
        isConnecting = true
        
        Log.d(TAG, ">>> doConnect: token=${token.take(8)}... sessionToken=${sessionToken?.take(8)}")
        
        webSocket?.close(1000, "Reconnecting")
        webSocket = null

        // Ensure token is used as Bearer in query or header if server requires
        val urlBuilder = BASE_URL.toHttpUrl().newBuilder()
            .addQueryParameter("token", token)
        
        sessionToken?.let { 
            urlBuilder.addQueryParameter("session_token", it) 
        }

        val url = urlBuilder.build()

        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $token") // Added Bearer header for compatibility
            .build()
            
        webSocket = client.newWebSocket(request, createListener())
    }

    private fun scheduleReconnect() {
        if (isReconnecting || isConnecting) return
        if (authToken == null) return

        if (reconnectAttempts >= MAX_RECONNECT_ATTEMPTS) {
            Log.w(TAG, "Max reconnect attempts reached")
            _error.tryEmit("Connection lost. Please check your internet.")
            return
        }
        
        isReconnecting = true
        reconnectAttempts++
        
        val delay = minOf(RECONNECT_INITIAL_DELAY_MS * (1 shl (reconnectAttempts - 1)), RECONNECT_MAX_DELAY_MS)
        Log.d(TAG, "Scheduling reconnect in ${delay}ms (attempt $reconnectAttempts)")
        
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            isReconnecting = false
            doConnect()
        }, delay)
    }

    private fun createListener(): WebSocketListener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            Log.d(TAG, ">>> WEBSOCKET OPENED")
            _isConnected.value = true
            isConnecting = false
            reconnectAttempts = 0
            isReconnecting = false
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            Log.d(TAG, ">>> RAW: $text")
            try {
                handleTextMessage(text)
            } catch (e: Exception) {
                Log.e(TAG, "Parse error", e)
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            Log.d(TAG, ">>> WEBSOCKET CLOSING: $code / $reason")
            _isConnected.value = false
            isConnecting = false
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            Log.d(TAG, ">>> WEBSOCKET CLOSED: $code / $reason")
            _isConnected.value = false
            isConnecting = false
            if (code != 1000) {
                scheduleReconnect()
            }
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            Log.e(TAG, ">>> FAILURE: ${t.message}")
            _isConnected.value = false
            isConnecting = false
            
            // If we get a 401 or 403, our token is likely invalid
            if (response?.code == 401 || response?.code == 403) {
                Log.e(TAG, "Authentication failed (401/403)")
                _error.tryEmit("Authentication failed. Please login again.")
                sessionToken = null
                // Stop trying to reconnect with a bad token
                return
            }
            
            scheduleReconnect()
        }
    }

    private fun handleTextMessage(text: String) {
        when {
            text.contains("\"event\":\"ride-request\"") -> {
                try {
                    val data = json.decodeFromString<SocketEvent<RideRequest>>(text)
                    _rideRequest.value = data.body
                } catch (e: Exception) { Log.e(TAG, "Error parsing ride-request", e) }
            }
            text.contains("\"event\":\"ride-details\"") -> {
                try {
                    val data = json.decodeFromString<SocketEvent<Ride>>(text)
                    _rideDetails.value = data.body
                    _rideRequest.value = null
                } catch (e: Exception) { Log.e(TAG, "Error parsing ride-details", e) }
            }
            text.contains("\"event\":\"ride-canceled\"") -> {
                try {
                    val data = json.decodeFromString<SocketEvent<RideCanceledData>>(text)
                    _rideCanceled.tryEmit(data.body)
                    if (_rideRequest.value?.rideId == data.body.rideId) _rideRequest.value = null
                    if (_rideDetails.value?.id == data.body.rideId) _rideDetails.value = null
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
                    }
                } catch (e: Exception) { }
            }
            text.contains("\"event\":\"error\"") || text.contains("\"event\":\"bad-message\"") -> {
                try {
                    val data = json.decodeFromString<SocketEvent<ErrorBody>>(text)
                    val message = data.body.message
                    _error.tryEmit(message)
                    
                    if (message.contains("Not authenticated", ignoreCase = true) || 
                        message.contains("Token expired", ignoreCase = true)) {
                        Log.w(TAG, "Auth error from server message: $message")
                        sessionToken = null
                        // We might need to trigger a token refresh here in a real app
                    }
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
    }

    fun clearActiveRide() {
        _rideDetails.value = null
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
        val success = webSocket?.send(message) ?: false
        if (!success) {
            Log.e(TAG, "Failed to send message: $event")
            // If sending fails and we're not connected, we should trigger a reconnect
            if (!_isConnected.value) scheduleReconnect()
        }
    }

    fun updateLocation(position: Position) {
        sendMessage("location-update", position)
    }

    fun acceptRide(rideId: String) {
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
        authToken = null
        sessionToken = null
        webSocket?.close(1000, "User disconnected")
        webSocket = null
        _isConnected.value = false
        isConnecting = false
        isReconnecting = false
    }
}

@Serializable
data class SocketEvent<T>(val event: String, val body: T)

@Serializable
data class ErrorBody(val message: String)
