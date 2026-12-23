package com.example.saferide.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.saferide.data.model.AuthResult
import com.example.saferide.data.model.PasswordResetResult
import com.example.saferide.domain.AppContainer
import com.example.saferide.domain.AttemptLoginUseCase
import com.example.saferide.domain.SendPasswordResetUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LoginUiState(
    val email: String = "",
    val password: String = "",
    val isPasswordVisible: Boolean = false,
    val emailError: String? = null,
    val passwordError: String? = null,
    val authError: String? = null,
    val isLoading: Boolean = false,
    val loginSucceeded: Boolean = false,
    val showForgotPasswordDialog: Boolean = false,
    val resetEmail: String = "",
    val resetEmailError: String? = null,
    val isResetLoading: Boolean = false,
    val resetSuccessMessage: String? = null,
    val resetErrorMessage: String? = null
)

/**
 * ViewModel handling login validation, Firebase sign-in, and password reset requests.
 */
class LoginViewModel(
    private val attemptLoginUseCase: AttemptLoginUseCase,
    private val sendPasswordResetUseCase: SendPasswordResetUseCase
) : ViewModel() {

    private val _uiState = MutableStateFlow(LoginUiState())
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    fun onEmailChange(value: String) {
        _uiState.update {
            it.copy(email = value, emailError = null, authError = null)
        }
    }

    fun onPasswordChange(value: String) {
        _uiState.update {
            it.copy(password = value, passwordError = null, authError = null)
        }
    }

    fun togglePasswordVisibility() {
        _uiState.update { it.copy(isPasswordVisible = !it.isPasswordVisible) }
    }

    fun submitLogin() {
        val current = _uiState.value
        if (current.isLoading) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = true,
                    emailError = null,
                    passwordError = null,
                    authError = null
                )
            }

            val outcome = attemptLoginUseCase(
                email = current.email,
                password = current.password
            )

            if (outcome.hasValidationErrors) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        emailError = outcome.emailError,
                        passwordError = outcome.passwordError
                    )
                }
                return@launch
            }

            when (val result = outcome.authResult) {
                is AuthResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            password = "",
                            loginSucceeded = true
                        )
                    }
                }
                is AuthResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            authError = result.message
                        )
                    }
                }
                null -> {
                    _uiState.update { it.copy(isLoading = false) }
                }
            }
        }
    }

    fun onLoginNavigationConsumed() {
        _uiState.update { it.copy(loginSucceeded = false) }
    }

    fun openForgotPasswordDialog() {
        _uiState.update {
            it.copy(
                showForgotPasswordDialog = true,
                resetEmail = it.email.trim(),
                resetEmailError = null,
                resetSuccessMessage = null,
                resetErrorMessage = null
            )
        }
    }

    fun dismissForgotPasswordDialog() {
        _uiState.update {
            it.copy(
                showForgotPasswordDialog = false,
                isResetLoading = false,
                resetEmailError = null,
                resetSuccessMessage = null,
                resetErrorMessage = null
            )
        }
    }

    fun onResetEmailChange(value: String) {
        _uiState.update {
            it.copy(
                resetEmail = value,
                resetEmailError = null,
                resetErrorMessage = null,
                resetSuccessMessage = null
            )
        }
    }

    fun submitPasswordReset() {
        val current = _uiState.value
        if (current.isResetLoading) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isResetLoading = true,
                    resetEmailError = null,
                    resetErrorMessage = null,
                    resetSuccessMessage = null
                )
            }

            val outcome = sendPasswordResetUseCase(current.resetEmail)
            if (outcome.emailError != null) {
                _uiState.update {
                    it.copy(
                        isResetLoading = false,
                        resetEmailError = outcome.emailError
                    )
                }
                return@launch
            }

            when (val result = outcome.resetResult) {
                is PasswordResetResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isResetLoading = false,
                            resetSuccessMessage = result.message
                        )
                    }
                }
                is PasswordResetResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isResetLoading = false,
                            resetErrorMessage = result.message
                        )
                    }
                }
                null -> {
                    _uiState.update { it.copy(isResetLoading = false) }
                }
            }
        }
    }

    companion object {
        fun factory(appContainer: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return LoginViewModel(
                        attemptLoginUseCase = appContainer.attemptLoginUseCase,
                        sendPasswordResetUseCase = appContainer.sendPasswordResetUseCase
                    ) as T
                }
            }
    }
}
