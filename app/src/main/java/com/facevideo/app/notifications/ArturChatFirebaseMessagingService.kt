package com.facevideo.app.notifications

import android.util.Log
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

class ArturChatFirebaseMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        super.onNewToken(token)
        PushTokenRegistrar.storeToken(applicationContext, token)
        Log.i(TAG, "FCM token refreshed and stored locally.")
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val data = message.data
        val type = data["type"] ?: "message"
        val notificationId = data["entity_id"]
            ?: data["message_id"]
            ?: data["call_id"]
            ?: message.messageId
            ?: System.currentTimeMillis().toString()
        val releaseVersion = data["release_version"]
        val title = message.notification?.title
            ?: data["title"]
            ?: when (type) {
                "call" -> "Входящий звонок"
                "release" -> "Вышла новая версия A-Chat"
                else -> "Новое сообщение"
            }
        val body = message.notification?.body
            ?: data["body"]
            ?: when (type) {
                "call" -> "Тебе звонят в A-Chat"
                "release" -> "Версия ${releaseVersion.orEmpty()} уже доступна. Нажми, чтобы посмотреть обновление."
                else -> "Открой A-Chat, чтобы прочитать сообщение"
            }

        AppNotificationManager(this).showRemoteNotification(
            notificationId = notificationId,
            title = title,
            body = body,
            type = type,
            releaseVersion = releaseVersion,
            releaseUrl = data["release_url"],
            chatId = data["chat_id"],
            senderId = data["sender_id"],
            senderAvatarUrl = data["sender_avatar_url"],
            createdAt = data["created_at"]
        )
    }

    private companion object {
        const val TAG = "ArturChatFCM"
    }
}
