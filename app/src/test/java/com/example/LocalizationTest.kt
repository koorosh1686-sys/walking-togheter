package com.example

import android.content.Context
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.UserPreferencesDataStore
import com.example.i18n.AppLanguage
import com.example.i18n.LocaleManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LocalizationTest {

    @Test
    fun `supports exactly 15 languages with expected tags`() {
        val expected = setOf(
            "en", "fa", "zh-Hans", "zh-Hant", "hi",
            "de", "fr", "it", "es", "ar",
            "pt", "ja", "ko", "ru", "tr"
        )
        assertEquals(15, AppLanguage.entries.size)
        assertEquals(expected, AppLanguage.supportedTags)
    }

    @Test
    fun `only Persian and Arabic are RTL`() {
        for (lang in AppLanguage.entries) {
            if (lang == AppLanguage.PERSIAN || lang == AppLanguage.ARABIC) {
                assertTrue("Expected ${lang.tag} to be RTL", lang.isRtl)
            } else {
                assertFalse("Expected ${lang.tag} to be LTR", lang.isRtl)
            }
        }
    }

    @Test
    fun `normalization handles regional variants and falls back to English`() {
        assertEquals(AppLanguage.PERSIAN, AppLanguage.fromTag("fa-IR"))
        assertEquals(AppLanguage.ARABIC, AppLanguage.fromTag("ar_EG"))
        assertEquals(AppLanguage.CHINESE_SIMPLIFIED, AppLanguage.fromTag("zh-CN"))
        assertEquals(AppLanguage.CHINESE_SIMPLIFIED, AppLanguage.fromTag("zh-SG"))
        assertEquals(AppLanguage.CHINESE_TRADITIONAL, AppLanguage.fromTag("zh-TW"))
        assertEquals(AppLanguage.CHINESE_TRADITIONAL, AppLanguage.fromTag("zh-HK"))
        assertEquals(AppLanguage.PORTUGUESE, AppLanguage.fromTag("pt-BR"))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromTag("xx-ZZ"))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromTag(null))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromTag(""))
    }

    @Test
    fun `createLocalizedContext resolves translated strings and layout direction for all 15 languages`() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val englishPickerTitle = LocaleManager.createLocalizedContext(baseContext, AppLanguage.ENGLISH)
            .getString(R.string.language_picker_title)

        for (lang in AppLanguage.entries) {
            val localizedContext = LocaleManager.createLocalizedContext(baseContext, lang)
            val config = localizedContext.resources.configuration
            val navHome = localizedContext.getString(R.string.nav_home)
            val pickerTitle = localizedContext.getString(R.string.language_picker_title)

            assertTrue("nav_home empty for ${lang.tag}", navHome.isNotBlank())
            assertTrue("language_picker_title empty for ${lang.tag}", pickerTitle.isNotBlank())

            if (lang != AppLanguage.ENGLISH) {
                assertNotEquals(
                    "Expected localized language_picker_title for ${lang.tag}",
                    englishPickerTitle,
                    pickerTitle
                )
            }

            if (lang.isRtl) {
                assertEquals(
                    "Expected RTL layoutDirection for ${lang.tag}",
                    View.LAYOUT_DIRECTION_RTL,
                    config.layoutDirection
                )
            } else {
                assertEquals(
                    "Expected LTR layoutDirection for ${lang.tag}",
                    View.LAYOUT_DIRECTION_LTR,
                    config.layoutDirection
                )
            }
        }
    }

    @Test
    fun `preferred locale persists in DataStore and survives logout`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = UserPreferencesDataStore(context)

        store.cacheAuthenticatedProfile(
            uid = "uid-1",
            email = "runner@example.com",
            emailVerified = true,
            displayName = "Sara",
            weightKg = 62f,
            dailyGoalKm = 6f,
            preferredLocale = "fa"
        )
        assertEquals("fa", store.preferredLocaleFlow.first())

        store.setPreferredLocale("zh-Hant")
        assertEquals("zh-Hant", store.preferredLocaleFlow.first())

        store.clearSessionToGuest()
        assertEquals("zh-Hant", store.preferredLocaleFlow.first())

        // Reset back to default English to avoid leaking test state
        store.setPreferredLocale("en")
        assertEquals("en", store.preferredLocaleFlow.first())
    }

    @Test
    fun `formatters respect active locale`() {
        val enDecimal = LocaleManager.formatDecimal(12.34, 2, AppLanguage.ENGLISH)
        val deDecimal = LocaleManager.formatDecimal(12.34, 2, AppLanguage.GERMAN)
        assertEquals("12.34", enDecimal)
        assertEquals("12,34", deDecimal)

        assertEquals("05:30", LocaleManager.formatTimer(330L, AppLanguage.ENGLISH))
        assertEquals("01:02:03", LocaleManager.formatTimer(3723L, AppLanguage.ENGLISH))
        assertEquals("5:30", LocaleManager.formatPace(5.5, AppLanguage.ENGLISH))
        assertEquals("--:--", LocaleManager.formatPace(null, AppLanguage.ENGLISH))
    }

    @Test
    fun `terminology and unit fixes hold across audited languages`() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()

        val fa = LocaleManager.createLocalizedContext(baseContext, AppLanguage.PERSIAN)
        assertEquals("کیلومتر", fa.getString(R.string.unit_km))
        assertEquals("/کیلومتر", fa.getString(R.string.unit_pace_km))
        assertEquals("مسابقه سرعتی", fa.getString(R.string.home_sprint_title))
        assertEquals("نمایه", fa.getString(R.string.nav_profile))
        assertEquals("گفت‌وگو", fa.getString(R.string.nav_chat))
        assertFalse(fa.getString(R.string.intro_page1_desc).contains("اسپرینت"))
        assertFalse(fa.getString(R.string.profile_stat_local_only).contains("Room"))
        assertTrue(fa.getString(R.string.anticheat_points_badge, "15").contains("امتیاز"))

        val ar = LocaleManager.createLocalizedContext(baseContext, AppLanguage.ARABIC)
        assertNotEquals("RTL", ar.getString(R.string.language_rtl_badge))
        assertNotEquals("أوفلاين", ar.getString(R.string.home_solo_badge))
        assertEquals("مكالمة فيديو واردة", ar.getString(R.string.call_incoming_video))
        assertEquals("كم", ar.getString(R.string.unit_km))

        val es = LocaleManager.createLocalizedContext(baseContext, AppLanguage.SPANISH)
        assertEquals("Eliminar para siempre", es.getString(R.string.profile_delete_confirm))
        assertEquals("CLASIFICACIÓN", es.getString(R.string.leaderboard_title))
        assertEquals("ESCALA LA", es.getString(R.string.intro_page3_title_top))

        val pt = LocaleManager.createLocalizedContext(baseContext, AppLanguage.PORTUGUESE)
        assertNotEquals("Stamina", pt.getString(R.string.plan_day6_focus))

        val ru = LocaleManager.createLocalizedContext(baseContext, AppLanguage.RUSSIAN)
        assertNotEquals("В эфире", ru.getString(R.string.status_live_label))
        assertEquals("Подтверждено", ru.getString(R.string.profile_i_verified))

        for (lang in AppLanguage.entries) {
            val ctx = LocaleManager.createLocalizedContext(baseContext, lang)
            assertFalse(
                "Internal Room library name leaked in ${lang.tag}",
                ctx.getString(R.string.profile_stat_local_only).contains("Room")
            )
            assertFalse(
                "Internal LiveKit SDK name leaked in ${lang.tag}",
                ctx.getString(R.string.chat_server_disconnected_desc).contains("LiveKit")
            )
            assertTrue(
                "anticheat_points_badge empty for ${lang.tag}",
                ctx.getString(R.string.anticheat_points_badge, "10").isNotBlank()
            )
            assertTrue(
                "tracking_anticheat_event_item empty for ${lang.tag}",
                ctx.getString(R.string.tracking_anticheat_event_item, "Rule", "10").isNotBlank()
            )
        }
    }
}
