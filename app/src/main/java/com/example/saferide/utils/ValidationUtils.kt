package com.example.saferide.utils

/**
 * Result of validating a single form input field.
 */
sealed interface ValidationResult {
    data object Valid : ValidationResult
    data class Invalid(val errorMessage: String) : ValidationResult
}

/**
 * Pure Kotlin input validation helpers for authentication forms.
 * Kept independent of Android framework classes so they can be unit-tested on the JVM.
 */
object ValidationUtils {

    private val EMAIL_REGEX = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
    private const val MIN_PASSWORD_LENGTH = 6
    private const val MIN_NAME_LENGTH = 2

    fun validateFullName(fullName: String): ValidationResult {
        val trimmed = fullName.trim()
        return when {
            trimmed.isEmpty() -> ValidationResult.Invalid("Full name is required.")
            trimmed.length < MIN_NAME_LENGTH -> {
                ValidationResult.Invalid("Full name must be at least $MIN_NAME_LENGTH characters.")
            }
            else -> ValidationResult.Valid
        }
    }

    fun validateEmail(email: String): ValidationResult {
        val trimmed = email.trim()
        return when {
            trimmed.isEmpty() -> ValidationResult.Invalid("Email address is required.")
            !EMAIL_REGEX.matches(trimmed) -> {
                ValidationResult.Invalid("Enter a valid email address (e.g. rider@example.com).")
            }
            else -> ValidationResult.Valid
        }
    }

    fun validatePassword(password: String): ValidationResult {
        return when {
            password.isEmpty() -> ValidationResult.Invalid("Password is required.")
            password.length < MIN_PASSWORD_LENGTH -> {
                ValidationResult.Invalid(
                    "Password must be at least $MIN_PASSWORD_LENGTH characters."
                )
            }
            else -> ValidationResult.Valid
        }
    }

    fun validateConfirmPassword(password: String, confirmPassword: String): ValidationResult {
        return when {
            confirmPassword.isEmpty() -> ValidationResult.Invalid("Please confirm your password.")
            password != confirmPassword -> ValidationResult.Invalid("Passwords do not match.")
            else -> ValidationResult.Valid
        }
    }
}
