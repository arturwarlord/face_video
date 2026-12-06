package com.facevideo.app.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.app.RemoteInput
import android.util.Log
import androidx.work.Data
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager

/**
 * Captures Android's inline reply and hands network work to WorkManager.
 *
 * The receiver returns immediately so Android can dismiss the inline-reply
 * progress indicator; the actual Supabase request continues independently.
 */
class MessageReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        val chatId = intent.getStringExtra(MessageNotificationIntents.EXTRA_CHAT_ID)
        val notificationId = intent.getStringExtra(EXTRA_NOTIFICATION_ID)
            ?: chatId?.let { "conversation:$it" }
        val reply = RemoteInput.getResultsFromIntent(intent)
            ?.getCharSequence(EXTRA_REMOTE_INPUT)
            ?.toString()
            ?.trim()

        if (chatId.isNullOrBlank() || notificationId.isNullOrBlank() || reply.isNullOrBlank()) {
            Log.w(TAG, "Inline reply was missing its chat, notification, or text payload.")
            return
        }

        val request = OneTimeWorkRequestBuilder<MessageReplyWorker>()
            .setInputData(
                Data.Builder()
                    .putString(MessageReplyWorker.KEY_CHAT_ID, chatId)
                    .putString(MessageReplyWorker.KEY_REPLY_TEXT, reply)
                    .putString(MessageReplyWorker.KEY_NOTIFICATION_ID, notificationId)
                    .build()
            )
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()

        try {
            WorkManager.getInstance(appContext).enqueue(request)
            Log.i(TAG, "Queued inline notification reply for chat $chatId.")
        } catch (error: Exception) {
            Log.e(TAG, "Could not queue inline notification reply.", error)
            AppNotificationManager(appContext).showReplyFailure(notificationId, chatId)
        }
    }

    companion object {
        const val EXTRA_NOTIFICATION_ID = "com.facevideo.app.EXTRA_REPLY_NOTIFICATION_ID"
        const val EXTRA_REMOTE_INPUT = "com.facevideo.app.EXTRA_NOTIFICATION_REPLY_TEXT"
        private const val TAG = "ArturChatReply"
    }
}
