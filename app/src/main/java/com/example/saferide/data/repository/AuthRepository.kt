package com.example.saferide.data.repository

import com.example.saferide.data.model.AuthResult
import com.example.saferide.data.model.AuthenticatedUser
import com.example.saferide.data.model.LoginRequest
import com.example.saferide.data.model.PasswordResetResult
import com.example.saferide.data.model.SignupRequest
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

/**
 * Contract for authentication operations.
 */
interface AuthRepository {
    fun getCurrentUser(): AuthenticatedUser?
    suspend fun signIn(request: LoginRequest): AuthResult
    suspend fun signUp(request: SignupRequest): AuthResult
    suspend fun sendPasswordReset(email: String): PasswordResetResult
    fun signOut()
}

/**
 * Firebase Authentication implementation backed by [FirebaseAuth].
 */
class FirebaseAuthRepository(
    private val firebaseAuth: FirebaseAuth
) : AuthRepository {

    override fun getCurrentUser(): AuthenticatedUser? {
        val user = firebaseAuth.currentUser ?: return null
        return AuthenticatedUser(
            uid = user.uid,
            email = user.email
        )
    }

    override suspend fun signIn(request: LoginRequest): AuthResult {
        return try {
            val result = firebaseAuth
                .signInWithEmailAndPassword(request.email, request.password)
                .await()
            val user = result.user
                ?: return AuthResult.Error("Sign-in did not return an authenticated user.")
            AuthResult.Success(AuthenticatedUser(uid = user.uid, email = user.email))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AuthResult.Error(mapAuthError(e))
        }
    }

    override suspend fun signUp(request: SignupRequest): AuthResult {
        return try {
            val result = firebaseAuth
                .createUserWithEmailAndPassword(request.email, request.password)
                .await()
            val user = result.user
                ?: return AuthResult.Error("Account creation did not return a user.")
            AuthResult.Success(AuthenticatedUser(uid = user.uid, email = user.email))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AuthResult.Error(mapAuthError(e))
        }
    }

    override suspend fun sendPasswordReset(email: String): PasswordResetResult {
        return try {
            firebaseAuth.sendPasswordResetEmail(email).await()
            PasswordResetResult.Success(
                "Password reset instructions were sent to $email if an account exists for it."
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            PasswordResetResult.Error(mapAuthError(e))
        }
    }

    override fun signOut() {
        firebaseAuth.signOut()
    }

    private fun mapAuthError(exception: Exception): String {
        return when (exception) {
            is FirebaseAuthWeakPasswordException ->
                "Password is too weak. Please use at least 6 characters."
            is FirebaseAuthUserCollisionException ->
                "An account with this email already exists. Please log in instead."
            is FirebaseAuthInvalidUserException ->
                "No SafeRide account was found with that email address."
            is FirebaseAuthInvalidCredentialsException -> {
                if (exception.errorCode == "ERROR_INVALID_EMAIL") {
                    "Please enter a valid email address."
                } else {
                    "Incorrect email or password. Please try again."
                }
            }
            is FirebaseNetworkException ->
                "Network error. Please check your internet connection and try again."
            is FirebaseTooManyRequestsException ->
                "Too many attempts. Please wait a moment before trying again."
            is FirebaseAuthException ->
                exception.localizedMessage ?: "Authentication failed. Please try again."
            else ->
                exception.localizedMessage ?: "An unexpected authentication error occurred."
        }
    }
}
