package com.example.saferide.domain

import com.example.saferide.data.model.AuthResult
import com.example.saferide.data.model.AuthenticatedUser
import com.example.saferide.data.model.LoginRequest
import com.example.saferide.data.model.PasswordResetResult
import com.example.saferide.data.model.SignupRequest
import com.example.saferide.data.model.UserProfileResult
import com.example.saferide.data.model.UserProfileWriteResult
import com.example.saferide.data.repository.AuthRepository
import com.example.saferide.data.repository.UserProfileRepository
import com.example.saferide.utils.ValidationResult
import com.example.saferide.utils.ValidationUtils

/**
 * Validated login form outcome produced by [AttemptLoginUseCase].
 */
data class LoginAttemptOutcome(
    val emailError: String? = null,
    val passwordError: String? = null,
    val authResult: AuthResult? = null
) {
    val hasValidationErrors: Boolean
        get() = emailError != null || passwordError != null
}

/**
 * Validated signup form outcome produced by [AttemptSignupUseCase].
 */
data class SignupAttemptOutcome(
    val fullNameError: String? = null,
    val emailError: String? = null,
    val passwordError: String? = null,
    val confirmPasswordError: String? = null,
    val authResult: AuthResult? = null,
    val profileWriteResult: UserProfileWriteResult? = null
) {
    val hasValidationErrors: Boolean
        get() = fullNameError != null ||
            emailError != null ||
            passwordError != null ||
            confirmPasswordError != null
}

/**
 * Outcome of [SendPasswordResetUseCase].
 */
data class PasswordResetOutcome(
    val emailError: String? = null,
    val resetResult: PasswordResetResult? = null
)

/**
 * Validates login inputs and signs in through [AuthRepository].
 */
class AttemptLoginUseCase(
    private val authRepository: AuthRepository
) {
    suspend operator fun invoke(email: String, password: String): LoginAttemptOutcome {
        val emailError = (ValidationUtils.validateEmail(email) as? ValidationResult.Invalid)?.errorMessage
        val passwordError = (ValidationUtils.validatePassword(password) as? ValidationResult.Invalid)?.errorMessage

        if (emailError != null || passwordError != null) {
            return LoginAttemptOutcome(
                emailError = emailError,
                passwordError = passwordError
            )
        }

        val result = authRepository.signIn(
            LoginRequest(
                email = email.trim(),
                password = password
            )
        )
        return LoginAttemptOutcome(authResult = result)
    }
}

/**
 * Validates signup inputs, creates the Firebase Auth account, and saves the
 * rider profile (name, email, createdAt) to Cloud Firestore under `users/{uid}`.
 */
class AttemptSignupUseCase(
    private val authRepository: AuthRepository,
    private val userProfileRepository: UserProfileRepository
) {
    suspend operator fun invoke(
        fullName: String,
        email: String,
        password: String,
        confirmPassword: String
    ): SignupAttemptOutcome {
        val nameError = (ValidationUtils.validateFullName(fullName) as? ValidationResult.Invalid)?.errorMessage
        val emailError = (ValidationUtils.validateEmail(email) as? ValidationResult.Invalid)?.errorMessage
        val passwordError = (ValidationUtils.validatePassword(password) as? ValidationResult.Invalid)?.errorMessage
        val confirmError = (ValidationUtils.validateConfirmPassword(password, confirmPassword) as? ValidationResult.Invalid)?.errorMessage

        if (nameError != null || emailError != null || passwordError != null || confirmError != null) {
            return SignupAttemptOutcome(
                fullNameError = nameError,
                emailError = emailError,
                passwordError = passwordError,
                confirmPasswordError = confirmError
            )
        }

        val cleanName = fullName.trim()
        val cleanEmail = email.trim()
        val authResult = authRepository.signUp(
            SignupRequest(
                fullName = cleanName,
                email = cleanEmail,
                password = password
            )
        )

        if (authResult !is AuthResult.Success) {
            return SignupAttemptOutcome(authResult = authResult)
        }

        val writeResult = userProfileRepository.saveUserProfile(
            uid = authResult.user.uid,
            name = cleanName,
            email = cleanEmail
        )

        return SignupAttemptOutcome(
            authResult = authResult,
            profileWriteResult = writeResult
        )
    }
}

/**
 * Validates the reset email and triggers Firebase password reset email delivery.
 */
class SendPasswordResetUseCase(
    private val authRepository: AuthRepository
) {
    suspend operator fun invoke(email: String): PasswordResetOutcome {
        val emailError = (ValidationUtils.validateEmail(email) as? ValidationResult.Invalid)?.errorMessage
        if (emailError != null) {
            return PasswordResetOutcome(emailError = emailError)
        }
        return PasswordResetOutcome(
            resetResult = authRepository.sendPasswordReset(email.trim())
        )
    }
}

class GetCurrentUserUseCase(
    private val authRepository: AuthRepository
) {
    operator fun invoke(): AuthenticatedUser? = authRepository.getCurrentUser()
}

class LoadUserProfileUseCase(
    private val userProfileRepository: UserProfileRepository
) {
    suspend operator fun invoke(uid: String): UserProfileResult =
        userProfileRepository.getUserProfile(uid)
}

class SaveUserProfileUseCase(
    private val userProfileRepository: UserProfileRepository
) {
    suspend operator fun invoke(uid: String, name: String, email: String): UserProfileWriteResult =
        userProfileRepository.saveUserProfile(uid = uid, name = name, email = email)
}

class SignOutUseCase(
    private val authRepository: AuthRepository
) {
    operator fun invoke() = authRepository.signOut()
}
