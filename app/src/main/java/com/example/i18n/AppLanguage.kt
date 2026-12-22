package com.example.i18n

import java.util.Locale

/**
 * Production-supported application languages (15 locales).
 * English is the default fallback when a stored or incoming tag is missing or invalid.
 */
enum class AppLanguage(
    val tag: String,
    val nativeName: String,
    val englishName: String,
    val isRtl: Boolean
) {
    ENGLISH("en", "English", "English", isRtl = false),
    PERSIAN("fa", "فارسی", "Persian", isRtl = true),
    CHINESE_SIMPLIFIED("zh-Hans", "简体中文", "Simplified Chinese", isRtl = false),
    CHINESE_TRADITIONAL("zh-Hant", "繁體中文", "Traditional Chinese", isRtl = false),
    HINDI("hi", "हिन्दी", "Hindi", isRtl = false),
    GERMAN("de", "Deutsch", "German", isRtl = false),
    FRENCH("fr", "Français", "French", isRtl = false),
    ITALIAN("it", "Italiano", "Italian", isRtl = false),
    SPANISH("es", "Español", "Spanish", isRtl = false),
    ARABIC("ar", "العربية", "Arabic", isRtl = true),
    PORTUGUESE("pt", "Português", "Portuguese", isRtl = false),
    JAPANESE("ja", "日本語", "Japanese", isRtl = false),
    KOREAN("ko", "한국어", "Korean", isRtl = false),
    RUSSIAN("ru", "Русский", "Russian", isRtl = false),
    TURKISH("tr", "Türkçe", "Turkish", isRtl = false);

    fun toLocale(): Locale = when (this) {
        ENGLISH -> Locale.ENGLISH
        PERSIAN -> Locale.forLanguageTag("fa")
        CHINESE_SIMPLIFIED -> Locale.forLanguageTag("zh-Hans")
        CHINESE_TRADITIONAL -> Locale.forLanguageTag("zh-Hant")
        HINDI -> Locale.forLanguageTag("hi")
        GERMAN -> Locale.GERMAN
        FRENCH -> Locale.FRENCH
        ITALIAN -> Locale.ITALIAN
        SPANISH -> Locale.forLanguageTag("es")
        ARABIC -> Locale.forLanguageTag("ar")
        PORTUGUESE -> Locale.forLanguageTag("pt")
        JAPANESE -> Locale.JAPANESE
        KOREAN -> Locale.KOREAN
        RUSSIAN -> Locale.forLanguageTag("ru")
        TURKISH -> Locale.forLanguageTag("tr")
    }

    companion object {
        val supportedTags: Set<String> = entries.map { it.tag }.toSet()

        fun isSupported(tag: String?): Boolean = normalizeTagOrNull(tag) != null

        fun normalizeTagOrNull(rawTag: String?): String? {
            if (rawTag.isNullOrBlank()) return null
            val cleaned = rawTag.trim().replace('_', '-')
            val lower = cleaned.lowercase(Locale.ROOT)
            return when {
                lower == "en" || lower.startsWith("en-") -> ENGLISH.tag
                lower == "fa" || lower.startsWith("fa-") -> PERSIAN.tag
                lower == "zh-hans" || lower == "zh-cn" || lower == "zh-sg" || lower == "zh" -> CHINESE_SIMPLIFIED.tag
                lower == "zh-hant" || lower == "zh-tw" || lower == "zh-hk" || lower == "zh-mo" -> CHINESE_TRADITIONAL.tag
                lower == "hi" || lower.startsWith("hi-") -> HINDI.tag
                lower == "de" || lower.startsWith("de-") -> GERMAN.tag
                lower == "fr" || lower.startsWith("fr-") -> FRENCH.tag
                lower == "it" || lower.startsWith("it-") -> ITALIAN.tag
                lower == "es" || lower.startsWith("es-") -> SPANISH.tag
                lower == "ar" || lower.startsWith("ar-") -> ARABIC.tag
                lower == "pt" || lower.startsWith("pt-") -> PORTUGUESE.tag
                lower == "ja" || lower.startsWith("ja-") -> JAPANESE.tag
                lower == "ko" || lower.startsWith("ko-") -> KOREAN.tag
                lower == "ru" || lower.startsWith("ru-") -> RUSSIAN.tag
                lower == "tr" || lower.startsWith("tr-") -> TURKISH.tag
                else -> null
            }
        }

        fun fromTag(rawTag: String?): AppLanguage {
            val normalized = normalizeTagOrNull(rawTag) ?: return ENGLISH
            return entries.firstOrNull { it.tag == normalized } ?: ENGLISH
        }
    }
}
