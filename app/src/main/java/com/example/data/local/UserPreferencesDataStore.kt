package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.AccountMode
import com.example.domain.model.UserProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.userPrefsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "walking_together_user_prefs"
)

/**
 * Local preferences cache ONLY. Never stores passwords, password hashes, or raw auth tokens.
 * Session tokens are stored separately in [EncryptedBackendAuthTokenStore] using Android Keystore.
 */
class UserPreferencesDataStore(private val context: Context) {
    private object Keys {
        val USER_ID = stringPreferencesKey("user_id")
        val BACKEND_USER_ID = stringPreferencesKey("backend_user_id")
        val DISPLAY_NAME = stringPreferencesKey("display_name")
        val EMAIL = stringPreferencesKey("email")
        val EMAIL_VERIFIED = booleanPreferencesKey("email_verified")
        val BIO = stringPreferencesKey("bio")
        val FRIEND_CODE = stringPreferencesKey("friend_code")
        val LEGACY_PASSWORD_HASH = stringPreferencesKey("password_hash")
        val LEGACY_UID = stringPreferencesKey("firebase_uid")
        val LEGACY_PUSH_TOKEN = stringPreferencesKey("last_fcm_token")
        val ACCOUNT_MODE = stringPreferencesKey("account_mode")
        val WEIGHT_KG = floatPreferencesKey("weight_kg")
        val DAILY_GOAL_KM = floatPreferencesKey("daily_goal_km")
        val HAS_COMPLETED_ONBOARDING = booleanPreferencesKey("has_completed_onboarding")
        val PREFERRED_LOCALE = stringPreferencesKey("preferred_locale")
        val USERNAME = stringPreferencesKey("username")
        val LEGACY_AVATAR_URL = stringPreferencesKey("avatar_url")
        val LEGACY_AVATAR_THUMB_URL = stringPreferencesKey("avatar_thumb_url")
        val SHOW_ONLINE_STATUS = booleanPreferencesKey("show_online_status")
        val SHOW_LAST_SEEN = booleanPreferencesKey("show_last_seen")
    }

    val preferredLocaleFlow: Flow<String> = context.userPrefsDataStore.data.map { prefs ->
        com.example.i18n.AppLanguage.fromTag(prefs[Keys.PREFERRED_LOCALE]).tag
    }

    val userProfileFlow: Flow<UserProfile> = context.userPrefsDataStore.data.map { prefs ->
        val mode = runCatching {
            AccountMode.valueOf(prefs[Keys.ACCOUNT_MODE] ?: AccountMode.GUEST.name)
        }.getOrDefault(AccountMode.GUEST)
        val localeTag = com.example.i18n.AppLanguage.fromTag(prefs[Keys.PREFERRED_LOCALE]).tag
        val resolvedId = prefs[Keys.USER_ID]?.takeIf { it.isNotBlank() }
            ?: prefs[Keys.BACKEND_USER_ID]?.takeIf { it.isNotBlank() }
            ?: ""

        UserProfile(
            id = resolvedId,
            backendUserId = prefs[Keys.BACKEND_USER_ID] ?: resolvedId,
            username = prefs[Keys.USERNAME],
            displayName = prefs[Keys.DISPLAY_NAME]?.takeIf { it.isNotBlank() } ?: "Runner",
            email = prefs[Keys.EMAIL],
            emailVerified = prefs[Keys.EMAIL_VERIFIED] ?: false,
            bio = prefs[Keys.BIO],
            friendCode = prefs[Keys.FRIEND_CODE],
            accountMode = mode,
            weightKg = prefs[Keys.WEIGHT_KG] ?: 70f,
            dailyGoalKm = prefs[Keys.DAILY_GOAL_KM] ?: 5f,
            hasCompletedOnboarding = prefs[Keys.HAS_COMPLETED_ONBOARDING] ?: false,
            preferredLocale = localeTag,
            showOnlineStatus = prefs[Keys.SHOW_ONLINE_STATUS] ?: true,
            showLastSeen = prefs[Keys.SHOW_LAST_SEEN] ?: true
        )
    }

    /**
     * Removes any insecure or deprecated legacy keys saved by older builds.
     */
    suspend fun purgeLegacyKeys() {
        context.userPrefsDataStore.edit { prefs ->
            prefs.remove(Keys.LEGACY_PASSWORD_HASH)
            prefs.remove(Keys.LEGACY_UID)
            prefs.remove(Keys.LEGACY_PUSH_TOKEN)
            prefs.remove(Keys.LEGACY_AVATAR_URL)
            prefs.remove(Keys.LEGACY_AVATAR_THUMB_URL)
        }
    }

    suspend fun cacheAuthenticatedProfile(
        uid: String,
        email: String?,
        emailVerified: Boolean,
        displayName: String,
        weightKg: Float,
        dailyGoalKm: Float,
        bio: String? = null,
        friendCode: String? = null,
        backendUserId: String? = null,
        preferredLocale: String? = null,
        username: String? = null,
        showOnlineStatus: Boolean? = null,
        showLastSeen: Boolean? = null
    ) {
        val canonicalId = backendUserId?.takeIf { it.isNotBlank() } ?: uid
        context.userPrefsDataStore.edit { prefs ->
            prefs.remove(Keys.LEGACY_PASSWORD_HASH)
            prefs.remove(Keys.LEGACY_UID)
            prefs.remove(Keys.LEGACY_PUSH_TOKEN)
            prefs.remove(Keys.LEGACY_AVATAR_URL)
            prefs.remove(Keys.LEGACY_AVATAR_THUMB_URL)
            prefs[Keys.USER_ID] = canonicalId
            prefs[Keys.BACKEND_USER_ID] = canonicalId
            prefs[Keys.ACCOUNT_MODE] = AccountMode.EMAIL.name
            if (!email.isNullOrBlank()) prefs[Keys.EMAIL] = email.trim()
            prefs[Keys.EMAIL_VERIFIED] = emailVerified
            prefs[Keys.DISPLAY_NAME] = displayName.trim().ifEmpty { "Runner" }
            prefs[Keys.WEIGHT_KG] = weightKg.coerceIn(30f, 250f)
            prefs[Keys.DAILY_GOAL_KM] = dailyGoalKm.coerceIn(1f, 50f)
            if (bio != null) prefs[Keys.BIO] = bio.trim()
            if (!friendCode.isNullOrBlank()) prefs[Keys.FRIEND_CODE] = friendCode
            if (!username.isNullOrBlank()) prefs[Keys.USERNAME] = username.trim().lowercase()
            if (showOnlineStatus != null) prefs[Keys.SHOW_ONLINE_STATUS] = showOnlineStatus
            if (showLastSeen != null) prefs[Keys.SHOW_LAST_SEEN] = showLastSeen
            if (!preferredLocale.isNullOrBlank()) {
                val normalized = com.example.i18n.AppLanguage.normalizeTagOrNull(preferredLocale)
                if (normalized != null) {
                    prefs[Keys.PREFERRED_LOCALE] = normalized
                }
            }
            prefs[Keys.HAS_COMPLETED_ONBOARDING] = true
        }
    }

    suspend fun setPreferredLocale(localeTag: String) {
        val normalized = com.example.i18n.AppLanguage.fromTag(localeTag).tag
        context.userPrefsDataStore.edit { prefs ->
            prefs[Keys.PREFERRED_LOCALE] = normalized
        }
    }

    suspend fun updateProfile(
        displayName: String,
        weightKg: Float,
        dailyGoalKm: Float,
        bio: String? = null
    ) {
        context.userPrefsDataStore.edit { prefs ->
            prefs.remove(Keys.LEGACY_PASSWORD_HASH)
            prefs.remove(Keys.LEGACY_UID)
            prefs.remove(Keys.LEGACY_PUSH_TOKEN)
            prefs[Keys.DISPLAY_NAME] = displayName.trim().ifEmpty { "Runner" }
            prefs[Keys.WEIGHT_KG] = weightKg.coerceIn(30f, 250f)
            prefs[Keys.DAILY_GOAL_KM] = dailyGoalKm.coerceIn(1f, 50f)
            if (bio != null) prefs[Keys.BIO] = bio.trim()
        }
    }

    suspend fun continueAsGuest(displayName: String = "Guest Runner", weightKg: Float = 70f) {
        context.userPrefsDataStore.edit { prefs ->
            prefs.remove(Keys.LEGACY_PASSWORD_HASH)
            prefs.remove(Keys.LEGACY_UID)
            prefs.remove(Keys.LEGACY_PUSH_TOKEN)
            prefs.remove(Keys.USER_ID)
            prefs.remove(Keys.BACKEND_USER_ID)
            prefs.remove(Keys.EMAIL)
            prefs.remove(Keys.EMAIL_VERIFIED)
            prefs.remove(Keys.FRIEND_CODE)
            prefs[Keys.ACCOUNT_MODE] = AccountMode.GUEST.name
            prefs[Keys.DISPLAY_NAME] = displayName.trim().ifEmpty { "Guest Runner" }
            prefs[Keys.WEIGHT_KG] = weightKg.coerceIn(30f, 250f)
            prefs[Keys.HAS_COMPLETED_ONBOARDING] = true
        }
    }

    suspend fun clearSessionToGuest() {
        context.userPrefsDataStore.edit { prefs ->
            prefs.remove(Keys.LEGACY_PASSWORD_HASH)
            prefs.remove(Keys.LEGACY_UID)
            prefs.remove(Keys.LEGACY_PUSH_TOKEN)
            prefs.remove(Keys.USER_ID)
            prefs.remove(Keys.BACKEND_USER_ID)
            prefs.remove(Keys.EMAIL)
            prefs.remove(Keys.EMAIL_VERIFIED)
            prefs.remove(Keys.FRIEND_CODE)
            prefs.remove(Keys.BIO)
            prefs.remove(Keys.USERNAME)
            prefs.remove(Keys.LEGACY_AVATAR_URL)
            prefs.remove(Keys.LEGACY_AVATAR_THUMB_URL)
            prefs[Keys.ACCOUNT_MODE] = AccountMode.GUEST.name
        }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.userPrefsDataStore.edit { prefs ->
            prefs[Keys.HAS_COMPLETED_ONBOARDING] = completed
        }
    }
}
