package com.example.saferide.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.saferide.data.model.UserProfile
import com.example.saferide.data.model.UserProfileResult
import com.example.saferide.domain.AppContainer
import com.example.saferide.domain.GetCurrentUserUseCase
import com.example.saferide.domain.LoadUserProfileUseCase
import com.example.saferide.domain.SignOutUseCase
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Distinct session states ensuring Preview Mode can never be mistaken
 * for a real Firebase-authenticated session.
 */
sealed interface SessionMode {
    data object Loading : SessionMode
    data object Unauthenticated : SessionMode
    data object Preview : SessionMode
    data class Authenticated(
        val uid: String,
        val email: String?
    ) : SessionMode
}

data class SessionUiState(
    val mode: SessionMode = SessionMode.Loading,
    val userProfile: UserProfile? = null,
    val isProfileLoading: Boolean = false,
    val isProfileMissing: Boolean = false,
    val profileError: String? = null
) {
    val isAuthenticated: Boolean
        get() = mode is SessionMode.Authenticated

    val isPreviewMode: Boolean
        get() = mode is SessionMode.Preview
}

/**
 * Lifecycle-aware session controller restoring [FirebaseAuth.currentUser],
 * loading the Firestore user profile, and clearing user state on sign-out.
 */
class SessionViewModel(
    private val getCurrentUserUseCase: GetCurrentUserUseCase,
    private val loadUserProfileUseCase: LoadUserProfileUseCase,
    private val signOutUseCase: SignOutUseCase
) : ViewModel() {

    private val _uiState = MutableStateFlow(SessionUiState())
    val uiState: StateFlow<SessionUiState> = _uiState.asStateFlow()

    private var profileJob: Job? = null

    init {
        restoreSession()
    }

    fun restoreSession() {
        val currentUser = getCurrentUserUseCase()
        if (currentUser == null) {
            profileJob?.cancel()
            _uiState.value = SessionUiState(mode = SessionMode.Unauthenticated)
            return
        }

        _uiState.value = SessionUiState(
            mode = SessionMode.Authenticated(
                uid = currentUser.uid,
                email = currentUser.email
            ),
            isProfileLoading = true
        )
        fetchProfile(currentUser.uid)
    }

    fun onAuthenticated() {
        restoreSession()
    }

    fun enterPreviewMode() {
        profileJob?.cancel()
        val currentUser = getCurrentUserUseCase()
        if (currentUser != null) {
            // Never overwrite a real Firebase session with Preview Mode.
            restoreSession()
            return
        }
        _uiState.value = SessionUiState(
            mode = SessionMode.Preview,
            userProfile = null,
            isProfileLoading = false,
            isProfileMissing = false,
            profileError = null
        )
    }

    fun retryLoadProfile() {
        val authMode = _uiState.value.mode as? SessionMode.Authenticated ?: return
        fetchProfile(authMode.uid)
    }

    fun signOut() {
        profileJob?.cancel()
        signOutUseCase()
        _uiState.value = SessionUiState(
            mode = SessionMode.Unauthenticated,
            userProfile = null,
            isProfileLoading = false,
            isProfileMissing = false,
            profileError = null
        )
    }

    fun exitPreviewMode() {
        profileJob?.cancel()
        _uiState.value = SessionUiState(mode = SessionMode.Unauthenticated)
    }

    private fun fetchProfile(uid: String) {
        profileJob?.cancel()
        profileJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isProfileLoading = true,
                    isProfileMissing = false,
                    profileError = null
                )
            }
            when (val result = loadUserProfileUseCase(uid)) {
                is UserProfileResult.Success -> {
                    _uiState.update {
                        it.copy(
                            userProfile = result.profile,
                            isProfileLoading = false,
                            isProfileMissing = false,
                            profileError = null
                        )
                    }
                }
                UserProfileResult.Missing -> {
                    _uiState.update {
                        it.copy(
                            userProfile = null,
                            isProfileLoading = false,
                            isProfileMissing = true,
                            profileError = null
                        )
                    }
                }
                is UserProfileResult.Error -> {
                    _uiState.update {
                        it.copy(
                            userProfile = null,
                            isProfileLoading = false,
                            isProfileMissing = false,
                            profileError = result.message
                        )
                    }
                }
            }
        }
    }

    companion object {
        fun factory(appContainer: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return SessionViewModel(
                        getCurrentUserUseCase = appContainer.getCurrentUserUseCase,
                        loadUserProfileUseCase = appContainer.loadUserProfileUseCase,
                        signOutUseCase = appContainer.signOutUseCase
                    ) as T
                }
            }
    }
}
