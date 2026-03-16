package com.example.zippydriver.data.api

import com.example.zippydriver.data.model.*
import kotlinx.serialization.Serializable
import retrofit2.Response
import retrofit2.http.*

interface ApiService {
    @GET("otp/{mobile}")
    suspend fun requestOtp(@Path("mobile") mobile: String): Response<OtpResponse>

    @POST("otp/verify")
    suspend fun verifyOtp(@Body body: VerifyOtpRequest): Response<VerifyOtpResponse>

    @POST("auth/driver/login")
    suspend fun driverLogin(
        @Header("x-otp-token") otpToken: String,
        @Body body: MobileRequest
    ): Response<AuthResponse>

    @POST("auth/driver/register")
    suspend fun driverRegister(
        @Header("x-otp-token") otpToken: String,
        @Body body: RegisterRequest
    ): Response<AuthResponse>

    @GET("drivers/duties")
    suspend fun toggleDuty(
        @Header("Authorization") token: String,
        @Query("status") status: String
    ): Response<Driver>

    @GET("drivers/location")
    suspend fun getNearestDrivers(
        @Header("Authorization") token: String,
        @Query("lat") latitude: Double,
        @Query("lng") longitude: Double,
        @Query("radius") radius: Double
    ): Response<List<Driver>>

    @GET("rides")
    suspend fun getRides(
        @Header("Authorization") token: String,
        @Query("rider_id") riderId: String? = null,
        @Query("driver_id") driverId: String? = null,
        @Query("status") status: String? = null,
        @Query("order") order: String? = null
    ): Response<List<Ride>>

    @GET("rides/drivers")
    suspend fun getDriverRides(
        @Header("Authorization") token: String,
        @Query("status") status: String? = null,
        @Query("order") order: String? = null
    ): Response<RideResponse>

    @GET("rides/recovery")
    suspend fun getRideRecovery(
        @Header("Authorization") token: String
    ): Response<List<Ride>>

    @GET("incomes/summary")
    suspend fun getIncomeSummary(
        @Header("Authorization") token: String
    ): Response<IncomeSummary>
}

@Serializable
data class VerifyOtpRequest(val mobile: String, val otp: String)

@Serializable
data class VerifyOtpResponse(val token: String)

@Serializable
data class MobileRequest(val mobile: String)

@Serializable
data class RegisterRequest(val mobile: String, val name: String)
