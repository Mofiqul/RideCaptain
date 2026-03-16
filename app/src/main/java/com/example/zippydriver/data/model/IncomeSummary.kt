package com.example.zippydriver.data.model

import kotlinx.serialization.Serializable

@Serializable
data class IncomeDetail(
    val amount: Double? = 0.0,
    val rides: Int = 0,
    val date: String? = null
)

@Serializable
data class IncomeSummary(
    val daily: IncomeDetail,
    val weekly: IncomeDetail,
    val monthly: IncomeDetail,
    val total: IncomeDetail
)
