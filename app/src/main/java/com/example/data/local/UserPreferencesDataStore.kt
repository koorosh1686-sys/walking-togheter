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

class UserPreferencesDataStore(private val context: Context) {
    private object Keys {
        val DISPLAY_NAME = stringPreferencesKey("display_name")
        val EMAIL = stringPreferencesKey("email")
        val PASSWORD_HASH = stringPreferencesKey("password_hash")
        val ACCOUNT_MODE = stringPreferencesKey("account_mode")
        val WEIGHT_KG = floatPreferencesKey("weight_kg")
        val DAILY_GOAL_KM = floatPreferencesKey("daily_goal_km")
        val HAS_COMPLETED_ONBOARDING = booleanPreferencesKey("has_completed_onboarding")
    }

    val userProfileFlow: Flow<UserProfile> = context.userPrefsDataStore.data.map { prefs ->
        val mode = runCatching {
            AccountMode.valueOf(prefs[Keys.ACCOUNT_MODE] ?: AccountMode.GUEST.name)
        }.getOrDefault(AccountMode.GUEST)

        UserProfile(
            id = if (mode == AccountMode.EMAIL && !prefs[Keys.EMAIL].isNullOrBlank()) {
                "user_${prefs[Keys.EMAIL].hashCode()}"
            } else {
                "guest_runner_local"
            },
            displayName = prefs[Keys.DISPLAY_NAME]?.takeIf { it.isNotBlank() } ?: "Alex Runner",
            email = prefs[Keys.EMAIL],
            accountMode = mode,
            weightKg = prefs[Keys.WEIGHT_KG] ?: 70f,
            dailyGoalKm = prefs[Keys.DAILY_GOAL_KM] ?: 5f,
            hasCompletedOnboarding = prefs[Keys.HAS_COMPLETED_ONBOARDING] ?: false
        )
    }

    suspend fun updateProfile(
        displayName: String,
        weightKg: Float,
        dailyGoalKm: Float
    ) {
        context.userPrefsDataStore.edit { prefs ->
            prefs[Keys.DISPLAY_NAME] = displayName.trim().ifEmpty { "Alex Runner" }
            prefs[Keys.WEIGHT_KG] = weightKg.coerceIn(30f, 250f)
            prefs[Keys.DAILY_GOAL_KM] = dailyGoalKm.coerceIn(1f, 50f)
        }
    }

    suspend fun signInWithEmail(email: String, displayName: String) {
        context.userPrefsDataStore.edit { prefs ->
            prefs[Keys.EMAIL] = email.trim()
            prefs[Keys.ACCOUNT_MODE] = AccountMode.EMAIL.name
            if (displayName.isNotBlank()) {
                prefs[Keys.DISPLAY_NAME] = displayName.trim()
            }
            prefs[Keys.HAS_COMPLETED_ONBOARDING] = true
        }
    }

    suspend fun registerAccount(
        displayName: String,
        email: String,
        password: String,
        weightKg: Float,
        dailyGoalKm: Float
    ) {
        context.userPrefsDataStore.edit { prefs ->
            prefs[Keys.DISPLAY_NAME] = displayName.trim().ifEmpty { "Runner" }
            prefs[Keys.EMAIL] = email.trim()
            prefs[Keys.PASSWORD_HASH] = password.hashCode().toString()
            prefs[Keys.ACCOUNT_MODE] = AccountMode.EMAIL.name
            prefs[Keys.WEIGHT_KG] = weightKg.coerceIn(30f, 250f)
            prefs[Keys.DAILY_GOAL_KM] = dailyGoalKm.coerceIn(1f, 50f)
            prefs[Keys.HAS_COMPLETED_ONBOARDING] = true
        }
    }

    suspend fun continueAsGuest(displayName: String = "Guest Runner", weightKg: Float = 70f) {
        context.userPrefsDataStore.edit { prefs ->
            prefs.remove(Keys.EMAIL)
            prefs.remove(Keys.PASSWORD_HASH)
            prefs[Keys.ACCOUNT_MODE] = AccountMode.GUEST.name
            prefs[Keys.DISPLAY_NAME] = displayName.trim().ifEmpty { "Guest Runner" }
            prefs[Keys.WEIGHT_KG] = weightKg.coerceIn(30f, 250f)
            prefs[Keys.HAS_COMPLETED_ONBOARDING] = true
        }
    }

    suspend fun switchToGuestMode() {
        context.userPrefsDataStore.edit { prefs ->
            prefs.remove(Keys.EMAIL)
            prefs.remove(Keys.PASSWORD_HASH)
            prefs[Keys.ACCOUNT_MODE] = AccountMode.GUEST.name
        }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.userPrefsDataStore.edit { prefs ->
            prefs[Keys.HAS_COMPLETED_ONBOARDING] = completed
        }
    }
}
