package com.example.zippydriver.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.zippydriver.data.api.ApiService
import com.example.zippydriver.data.api.MobileRequest
import com.example.zippydriver.data.api.RegisterRequest
import com.example.zippydriver.data.model.AuthResponse
import com.example.zippydriver.data.model.Driver
import com.example.zippydriver.data.model.OtpResponse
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
}
