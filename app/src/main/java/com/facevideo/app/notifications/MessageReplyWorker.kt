package com.facevideo.app.notifications

import android.app.NotificationManager
import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.facevideo.app.data.SupabaseChatRepository
import com.facevideo.app.data.SupabaseClientProvider
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout

/**
 * Sends an inline-reply message using the same persisted Supabase session as the app.
 * WorkManager keeps this request alive if Android backgrounds or recreates the process.
 */
class MessageReplyWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val chatId = inputData.getString(KEY_CHAT_ID)
        val replyText = inputData.getString(KEY_REPLY_TEXT)?.trim()
        val notificationId = inputData.getString(KEY_NOTIFICATION_ID)

        if (chatId.isNullOrBlank() || replyText.isNullOrBlank() || notificationId.isNullOrBlank()) {
            Log.e(TAG, "Inline reply work is missing required input.")
            return Result.failure()
        }

        return try {
            val client = SupabaseClientProvider.client
                ?: throw IllegalStateException("Сервис сообщений сейчас недоступен.")

            val authStatus = withTimeout(AUTH_INITIALIZATION_TIMEOUT_MS) {
                client.auth.sessionStatus.first { it !is SessionStatus.Initializing }
            }
            if (authStatus !is SessionStatus.Authenticated || client.auth.currentUserOrNull() == null) {
                throw IllegalStateException("Войдите в A-Chat, чтобы отправить ответ.")
            }

            withTimeout(SEND_TIMEOUT_MS) {
                SupabaseChatRepository(client).sendText(chatId = chatId, text = replyText)
            }

            applicationContext.getSystemService(NotificationManager::class.java)
                .cancel(notificationId.hashCode())
            Log.i(TAG, "Inline notification reply sent for chat $chatId.")
            Result.success()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.e(TAG, "Could not send inline notification reply for chat $chatId.", error)
            AppNotificationManager(applicationContext).showReplyFailure(notificationId, chatId)
            Result.failure()
        }
    }

    companion object {
        const val KEY_CHAT_ID = "com.facevideo.app.WORK_REPLY_CHAT_ID"
        const val KEY_REPLY_TEXT = "com.facevideo.app.WORK_REPLY_TEXT"
        const val KEY_NOTIFICATION_ID = "com.facevideo.app.WORK_REPLY_NOTIFICATION_ID"

        private const val AUTH_INITIALIZATION_TIMEOUT_MS = 20_000L
        private const val SEND_TIMEOUT_MS = 25_000L
        private const val TAG = "ArturChatReplyWorker"
    }
}
