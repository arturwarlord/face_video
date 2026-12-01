package com.facevideo.app.notifications

import android.content.BroadcastReceiver
import android.app.NotificationManager
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.util.Log
import com.facevideo.app.data.SupabaseChatRepository
import com.facevideo.app.data.SupabaseClientProvider
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Sends a text reply directly from the Android notification shade.
 * The receiver is private to this app and uses the signed-in Supabase session;
 * chat membership and message insertion remain protected by database RLS.
 */
class MessageReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        val chatId = intent.getStringExtra(MessageNotificationIntents.EXTRA_CHAT_ID)
        val notificationId = intent.getStringExtra(EXTRA_NOTIFICATION_ID)
        val reply = RemoteInput.getResultsFromIntent(intent)
            ?.getCharSequence(EXTRA_REMOTE_INPUT)
            ?.toString()
            ?.trim()

        if (chatId.isNullOrBlank() || reply.isNullOrBlank()) {
            pendingResult.finish()
            return
        }

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val client = SupabaseClientProvider.client
                    ?: throw IllegalStateException("Сервис сообщений сейчас недоступен.")
                client.auth.currentUserOrNull()
                    ?: throw IllegalStateException("Войдите в A-Chat, чтобы отправить ответ.")
                SupabaseChatRepository(client).sendMessage(chatId = chatId, text = reply)
                if (!notificationId.isNullOrBlank()) {
                    appContext.getSystemService(NotificationManager::class.java)
                        .cancel(notificationId.hashCode())
                }
                Log.i(TAG, "Inline notification reply sent for chat $chatId.")
            } catch (error: Exception) {
                Log.e(TAG, "Could not send inline notification reply.", error)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val EXTRA_NOTIFICATION_ID = "com.facevideo.app.EXTRA_REPLY_NOTIFICATION_ID"
        const val EXTRA_REMOTE_INPUT = "com.facevideo.app.EXTRA_NOTIFICATION_REPLY_TEXT"
        private const val TAG = "ArturChatReply"
    }
}
