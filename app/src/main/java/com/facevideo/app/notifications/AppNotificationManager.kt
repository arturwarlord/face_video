package com.facevideo.app.notifications

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.app.Person
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.facevideo.app.data.ArturChatImageCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.os.Build
import android.os.VibrationEffect
import org.json.JSONArray
import org.json.JSONObject
import android.os.Vibrator
import com.facevideo.app.MainActivity
import com.facevideo.app.R

internal object CallNotificationIntents {
    const val EXTRA_CALL_ID = "com.facevideo.app.EXTRA_NOTIFICATION_CALL_ID"
    const val EXTRA_CALL_ACTION = "com.facevideo.app.EXTRA_NOTIFICATION_CALL_ACTION"
    const val ACTION_ANSWER = "answer"
    const val ACTION_DECLINE = "decline"
}
internal object ReleaseNotificationIntents {
    const val EXTRA_RELEASE_VERSION = "com.facevideo.app.EXTRA_RELEASE_NOTIFICATION_VERSION"
    const val EXTRA_RELEASE_URL = "com.facevideo.app.EXTRA_RELEASE_NOTIFICATION_URL"
}

internal object MessageNotificationIntents {
    const val EXTRA_CHAT_ID = "com.facevideo.app.EXTRA_MESSAGE_NOTIFICATION_CHAT_ID"
    const val EXTRA_SENDER_ID = "com.facevideo.app.EXTRA_MESSAGE_NOTIFICATION_SENDER_ID"
}

internal data class MessageNotificationAction(
    val chatId: String,
    val senderId: String?,
    val nonce: Long
)

private data class StoredNotificationMessage(
    val eventId: String,
    val senderName: String,
    val senderId: String,
    val body: String,
    val timestamp: Long,
    val senderAvatarUrl: String? = null
)


/**
 * Displays local Realtime notifications and remote FCM notifications.
 * Incoming-call notifications use Android CallStyle on API 31+ and expose
 * Accept/Decline actions that are routed through the signed-in app session.
 */
class AppNotificationManager(context: Context) {
    private val appContext = context.applicationContext
    private val manager = appContext.getSystemService(NotificationManager::class.java)
    private val avatarImageCache = ArturChatImageCache(appContext)
    private val avatarRefreshScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var incomingRingtonePlayer: MediaPlayer? = null
    @Volatile private var incomingCallVibrator: Vibrator? = null

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannels(
                listOf(
                    NotificationChannel(MESSAGE_CHANNEL_ID, "Сообщения", NotificationManager.IMPORTANCE_HIGH).apply {
                        description = "Новые сообщения в A-Chat"
                        enableVibration(true)
                        setShowBadge(true)
                    },
                    NotificationChannel(CALL_CHANNEL_ID, "Звонки", NotificationManager.IMPORTANCE_HIGH).apply {
                        description = "Входящие звонки A-Chat"
                        enableVibration(true)
                        setShowBadge(true)
                    },
                    NotificationChannel(RELEASE_CHANNEL_ID, "Обновления A-Chat", NotificationManager.IMPORTANCE_HIGH).apply {
                        description = "Уведомления о новых версиях A-Chat"
                        enableVibration(true)
                        setShowBadge(false)
                    }
                )
            )
        }
    }

    fun showRemoteNotification(
        notificationId: String,
        title: String,
        body: String,
        type: String,
        releaseVersion: String? = null,
        releaseUrl: String? = null,
        chatId: String? = null,
        senderId: String? = null,
        senderAvatarUrl: String? = null,
        createdAt: String? = null
    ) {
        if (
            Build.VERSION.SDK_INT >= 33 &&
            appContext.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return

        val isCall = type == "call"
        val isRelease = type == "release"
        val channelId = when {
            isCall -> CALL_CHANNEL_ID
            isRelease -> RELEASE_CHANNEL_ID
            else -> MESSAGE_CHANNEL_ID
        }
        if (!isCall && !isRelease && !chatId.isNullOrBlank()) {
            showConversationMessage(
                eventId = notificationId,
                senderName = title,
                body = body,
                chatId = chatId,
                senderId = senderId,
                senderAvatarUrl = senderAvatarUrl,
                createdAt = createdAt
            )
            return
        }
        val intent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (isRelease && !releaseVersion.isNullOrBlank()) {
                putExtra(ReleaseNotificationIntents.EXTRA_RELEASE_VERSION, releaseVersion)
                putExtra(ReleaseNotificationIntents.EXTRA_RELEASE_URL, releaseUrl)
            }
            if (!isCall && !isRelease && !chatId.isNullOrBlank()) {
                putExtra(MessageNotificationIntents.EXTRA_CHAT_ID, chatId)
                putExtra(MessageNotificationIntents.EXTRA_SENDER_ID, senderId)
            }
        }
        val pendingIntent = PendingIntent.getActivity(
            appContext,
            notificationId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        if (!isCall && !isRelease) incrementUnreadMessageCount(notificationId)
        val appearance = appContext.getSharedPreferences("arturchat_appearance", Context.MODE_PRIVATE)
        val notificationAccent = when {
            appearance.getBoolean("orange_chocolate_theme_enabled", false) -> 0xFFFF9B3D.toInt()
            appearance.getBoolean("black_theme_enabled", false) -> 0xFF91A4FF.toInt()
            else -> 0xFF5266D8.toInt()
        }

        val receivedAt = System.currentTimeMillis()
        val timeLabel = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(receivedAt))
        val builder = Notification.Builder(appContext, channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(notificationAccent)
            .setWhen(receivedAt)
            .setShowWhen(true)
            .setContentTitle(if (isCall || isRelease) title else "$timeLabel  ·  $title")
            .setContentText(body.take(140))
            .setStyle(Notification.BigTextStyle().bigText(body.take(1000)))
            .setContentIntent(pendingIntent)
            .setAutoCancel(!isCall)
            .setOngoing(isCall)
            .setCategory(
                when {
                    isCall -> Notification.CATEGORY_CALL
                    isRelease -> Notification.CATEGORY_EVENT
                    else -> Notification.CATEGORY_MESSAGE
                }
            )
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setDefaults(Notification.DEFAULT_SOUND or Notification.DEFAULT_VIBRATE)

        if (!isCall && !isRelease) {
            builder.setGroup(MESSAGE_NOTIFICATION_GROUP)
                .setNumber(1)
            if (!chatId.isNullOrBlank()) {
                builder.addAction(messageReplyAction(notificationId, chatId))
            }
        }
        if (isRelease) builder.setOnlyAlertOnce(true)

        if (isCall && notificationId.isNotBlank()) {
            val answerIntent = callActionPendingIntent(notificationId, CallNotificationIntents.ACTION_ANSWER)
            val declineIntent = callActionPendingIntent(notificationId, CallNotificationIntents.ACTION_DECLINE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val caller = Person.Builder().setName(title).setImportant(true).build()
                builder.setStyle(
                    Notification.CallStyle.forIncomingCall(caller, declineIntent, answerIntent)
                )
            } else {
                builder.addAction(
                    Notification.Action.Builder(
                        Icon.createWithResource(appContext, R.drawable.ic_notification),
                        "Отклонить",
                        declineIntent
                    ).build()
                )
                builder.addAction(
                    Notification.Action.Builder(
                        Icon.createWithResource(appContext, R.drawable.ic_notification),
                        "Принять",
                        answerIntent
                    ).build()
                )
            }
        }

        manager.notify(notificationId.hashCode(), builder.build())
    }

    private fun messageReplyAction(notificationId: String, chatId: String): Notification.Action {
        val replyIntent = Intent(appContext, MessageReplyReceiver::class.java).apply {
            action = "com.facevideo.app.MESSAGE_NOTIFICATION_REPLY.$notificationId"
            putExtra(MessageNotificationIntents.EXTRA_CHAT_ID, chatId)
            putExtra(MessageReplyReceiver.EXTRA_NOTIFICATION_ID, notificationId)
        }
        val replyPendingIntent = PendingIntent.getBroadcast(
            appContext,
            "reply:$notificationId".hashCode(),
            replyIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )
        val remoteInput = RemoteInput.Builder(MessageReplyReceiver.EXTRA_REMOTE_INPUT)
            .setLabel("Сообщение…")
            .build()
        return Notification.Action.Builder(
            Icon.createWithResource(appContext, R.drawable.ic_notification),
            "Ответить",
            replyPendingIntent
        )
            .addRemoteInput(remoteInput)
            .setAllowGeneratedReplies(true)
            .build()
    }

    fun cancelNotification(notificationId: String) {
        manager.cancel(notificationId.hashCode())
    }

    /**
     * Removes the conversation notification once its messages have been marked read.
     * Also clears stored MessagingStyle history and legacy per-message cards.
     */
    fun clearConversationNotification(
        chatId: String,
        readMessageIds: Collection<String> = emptyList()
    ) {
        if (chatId.isBlank()) return

        val history = synchronized(MESSAGE_HISTORY_LOCK) {
            val preferences = messageHistoryPreferences()
            val stored = loadMessageHistory(chatId)
            val readIds = LinkedHashSet(
                preferences.getStringSet(KEY_READ_NOTIFICATION_IDS, emptySet()).orEmpty()
            )
            readIds.addAll(stored.map { it.eventId }.filter { it.isNotBlank() })
            readIds.addAll(readMessageIds.filter { it.isNotBlank() })
            while (readIds.size > MAX_READ_NOTIFICATION_IDS) {
                val oldestId = readIds.firstOrNull() ?: break
                readIds.remove(oldestId)
            }
            preferences.edit()
                .putStringSet(KEY_READ_NOTIFICATION_IDS, readIds)
                .remove("history:$chatId")
                .apply()
            stored
        }

        manager.cancel(conversationNotificationKey(chatId).hashCode())
        history.forEach { item ->
            manager.cancel(item.eventId.hashCode())
        }
    }

    /** Play the device ringtone and vibration while an incoming call is waiting. */
    @Synchronized
    fun startIncomingCallAlert() {
        if (incomingRingtonePlayer != null) return
        val ringtoneUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        if (ringtoneUri != null) {
            val player = MediaPlayer()
            try {
                player.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                player.isLooping = true
                player.setDataSource(appContext, ringtoneUri)
                player.setOnPreparedListener { prepared ->
                    if (incomingRingtonePlayer === prepared) {
                        runCatching { prepared.start() }
                            .onFailure { android.util.Log.w(TAG, "Could not start incoming ringtone", it) }
                    } else {
                        runCatching { prepared.release() }
                    }
                }
                player.setOnErrorListener { failed, _, _ ->
                    synchronized(this) {
                        if (incomingRingtonePlayer === failed) incomingRingtonePlayer = null
                    }
                    runCatching { failed.release() }
                    true
                }
                incomingRingtonePlayer = player
                player.prepareAsync()
            } catch (error: Exception) {
                incomingRingtonePlayer = null
                runCatching { player.release() }
                android.util.Log.w(TAG, "Could not prepare incoming ringtone", error)
            }
        }

        @Suppress("DEPRECATION")
        runCatching {
            val vibrator = appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            if (vibrator?.hasVibrator() == true) {
                incomingCallVibrator = vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 650, 450), 0))
                } else {
                    vibrator.vibrate(longArrayOf(0, 650, 450), 0)
                }
            }
        }.onFailure { android.util.Log.w(TAG, "Could not vibrate for incoming call", it) }
    }

    @Synchronized
    fun stopIncomingCallAlert() {
        val player = incomingRingtonePlayer
        incomingRingtonePlayer = null
        if (player != null) {
            runCatching { if (player.isPlaying) player.stop() }
            runCatching { player.release() }
        }
        val vibrator = incomingCallVibrator
        incomingCallVibrator = null
        runCatching { vibrator?.cancel() }
    }

    private fun callActionPendingIntent(callId: String, action: String): PendingIntent {
        val intent = Intent(appContext, MainActivity::class.java).apply {
            this.action = "com.facevideo.app.CALL_NOTIFICATION.$action.$callId"
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(CallNotificationIntents.EXTRA_CALL_ID, callId)
            putExtra(CallNotificationIntents.EXTRA_CALL_ACTION, action)
        }
        val requestCode = "${callId}:${action}".hashCode()
        return PendingIntent.getActivity(
            appContext,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun showMessage(
        notificationId: String,
        title: String,
        body: String,
        chatId: String,
        senderId: String,
        createdAt: String? = null,
        senderAvatarUrl: String? = null
    ) {
        if (
            Build.VERSION.SDK_INT >= 33 &&
            appContext.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        showConversationMessage(
            eventId = notificationId,
            senderName = title,
            body = body,
            chatId = chatId,
            senderId = senderId,
            senderAvatarUrl = senderAvatarUrl,
            createdAt = createdAt
        )
    }

    /**
     * Keeps a single expandable MessagingStyle notification per conversation.
     * Recent messages from the same chat live inside that notification; another
     * chat receives a separate child card under the A-Chat notification group.
     */
    private fun showConversationMessage(
        eventId: String,
        senderName: String,
        body: String,
        chatId: String,
        senderId: String?,
        senderAvatarUrl: String?,
        createdAt: String?
    ) {
        if (chatId.isBlank()) return
        if (wasNotificationAlreadyRead(eventId)) return
        if (isConversationVisible(chatId)) {
            android.util.Log.d(TAG, "Suppressing notification for the conversation currently on screen.")
            return
        }

        incrementUnreadMessageCount(eventId)

        val message = StoredNotificationMessage(
            eventId = eventId,
            senderName = senderName.ifBlank { "Новое сообщение" },
            senderId = senderId.orEmpty(),
            body = body.take(1000),
            timestamp = parseNotificationTimestamp(createdAt) ?: System.currentTimeMillis(),
            senderAvatarUrl = senderAvatarUrl?.takeIf { it.startsWith("https://", ignoreCase = true) }
        )
        val history = appendMessageToHistory(chatId, message)
        // On upgrade, clear already-visible per-message cards created by old versions.
        clearLegacyMessageNotificationsOnce()
        history.forEach { oldMessage ->
            manager.cancel(oldMessage.eventId.hashCode())
        }

        // Post immediately; download/decoding happens off the UI and FCM callback threads.
        postConversationNotification(chatId, emptyMap(), onlyAlertOnce = false)
        if (history.any { !it.senderAvatarUrl.isNullOrBlank() }) {
            refreshConversationNotificationAvatars(chatId)
        }
    }

    private fun refreshConversationNotificationAvatars(chatId: String) {
        avatarRefreshScope.launch {
            val avatars = LinkedHashMap<String, Bitmap>()
            val initialHistory = loadMessageHistory(chatId)
            latestAvatarMessages(initialHistory).forEach { item ->
                loadNotificationAvatar(item)?.let { avatars[item.senderId] = it }
            }

            // A second message can arrive while images are downloading. Include
            // any newly added sender before updating the single conversation card.
            val latestHistory = loadMessageHistory(chatId)
            latestAvatarMessages(latestHistory)
                .filterNot { it.senderId in avatars }
                .forEach { item ->
                    loadNotificationAvatar(item)?.let { avatars[item.senderId] = it }
                }

            if (avatars.isNotEmpty() && latestHistory.isNotEmpty()) {
                postConversationNotification(
                    chatId = chatId,
                    avatarsBySenderId = avatars,
                    onlyAlertOnce = true
                )
            }
        }
    }

    private fun latestAvatarMessages(
        history: List<StoredNotificationMessage>
    ): List<StoredNotificationMessage> {
        val seen = mutableSetOf<String>()
        return history.asReversed().filter { item ->
            item.senderId.isNotBlank() &&
                !item.senderAvatarUrl.isNullOrBlank() &&
                seen.add(item.senderId)
        }
    }

    /**
     * Uses the existing private avatar cache. Supabase avatar URLs are public
     * profile-image URLs; cache keys are scoped to sender IDs and refreshed
     * when the versioned URL changes.
     */
    private fun loadNotificationAvatar(item: StoredNotificationMessage): Bitmap? {
        val sourceUrl = item.senderAvatarUrl
            ?.takeIf { it.startsWith("https://", ignoreCase = true) }
            ?: return null
        if (item.senderId.isBlank()) return null

        val bytes = runCatching {
            avatarImageCache.fetchAndStore(
                kind = "notification_avatars",
                ownerId = item.senderId,
                mediaId = "profile",
                sourceUrl = sourceUrl,
                freshnessMillis = AVATAR_CACHE_FRESHNESS_MS,
                refreshWhenSourceChanges = true
            )
        }.onFailure {
            android.util.Log.w(TAG, "Could not load sender avatar for notification.", it)
        }.getOrNull() ?: return null

        return createCircularAvatar(bytes)
    }

    private fun createCircularAvatar(bytes: ByteArray): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

        var sampleSize = 1
        while (bounds.outWidth / sampleSize > AVATAR_BITMAP_SIZE * 2 ||
            bounds.outHeight / sampleSize > AVATAR_BITMAP_SIZE * 2
        ) {
            sampleSize *= 2
        }
        val source = BitmapFactory.decodeByteArray(
            bytes,
            0,
            bytes.size,
            BitmapFactory.Options().apply { inSampleSize = sampleSize }
        ) ?: return@runCatching null

        val size = AVATAR_BITMAP_SIZE
        val scale = maxOf(size.toFloat() / source.width, size.toFloat() / source.height)
        val width = source.width * scale
        val height = source.height * scale
        val left = (size - width) / 2f
        val top = (size - height) / 2f
        val result = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val path = Path().apply {
            addCircle(size / 2f, size / 2f, size / 2f, Path.Direction.CW)
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.save()
        canvas.clipPath(path)
        canvas.drawBitmap(source, null, RectF(left, top, left + width, top + height), paint)
        canvas.restore()
        source.recycle()
        result
    }.onFailure {
        android.util.Log.w(TAG, "Could not decode sender avatar for notification.", it)
    }.getOrNull()

    private fun postConversationNotification(
        chatId: String,
        avatarsBySenderId: Map<String, Bitmap>,
        onlyAlertOnce: Boolean
    ) {
        synchronized(MESSAGE_HISTORY_LOCK) {
            if (isConversationVisible(chatId)) return
        val currentHistory = loadMessageHistory(chatId)
        val latestMessage = currentHistory.lastOrNull() ?: return
        val conversationKey = conversationNotificationKey(chatId)
        val openIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MessageNotificationIntents.EXTRA_CHAT_ID, chatId)
            putExtra(MessageNotificationIntents.EXTRA_SENDER_ID, latestMessage.senderId)
        }
        val pendingIntent = PendingIntent.getActivity(
            appContext,
            conversationKey.hashCode(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val messagingStyle = Notification.MessagingStyle("Вы")
        currentHistory.forEach { item ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val personBuilder = Person.Builder()
                    .setName(item.senderName)
                    .setKey(item.senderId)
                avatarsBySenderId[item.senderId]?.let { bitmap ->
                    personBuilder.setIcon(Icon.createWithBitmap(bitmap))
                }
                messagingStyle.addMessage(
                    Notification.MessagingStyle.Message(
                        item.body,
                        item.timestamp,
                        personBuilder.build()
                    )
                )
            } else {
                messagingStyle.addMessage(item.body, item.timestamp, item.senderName)
            }
        }

        val appearance = appContext.getSharedPreferences("arturchat_appearance", Context.MODE_PRIVATE)
        val notificationAccent = when {
            appearance.getBoolean("orange_chocolate_theme_enabled", false) -> 0xFFFF9B3D.toInt()
            appearance.getBoolean("black_theme_enabled", false) -> 0xFF91A4FF.toInt()
            else -> 0xFF5266D8.toInt()
        }

        val notificationBuilder = Notification.Builder(appContext, MESSAGE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(notificationAccent)
            .setWhen(latestMessage.timestamp)
            .setShowWhen(true)
            .setContentTitle(latestMessage.senderName)
            .setContentText(latestMessage.body.take(140))
            .setStyle(messagingStyle)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setOnlyAlertOnce(onlyAlertOnce)
            .setGroup(MESSAGE_NOTIFICATION_GROUP)
            .setNumber(currentHistory.size)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setDefaults(Notification.DEFAULT_SOUND or Notification.DEFAULT_VIBRATE)
            .addAction(messageReplyAction(conversationKey, chatId))

        avatarsBySenderId[latestMessage.senderId]?.let { bitmap ->
            notificationBuilder.setLargeIcon(bitmap)
        }
        manager.notify(conversationKey.hashCode(), notificationBuilder.build())
        }
    }

    /** Updates the conversation card while keeping inline reply available after a send error. */
    fun showReplyFailure(notificationId: String, chatId: String) {
        val latest = loadMessageHistory(chatId).lastOrNull()
        val title = latest?.senderName ?: "A-Chat"
        val openIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MessageNotificationIntents.EXTRA_CHAT_ID, chatId)
        }
        val pendingIntent = PendingIntent.getActivity(
            appContext,
            notificationId.hashCode(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val failure = Notification.Builder(appContext, MESSAGE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText("Ответ не отправлен. Откройте чат и повторите попытку.")
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setDefaults(0)
            .setGroup(MESSAGE_NOTIFICATION_GROUP)
            .addAction(messageReplyAction(notificationId, chatId))
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .build()
        manager.notify(notificationId.hashCode(), failure)
    }

    private fun clearLegacyMessageNotificationsOnce() {
        synchronized(MESSAGE_HISTORY_LOCK) {
            val preferences = messageHistoryPreferences()
            if (preferences.getBoolean(KEY_LEGACY_MESSAGE_NOTIFICATIONS_CLEARED, false)) return

            val cleared = runCatching {
                manager.activeNotifications
                    .filter {
                        it.id != UNREAD_BADGE_NOTIFICATION_ID &&
                            it.notification.group == MESSAGE_NOTIFICATION_GROUP
                    }
                    .forEach { manager.cancel(it.tag, it.id) }
            }.isSuccess

            if (cleared) {
                preferences.edit()
                    .putBoolean(KEY_LEGACY_MESSAGE_NOTIFICATIONS_CLEARED, true)
                    .apply()
            }
        }
    }

    private fun appendMessageToHistory(
        chatId: String,
        message: StoredNotificationMessage
    ): List<StoredNotificationMessage> = synchronized(MESSAGE_HISTORY_LOCK) {
        val preferences = messageHistoryPreferences()
        val history = loadMessageHistory(chatId).toMutableList()
        if (history.none { it.eventId == message.eventId }) {
            history.add(message)
        }

        val avatarBySenderId = history.mapNotNull { item ->
            item.senderAvatarUrl?.takeIf { it.isNotBlank() }?.let { item.senderId to it }
        }.toMap()
        val recent = history
            .map { item ->
                if (item.senderAvatarUrl.isNullOrBlank()) {
                    item.copy(senderAvatarUrl = avatarBySenderId[item.senderId])
                } else {
                    item
                }
            }
            .sortedBy { it.timestamp }
            .takeLast(MAX_NOTIFICATION_HISTORY_MESSAGES)

        val array = JSONArray()
        recent.forEach { item ->
            array.put(
                JSONObject()
                    .put("eventId", item.eventId)
                    .put("senderName", item.senderName)
                    .put("senderId", item.senderId)
                    .put("body", item.body)
                    .put("timestamp", item.timestamp)
                    .put("senderAvatarUrl", item.senderAvatarUrl ?: JSONObject.NULL)
            )
        }
        preferences.edit().putString("history:$chatId", array.toString()).apply()
        recent
    }

    private fun loadMessageHistory(chatId: String): List<StoredNotificationMessage> {
        val raw = messageHistoryPreferences().getString("history:$chatId", null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.getJSONObject(index)
                    add(
                        StoredNotificationMessage(
                            eventId = item.optString("eventId"),
                            senderName = item.optString("senderName", "Новое сообщение"),
                            senderId = item.optString("senderId"),
                            body = item.optString("body"),
                            timestamp = item.optLong("timestamp"),
                            senderAvatarUrl = item.optString("senderAvatarUrl")
                                .takeIf { it.isNotBlank() && it != "null" }
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun messageHistoryPreferences() = appContext.getSharedPreferences(
        MESSAGE_HISTORY_PREFERENCES,
        Context.MODE_PRIVATE
    )

    private fun wasNotificationAlreadyRead(eventId: String): Boolean {
        if (eventId.isBlank()) return false
        return synchronized(MESSAGE_HISTORY_LOCK) {
            messageHistoryPreferences()
                .getStringSet(KEY_READ_NOTIFICATION_IDS, emptySet())
                .orEmpty()
                .contains(eventId)
        }
    }

    private fun conversationNotificationKey(chatId: String) = "conversation:$chatId"

    private fun parseNotificationTimestamp(value: String?): Long? =
        value?.let { timestamp ->
            runCatching { java.time.Instant.parse(timestamp).toEpochMilli() }.getOrNull()
        }

    /**
     * Syncs the launcher badge with the unread total supplied by Supabase.
     * Android launchers that support numeric badges display the count; others
     * continue to show their standard notification dot.
     */
    fun updateUnreadMessageCount(count: Int) {
        val safeCount = count.coerceIn(0, 999)
        synchronized(BADGE_LOCK) {
            badgePreferences().edit().putInt(KEY_UNREAD_MESSAGE_COUNT, safeCount).apply()
            if (safeCount == 0) {
                badgePreferences().edit().remove(KEY_COUNTED_MESSAGE_IDS).apply()
            }
        }

        if (safeCount == 0) {
            manager.cancel(UNREAD_BADGE_NOTIFICATION_ID)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                manager.activeNotifications
                    .filter {
                        it.id != UNREAD_BADGE_NOTIFICATION_ID &&
                            it.notification.group == MESSAGE_NOTIFICATION_GROUP
                    }
                    .forEach { manager.cancel(it.tag, it.id) }
            }
            return
        }
        if (!canPostNotifications()) return

        val openIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            appContext,
            UNREAD_BADGE_NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val badgeNotification = Notification.Builder(appContext, MESSAGE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("A-Chat")
            .setContentText(formatUnreadCount(safeCount))
            .setContentIntent(pendingIntent)
            .setNumber(safeCount)
            .setBadgeIconType(Notification.BADGE_ICON_SMALL)
            .setGroup(MESSAGE_NOTIFICATION_GROUP)
            .setGroupSummary(true)
            .setGroupAlertBehavior(Notification.GROUP_ALERT_CHILDREN)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setOnlyAlertOnce(true)
            .setAutoCancel(false)
            .setOngoing(false)
            .setDefaults(0)
            .setPriority(Notification.PRIORITY_MIN)
            .setShowWhen(false)
            .setLocalOnly(true)
            .build()
        manager.notify(UNREAD_BADGE_NOTIFICATION_ID, badgeNotification)
    }

    private fun incrementUnreadMessageCount(notificationId: String): Int {
        val nextCount = synchronized(BADGE_LOCK) {
            val preferences = badgePreferences()
            val countedIds = preferences.getStringSet(KEY_COUNTED_MESSAGE_IDS, emptySet())
                .orEmpty().toMutableSet()
            if (notificationId.isNotBlank() && notificationId in countedIds) {
                preferences.getInt(KEY_UNREAD_MESSAGE_COUNT, 0).coerceIn(0, 999)
            } else {
                if (notificationId.isNotBlank()) {
                    if (countedIds.size >= MAX_COUNTED_MESSAGE_IDS) countedIds.clear()
                    countedIds.add(notificationId)
                }
                val next = (preferences.getInt(KEY_UNREAD_MESSAGE_COUNT, 0) + 1).coerceAtMost(999)
                preferences.edit()
                    .putInt(KEY_UNREAD_MESSAGE_COUNT, next)
                    .putStringSet(KEY_COUNTED_MESSAGE_IDS, countedIds)
                    .apply()
                next
            }
        }
        updateUnreadMessageCount(nextCount)
        return nextCount
    }

    private fun badgePreferences() = appContext.getSharedPreferences(
        BADGE_PREFERENCES,
        Context.MODE_PRIVATE
    )

    private fun canPostNotifications(): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            appContext.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun formatUnreadCount(count: Int): String {
        val lastTwo = count % 100
        val lastOne = count % 10
        return when {
            lastTwo in 11..14 -> "$count непрочитанных сообщений"
            lastOne == 1 -> "$count непрочитанное сообщение"
            lastOne in 2..4 -> "$count непрочитанных сообщения"
            else -> "$count непрочитанных сообщений"
        }
    }

    companion object {
        @Volatile private var applicationVisible: Boolean = false
        @Volatile private var activeConversationId: String? = null

        /**
         * Updated by MainActivity lifecycle and the currently visible chat.
         * Kept in process memory so a restarted FCM process never trusts stale
         * persisted foreground state.
         */
        fun setApplicationVisible(visible: Boolean) {
            applicationVisible = visible
        }

        fun setActiveConversation(chatId: String?) {
            activeConversationId = chatId?.takeIf { it.isNotBlank() }
        }

        fun isConversationVisible(chatId: String): Boolean =
            applicationVisible && chatId.isNotBlank() && activeConversationId == chatId

        const val MESSAGE_CHANNEL_ID = "arturchat_messages"
        const val CALL_CHANNEL_ID = "arturchat_calls"
        const val RELEASE_CHANNEL_ID = "arturchat_releases_v1"
        const val MESSAGE_NOTIFICATION_GROUP = "com.facevideo.app.MESSAGE_NOTIFICATIONS"
        const val MESSAGE_HISTORY_PREFERENCES = "arturchat_message_notification_history"
        const val MAX_NOTIFICATION_HISTORY_MESSAGES = 8
        const val AVATAR_BITMAP_SIZE = 112
        const val AVATAR_CACHE_FRESHNESS_MS = 12L * 60L * 60L * 1000L
        const val KEY_LEGACY_MESSAGE_NOTIFICATIONS_CLEARED = "legacy_message_notifications_cleared"
        const val KEY_READ_NOTIFICATION_IDS = "read_notification_ids"
        const val MAX_READ_NOTIFICATION_IDS = 512
        val MESSAGE_HISTORY_LOCK = Any()
        const val UNREAD_BADGE_NOTIFICATION_ID = 0x0A7C0
        const val BADGE_PREFERENCES = "arturchat_notification_badge"
        const val KEY_UNREAD_MESSAGE_COUNT = "unread_message_count"
        const val KEY_COUNTED_MESSAGE_IDS = "counted_message_ids"
        const val MAX_COUNTED_MESSAGE_IDS = 128
        val BADGE_LOCK = Any()
        const val TAG = "ArturChatCallAlert"
    }
}
