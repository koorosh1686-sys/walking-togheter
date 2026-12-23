package com.example.notifications

import android.util.Log
import com.example.WalkingTogetherApp
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class WalkingTogetherMessagingService : FirebaseMessagingService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        Log.d(TAG, "FCM token refreshed")
        val app = application as? WalkingTogetherApp ?: return
        serviceScope.launch {
            app.container.userRepository.registerFcmToken(token)
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val data = message.data
        val type = data["notificationType"].orEmpty()
        val channelId = when {
            type.contains("CALL") -> NotificationHelper.CHANNEL_CALLS
            type.contains("RACE") || type.contains("FRIEND") -> NotificationHelper.CHANNEL_RACES
            else -> NotificationHelper.CHANNEL_MESSAGES
        }

        val localized = com.example.i18n.LocaleManager.createLocalizedContext(this, com.example.i18n.LocaleManager.currentLanguage)
        val title = message.notification?.title ?: data["title"] ?: localized.getString(com.example.R.string.app_name)
        val body = message.notification?.body ?: data["body"] ?: localized.getString(com.example.R.string.notif_default_body)

        NotificationHelper.showNotification(
            context = this,
            channelId = channelId,
            title = title,
            body = body,
            extras = data
        )
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "WTMessagingService"
    }
}
