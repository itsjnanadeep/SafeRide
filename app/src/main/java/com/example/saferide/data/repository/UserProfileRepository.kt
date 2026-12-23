package com.example.saferide.data.repository

import com.example.saferide.data.model.UserProfile
import com.example.saferide.data.model.UserProfileResult
import com.example.saferide.data.model.UserProfileWriteResult
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

/**
 * Contract for persisting and reading rider profiles in Cloud Firestore.
 */
interface UserProfileRepository {
    suspend fun saveUserProfile(uid: String, name: String, email: String): UserProfileWriteResult
    suspend fun getUserProfile(uid: String): UserProfileResult
}

/**
 * Cloud Firestore implementation storing rider profiles under `users/{uid}`.
 */
class FirestoreUserProfileRepository(
    private val firestore: FirebaseFirestore
) : UserProfileRepository {

    override suspend fun saveUserProfile(
        uid: String,
        name: String,
        email: String
    ): UserProfileWriteResult {
        return try {
            val profileData = hashMapOf(
                FIELD_NAME to name.trim(),
                FIELD_EMAIL to email.trim(),
                FIELD_CREATED_AT to FieldValue.serverTimestamp()
            )
            firestore
                .collection(COLLECTION_USERS)
                .document(uid)
                .set(profileData)
                .await()
            UserProfileWriteResult.Success
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            UserProfileWriteResult.Error(mapFirestoreError(e, isWrite = true))
        }
    }

    override suspend fun getUserProfile(uid: String): UserProfileResult {
        return try {
            val snapshot = firestore
                .collection(COLLECTION_USERS)
                .document(uid)
                .get()
                .await()

            if (!snapshot.exists()) {
                return UserProfileResult.Missing
            }

            val name = snapshot.getString(FIELD_NAME).orEmpty()
            val email = snapshot.getString(FIELD_EMAIL).orEmpty()
            val createdAtMillis = snapshot.getTimestamp(FIELD_CREATED_AT)?.toDate()?.time

            UserProfileResult.Success(
                UserProfile(
                    uid = snapshot.id,
                    name = name,
                    email = email,
                    createdAtMillis = createdAtMillis
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            UserProfileResult.Error(mapFirestoreError(e, isWrite = false))
        }
    }

    private fun mapFirestoreError(exception: Exception, isWrite: Boolean): String {
        return when (exception) {
            is FirebaseFirestoreException -> when (exception.code) {
                FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                    "Firestore permission denied. Please verify your Firestore security rules allow signed-in users to access their own profile."
                FirebaseFirestoreException.Code.UNAVAILABLE ->
                    "Cloud Firestore is currently unavailable. Check your internet connection and try again."
                else ->
                    exception.localizedMessage
                        ?: if (isWrite) "Failed to save profile to Firestore." else "Failed to load profile from Firestore."
            }
            is FirebaseNetworkException ->
                "Network error while contacting Cloud Firestore."
            else ->
                exception.localizedMessage
                    ?: if (isWrite) "Failed to save profile." else "Failed to load profile."
        }
    }

    private companion object {
        const val COLLECTION_USERS = "users"
        const val FIELD_NAME = "name"
        const val FIELD_EMAIL = "email"
        const val FIELD_CREATED_AT = "createdAt"
    }
}
