@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)

package com.example.zippydriver.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNames

@Serializable
data class Position(
    val latitude: Double,
    val longitude: Double,
    val altitude: Double? = null,
    val accuracy: Double? = null,
    val altitudeAccuracy: Double? = null,
    val heading: Double? = null,
    val speed: Double? = null
)

@Serializable
data class Place(
    @SerialName("id") @JsonNames("place_id", "_id") val placeId: String,
    @SerialName("place_name") @JsonNames("name") val placeName: String,
    val location: PlaceLocation
)

@Serializable
data class PlaceLocation(
    val type: String = "Point",
    val coordinates: List<Double>
)

@Serializable
data class VehicleDetails(
    @SerialName("registration_number") val registrationNumber: String,
    val make: String,
    val model: String,
    val type: String
)

@Serializable
data class DriverDocuments(
    @SerialName("pan_front") val panFront: String? = null,
    @SerialName("pan_back") val panBack: String? = null,
    @SerialName("aadhaar_front") val aadhaarFront: String? = null,
    @SerialName("aadhaar_back") val aadhaarBack: String? = null,
    @SerialName("driving_licence_front") val drivingLicenceFront: String,
    @SerialName("driving_licence_back") val drivingLicenceBack: String,
    @SerialName("vehicle_rc_front") val vehicleRcFront: String,
    @SerialName("vehicle_rc_back") val vehicleRcBack: String,
    @SerialName("profile_picture") val profilePicture: String? = null
)

@Serializable
data class RatingData(
    @SerialName("id") @JsonNames("_id") val id: String,
    @SerialName("total_rating") val totalRating: Int = 0,
    @SerialName("rating_count") val ratingCount: Int = 0,
    @SerialName("driver_id") val driverId: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null
)

@Serializable
data class Driver(
    @SerialName("id") @JsonNames("_id") val id: String? = null,
    val name: String,
    val mobile: String,
    @SerialName("vehicle_details") val vehicleDetails: VehicleDetails? = null,
    val documents: DriverDocuments? = null,
    @SerialName("driving_area") val drivingArea: String? = null,
    @SerialName("on_duty") val onDuty: Boolean = false,
    @SerialName("expo_push_token") val expoPushToken: String? = null,
    val rating: RatingData? = null,
    val blocked: Boolean = false,
    val approved: Boolean = false,
    @SerialName("is_blocked") val isBlocked: Boolean = false,
    @SerialName("is_finished_onboarding") val isFinishedOnboarding: Boolean = false,
    @SerialName("is_payment_overdue") val isPaymentOverdue: Boolean = false,
    @SerialName("is_approved") val isApproved: Boolean = false,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
    val location: JsonElement? = null,
    val ratingData: JsonElement? = null
)

@Serializable
data class Rider(
    @SerialName("id") @JsonNames("_id") val id: String? = null,
    val name: String,
    val mobile: String,
    val blocked: Boolean = false,
    @SerialName("is_blocked") val isBlocked: Boolean = false,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
    @SerialName("total_rides") val totalRides: Int = 0,
    @SerialName("expo_token") val expoToken: String? = null
)

@Serializable
enum class RideStatus {
    @SerialName("requested") REQUESTED,
    @SerialName("pending") PENDING,
    @SerialName("accepted") ACCEPTED,
    @SerialName("arrived") ARRIVED,
    @SerialName("onprogress") @JsonNames("on-progress", "ongoing") ONPROGRESS,
    @SerialName("finished") FINISHED,
    @SerialName("canceled") @JsonNames("cancelled") CANCELED,
    @SerialName("cancelled") @JsonNames("canceled") CANCELLED,
    @SerialName("unknown") UNKNOWN
}

@Serializable
enum class ChatSender {
    @SerialName("driver") DRIVER,
    @SerialName("rider") RIDER
}

@Serializable
data class ChatMessage(
    @SerialName("id") @JsonNames("_id") val id: String? = null,
    @SerialName("ride_id") val rideId: String,
    val content: String,
    val sender: ChatSender,
    @SerialName("created_at") val createdAt: String
)

@Serializable
data class Ride(
    @SerialName("id") @JsonNames("_id") val id: String? = null,
    @SerialName("rider_id") val riderId: String,
    @SerialName("driver_id") val driverId: String,
    val origin: Place,
    val destination: Place,
    val route: JsonElement? = null,
    val token: String,
    val fare: Int? = null,
    val status: RideStatus? = null,
    @SerialName("created_at") val createdAt: String,
    @SerialName("started_at") val startedAt: String? = null,
    @SerialName("canceled_at") val canceledAt: String? = null,
    @SerialName("cancel_reason") val cancelReason: String? = null,
    @SerialName("canceled_by") val canceledBy: String? = null,
    @SerialName("drop_at") val dropAt: String? = null,
    val driver: Driver? = null,
    val rider: Rider? = null,
    val chats: List<ChatMessage>? = null
)

@Serializable
data class RideRequest(
    @SerialName("id") @JsonNames("_id") val id: String,
    @SerialName("ride_id") val rideId: String,
    val timestamp: String,
    val fare: Double? = null,
    @SerialName("ride_route") val rideRoute: JsonElement? = null,
    @SerialName("pickup_route") val pickupRoute: JsonElement? = null,
    @SerialName("driver_id") val driverId: String,
    @SerialName("rider_id") val riderId: String,
    val origin: Place,
    val destination: Place
)

@Serializable
data class AuthResponse(
    @SerialName("access_token") val accessToken: String,
    val profile: Driver
)

@Serializable
data class OtpResponse(
    val message: String
)

@Serializable
data class RideCanceledData(
    @SerialName("ride_id") val rideId: String,
    @SerialName("cancel_reason") val cancelReason: String? = null
)

@Serializable
data class AckData(
    @SerialName("ack_for") val ackFor: String,
    val status: String,
    val ride: Ride? = null
)

@Serializable
data class ChatPayload(
    @SerialName("ride_id") val rideId: String,
    val content: String
)

@Serializable
data class SessionData(
    @SerialName("session_token") val sessionToken: String,
    val message: String? = null
)

@Serializable
data class DriverOfflineData(
    val message: String,
    @SerialName("ride_id") val rideId: String? = null
)

@Serializable
data class RideRequestSentData(
    @SerialName("driver_id") val driverId: String,
    @SerialName("ride_id") val rideId: String
)

@Serializable
data class RideRequestFailedData(
    val reason: String
)

@Serializable
data class RiderLocationData(
    val latitude: Double,
    val longitude: Double,
    val altitude: Double? = null,
    val accuracy: Double? = null,
    val altitudeAccuracy: Double? = null,
    val heading: Double? = null,
    val speed: Double? = null
)

@Serializable
data class RideRequestTimeoutData(
    @SerialName("ride_id") val rideId: String,
    val message: String? = null
)
