package com.example.zippydriver.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.zippydriver.data.api.ApiService
import com.example.zippydriver.data.api.MobileRequest
import com.example.zippydriver.data.api.RegisterRequest
import com.example.zippydriver.data.model.*
import android.util.Log
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

sealed class Result<out T> {
    data class Success<T>(val data: T) : Result<T>()
    data class Error(val message: String, val status: Int? = null) : Result<Nothing>()
}

class AuthRepository(
    private val apiService: ApiService,
    private val dataStore: DataStore<Preferences>
) {
    companion object {
        val TOKEN_KEY = stringPreferencesKey("driver_token")
        private val DRIVER_PROFILE_KEY = stringPreferencesKey("driver_profile")
    }

    val isLoggedIn: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[TOKEN_KEY] != null
    }

    val driverProfile: Flow<Driver?> = dataStore.data.map { prefs ->
        prefs[DRIVER_PROFILE_KEY]?.let {
            Json.decodeFromString<Driver>(it)
        }
    }

    suspend fun getToken(): String? = dataStore.data.first()[TOKEN_KEY].also {
        Log.d("AuthRepository", ">>> getToken: retrieved token: ${it?.take(10)}")
    }

    suspend fun requestOtp(mobile: String): Result<OtpResponse> {
        return try {
            val response = apiService.requestOtp(mobile)
            if (response.isSuccessful) {
                Result.Success(response.body()!!)
            } else {
                Result.Error(response.errorBody()?.string() ?: "Failed to send OTP", response.code())
            }
        } catch (e: Exception) {
            Result.Error(e.message ?: "Network error")
        }
    }

    suspend fun login(mobile: String, otp: String): Result<AuthResponse> {
        return try {
            val response = apiService.driverLogin("Bearer $otp", MobileRequest(mobile))
            if (response.isSuccessful) {
                val authResponse = response.body()!!
                saveSession(authResponse)
                Result.Success(authResponse)
            } else if (response.code() == 404) {
                Result.Error("Driver not found, please register", 404)
            } else {
                Result.Error(response.errorBody()?.string() ?: "Login failed", response.code())
            }
        } catch (e: Exception) {
            Result.Error(e.message ?: "Network error")
        }
    }

    suspend fun register(mobile: String, name: String, otpToken: String): Result<AuthResponse> {
        return try {
            val response = apiService.driverRegister("Bearer $otpToken", RegisterRequest(mobile, name))
            if (response.isSuccessful) {
                val authResponse = response.body()!!
                saveSession(authResponse)
                Result.Success(authResponse)
            } else {
                Result.Error(response.errorBody()?.string() ?: "Registration failed", response.code())
            }
        } catch (e: Exception) {
            Result.Error(e.message ?: "Network error")
        }
    }

    private suspend fun saveSession(authResponse: AuthResponse) {
        Log.d("AuthRepository", ">>> saveSession: saving token: ${authResponse.accessToken.take(10)}...")
        dataStore.edit { prefs ->
            prefs[TOKEN_KEY] = authResponse.accessToken
            prefs[DRIVER_PROFILE_KEY] = Json.encodeToString(Driver.serializer(), authResponse.profile)
        }
        Log.d("AuthRepository", ">>> saveSession: token saved successfully")
    }

    suspend fun logout() {
        dataStore.edit { prefs ->
            prefs.remove(TOKEN_KEY)
            prefs.remove(DRIVER_PROFILE_KEY)
        }
    }
}

class DriverRepository(
    private val apiService: ApiService,
    private val dataStore: DataStore<Preferences>
) {
    companion object {
        private val TOKEN_KEY = stringPreferencesKey("driver_token")
        private val DRIVER_PROFILE_KEY = stringPreferencesKey("driver_profile")
        private val PENDING_REQUEST_KEY = stringPreferencesKey("pending_request")
        private val PENDING_REQUEST_TIMESTAMP_KEY = longPreferencesKey("pending_request_timestamp")
        private val CANCELED_RIDE_ID_KEY = stringPreferencesKey("canceled_ride_id")
        private const val REQUEST_TIMEOUT_MS = 25000L
    }

    suspend fun toggleDuty(status: String): Result<Driver> {
        val token = dataStore.data.first()[TOKEN_KEY] ?: return Result.Error("Not authenticated")
        
        return try {
            val response = apiService.toggleDuty("Bearer $token", status)
            if (response.isSuccessful) {
                val driver = response.body()!!
                dataStore.edit { prefs ->
                    prefs[DRIVER_PROFILE_KEY] = Json.encodeToString(Driver.serializer(), driver)
                }
                Result.Success(driver)
            } else {
                Result.Error(response.errorBody()?.string() ?: "Failed to toggle duty", response.code())
            }
        } catch (e: Exception) {
            Result.Error(e.message ?: "Network error")
        }
    }

    suspend fun getDriverProfile(): Driver? {
        return dataStore.data.first()[DRIVER_PROFILE_KEY]?.let {
            Json.decodeFromString<Driver>(it)
        }
    }

    suspend fun updateDriverProfile(driver: Driver) {
        dataStore.edit { prefs ->
            prefs[DRIVER_PROFILE_KEY] = Json.encodeToString(Driver.serializer(), driver)
        }
    }

    suspend fun getDriverRides(driverId: String? = null): Result<List<Ride>> {
        val token = dataStore.data.first()[TOKEN_KEY] ?: return Result.Error("Not authenticated")
        Log.d("DriverRepository", "getDriverRides: driverId=$driverId")
        return try {
            // First attempt: rides?driver_id=... (more standard)
            if (driverId != null) {
                Log.d("DriverRepository", "Attempting /rides?driver_id=$driverId")
                val response2 = apiService.getRides("Bearer $token", driverId = driverId, order = "desc")
                if (response2.isSuccessful) {
                    val rides = response2.body() ?: emptyList()
                    Log.d("DriverRepository", "/rides success: found ${rides.size} rides")
                    if (rides.isNotEmpty()) {
                        return Result.Success(rides)
                    }
                } else {
                    Log.e("DriverRepository", "/rides failed: ${response2.code()} ${response2.errorBody()?.string()}")
                }
            }

            // Second attempt: rides/drivers
            Log.d("DriverRepository", "Attempting /rides/drivers")
            val response = apiService.getDriverRides("Bearer $token", order = "desc")
            if (response.isSuccessful) {
                val rides = response.body()?.data ?: emptyList()
                Log.d("DriverRepository", "rides/drivers success: found ${rides.size} rides")
                if (rides.isNotEmpty()) {
                    return Result.Success(rides)
                }
            } else {
                Log.e("DriverRepository", "rides/drivers failed: ${response.code()} ${response.errorBody()?.string()}")
            }

            // Third attempt: generic rides (might return all rides, depends on server filtering)
            Log.d("DriverRepository", "Attempting generic /rides")
            val response3 = apiService.getRides("Bearer $token", order = "desc")
            if (response3.isSuccessful) {
                val rides = response3.body() ?: emptyList()
                Log.d("DriverRepository", "generic /rides success: found ${rides.size} rides")
                if (rides.isNotEmpty()) {
                    // If we have a driverId, filter them manually just in case
                    val filteredRides = if (driverId != null) {
                        rides.filter { it.driverId == driverId }
                    } else {
                        rides
                    }
                    return Result.Success(filteredRides)
                }
            }

            Result.Success(emptyList())
        } catch (e: Exception) {
            Log.e("DriverRepository", "getDriverRides error", e)
            Result.Error(e.message ?: "Network error")
        }
    }

    suspend fun getIncomeSummary(): Result<IncomeSummary> {
        val token = dataStore.data.first()[TOKEN_KEY] ?: return Result.Error("Not authenticated")
        return try {
            val response = apiService.getIncomeSummary("Bearer $token")
            if (response.isSuccessful) {
                Result.Success(response.body()!!)
            } else {
                Result.Error(response.errorBody()?.string() ?: "Failed to fetch income summary", response.code())
            }
        } catch (e: Exception) {
            Result.Error(e.message ?: "Network error")
        }
    }

    suspend fun getRideRecovery(): Result<List<Ride>> {
        val token = dataStore.data.first()[TOKEN_KEY] ?: return Result.Error("Not authenticated")
        return try {
            val response = apiService.getRideRecovery("Bearer $token")
            if (response.isSuccessful) {
                Result.Success(response.body()!!)
            } else {
                Result.Error(response.errorBody()?.string() ?: "Failed to recover rides", response.code())
            }
        } catch (e: Exception) {
            Result.Error(e.message ?: "Network error")
        }
    }

    suspend fun savePendingRequest(request: RideRequest) {
        dataStore.edit { prefs ->
            prefs[PENDING_REQUEST_KEY] = Json.encodeToString(RideRequest.serializer(), request)
            prefs[PENDING_REQUEST_TIMESTAMP_KEY] = System.currentTimeMillis()
        }
        Log.d("DriverRepository", "Saved pending request: ${request.rideId}")
    }

    suspend fun getPendingRequest(): RideRequest? {
        val prefs = dataStore.data.first()
        val timestamp = prefs[PENDING_REQUEST_TIMESTAMP_KEY]
        
        if (timestamp != null && System.currentTimeMillis() - timestamp > REQUEST_TIMEOUT_MS) {
            Log.d("DriverRepository", "Pending request expired (timestamp too old), clearing")
            clearPendingRequest()
            return null
        }
        
        return prefs[PENDING_REQUEST_KEY]?.let {
            try {
                Json.decodeFromString<RideRequest>(it)
            } catch (e: Exception) {
                Log.e("DriverRepository", "Error decoding pending request", e)
                null
            }
        }
    }

    suspend fun clearPendingRequest() {
        dataStore.edit { prefs ->
            prefs.remove(PENDING_REQUEST_KEY)
            prefs.remove(PENDING_REQUEST_TIMESTAMP_KEY)
        }
        Log.d("DriverRepository", "Cleared pending request")
    }

    suspend fun saveCanceledRideId(rideId: String) {
        dataStore.edit { prefs ->
            prefs[CANCELED_RIDE_ID_KEY] = rideId
        }
        Log.d("DriverRepository", "Saved canceled ride ID: $rideId")
    }

    suspend fun getCanceledRideId(): String? {
        return dataStore.data.first()[CANCELED_RIDE_ID_KEY]
    }

    suspend fun clearCanceledRideId() {
        dataStore.edit { prefs ->
            prefs.remove(CANCELED_RIDE_ID_KEY)
        }
        Log.d("DriverRepository", "Cleared canceled ride ID")
    }
}
