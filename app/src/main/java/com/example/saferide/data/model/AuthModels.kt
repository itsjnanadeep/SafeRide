package com.example.saferide.data.model

/**
 * Credentials submitted from the Login screen.
 */
data class LoginRequest(
    val email: String,
    val password: String
)

/**
 * Registration details submitted from the Signup screen.
 */
data class SignupRequest(
    val fullName: String,
    val email: String,
    val password: String
)

/**
 * Lightweight representation of the currently signed-in Firebase Auth user.
 */
data class AuthenticatedUser(
    val uid: String,
    val email: String?
)

/**
 * Rider profile stored in Cloud Firestore under `users/{uid}`.
 * Passwords are never stored here.
 */
data class UserProfile(
    val uid: String,
    val name: String,
    val email: String,
    val createdAtMillis: Long? = null
)

/**
 * Result of an email/password Firebase Authentication call.
 */
sealed interface AuthResult {
    data class Success(val user: AuthenticatedUser) : AuthResult
    data class Error(val message: String) : AuthResult
}

/**
 * Result of a password reset email request.
 */
sealed interface PasswordResetResult {
    data class Success(val message: String) : PasswordResetResult
    data class Error(val message: String) : PasswordResetResult
}

/**
 * Result of reading a rider profile document from Cloud Firestore.
 */
sealed interface UserProfileResult {
    data class Success(val profile: UserProfile) : UserProfileResult
    data object Missing : UserProfileResult
    data class Error(val message: String) : UserProfileResult
}

/**
 * Result of writing a rider profile document to Cloud Firestore.
 */
sealed interface UserProfileWriteResult {
    data object Success : UserProfileWriteResult
    data class Error(val message: String) : UserProfileWriteResult
}
