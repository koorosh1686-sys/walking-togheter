# Walking Together — Store Publication Package

> All declarations below are strictly based on the actual implemented Android and backend source code. Do **not** alter claims unless the underlying app behavior changes.

## 1. App Identity
- **App Name (EN / FA):** `Walking Together` (16 chars — within Google Play's 30-char limit; no emojis, no ALL CAPS, no buzzwords)
- **Package / Application ID:** `com.aistudio.walkingtogether.wtkpzq`
- **Version:** `versionCode = 1`, `versionName = "1.0"`
- **Category:** Health & Fitness
- **Content Rating / Real-Money Gambling:** None. Real-money betting is strictly out of scope.
- **Ads:** None (no advertising SDKs included).

---

## 2. Store Listing Copy

### English (en-US)
- **Short description (78 chars, max 80):**
  `Sprint, 24h endurance & solo races with GPS tracking, chat, calls & anti-cheat.`
- **Full description:**
  `Walking Together is a social fitness competition app built for walkers and runners.

  Choose your mode:
  • Sprint Races: Timed challenges of 5, 10, 15, 30, 45, or 60 minutes.
  • 24-Hour Endurance: Push your distance across a full day.
  • Solo & Friendly Mode: Run offline or with a friend—distance counts toward stats and level without declaring a winner.

  Fair tracking & progression:
  • Live GPS distance, hardware step counting, pace, and estimated calorie tracking via a foreground service.
  • 7-layer anti-cheat verification checks mock GPS providers, speed spikes, GPS jumps, accuracy, step-distance consistency, accelerometer shake patterns, and signal loss.
  • Level up every 10 km of total verified distance and follow the built-in 7-day beginner training plan.

  Social features (account required):
  • Global leaderboards (Distance, Wins, Highest Level) and live public races.
  • Direct messages, group chats, typing indicators, read receipts, and unread badges.
  • Real-time audio and video calls powered by LiveKit.
  • Available in 15 languages including full right-to-left (RTL) support for Persian and Arabic.`

- **Release Notes (v1.0):**
  `Initial release of Walking Together featuring Sprint (5–60 min), 24h Endurance, and offline Solo/Friendly modes, foreground GPS & step tracking with 7-layer anti-cheat checks, Firebase Authentication & cloud profile sync, real-time chat & groups, LiveKit audio/video calls, and 15-language localization.`

### Persian (fa-IR)
- **عنوان (۱۶ کاراکتر):** `Walking Together`
- **توضیح کوتاه (۷۹ کاراکتر):**
  `مسابقات سرعتی، استقامت ۲۴ ساعته و تمرین انفرادی با GPS، ضدتقلب، گفت‌وگو و تماس.`
- **توضیح کامل:**
  `Walking Together یک اپلیکیشن ورزشی و رقابت اجتماعی برای پیاده‌روی و دویدن است.

  حالت‌های مسابقه:
  • مسابقه سرعتی: چالش‌های زمان‌دار ۵، ۱۰، ۱۵، ۳۰، ۴۵ و ۶۰ دقیقه‌ای.
  • استقامت ۲۴ ساعته: بیشترین مسافت ممکن در ۲۴ ساعت.
  • حالت انفرادی و دوستانه: قابل استفاده بدون اینترنت؛ مسافت در آمار و سطح محاسبه می‌شود اما برنده‌ای ثبت نمی‌شود.

  ردیابی دقیق و عادلانه:
  • محاسبه مسافت GPS، شمارش قدم، آهنگ حرکت و کالری تخمینی در پس‌زمینه.
  • سیستم ضدتقلب ۷ لایه شامل تشخیص موقعیت جعلی، جهش سرعت و GPS، دقت سیگنال، نسبت قدم به مسافت، لرزش شتاب‌سنج و قطع سیگنال.
  • ارتقای سطح به ازای هر ۱۰ کیلومتر و برنامه تمرین ۷ روزه برای مبتدیان.

  امکانات اجتماعی (نیازمند حساب کاربری):
  • جدول رده‌بندی جهانی و مشاهده مسابقات زنده عمومی.
  • گفت‌وگوی خصوصی و گروهی به همراه اعلان‌ها و وضعیت خواندن پیام‌ها.
  • تماس صوتی و تصویری زنده.
  • پشتیبانی از ۱۵ زبان از جمله زبان فارسی با چیدمان راست‌به‌چپ.`

---

## 3. Android Permissions & Play Store Justifications
| Permission | Why It Is Requested | Runtime? |
| --- | --- | --- |
| `INTERNET`, `ACCESS_NETWORK_STATE` | Backend API (`api.walkingtogether.ir`), Firebase Auth/Firestore/FCM, Socket.IO, LiveKit calls | No |
| `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION` | Measure real-time GPS route, distance, pace, and anti-cheat checks during active races | Yes |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_LOCATION` | Keep active race GPS tracking running with a persistent notification while the screen is off | No (manifest type: `location`) |
| `ACTIVITY_RECOGNITION` | Hardware step counter for step-distance anti-cheat verification | Yes (Android 10+) |
| `POST_NOTIFICATIONS` | Tracking foreground notification, incoming messages, race invites, and incoming calls | Yes (Android 13+) |
| `RECORD_AUDIO`, `CAMERA` | User-initiated LiveKit audio and video calls | Yes |
| `MODIFY_AUDIO_SETTINGS`, `BLUETOOTH_CONNECT` | Speakerphone/headset audio routing during active calls | `BLUETOOTH_CONNECT` on Android 12+ |

> Note: No background location (`ACCESS_BACKGROUND_LOCATION`), SMS, call log, contacts, or broad media/storage permissions are requested.

---

## 4. Google Play Data Safety Matrix (Actual Code Behavior)
- **Data collected & transmitted over HTTPS/WSS (`api.walkingtogether.ir`, Firebase, LiveKit):**
  - **Personal info:** Name/display name, email address, user ID (`Firebase UID` / backend UUID), optional bio. (Purpose: Account management, app functionality, social discovery.)
  - **Location:** Precise and approximate GPS location *only during active race tracking*. (Purpose: Distance/pace measurement, anti-cheat verification, route display.)
  - **Health & fitness:** Step count, distance, elapsed duration, estimated calories, user-entered weight & daily goal. (Purpose: Core fitness tracking, leveling, leaderboards.)
  - **Messages:** Direct and group chat messages (encrypted in transit). (Purpose: App functionality.)
  - **Audio / Video:** Live call media streams via LiveKit (not recorded by the app). (Purpose: Real-time calling.)
  - **App info & device IDs:** FCM push notification token and device model name. (Purpose: Push notifications.)
- **Data sharing with third parties:** None for advertising/marketing. Infrastructure processors used strictly to operate the app: Google Firebase (Auth, Firestore, FCM), LiveKit Cloud (real-time A/V transport), and the app owner's PostgreSQL/Redis VPS backend.
- **Encryption in transit:** Yes (HTTPS/WSS enforced in release builds).
- **Account deletion:** Supported inside the app (`Profile → Account & Security → Delete Account`), deleting backend data, Firestore profile, and Firebase Auth account (requires recent sign-in).

---

## 5. Store Assets Checklist
- [x] Adaptive launcher icon (`app/src/main/res/mipmap-*/ic_launcher*.png` and `drawable/ic_launcher_*.xml`)
- [x] 512×512 high-res store icon (owner exports/scales from launcher vector or existing artwork before upload)
- [x] Feature graphic asset (generated separately; resize/crop to exact `1024×500` PNG if needed before upload)
- [x] Privacy Policy draft (`docs/PRIVACY_POLICY.md` — host publicly at `https://walkingtogether.ir/privacy` before store submission)
- [ ] Phone screenshots (capture 4–8 real screenshots from the physical Android device once installed: Home, Race Setup, Active Tracking, Leaderboard, Chat/Group, Persian RTL)
- [ ] Data Safety form & Content Rating questionnaire (completed by account owner in Play Console)
- [ ] Signed release AAB uploaded by account owner
