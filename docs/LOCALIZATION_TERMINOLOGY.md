# Walking Together — 15-Language Localization Terminology Dictionary

This document is the single source of truth for product terminology, unit formatting, and translation style across the **Walking Together** Android application (`app/src/main/res/values*/strings.xml`) and NestJS backend (`backend/src/i18n/locales.ts`).

## Supported Locales (15)

| Code | Android Folder | Language | Direction |
|------|----------------|----------|-----------|
| `en` | `values/` | English (default fallback) | LTR |
| `fa` | `values-fa/` | Persian (فارسی) | RTL |
| `zh-Hans` | `values-b+zh+Hans/` | Simplified Chinese (简体中文) | LTR |
| `zh-Hant` | `values-b+zh+Hant/` | Traditional Chinese (繁體中文) | LTR |
| `hi` | `values-hi/` | Hindi (हिन्दी) | LTR |
| `de` | `values-de/` | German (Deutsch) | LTR |
| `fr` | `values-fr/` | French (Français) | LTR |
| `it` | `values-it/` | Italian (Italiano) | LTR |
| `es` | `values-es/` | Spanish (Español) | LTR |
| `ar` | `values-ar/` | Arabic (العربية) | RTL |
| `pt` | `values-pt/` | Portuguese (Português) | LTR |
| `ja` | `values-ja/` | Japanese (日本語) | LTR |
| `ko` | `values-ko/` | Korean (한국어) | LTR |
| `ru` | `values-ru/` | Russian (Русский) | LTR |
| `tr` | `values-tr/` | Turkish (Türkçe) | LTR |

---

## Global Rules & Non-Transliteration Policy

1. **Brand Name Preservation:** Keep `Walking Together` unchanged in all languages.
2. **Never Transliterate When a Natural Equivalent Exists:**
   - **Persian (`fa`):** NEVER use `کم` for kilometers (it means "little/few") — ALWAYS use `کیلومتر`. NEVER use `کگ` — ALWAYS use `کیلوگرم`. NEVER use `اسپرینت`, `لایو ریس`, `لیدربورد`, `فرندلی ریس`, `چت`, or `تایپ` — use natural Persian equivalents below. Use proper ZWNJ (`‌`, half-space) in compounds (`به‌روزرسانی`, `گفت‌وگو`, `باقی‌مانده`, `انجام‌شده`, `ذخیره‌سازی`).
   - **Arabic (`ar`):** Use Modern Standard Arabic. `كم` IS the official Arabic symbol for kilometer (valid in Arabic only). Avoid `أوفلاين` (use `دون اتصال`) and `RTL` badges (use `يمين لليسار`). Align `مكالمة فيديو` consistently between Android and backend. Provide all 6 CLDR plural categories (`zero`, `one`, `two`, `few`, `many`, `other`).
   - **Hindi (`hi`):** Avoid unnecessary Hinglish (`स्प्रिंट`, `एंड्यूरेंस`, `सोलो`, `फ्रेंडली रन`, `लीडरबोर्ड`, `ड्यूल`, `डायरेक्ट`, `बायो`, `टेम्पो बिल्डर`, `रेस डे ट्यून-अप`). Prefer natural Hindi equivalents while keeping widely established terms like `कैलोरी`, `GPS`, `ईमेल`, `पासवर्ड`, `ऑफ़लाइन` where standard.
   - **Spanish (`es`):** Unify `Leaderboard` to `Clasificación` (do not mix `Ranking` and `Clasificación`). Use `Sin conexión` (not `Offline`). Use `Eliminar para siempre` (never `Eliminar siempre`, which means "always delete"). Avoid `running` (use `correr`).
   - **Portuguese (`pt`):** Never leave English `Stamina` (use `Resistência`). Use `estatísticas` (not `stats`). Use `Sem conexão` (not `Offline`).
   - **Russian (`ru`):** Never translate `Live` race as `В эфире` (broadcast "on air") — use `Идёт` / `Сейчас`. Respect Russian plural rules (`one`, `few`, `many`, `other`). Use gender-neutral phrasing (`Подтверждено`, not `Я подтвердил`).
   - **Chinese (`zh-Hans` / `zh-Hant`):** Use `公里` consistently in user-facing UI text and reserve `km` / `km/h` for compact symbol slots. Avoid literal `活动比赛` — use `进行中比赛` / `進行中賽事`.
   - **No Internal Library Leaks:** Never expose internal architecture names like `Room` in user-facing storage labels (`ذخیره‌سازی محلی`, `Local storage`, `تخزين محلي`, etc.).
3. **Never Auto-Translate User-Generated Content:** Chat messages, user display names, group titles, and bios MUST remain untouched.

---

## Core Terminology Matrix (31 Concepts)

### 1. Sprint Race (timed short-distance competitive race: 5–60 min)
- **Context:** Mode selector, race card title, stats.
- `en`: Sprint Race | `fa`: مسابقه سرعتی | `zh-Hans`: 短跑竞赛 | `zh-Hant`: 短跑競賽 | `hi`: तेज़ दौड़ प्रतियोगिता | `de`: Sprint-Rennen | `fr`: Course sprint | `it`: Gara sprint | `es`: Carrera rápida | `ar`: سباق سرعة | `pt`: Corrida de velocidade | `ja`: スプリントレース | `ko`: 단거리 경주 | `ru`: Спринт-забег | `tr`: Hız Yarışı
- **Alt/Compact:** `fa`: سرعتی | `hi`: तेज़ दौड़ | `de`: Sprint | `fr`: Sprint | `it`: Sprint | `es`: Rápida | `ar`: سرعة | `pt`: Velocidade | `ja`: スプリント | `ko`: 단거리 | `ru`: Спринт | `tr`: Hız

### 2. Endurance Race (24-hour distance challenge)
- **Context:** Mode selector, banner, race summary.
- `en`: 24-Hour Endurance Race | `fa`: مسابقه استقامتی ۲۴ ساعته | `zh-Hans`: 24小时耐力赛 | `zh-Hant`: 24小時耐力賽 | `hi`: 24 घंटे की सहनशक्ति दौड़ | `de`: 24-Stunden-Ausdauerrennen | `fr`: Course d'endurance 24 h | `it`: Gara di resistenza 24h | `es`: Carrera de resistencia 24 h | `ar`: سباق التحمل 24 ساعة | `pt`: Corrida de resistência 24h | `ja`: 24時間耐久レース | `ko`: 24시간 지구력 경주 | `ru`: 24-часовой забег на выносливость | `tr`: 24 Saatlik Dayanıklılık Yarışı
- **Alt/Compact:** `fa`: استقامتی | `hi`: सहनशक्ति | `ar`: التحمل | `es`: Resistencia | `pt`: Resistência

### 3. Solo Workout / Friendly Run (non-competitive walk/run)
- **Context:** Home card, mode picker, offline session.
- `en`: Solo / Friendly Run | `fa`: تمرین انفرادی / دوستانه | `zh-Hans`: 单人 / 友谊跑 | `zh-Hant`: 單人 / 友誼跑 | `hi`: एकल / मैत्रीपूर्ण दौड़ | `de`: Solo- / Freundschaftslauf | `fr`: Course solo / amicale | `it`: Corsa in solitaria / amichevole | `es`: Carrera en solitario / amistosa | `ar`: تمرين فردي / جري ودي | `pt`: Corrida solo / amigável | `ja`: ソロ / フレンドリーラン | `ko`: 단독 / 친선 달리기 | `ru`: Соло / Дружеская пробежка | `tr`: Bireysel / Dostluk Koşusu

### 4. Leaderboard
- **Context:** Bottom tab, screen title, section header.
- `en`: Leaderboard | `fa`: جدول رده‌بندی | `zh-Hans`: 排行榜 | `zh-Hant`: 排行榜 | `hi`: अग्रणी सूची | `de`: Rangliste | `fr`: Classement | `it`: Classifica | `es`: Clasificación | `ar`: لوحة المتصدرين | `pt`: Classificação | `ja`: ランキング | `ko`: 순위표 | `ru`: Таблица лидеров | `tr`: Lider Tablosu
- **Compact Tab Alt:** `ko`: 순위 | `fa`: رده‌بندی | `tr`: Sıralama | `hi`: रैंकिंग

### 5. Friendly Race / Challenge
- **Context:** Duel card, invite screen, home action.
- `en`: Friendly Challenge | `fa`: رقابت دوستانه | `zh-Hans`: 友谊挑战 | `zh-Hant`: 友誼挑戰 | `hi`: मैत्रीपूर्ण मुकाबला | `de`: Freundschaftsduell | `fr`: Défi amical | `it`: Sfida amichevole | `es`: Desafío amistoso | `ar`: تحدٍ ودي | `pt`: Desafio amigável | `ja`: フレンドリー対戦 | `ko`: 친선 대결 | `ru`: Дружеский вызов | `tr`: Dostluk Yarışı

### 6. Live Race (race currently in progress)
- **Context:** Banner, badge, live tracking indicator.
- **Avoid:** `fa` `لایو ریس`, `ru` `В эфире`.
- `en`: Live Race | `fa`: مسابقه در حال برگزاری | `zh-Hans`: 进行中比赛 | `zh-Hant`: 進行中賽事 | `hi`: चल रही दौड़ | `de`: Laufendes Rennen | `fr`: Course en cours | `it`: Gara in corso | `es`: Carrera en curso | `ar`: سباق جارٍ | `pt`: Corrida ao vivo | `ja`: 進行中のレース | `ko`: 진행 중인 경주 | `ru`: Текущий забег | `tr`: Canlı Yarış
- **Short Badge:** `en`: LIVE | `fa`: زنده | `zh-Hans`: 进行中 | `zh-Hant`: 進行中 | `hi`: जारी | `de`: LIVE | `fr`: EN COURS | `it`: IN CORSO | `es`: EN VIVO | `ar`: مباشر | `pt`: AO VIVO | `ja`: 進行中 | `ko`: 진행 중 | `ru`: ИДЁТ | `tr`: CANLI

### 7. Walking Challenge
- **Context:** Dashboard card, description.
- `en`: Walking Challenge | `fa`: چالش پیاده‌روی | `zh-Hans`: 步行挑战 | `zh-Hant`: 步行挑戰 | `hi`: पैदल चलना चुनौती | `de`: Geh-Challenge | `fr`: Défi de marche | `it`: Sfida di camminata | `es`: Desafío de caminata | `ar`: تحدي المشي | `pt`: Desafio de caminhada | `ja`: ウォーキングチャレンジ | `ko`: 걷기 챌린지 | `ru`: Испытание по ходьбе | `tr`: Yürüyüş Mücadelesi

### 8. Race Results
- **Context:** Finish modal title, history.
- `en`: Race Results | `fa`: نتایج مسابقه | `zh-Hans`: 比赛结果 | `zh-Hant`: 比賽結果 | `hi`: दौड़ के परिणाम | `de`: Rennergebnisse | `fr`: Résultats de la course | `it`: Risultati della gara | `es`: Resultados de la carrera | `ar`: نتائج السباق | `pt`: Resultados da corrida | `ja`: レース結果 | `ko`: 경주 결과 | `ru`: Результаты забега | `tr`: Yarış Sonuçları

### 9. Race Duration
- **Context:** Create race form label.
- `en`: Race Duration | `fa`: مدت مسابقه | `zh-Hans`: 比赛时长 | `zh-Hant`: 比賽時長 | `hi`: दौड़ की अवधि | `de`: Renndauer | `fr`: Durée de la course | `it`: Durata della gara | `es`: Duración de la carrera | `ar`: مدة السباق | `pt`: Duração da corrida | `ja`: レース時間 | `ko`: 경주 시간 | `ru`: Длительность забега | `tr`: Yarış Süresi

### 10. Average Pace
- **Context:** Live metric, summary, chart legend. (Distinct from **Speed**.)
- `en`: Avg Pace | `fa`: میانگین آهنگ حرکت | `zh-Hans`: 平均配速 | `zh-Hant`: 平均配速 | `hi`: औसत गति | `de`: Ø-Tempo | `fr`: Allure moy. | `it`: Ritmo medio | `es`: Ritmo medio | `ar`: متوسط الوتيرة | `pt`: Ritmo médio | `ja`: 平均ペース | `ko`: 평균 페이스 | `ru`: Средний темп | `tr`: Ort. Tempo

### 11. Total Distance
- **Context:** Stats card, leaderboard metric.
- `en`: Total Distance | `fa`: مسافت کل | `zh-Hans`: 总距离 | `zh-Hant`: 總距離 | `hi`: कुल दूरी | `de`: Gesamtdistanz | `fr`: Distance totale | `it`: Distanza totale | `es`: Distancia total | `ar`: المسافة الإجمالية | `pt`: Distância total | `ja`: 総距離 | `ko`: 총 거리 | `ru`: Общая дистанция | `tr`: Toplam Mesafe

### 12. Step Count
- **Context:** Live tracking, stats card.
- `en`: Steps | `fa`: قدم‌ها | `zh-Hans`: 步数 | `zh-Hant`: 步數 | `hi`: कदम | `de`: Schritte | `fr`: Pas | `it`: Passi | `es`: Pasos | `ar`: الخطوات | `pt`: Passos | `ja`: 歩数 | `ko`: 걸음 수 | `ru`: Шаги | `tr`: Adım

### 13. Daily Goal
- **Context:** Ring progress, profile settings.
- `en`: Daily Goal | `fa`: هدف روزانه | `zh-Hans`: 每日目标 | `zh-Hant`: 每日目標 | `hi`: दैनिक लक्ष्य | `de`: Tagesziel | `fr`: Objectif quotidien | `it`: Obiettivo giornaliero | `es`: Objetivo diario | `ar`: الهدف اليومي | `pt`: Meta diária | `ja`: 1日の目標 | `ko`: 일일 목표 | `ru`: Дневная цель | `tr`: Günlük Hedef

### 14. Weekly Plan
- **Context:** Home screen training module.
- `en`: Weekly Plan | `fa`: برنامه هفتگی | `zh-Hans`: 每周计划 | `zh-Hant`: 每週計畫 | `hi`: साप्ताहिक योजना | `de`: Wochenplan | `fr`: Programme hebdomadaire | `it`: Piano settimanale | `es`: Plan semanal | `ar`: الخطة الأسبوعية | `pt`: Plano semanal | `ja`: 週間プラン | `ko`: 주간 계획 | `ru`: Недельный план | `tr`: Haftalık Plan

### 15. Group Chat
- **Context:** Chat tab, notifications, dialog.
- `en`: Group Chat | `fa`: گفت‌وگوی گروهی | `zh-Hans`: 群聊 | `zh-Hant`: 群組聊天 | `hi`: समूह चैट | `de`: Gruppenchat | `fr`: Discussion de groupe | `it`: Chat di gruppo | `es`: Chat grupal | `ar`: محادثة جماعية | `pt`: Chat em grupo | `ja`: グループチャット | `ko`: 그룹 채팅 | `ru`: Групповой чат | `tr`: Grup Sohbeti

### 16. Private Message / Direct Chat
- **Context:** Chat tab, notifications.
- `en`: Direct / Private Message | `fa`: پیام خصوصی | `zh-Hans`: 私信 | `zh-Hant`: 私訊 | `hi`: व्यक्तिगत संदेश | `de`: Direktnachricht | `fr`: Message privé | `it`: Messaggio privato | `es`: Mensaje privado | `ar`: رسالة خاصة | `pt`: Mensagem direta | `ja`: ダイレクトメッセージ | `ko`: 개인 메시지 | `ru`: Личное сообщение | `tr`: Özel Mesaj

### 17. Read Receipt
- **Context:** Chat message status.
- `en`: Seen | `fa`: خوانده‌شده | `zh-Hans`: 已读 | `zh-Hant`: 已讀 | `hi`: देखा गया | `de`: Gelesen | `fr`: Vu | `it`: Letto | `es`: Leído | `ar`: تمت القراءة | `pt`: Lida | `ja`: 既読 | `ko`: 읽음 | `ru`: Прочитано | `tr`: Görüldü

### 18. Incoming Audio Call
- **Context:** Call notification & screen.
- `en`: Incoming audio call | `fa`: تماس صوتی ورودی | `zh-Hans`: 语音来电 | `zh-Hant`: 語音來電 | `hi`: आने वाली ऑडियो कॉल | `de`: Eingehender Audioanruf | `fr`: Appel audio entrant | `it`: Chiamata audio in arrivo | `es`: Llamada de audio entrante | `ar`: مكالمة صوتية واردة | `pt`: Chamada de áudio recebida | `ja`: 音声着信 | `ko`: 음성 통화 수신 | `ru`: Входящий аудиозвонок | `tr`: Gelen sesli arama

### 19. Incoming Video Call
- **Context:** Call notification & screen (aligned between Android and backend).
- `en`: Incoming video call | `fa`: تماس تصویری ورودی | `zh-Hans`: 视频来电 | `zh-Hant`: 視訊來電 | `hi`: आने वाली वीडियो कॉल | `de`: Eingehender Videoanruf | `fr`: Appel vidéo entrant | `it`: Videochiamata in arrivo | `es`: Videollamada entrante | `ar`: مكالمة فيديو واردة | `pt`: Chamada de vídeo recebida | `ja`: ビデオ着信 | `ko`: 영상 통화 수신 | `ru`: Входящий видеозвонок | `tr`: Gelen görüntülü arama

### 20. Audio Call
- **Context:** Call button/badge.
- `en`: Audio Call | `fa`: تماس صوتی | `zh-Hans`: 语音通话 | `zh-Hant`: 語音通話 | `hi`: ऑडियो कॉल | `de`: Audioanruf | `fr`: Appel audio | `it`: Chiamata audio | `es`: Llamada de audio | `ar`: مكالمة صوتية | `pt`: Chamada de áudio | `ja`: 音声通話 | `ko`: 음성 통화 | `ru`: Аудиозвонок | `tr`: Sesli Arama

### 21. User Profile
- **Context:** Nav tab, profile header.
- `en`: Profile | `fa`: نمایه | `zh-Hans`: 个人资料 | `zh-Hant`: 個人檔案 | `hi`: प्रोफ़ाइल | `de`: Profil | `fr`: Profil | `it`: Profilo | `es`: Perfil | `ar`: الملف الشخصي | `pt`: Perfil | `ja`: プロフィール | `ko`: 프로필 | `ru`: Профиль | `tr`: Profil

### 22. Account Settings
- **Context:** Profile/settings screen.
- `en`: Account Settings | `fa`: تنظیمات حساب | `zh-Hans`: 账号设置 | `zh-Hant`: 帳號設定 | `hi`: खाता सेटिंग्स | `de`: Kontoeinstellungen | `fr`: Paramètres du compte | `it`: Impostazioni account | `es`: Ajustes de la cuenta | `ar`: إعدادات الحساب | `pt`: Configurações da conta | `ja`: アカウント設定 | `ko`: 계정 설정 | `ru`: Настройки аккаунта | `tr`: Hesap Ayarları

### 23. Kilometer (`km`)
- **Context:** Distance unit across stats, tracking, profile, leaderboard.
- **CRITICAL:** Persian MUST use `کیلومتر` (never `کم`). Arabic officially uses `كم`.
- `en`: km | `fa`: کیلومتر | `zh-Hans`: 公里 | `zh-Hant`: 公里 | `hi`: किमी | `de`: km | `fr`: km | `it`: km | `es`: km | `ar`: كم | `pt`: km | `ja`: km | `ko`: km | `ru`: км | `tr`: km

### 24. Meter (`m`)
- **Context:** Short distances / GPS accuracy.
- `en`: m | `fa`: متر | `zh-Hans`: 米 | `zh-Hant`: 公尺 | `hi`: मीटर | `de`: m | `fr`: m | `it`: m | `es`: m | `ar`: م | `pt`: m | `ja`: m | `ko`: m | `ru`: м | `tr`: m

### 25. Minute (`min`)
- **Context:** Race duration chips & summaries.
- `en`: min | `fa`: دقیقه | `zh-Hans`: 分钟 | `zh-Hant`: 分鐘 | `hi`: मिनट | `de`: Min. | `fr`: min | `it`: min | `es`: min | `ar`: دقيقة | `pt`: min | `ja`: 分 | `ko`: 분 | `ru`: мин | `tr`: dk

### 26. Hour (`h`)
- **Context:** Endurance duration & pace.
- `en`: h | `fa`: ساعت | `zh-Hans`: 小时 | `zh-Hant`: 小時 | `hi`: घंटे | `de`: Std. | `fr`: h | `it`: h | `es`: h | `ar`: ساعة | `pt`: h | `ja`: 時間 | `ko`: 시간 | `ru`: ч | `tr`: sa

### 27. Day
- **Context:** Weekly plan day index (`Day %1$d`).
- `en`: Day %1$d | `fa`: روز %1$d | `zh-Hans`: 第%1$d天 | `zh-Hant`: 第%1$d天 | `hi`: दिन %1$d | `de`: Tag %1$d | `fr`: Jour %1$d | `it`: Giorno %1$d | `es`: Día %1$d | `ar`: اليوم %1$d | `pt`: Dia %1$d | `ja`: %1$d日目 | `ko`: %1$d일차 | `ru`: День %1$d | `tr`: %1$d. Gün

### 28. Calories (`kcal`)
- **Context:** Energy expenditure metric.
- `en`: kcal | `fa`: کیلوکالری | `zh-Hans`: 千卡 | `zh-Hant`: 大卡 | `hi`: किलोकैलोरी | `de`: kcal | `fr`: kcal | `it`: kcal | `es`: kcal | `ar`: سعرة | `pt`: kcal | `ja`: kcal | `ko`: kcal | `ru`: ккал | `tr`: kcal

### 29. Kilogram (`kg`)
- **Context:** User body weight for calorie estimation.
- `en`: kg | `fa`: کیلوگرم | `zh-Hans`: 公斤 | `zh-Hant`: 公斤 | `hi`: किग्रा | `de`: kg | `fr`: kg | `it`: kg | `es`: kg | `ar`: كجم | `pt`: kg | `ja`: kg | `ko`: kg | `ru`: кг | `tr`: kg

### 30. Points (`pts`)
- **Context:** Anti-cheat integrity rule severity badge.
- `en`: +%1$s pts | `fa`: +%1$s امتیاز | `zh-Hans`: +%1$s 分 | `zh-Hant`: +%1$s 分 | `hi`: +%1$s अंक | `de`: +%1$s Pkt. | `fr`: +%1$s pts | `it`: +%1$s pt | `es`: +%1$s pts | `ar`: +%1$s نقطة | `pt`: +%1$s pts | `ja`: +%1$s 点 | `ko`: +%1$s점 | `ru`: +%1$s б. | `tr`: +%1$s puan

### 31. Anti-Cheat / Fair Play
- **Context:** Live race verification badge and dialog.
- `en`: Fair Play / Anti-Cheat | `fa`: بازی منصفانه / ضدتقلب | `zh-Hans`: 公平竞赛 / 反作弊 | `zh-Hant`: 公平競賽 / 反作弊 | `hi`: निष्पक्ष खेल / धोखाधड़ी रोकथाम | `de`: Fairplay / Betrugsschutz | `fr`: Fair-play / Anti-triche | `it`: Fair play / Anti-imbrogli | `es`: Juego limpio / Antitrampas | `ar`: اللعب النظيف / مكافحة الغش | `pt`: Jogo limpo / Antitrapaça | `ja`: フェアプレー / 不正検知 | `ko`: 페어플레이 / 부정행위 방지 | `ru`: Честная игра / Античит | `tr`: Adil Oyun / Hile Koruması

### 32. Offline (no network)
- **Context:** Solo mode badge, status chip.
- `en`: Offline | `fa`: بدون اینترنت | `zh-Hans`: 离线 | `zh-Hant`: 離線 | `hi`: ऑफ़लाइन | `de`: Offline | `fr`: Hors ligne | `it`: Offline | `es`: Sin conexión | `ar`: دون اتصال | `pt`: Sem conexão | `ja`: オフライン | `ko`: 오프라인 | `ru`: Офлайн | `tr`: Çevrimdışı
