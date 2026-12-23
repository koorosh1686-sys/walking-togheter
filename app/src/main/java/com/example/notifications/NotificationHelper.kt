package com.example.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import kotlin.math.abs

object NotificationHelper {
    const val CHANNEL_MESSAGES = "walking_together_messages"
    const val CHANNEL_CALLS = "walking_together_calls"
    const val CHANNEL_RACES = "walking_together_races"

    fun ensureChannels(context: Context) {
        val localized = com.example.i18n.LocaleManager.createLocalizedContext(
            context,
            com.example.i18n.LocaleManager.currentLanguage
        )
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val messagesChannel = NotificationChannel(
            CHANNEL_MESSAGES,
            localized.getString(R.string.messages_channel_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = localized.getString(R.string.messages_channel_description)
        }

        val callsChannel = NotificationChannel(
            CHANNEL_CALLS,
            localized.getString(R.string.calls_channel_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = localized.getString(R.string.calls_channel_description)
            enableVibration(true)
        }

        val racesChannel = NotificationChannel(
            CHANNEL_RACES,
            localized.getString(R.string.races_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = localized.getString(R.string.races_channel_description)
        }

        manager.createNotificationChannels(listOf(messagesChannel, callsChannel, racesChannel))
    }

    fun showNotification(
        context: Context,
        channelId: String,
        title: String,
        body: String,
        extras: Map<String, String>
    ) {
        ensureChannels(context)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            extras.forEach { (k, v) -> putExtra(k, v) }
        }
        val requestKey = extras["conversationId"]
            ?: extras["callId"]
            ?: "$channelId:$title:$body"
        val requestCode = abs(requestKey.hashCode())
        val pendingIntent = PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setPriority(
                if (channelId == CHANNEL_CALLS) NotificationCompat.PRIORITY_MAX
                else NotificationCompat.PRIORITY_HIGH
            )
            .setCategory(
                if (channelId == CHANNEL_CALLS) NotificationCompat.CATEGORY_CALL
                else NotificationCompat.CATEGORY_MESSAGE
            )
            .setContentIntent(pendingIntent)
            .build()

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching {
            manager.notify(requestCode, notification)
        }.onFailure { err ->
            Log.w("NotificationHelper", "Unable to post notification: ${err.message}")
        }
    }
}
