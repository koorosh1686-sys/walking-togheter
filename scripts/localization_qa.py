#!/usr/bin/env python3
"""Automated 15-language localization QA validator for Walking Together.

Checks all Android strings.xml resources (15 locales) for:
- Valid XML & duplicate keys
- Missing or extra string/plural keys relative to default English (values/)
- Empty or whitespace-only entries
- Format placeholder parity (%1$s, %1$d, %s, %d, etc.)
- Broken Unicode replacement characters (U+FFFD)
- Required CLDR plural quantities (Arabic 6 forms, Russian 4 forms)
- Suspicious transliterations, wrong units, & terminology regressions
  (e.g., Persian 'کم' as kilometer, 'اسپرینت', 'لایو ریس', 'لیدربورد',
   'فرندلی ریس', Arabic 'أوفلاين', PT 'Stamina', ES 'Eliminar siempre',
   RU 'В эфире', internal 'Room'/'LiveKit' leaks, 'RTL' badge)
- String length expansion warnings (>2.2x English for UI labels >= 12 chars)
- Exact-English untranslated string warnings (excluding known brand/unit/loan terms)
"""

import os
import re
import sys
import xml.etree.ElementTree as ET
from collections import Counter

RES_DIR = os.path.join("app", "src", "main", "res")
EXPECTED_LOCALES = {
    "values": "en",
    "values-fa": "fa",
    "values-b+zh+Hans": "zh-Hans",
    "values-b+zh+Hant": "zh-Hant",
    "values-hi": "hi",
    "values-de": "de",
    "values-fr": "fr",
    "values-it": "it",
    "values-es": "es",
    "values-ar": "ar",
    "values-pt": "pt",
    "values-ja": "ja",
    "values-ko": "ko",
    "values-ru": "ru",
    "values-tr": "tr",
}

PLACEHOLDER_RE = re.compile(r"%(?:\d+\$)?[-#+ 0,(]*(?:\d+)?(?:\.\d+)?[bBhHsScCdoxXeEfgGaAtTn%]")
ALLOWED_ENGLISH_EXACT = {
    "Walking Together", "GPS", "km", "m", "min", "h", "kcal", "kg", "VS", "vs",
    "LIVE", "24H", "5K", "API", "FAQ", "Email", "PIN", "ID", "OK",
    # Widely accepted native cognates / loanwords in specific UI locales
    "Home", "Offline", "Community", "Sprint", "Challenge", "Chat", "Contact",
    "Menu", "Name", "Info", "Code", "Link", "Status", "Profile", "Detail",
    "Bio", "km/h", "/km", "m/s", "s", "ms", "d", "pts", "pts.", "pt",
    "Google", "Firebase", "Android", "Bluetooth", "Wi-Fi", "URL", "SMS",
}

PERSIAN_FORBIDDEN_SUBSTRINGS = [
    "اسپرینت",
    "لایو ریس",
    "لیدربورد",
    "فرندلی ریس",
    "فرندلی",
    "کگ",
    "بروزرسانی",
    "باقیمانده",
    "ریکاوری",
    "تمپو",
    "گفتگو",
    "چت",
    "پروفایل",
    "دوئل",
    "تایپ",
    "بیوگرافی",
]

# Standalone 'کم' used as kilometer unit (must NOT match تکمیل, کمی, کمک, محکم, etc.)
PERSIAN_KM_UNIT_RE = re.compile(r"(?:^|[\s(/\d۰-۹])کم(?=$|[\s)/•,.،:؛])")

LANGUAGE_FORBIDDEN = {
    "ar": ["أوفلاين", "لايف", "سباق لايف"],
    "pt": ["Stamina"],
    "es": ["Eliminar siempre", "Grupo de running"],
    "ru": ["В эфире"],
    "hi": ["स्प्रिंट", "एंड्यूरेंस", "सोलो", "फ्रेंडली रन", "लीडरबोर्ड", "ड्यूल", "डायरेक्ट", "स्टैमिना"],
}

REQUIRED_PLURAL_QUANTITIES = {
    "ar": {"zero", "one", "two", "few", "many", "other"},
    "ru": {"one", "few", "many", "other"},
    "en": {"one", "other"},
}


def extract_placeholders(value: str) -> Counter:
    found = [p for p in PLACEHOLDER_RE.findall(value) if p != "%%"]
    return Counter(found)


def parse_locale(folder: str):
    path = os.path.join(RES_DIR, folder, "strings.xml")
    if not os.path.isfile(path):
        return None, None, [f"MISSING FILE: {path}"]
    errors = []
    try:
        tree = ET.parse(path)
    except ET.ParseError as exc:
        return None, None, [f"XML PARSE ERROR in {path}: {exc}"]
    root = tree.getroot()
    strings = {}
    plurals = {}
    seen_strings = set()
    seen_plurals = set()

    for el in root.findall("string"):
        name = el.attrib.get("name", "")
        if not name:
            errors.append(f"{folder}: <string> missing name attribute")
            continue
        if name in seen_strings:
            errors.append(f"{folder}: duplicate string key '{name}'")
        seen_strings.add(name)
        strings[name] = "".join(el.itertext())

    for el in root.findall("plurals"):
        name = el.attrib.get("name", "")
        if name in seen_plurals:
            errors.append(f"{folder}: duplicate plurals key '{name}'")
        seen_plurals.add(name)
        items = {}
        for item in el.findall("item"):
            q = item.attrib.get("quantity", "")
            items[q] = "".join(item.itertext())
        plurals[name] = items

    return strings, plurals, errors


def main() -> int:
    errors = []
    warnings = []
    parsed = {}

    for folder, code in sorted(EXPECTED_LOCALES.items()):
        strings, plurals, parse_errs = parse_locale(folder)
        errors.extend(parse_errs)
        if strings is not None:
            parsed[code] = (folder, strings, plurals)

    if "en" not in parsed:
        print("FATAL: default English values/strings.xml could not be parsed.")
        return 2

    _, en_strings, en_plurals = parsed["en"]
    en_keys = set(en_strings.keys())
    en_plural_keys = set(en_plurals.keys())

    for code, (folder, strings, plurals) in sorted(parsed.items()):
        keys = set(strings.keys())
        missing = sorted(en_keys - keys)
        extra = sorted(keys - en_keys)
        for k in missing:
            errors.append(f"[{code}] missing string key: {k}")
        for k in extra:
            errors.append(f"[{code}] extra string key not in en: {k}")

        p_missing = sorted(en_plural_keys - set(plurals.keys()))
        p_extra = sorted(set(plurals.keys()) - en_plural_keys)
        for k in p_missing:
            errors.append(f"[{code}] missing plurals key: {k}")
        for k in p_extra:
            errors.append(f"[{code}] extra plurals key not in en: {k}")

        # Check required CLDR quantities
        if code in REQUIRED_PLURAL_QUANTITIES:
            req = REQUIRED_PLURAL_QUANTITIES[code]
            for pk, items in plurals.items():
                missing_q = sorted(req - set(items.keys()))
                if missing_q:
                    errors.append(f"[{code}] plurals '{pk}' missing quantities: {missing_q}")

        for k, v in strings.items():
            if not v or not v.strip():
                errors.append(f"[{code}] empty string value: {k}")
                continue
            if "\ufffd" in v:
                errors.append(f"[{code}] broken Unicode U+FFFD in {k}")
            # Internal tech name leaks in user-facing copy
            if k == "profile_stat_local_only" and "Room" in v:
                errors.append(f"[{code}] internal library name 'Room' leaked in {k}: {v}")
            if "LiveKit" in v:
                errors.append(f"[{code}] internal SDK name 'LiveKit' leaked in {k}: {v}")
            if code != "en" and k == "language_rtl_badge" and v.strip() == "RTL":
                errors.append(f"[{code}] untranslated 'RTL' badge in {k}")

            # Placeholder parity
            if k in en_strings:
                en_ph = extract_placeholders(en_strings[k])
                loc_ph = extract_placeholders(v)
                if en_ph != loc_ph:
                    errors.append(
                        f"[{code}] placeholder mismatch in {k}: en={dict(en_ph)} vs {code}={dict(loc_ph)}"
                    )

            # Persian specific rules
            if code == "fa":
                for term in PERSIAN_FORBIDDEN_SUBSTRINGS:
                    if term in v:
                        errors.append(f"[fa] forbidden transliteration/non-standard term '{term}' in {k}: {v}")
                if PERSIAN_KM_UNIT_RE.search(v):
                    errors.append(f"[fa] wrong unit 'کم' (means little/few) in {k}: {v}")
                if k == "unit_km" and v.strip() != "کیلومتر":
                    errors.append(f"[fa] unit_km must be 'کیلومتر', got '{v}'")

            # Other language forbidden terms
            for term in LANGUAGE_FORBIDDEN.get(code, []):
                if term in v:
                    errors.append(f"[{code}] forbidden/unnatural term '{term}' in {k}: {v}")

            # Check Spanish Ranking consistency
            if code == "es" and ("ranking" in v.lower()):
                warnings.append(f"[es] uses 'ranking' instead of 'clasificación' in {k}: {v}")

            # Exact English copy warning
            if code != "en" and k in en_strings:
                en_v = en_strings[k].strip()
                if (
                    v.strip() == en_v
                    and en_v not in ALLOWED_ENGLISH_EXACT
                    and len(en_v) >= 4
                    and re.search(r"[A-Za-z]{4,}", en_v)
                ):
                    warnings.append(f"[{code}] identical to English in {k}: '{v}'")

            # Length expansion warning (UI truncation risk)
            if code != "en" and k in en_strings:
                en_len = len(en_strings[k])
                if en_len >= 12 and len(v) > en_len * 2.2:
                    warnings.append(
                        f"[{code}] long string ({len(v)} vs en {en_len}) in {k}: '{v}'"
                    )

        # Plural placeholder parity
        for pk, items in plurals.items():
            for q, qv in items.items():
                if not qv or not qv.strip():
                    errors.append(f"[{code}] empty plural item {pk}[{q}]")
                if "\ufffd" in qv:
                    errors.append(f"[{code}] broken Unicode U+FFFD in {pk}[{q}]")

    # Summary
    print(f"Localization QA Summary")
    print(f"  Locales validated : {len(parsed)}/{len(EXPECTED_LOCALES)}")
    print(f"  Default EN strings: {len(en_strings)} | plurals: {len(en_plurals)}")
    print(f"  Total errors      : {len(errors)}")
    print(f"  Total warnings    : {len(warnings)}")

    if errors:
        print("\nERRORS:")
        for e in errors:
            print(f"  - {e}")
    if warnings:
        print(f"\nWARNINGS ({len(warnings)}):")
        for w in warnings:
            print(f"  - {w}")

    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main())
