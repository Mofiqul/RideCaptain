package com.example.zippydriver.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.zippydriver.data.model.*
import com.example.zippydriver.data.repository.AuthRepository
import com.example.zippydriver.data.repository.DriverRepository
import com.example.zippydriver.data.repository.Result
import com.example.zippydriver.di.ServiceLocator
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

sealed class AuthStep {
    object Phone : AuthStep()
    object Otp : AuthStep()
    object Name : AuthStep()
    object Dashboard : AuthStep()
}

data class AuthUiState(
    val step: AuthStep = AuthStep.Phone,
    val mobile: String = "",
    val name: String = "",
    val otp: String = "",
    val error: String = "",
    val loading: Boolean = false,
    val driver: Driver? = null,
    val token: String? = null
)

class AuthViewModel(
    private val authRepository: AuthRepository,
    private val driverRepository: DriverRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(AuthUiState())
    val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()

    init {
        checkSession()
    }

    private fun checkSession() {
        viewModelScope.launch {
            val token = authRepository.getToken()
            if (token != null) {
                val profile = driverRepository.getDriverProfile()
                _uiState.update {
                    it.copy(
                        step = AuthStep.Dashboard,
                        token = token,
                        driver = profile
                    )
                }
            }
        }
    }

    fun updateMobile(mobile: String) {
        _uiState.update { it.copy(mobile = mobile, error = "") }
    }

    fun updateName(name: String) {
        _uiState.update { it.copy(name = name, error = "") }
    }

    fun updateOtp(otp: String) {
        _uiState.update { it.copy(otp = otp, error = "") }
    }

    fun requestOtp() {
        viewModelScope.launch {
            _uiState.update { it.copy(loading = true, error = "") }
            val result = authRepository.requestOtp(_uiState.value.mobile)
            _uiState.update {
                when (result) {
                    is Result.Success -> it.copy(step = AuthStep.Otp, loading = false)
                    is Result.Error -> it.copy(error = result.message, loading = false)
                }
            }
        }
    }

    fun verifyOtp() {
        viewModelScope.launch {
            _uiState.update { it.copy(loading = true, error = "") }
            val mobile = _uiState.value.mobile
            val otp = _uiState.value.otp
            
            val result = authRepository.login(mobile, otp)
            _uiState.update {
                when (result) {
                    is Result.Success -> it.copy(
                        step = AuthStep.Dashboard,
                        token = result.data.accessToken,
                        driver = result.data.profile,
                        loading = false
                    )
                    is Result.Error -> {
                        if (result.status == 404) {
                            it.copy(step = AuthStep.Name, loading = false)
                        } else {
                            it.copy(error = result.message, loading = false)
                        }
                    }
                }
            }
        }
    }

    fun register() {
        viewModelScope.launch {
            _uiState.update { it.copy(loading = true, error = "") }
            val mobile = _uiState.value.mobile
            val name = _uiState.value.name
            val otp = _uiState.value.otp
            
            val result = authRepository.register(mobile, name, otp)
            _uiState.update {
                when (result) {
                    is Result.Success -> it.copy(
                        step = AuthStep.Dashboard,
                        token = result.data.accessToken,
                        driver = result.data.profile,
                        loading = false
                    )
                    is Result.Error -> it.copy(error = result.message, loading = false)
                }
            }
        }
    }

    fun logout() {
        viewModelScope.launch {
            authRepository.logout()
            _uiState.value = AuthUiState()
        }
    }

    fun goBack() {
        _uiState.update { it.copy(step = AuthStep.Phone, error = "") }
    }

    companion object {
        val factory: ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return AuthViewModel(
                    ServiceLocator.authRepository,
                    ServiceLocator.driverRepository
                ) as T
            }
        }
    }
}
