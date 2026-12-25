# Privacy Policy — Walking Together

**Effective Date:** December 2026  
**Application:** Walking Together (`com.aistudio.walkingtogether.wtkpzq`)  
**Website:** https://walkingtogether.ir  
**Contact Email:** koorosh1686@gmail.com  

## 1. Overview
Walking Together is a social fitness and walking/running competition app. We do not show third-party advertisements and do not offer real-money betting or gambling.

## 2. Information We Collect
We collect only the information needed to operate the features you choose to use:

- **Account Information:** Display name, email address, unique user identifier, optional bio, and preferred language when you create an account (using Firebase Authentication). Guest mode stores solo workout data locally on your device without creating an account.
- **Fitness & Activity Data:** User-provided body weight and daily distance goal, recorded race/run distance, elapsed time, step count, estimated calories burned, level progression, and anti-cheat verification scores.
- **Location Data:** Precise and approximate GPS location collected **only while an active race or run session is running** (including via a visible foreground tracking notification when the screen is off) to compute distance, pace, route points, and anti-cheat verification.
- **Messages & Social Data:** Direct messages, group chat memberships, group metadata, race invitations, and leaderboard rankings.
- **Audio & Video Calls:** Real-time audio and video streams processed strictly for active calls you place or accept via LiveKit. Calls are not recorded by Walking Together.
- **Device & Notification Data:** Firebase Cloud Messaging (FCM) device token and device model name solely to deliver message, call, and race notifications.

## 3. How We Use Information
- To authenticate your account and synchronize your profile across devices.
- To track races, calculate levels (1 level per 10 km), and maintain fair leaderboards with anti-cheat verification.
- To deliver real-time chat, group messaging, calls, and push notifications.
- To prevent abuse, cheating, and unauthorized access.

## 4. Infrastructure & Service Providers
We do not sell your personal information. Data is processed strictly by infrastructure providers needed to run the app:
- **Google Firebase** (Authentication, Cloud Firestore for user profiles, Firebase Cloud Messaging for notifications).
- **LiveKit** (Real-time audio/video transport during active calls).
- **Walking Together API Server** (`https://api.walkingtogether.ir`, PostgreSQL and Redis hosted for races, leaderboards, chat, and device tokens).

## 5. Data Security & Retention
All release network traffic uses encrypted HTTPS/WSS connections. Password handling is delegated to Firebase Authentication and server-side hashing—passwords are never written to Firestore or stored in plaintext. Detailed anti-cheat raw GPS points are automatically pruned according to server retention settings (minimum 7 days, default 14 days).

## 6. Your Rights & Account Deletion
You can view or update your profile directly in the app. You can permanently delete your account inside the app via **Profile → Account & Security → Delete Account**, which removes your backend records, Firestore profile document, and Firebase Authentication account (recent sign-in may be required for security). You may also request deletion by emailing `koorosh1686@gmail.com`.

## 7. Children's Privacy
Walking Together is not intended for children under 13. If you believe a child has submitted personal data, contact us so we can delete it.

## 8. Changes to This Policy
We may update this policy when app features change. Updates will be published at `https://walkingtogether.ir/privacy`.
