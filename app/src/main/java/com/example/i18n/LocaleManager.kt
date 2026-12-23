package com.example.i18n

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.AssetManager
import android.content.res.Configuration
import android.content.res.Resources
import android.os.LocaleList
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import java.util.Locale

val LocalAppLanguage = staticCompositionLocalOf { AppLanguage.ENGLISH }

/**
 * ContextWrapper that preserves the underlying Activity/ContextWrapper chain
 * (so ActivityResultRegistryOwner, startActivity, findActivity, etc. keep working)
 * while serving localized Resources and Assets for the selected app language.
 */
private class LocalizedResourcesContextWrapper(
    base: Context,
    private val localizedResourcesContext: Context
) : ContextWrapper(base) {
    override fun getResources(): Resources = localizedResourcesContext.resources
    override fun getAssets(): AssetManager = localizedResourcesContext.assets
}

tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Wraps the Compose hierarchy with a localized Context, Configuration, LayoutDirection,
 * and LocalAppLanguage so changing languages updates all strings and RTL/LTR direction
 * immediately without recreating the Activity, logging out, or interrupting tracking.
 */
@Composable
fun ProvideAppLanguage(
    language: AppLanguage,
    content: @Composable () -> Unit
) {
    val baseContext = LocalContext.current
    val baseConfiguration = LocalConfiguration.current
    val activityResultRegistryOwner = LocalActivityResultRegistryOwner.current

    val localizedConfiguration = remember(baseConfiguration, language) {
        LocaleManager.buildLocalizedConfiguration(baseConfiguration, language)
    }
    val localizedContext = remember(baseContext, language, localizedConfiguration) {
        val configContext = LocaleManager.createLocalizedContext(baseContext, language, baseConfiguration)
        LocalizedResourcesContextWrapper(baseContext, configContext)
    }
    val layoutDirection = if (language.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr

    val providers = buildList {
        add(LocalAppLanguage provides language)
        add(LocalConfiguration provides localizedConfiguration)
        add(LocalContext provides localizedContext)
        add(LocalLayoutDirection provides layoutDirection)
        if (activityResultRegistryOwner != null) {
            add(LocalActivityResultRegistryOwner provides activityResultRegistryOwner)
        }
    }

    CompositionLocalProvider(
        values = providers.toTypedArray(),
        content = content
    )
}

/**
 * Centralized locale utility for Context wrapping (Services, FCM, dialogs),
 * current active language tracking, and locale-aware number/date/time formatting.
 */
object LocaleManager {
    @Volatile
    var currentLanguage: AppLanguage = AppLanguage.ENGLISH

    fun buildLocalizedConfiguration(
        baseConfig: Configuration,
        language: AppLanguage
    ): Configuration {
        val locale = language.toLocale()
        return Configuration(baseConfig).apply {
            setLocale(locale)
            setLocales(LocaleList(locale))
            setLayoutDirection(locale)
        }
    }

    fun createLocalizedContext(
        baseContext: Context,
        language: AppLanguage = currentLanguage,
        baseConfig: Configuration = baseContext.resources.configuration
    ): Context {
        val config = buildLocalizedConfiguration(baseConfig, language)
        return baseContext.createConfigurationContext(config)
    }

    fun formatDecimal(value: Double, fractionDigits: Int, language: AppLanguage): String {
        val formatter = NumberFormat.getNumberInstance(language.toLocale()).apply {
            minimumFractionDigits = fractionDigits
            maximumFractionDigits = fractionDigits
        }
        return formatter.format(value)
    }

    fun formatInteger(value: Number, language: AppLanguage): String {
        val formatter = NumberFormat.getIntegerInstance(language.toLocale())
        return formatter.format(value)
    }

    fun formatDistanceKm(meters: Double, language: AppLanguage, fractionDigits: Int = 2): String {
        return formatDecimal(meters / 1000.0, fractionDigits, language)
    }

    fun formatDateTime(epochMillis: Long, language: AppLanguage): String {
        if (epochMillis <= 0L) return ""
        val formatter = DateFormat.getDateTimeInstance(
            DateFormat.MEDIUM,
            DateFormat.SHORT,
            language.toLocale()
        )
        return formatter.format(Date(epochMillis))
    }

    fun formatShortDate(epochMillis: Long, language: AppLanguage): String {
        if (epochMillis <= 0L) return ""
        val formatter = DateFormat.getDateInstance(DateFormat.MEDIUM, language.toLocale())
        return formatter.format(Date(epochMillis))
    }

    fun formatTimeOnly(epochMillis: Long, language: AppLanguage): String {
        if (epochMillis <= 0L) return ""
        val formatter = DateFormat.getTimeInstance(DateFormat.SHORT, language.toLocale())
        return formatter.format(Date(epochMillis))
    }

    /**
     * Formats elapsed or remaining race timers cleanly as MM:SS or HH:MM:SS.
     * Uses Latin digits when formatting strict clock strings for crisp readability alongside units.
     */
    fun formatTimer(totalSeconds: Long, language: AppLanguage = AppLanguage.ENGLISH): String {
        val safe = totalSeconds.coerceAtLeast(0L)
        val hours = safe / 3600L
        val minutes = (safe % 3600L) / 60L
        val seconds = safe % 60L
        val locale = language.toLocale()
        return if (hours > 0L) {
            String.format(locale, "%02d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(locale, "%02d:%02d", minutes, seconds)
        }
    }

    fun formatPace(paceMinPerKm: Double?, language: AppLanguage): String {
        if (paceMinPerKm == null || paceMinPerKm <= 0.0 || paceMinPerKm.isNaN() || paceMinPerKm.isInfinite()) {
            return "--:--"
        }
        val totalSec = (paceMinPerKm * 60.0).toLong().coerceAtLeast(0L)
        val mins = totalSec / 60L
        val secs = totalSec % 60L
        return String.format(language.toLocale(), "%d:%02d", mins, secs)
    }

    fun safeUppercase(text: String, language: AppLanguage): String = text.uppercase(language.toLocale())

    fun localeFor(tag: String?): Locale = AppLanguage.fromTag(tag).toLocale()
}
