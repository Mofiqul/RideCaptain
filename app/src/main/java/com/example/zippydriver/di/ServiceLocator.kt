package com.example.zippydriver.di

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import com.example.zippydriver.data.api.ApiService
import com.example.zippydriver.data.api.DriverSocketManager
import com.example.zippydriver.data.repository.AuthRepository
import com.example.zippydriver.data.repository.DriverRepository
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "driver_prefs")

object ServiceLocator {
    
    private var isInitialized = false

    private lateinit var _json: Json
    val json: Json get() = _json
    
    private lateinit var _okHttpClient: OkHttpClient
    val okHttpClient: OkHttpClient get() = _okHttpClient
    
    private lateinit var _retrofit: Retrofit
    val retrofit: Retrofit get() = _retrofit
    
    private lateinit var _apiService: ApiService
    val apiService: ApiService get() = _apiService
    
    private lateinit var _dataStore: DataStore<Preferences>
    val dataStore: DataStore<Preferences> get() = _dataStore
    
    private lateinit var _socketManager: DriverSocketManager
    val socketManager: DriverSocketManager get() = _socketManager
    
    private lateinit var _authRepository: AuthRepository
    val authRepository: AuthRepository get() = _authRepository
    
    private lateinit var _context: Context
    val context: Context get() = _context

    private lateinit var _driverRepository: DriverRepository
    val driverRepository: DriverRepository get() = _driverRepository
    
    fun initialize(context: Context) {
        if (isInitialized) {
            Log.d("ServiceLocator", "Already initialized, skipping...")
            return
        }
        
        Log.d("ServiceLocator", "Initializing ServiceLocator...")
        _context = context.applicationContext
        _json = Json {
            ignoreUnknownKeys = true
            isLenient = true
            encodeDefaults = true
            coerceInputValues = true
        }
        
        val loggingInterceptor = HttpLoggingInterceptor().apply {
            level = HttpLoggingInterceptor.Level.BODY
        }
        _okHttpClient = OkHttpClient.Builder()
            .addInterceptor(loggingInterceptor)
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
        
        _retrofit = Retrofit.Builder()
            .baseUrl("https://api.zippyapi.net/")
            .client(_okHttpClient)
            .addConverterFactory(_json.asConverterFactory("application/json".toMediaType()))
            .build()
        
        _apiService = _retrofit.create(ApiService::class.java)
        
        _dataStore = _context.dataStore
        
        _socketManager = DriverSocketManager()
        
        _authRepository = AuthRepository(_apiService, _dataStore)
        
        _driverRepository = DriverRepository(_apiService, _dataStore)
        
        isInitialized = true
    }
}
