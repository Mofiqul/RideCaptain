package com.example.zippydriver.data.model

import kotlinx.serialization.Serializable

@Serializable
data class RideResponse(
    val data: List<Ride>,
    val count: Int
)
