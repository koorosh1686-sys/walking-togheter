package com.example.data.remote

import android.util.Log
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

data class FirestoreUserProfileDoc(
    val uid: String = "",
    val displayName: String = "Runner",
    val email: String? = null,
    val bio: String? = null,
    val photoUrl: String? = null,
    val friendCode: String? = null,
    val weightKg: Double = 70.0,
    val dailyGoalKm: Double = 5.0,
    val totalDistanceMeters: Double = 0.0,
    val totalWins: Int = 0,
    val level: Int = 1,
    val totalCalories: Double = 0.0,
    val racesCompleted: Int = 0,
    val preferredLocale: String? = null
)

/**
 * Syncs authenticated user profile documents with the project's existing
 * Cloud Firestore `(default)` database in `europe-west3`.
 * Never writes passwords or secrets to Firestore.
 */
class FirestoreProfileRepository(
    private val firestoreProvider: () -> FirebaseFirestore = { FirebaseFirestore.getInstance() }
) {
    private val usersCollection by lazy { firestoreProvider().collection("users") }

    suspend fun fetchProfile(uid: String): Result<FirestoreUserProfileDoc?> {
        if (uid.isBlank()) return Result.failure(IllegalArgumentException("Missing user UID"))
        return try {
            val snap = usersCollection.document(uid).get().await()
            if (!snap.exists()) return Result.success(null)
            val doc = FirestoreUserProfileDoc(
                uid = snap.getString("uid") ?: uid,
                displayName = snap.getString("displayName") ?: "Runner",
                email = snap.getString("email"),
                bio = snap.getString("bio"),
                photoUrl = snap.getString("photoUrl"),
                friendCode = snap.getString("friendCode"),
                weightKg = (snap.get("weightKg") as? Number)?.toDouble() ?: 70.0,
                dailyGoalKm = (snap.get("dailyGoalKm") as? Number)?.toDouble() ?: 5.0,
                totalDistanceMeters = (snap.get("totalDistanceMeters") as? Number)?.toDouble() ?: 0.0,
                totalWins = (snap.get("totalWins") as? Number)?.toInt() ?: 0,
                level = (snap.get("level") as? Number)?.toInt() ?: 1,
                totalCalories = (snap.get("totalCalories") as? Number)?.toDouble() ?: 0.0,
                racesCompleted = (snap.get("racesCompleted") as? Number)?.toInt() ?: 0,
                preferredLocale = com.example.i18n.AppLanguage.normalizeTagOrNull(snap.getString("preferredLocale"))
            )
            Result.success(doc)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w(TAG, "fetchProfile failed for $uid: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun upsertProfile(
        uid: String,
        displayName: String,
        email: String?,
        weightKg: Float,
        dailyGoalKm: Float,
        bio: String? = null,
        friendCode: String? = null,
        preferredLocale: String? = null,
        isNewAccount: Boolean = false
    ): Result<Unit> {
        if (uid.isBlank()) return Result.failure(IllegalArgumentException("Missing user UID"))
        val safeName = displayName.trim().take(80).ifEmpty { "Runner" }
        val payload = mutableMapOf<String, Any?>(
            "uid" to uid,
            "displayName" to safeName,
            "weightKg" to weightKg.coerceIn(20f, 300f).toDouble(),
            "dailyGoalKm" to dailyGoalKm.coerceIn(1f, 100f).toDouble(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (!email.isNullOrBlank()) payload["email"] = email.trim().take(255)
        if (!bio.isNullOrBlank()) payload["bio"] = bio.trim().take(300)
        if (!friendCode.isNullOrBlank()) payload["friendCode"] = friendCode.trim().take(20)
        com.example.i18n.AppLanguage.normalizeTagOrNull(preferredLocale)?.let {
            payload["preferredLocale"] = it
        }
        if (isNewAccount) {
            payload["createdAt"] = FieldValue.serverTimestamp()
            payload["totalDistanceMeters"] = 0.0
            payload["totalWins"] = 0
            payload["level"] = 1
            payload["totalCalories"] = 0.0
            payload["racesCompleted"] = 0
        }

        val cleaned = payload.filterValues { it != null }
        return try {
            usersCollection.document(uid).set(cleaned, SetOptions.merge()).await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w(TAG, "upsertProfile failed for $uid: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun deleteProfile(uid: String): Result<Unit> {
        if (uid.isBlank()) return Result.success(Unit)
        return try {
            usersCollection.document(uid).delete().await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w(TAG, "deleteProfile failed for $uid: ${e.message}")
            Result.failure(e)
        }
    }

    companion object {
        private const val TAG = "FirestoreProfileRepo"
    }
}
