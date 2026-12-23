package com.example.saferide

import com.example.saferide.data.model.AuthResult
import com.example.saferide.data.model.AuthenticatedUser
import com.example.saferide.data.model.LoginRequest
import com.example.saferide.data.model.PasswordResetResult
import com.example.saferide.data.model.RideTrackingState
import com.example.saferide.data.model.SensorConnectionState
import com.example.saferide.data.model.SignupRequest
import com.example.saferide.data.model.UserProfile
import com.example.saferide.data.model.UserProfileResult
import com.example.saferide.data.model.UserProfileWriteResult
import com.example.saferide.data.repository.AuthRepository
import com.example.saferide.data.repository.LocalSafetyRepository
import com.example.saferide.data.repository.UserProfileRepository
import com.example.saferide.domain.AttemptLoginUseCase
import com.example.saferide.domain.AttemptSignupUseCase
import com.example.saferide.domain.GetCurrentUserUseCase
import com.example.saferide.domain.GetHomeDashboardUseCase
import com.example.saferide.domain.LoadUserProfileUseCase
import com.example.saferide.domain.SendPasswordResetUseCase
import com.example.saferide.domain.SignOutUseCase
import com.example.saferide.ui.viewmodel.SessionMode
import com.example.saferide.ui.viewmodel.SessionViewModel
import com.example.saferide.utils.ValidationResult
import com.example.saferide.utils.ValidationUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeRideMilestoneOneTest {

    private class FakeAuthRepository : AuthRepository {
        var activeUser: AuthenticatedUser? = null
        var nextSignInResult: AuthResult = AuthResult.Success(
            AuthenticatedUser(uid = "uid-1", email = "rider@example.com")
        )
        var nextSignUpResult: AuthResult = AuthResult.Success(
            AuthenticatedUser(uid = "uid-2", email = "alex@example.com")
        )
        var nextResetResult: PasswordResetResult = PasswordResetResult.Success("Sent")
        var signInCalls = 0
        var signUpCalls = 0
        var signOutCalls = 0

        override fun getCurrentUser(): AuthenticatedUser? = activeUser

        override suspend fun signIn(request: LoginRequest): AuthResult {
            signInCalls++
            if (nextSignInResult is AuthResult.Success) {
                activeUser = (nextSignInResult as AuthResult.Success).user
            }
            return nextSignInResult
        }

        override suspend fun signUp(request: SignupRequest): AuthResult {
            signUpCalls++
            if (nextSignUpResult is AuthResult.Success) {
                activeUser = (nextSignUpResult as AuthResult.Success).user
            }
            return nextSignUpResult
        }

        override suspend fun sendPasswordReset(email: String): PasswordResetResult = nextResetResult

        override fun signOut() {
            signOutCalls++
            activeUser = null
        }
    }

    private class FakeUserProfileRepository : UserProfileRepository {
        val savedProfiles = mutableMapOf<String, UserProfile>()
        var nextWriteResult: UserProfileWriteResult = UserProfileWriteResult.Success
        var nextReadResult: UserProfileResult? = null

        override suspend fun saveUserProfile(
            uid: String,
            name: String,
            email: String
        ): UserProfileWriteResult {
            if (nextWriteResult is UserProfileWriteResult.Success) {
                savedProfiles[uid] = UserProfile(uid = uid, name = name, email = email)
            }
            return nextWriteResult
        }

        override suspend fun getUserProfile(uid: String): UserProfileResult {
            nextReadResult?.let { return it }
            val profile = savedProfiles[uid] ?: return UserProfileResult.Missing
            return UserProfileResult.Success(profile)
        }
    }

    private val getHomeDashboardUseCase = GetHomeDashboardUseCase(LocalSafetyRepository())

    @Test
    fun `validateEmail rejects empty and malformed emails`() {
        assertTrue(ValidationUtils.validateEmail("") is ValidationResult.Invalid)
        assertTrue(ValidationUtils.validateEmail("not-an-email") is ValidationResult.Invalid)
        assertTrue(ValidationUtils.validateEmail("rider@domain") is ValidationResult.Invalid)
        assertTrue(ValidationUtils.validateEmail("rider@saferide.com") is ValidationResult.Valid)
    }

    @Test
    fun `validatePassword enforces minimum length`() {
        assertTrue(ValidationUtils.validatePassword("") is ValidationResult.Invalid)
        assertTrue(ValidationUtils.validatePassword("12345") is ValidationResult.Invalid)
        assertTrue(ValidationUtils.validatePassword("123456") is ValidationResult.Valid)
    }

    @Test
    fun `validateConfirmPassword requires matching passwords`() {
        assertTrue(
            ValidationUtils.validateConfirmPassword("secret1", "secret2") is ValidationResult.Invalid
        )
        assertTrue(
            ValidationUtils.validateConfirmPassword("secret1", "secret1") is ValidationResult.Valid
        )
    }

    @Test
    fun `login with invalid inputs returns field errors and does not call repository`() = runBlocking {
        val authRepo = FakeAuthRepository()
        val useCase = AttemptLoginUseCase(authRepo)

        val outcome = useCase(email = "bad", password = "123")
        assertTrue(outcome.hasValidationErrors)
        assertNotNull(outcome.emailError)
        assertNotNull(outcome.passwordError)
        assertNull(outcome.authResult)
        assertEquals(0, authRepo.signInCalls)
    }

    @Test
    fun `login with valid inputs delegates to repository and returns success`() = runBlocking {
        val authRepo = FakeAuthRepository()
        val useCase = AttemptLoginUseCase(authRepo)

        val outcome = useCase(email = " rider@example.com ", password = "password123")
        assertFalse(outcome.hasValidationErrors)
        assertEquals(1, authRepo.signInCalls)
        assertTrue(outcome.authResult is AuthResult.Success)
    }

    @Test
    fun `signup with mismatched passwords returns confirmPassword error without creating account`() = runBlocking {
        val authRepo = FakeAuthRepository()
        val profileRepo = FakeUserProfileRepository()
        val useCase = AttemptSignupUseCase(authRepo, profileRepo)

        val outcome = useCase(
            fullName = "Alex Rider",
            email = "alex@example.com",
            password = "password123",
            confirmPassword = "password456"
        )
        assertTrue(outcome.hasValidationErrors)
        assertNotNull(outcome.confirmPasswordError)
        assertEquals(0, authRepo.signUpCalls)
        assertTrue(profileRepo.savedProfiles.isEmpty())
    }

    @Test
    fun `signup with valid inputs creates auth user and saves trimmed profile without password`() = runBlocking {
        val authRepo = FakeAuthRepository()
        val profileRepo = FakeUserProfileRepository()
        val useCase = AttemptSignupUseCase(authRepo, profileRepo)

        val outcome = useCase(
            fullName = " Alex Rider ",
            email = " alex@example.com ",
            password = "password123",
            confirmPassword = "password123"
        )
        assertFalse(outcome.hasValidationErrors)
        assertTrue(outcome.authResult is AuthResult.Success)
        assertTrue(outcome.profileWriteResult is UserProfileWriteResult.Success)
        val saved = profileRepo.savedProfiles["uid-2"]
        assertNotNull(saved)
        assertEquals("Alex Rider", saved?.name)
        assertEquals("alex@example.com", saved?.email)
    }

    @Test
    fun `signup surfaces firestore error when profile write fails`() = runBlocking {
        val authRepo = FakeAuthRepository()
        val profileRepo = FakeUserProfileRepository().apply {
            nextWriteResult = UserProfileWriteResult.Error("Permission denied")
        }
        val useCase = AttemptSignupUseCase(authRepo, profileRepo)

        val outcome = useCase(
            fullName = "Alex Rider",
            email = "alex@example.com",
            password = "password123",
            confirmPassword = "password123"
        )
        assertTrue(outcome.authResult is AuthResult.Success)
        assertTrue(outcome.profileWriteResult is UserProfileWriteResult.Error)
    }

    @Test
    fun `password reset validates email before calling repository`() = runBlocking {
        val authRepo = FakeAuthRepository()
        val useCase = SendPasswordResetUseCase(authRepo)

        val invalidOutcome = useCase("not-an-email")
        assertNotNull(invalidOutcome.emailError)
        assertNull(invalidOutcome.resetResult)

        val validOutcome = useCase("rider@example.com")
        assertNull(validOutcome.emailError)
        assertTrue(validOutcome.resetResult is PasswordResetResult.Success)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `session viewModel restores persisted user loads profile and clears state on signOut`() {
        val dispatcher = UnconfinedTestDispatcher()
        Dispatchers.setMain(dispatcher)
        try {
            val authRepo = FakeAuthRepository().apply {
                activeUser = AuthenticatedUser(uid = "uid-1", email = "rider@example.com")
            }
            val profileRepo = FakeUserProfileRepository().apply {
                savedProfiles["uid-1"] = UserProfile(
                    uid = "uid-1",
                    name = "Alex Rivera",
                    email = "rider@example.com",
                    createdAtMillis = 1_700_000_000_000L
                )
            }
            val viewModel = SessionViewModel(
                getCurrentUserUseCase = GetCurrentUserUseCase(authRepo),
                loadUserProfileUseCase = LoadUserProfileUseCase(profileRepo),
                signOutUseCase = SignOutUseCase(authRepo)
            )

            val loaded = viewModel.uiState.value
            assertTrue(loaded.isAuthenticated)
            assertFalse(loaded.isPreviewMode)
            assertEquals("Alex Rivera", loaded.userProfile?.name)

            viewModel.signOut()
            val signedOut = viewModel.uiState.value
            assertEquals(SessionMode.Unauthenticated, signedOut.mode)
            assertNull(signedOut.userProfile)
            assertNull(signedOut.profileError)
            assertFalse(signedOut.isProfileMissing)
            assertEquals(1, authRepo.signOutCalls)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `session viewModel handles missing profile and keeps preview mode separate from auth`() {
        val dispatcher = UnconfinedTestDispatcher()
        Dispatchers.setMain(dispatcher)
        try {
            val authRepo = FakeAuthRepository()
            val profileRepo = FakeUserProfileRepository()
            val viewModel = SessionViewModel(
                getCurrentUserUseCase = GetCurrentUserUseCase(authRepo),
                loadUserProfileUseCase = LoadUserProfileUseCase(profileRepo),
                signOutUseCase = SignOutUseCase(authRepo)
            )

            assertEquals(SessionMode.Unauthenticated, viewModel.uiState.value.mode)

            viewModel.enterPreviewMode()
            assertTrue(viewModel.uiState.value.isPreviewMode)
            assertFalse(viewModel.uiState.value.isAuthenticated)
            assertNull(viewModel.uiState.value.userProfile)

            // Simulate persisted Firebase user without Firestore document
            authRepo.activeUser = AuthenticatedUser(uid = "uid-missing", email = "no-doc@example.com")
            viewModel.restoreSession()
            assertTrue(viewModel.uiState.value.isAuthenticated)
            assertTrue(viewModel.uiState.value.isProfileMissing)
            assertNull(viewModel.uiState.value.userProfile)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `home dashboard defaults to disconnected gps and inactive ride tracking`() {
        val dashboard = getHomeDashboardUseCase()
        assertEquals(SensorConnectionState.NOT_CONNECTED, dashboard.gpsStatus)
        assertEquals(RideTrackingState.INACTIVE_NOT_CONNECTED, dashboard.rideStatus)
        assertTrue(dashboard.safetyTips.isNotEmpty())
    }
}
