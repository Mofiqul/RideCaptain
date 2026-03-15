package com.example.zippydriver

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object DutyManager {
    private val _isOnDuty = MutableStateFlow(false)
    val isOnDuty: StateFlow<Boolean> = _isOnDuty.asStateFlow()

    fun setOnDuty(onDuty: Boolean) {
        _isOnDuty.value = onDuty
    }
}
