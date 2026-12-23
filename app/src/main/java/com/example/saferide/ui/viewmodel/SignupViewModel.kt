package com.example.saferide.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.saferide.data.model.AuthResult
import com.example.saferide.data.model.UserProfileWriteResult
import com.example.saferide.domain.AppContainer
import com.example.saferide.domain.AttemptSignupUseCase
import com.example.saferide.domain.SaveUserProfileUseCase
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SignupUiState(
    val fullName: String = "",
    val email: String = "",
    val password: String = "",
    val confirmPassword: String = "",
    val isPasswordVisible: Boolean = false,
    val isConfirmPasswordVisible: Boolean = false,
    val fullNameError: String? = null,
    val emailError: String? = null,
    val passwordError: String? = null,
    val confirmPasswordError: String? = null,
    val authError: String? = null,
    val profileSaveError: String? = null,
    val createdUidPendingProfile: String? = null,
    val successMessage: String? = null,
    val isLoading: Boolean = false,
    val signupSucceeded: Boolean = false
)

/**
 * ViewModel handling signup validation, Firebase Auth account creation,
 * and saving the rider profile to Cloud Firestore.
 */
class SignupViewModel(
    private val attemptSignupUseCase: AttemptSignupUseCase,
    private val saveUserProfileUseCase: SaveUserProfileUseCase
) : ViewModel() {

    private val _uiState = MutableStateFlow(SignupUiState())
    val uiState: StateFlow<SignupUiState> = _uiState.asStateFlow()

    fun onFullNameChange(value: String) {
        _uiState.update {
            it.copy(fullName = value, fullNameError = null, authError = null, profileSaveError = null)
        }
    }

    fun onEmailChange(value: String) {
        _uiState.update {
            it.copy(email = value, emailError = null, authError = null, profileSaveError = null)
        }
    }

    fun onPasswordChange(value: String) {
        _uiState.update {
            it.copy(password = value, passwordError = null, authError = null)
        }
    }

    fun onConfirmPasswordChange(value: String) {
        _uiState.update {
            it.copy(confirmPassword = value, confirmPasswordError = null, authError = null)
        }
    }

    fun togglePasswordVisibility() {
        _uiState.update { it.copy(isPasswordVisible = !it.isPasswordVisible) }
    }

    fun toggleConfirmPasswordVisibility() {
        _uiState.update { it.copy(isConfirmPasswordVisible = !it.isConfirmPasswordVisible) }
    }

    fun submitSignup() {
        val current = _uiState.value
        if (current.isLoading) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = true,
                    fullNameError = null,
                    emailError = null,
                    passwordError = null,
                    confirmPasswordError = null,
                    authError = null,
                    profileSaveError = null,
                    successMessage = null
                )
            }

            val outcome = attemptSignupUseCase(
                fullName = current.fullName,
                email = current.email,
                password = current.password,
                confirmPassword = current.confirmPassword
            )

            if (outcome.hasValidationErrors) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        fullNameError = outcome.fullNameError,
                        emailError = outcome.emailError,
                        passwordError = outcome.passwordError,
                        confirmPasswordError = outcome.confirmPasswordError
                    )
                }
                return@launch
            }

            when (val authResult = outcome.authResult) {
                is AuthResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            authError = authResult.message
                        )
                    }
                }
                is AuthResult.Success -> {
                    when (val writeResult = outcome.profileWriteResult) {
                        UserProfileWriteResult.Success -> {
                            _uiState.update {
                                it.copy(
                                    isLoading = false,
                                    password = "",
                                    confirmPassword = "",
                                    createdUidPendingProfile = null,
                                    successMessage = "Account created! Signing you in..."
                                )
                            }
                            delay(650L)
                            _uiState.update { it.copy(signupSucceeded = true) }
                        }
                        is UserProfileWriteResult.Error -> {
                            _uiState.update {
                                it.copy(
                                    isLoading = false,
                                    password = "",
                                    confirmPassword = "",
                                    createdUidPendingProfile = authResult.user.uid,
                                    profileSaveError = "Account created, but saving your profile failed: ${writeResult.message}"
                                )
                            }
                        }
                        null -> {
                            _uiState.update { it.copy(isLoading = false) }
                        }
                    }
                }
                null -> {
                    _uiState.update { it.copy(isLoading = false) }
                }
            }
        }
    }

    fun retrySaveProfile() {
        val current = _uiState.value
        val uid = current.createdUidPendingProfile ?: return
        if (current.isLoading) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(isLoading = true, profileSaveError = null, successMessage = null)
            }
            when (val result = saveUserProfileUseCase(uid, current.fullName, current.email)) {
                UserProfileWriteResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            createdUidPendingProfile = null,
                            successMessage = "Profile saved! Opening Home..."
                        )
                    }
                    delay(600L)
                    _uiState.update { it.copy(signupSucceeded = true) }
                }
                is UserProfileWriteResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            profileSaveError = result.message
                        )
                    }
                }
            }
        }
    }

    fun continueWithoutSavingProfile() {
        _uiState.update {
            it.copy(
                createdUidPendingProfile = null,
                profileSaveError = null,
                signupSucceeded = true
            )
        }
    }

    fun onSignupNavigationConsumed() {
        _uiState.update { it.copy(signupSucceeded = false, successMessage = null) }
    }

    companion object {
        fun factory(appContainer: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return SignupViewModel(
                        attemptSignupUseCase = appContainer.attemptSignupUseCase,
                        saveUserProfileUseCase = appContainer.saveUserProfileUseCase
                    ) as T
                }
            }
    }
}
