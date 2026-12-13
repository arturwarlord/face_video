package com.facevideo.app.data

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.annotations.SupabaseExperimental
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.rpc
import io.github.jan.supabase.postgrest.query.Order
import io.github.jan.supabase.realtime.selectAsFlow
import io.github.jan.supabase.storage.storage
import io.ktor.http.ContentType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID
import kotlin.time.Duration.Companion.minutes
import kotlinx.serialization.SerialName
import com.facevideo.app.model.STORY_REACTION_OPTIONS
import com.facevideo.app.model.StoryReactionEntry
import com.facevideo.app.model.StoryReactionSummary
import com.facevideo.app.model.summarizeStoryReactions
import com.facevideo.app.model.MESSAGE_REACTION_OPTIONS
import kotlinx.serialization.Serializable

@Serializable
data class FaceVideoChatSummary(
    val id: String,
    val title: String,
    @SerialName("is_group") val isGroup: Boolean,
    @SerialName("last_message_preview") val lastMessagePreview: String = "",
    @SerialName("last_message_at") val lastMessageAt: String? = null,
    @SerialName("created_at") val createdAt: String,
    // Enriched on the client from chat members, profiles, and online presence; not SQL-view columns.
    @SerialName("peer_user_id") val peerUserId: String? = null,
    @SerialName("peer_avatar_url") val peerAvatarUrl: String? = null,
    @SerialName("peer_last_seen_at") val peerLastSeenAt: String? = null,
    @SerialName("avatar_url") val avatarUrl: String? = null
)

/**
 * Selects the existing one-to-one conversation for a peer.
 *
 * Older app versions could create multiple direct chats for the same pair.
 * Prefer a conversation that already contains messages, then the most recently
 * active one. If all matching chats are empty, keep the newest one.
 */
internal fun findExistingDirectChat(
    chats: List<FaceVideoChatSummary>,
    otherUserId: String
): FaceVideoChatSummary? =
    chats.asSequence()
        .filter { !it.isGroup && it.peerUserId == otherUserId }
        .maxWithOrNull(
            compareBy<FaceVideoChatSummary> { it.lastMessageAt != null }
                .thenBy { it.lastMessageAt.orEmpty() }
                .thenBy { it.createdAt }
        )

@Serializable
private data class FaceVideoOnlinePresenceRow(
    @SerialName("user_id") val userId: String,
    @SerialName("last_seen_at") val lastSeenAt: String
)

@Serializable
data class FaceVideoProfile(
    val id: String,
    val username: String,
    @SerialName("display_name") val displayName: String,
    @SerialName("avatar_url") val avatarUrl: String? = null,
    @SerialName("status_text") val statusText: String = "",
    val about: String = ""
)

@Serializable
data class FaceVideoProfileStats(
    @SerialName("friend_count") val friendCount: Int = 0,
    @SerialName("story_count") val storyCount: Int = 0,
    @SerialName("group_count") val groupCount: Int = 0
)

@Serializable
data class FaceVideoPrivacySettings(
    @SerialName("user_id") val userId: String,
    @SerialName("last_seen_visibility") val lastSeenVisibility: String,
    @SerialName("read_receipts_enabled") val readReceiptsEnabled: Boolean,
    @SerialName("updated_at") val updatedAt: String
)

@Serializable
private data class SetFaceVideoPrivacySettingsArguments(
    @SerialName("p_last_seen_visibility") val lastSeenVisibility: String,
    @SerialName("p_read_receipts_enabled") val readReceiptsEnabled: Boolean
)

@Serializable
data class FaceVideoChannel(
    val id: String,
    val title: String,
    val description: String = "",
    @SerialName("created_by") val createdBy: String,
    @SerialName("avatar_url") val avatarUrl: String? = null,
    @SerialName("is_public") val isPublic: Boolean = true,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String? = null
)

@Serializable
data class FaceVideoChannelEntry(
    val channel: FaceVideoChannel,
    val isSubscribed: Boolean
)

@Serializable
data class FaceVideoChannelMember(
    @SerialName("channel_id") val channelId: String,
    @SerialName("user_id") val userId: String,
    val role: String,
    @SerialName("joined_at") val joinedAt: String,
    @SerialName("can_change_info") val canChangeInfo: Boolean = false,
    @SerialName("can_invite_users") val canInviteUsers: Boolean = false,
    @SerialName("can_remove_users") val canRemoveUsers: Boolean = false,
    @SerialName("can_publish_posts") val canPublishPosts: Boolean = false
)

@Serializable
data class FaceVideoChannelMemberProfile(
    val member: FaceVideoChannelMember,
    val profile: FaceVideoProfile?
)

@Serializable
data class FaceVideoChannelPost(
    val id: String,
    @SerialName("channel_id") val channelId: String,
    @SerialName("author_id") val authorId: String,
    val body: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("edited_at") val editedAt: String? = null
)

@Serializable
data class FaceVideoFriendship(
    val id: String,
    @SerialName("user_low") val userLow: String,
    @SerialName("user_high") val userHigh: String,
    @SerialName("requested_by") val requestedBy: String,
    val status: String,
    @SerialName("created_at") val createdAt: String
)

@Serializable
data class FaceVideoStory(
    val id: String,
    @SerialName("user_id") val userId: String,
    @SerialName("media_path") val mediaPath: String,
    val caption: String = "",
    @SerialName("created_at") val createdAt: String,
    @SerialName("expires_at") val expiresAt: String
)

@Serializable
data class FaceVideoStoryCard(
    val storyId: String,
    val userId: String,
    val username: String,
    val displayName: String,
    val avatarUrl: String?,
    val mediaUrl: String = "",
    val caption: String,
    val createdAt: String,
    val expiresAt: String,
    val mediaPath: String = ""
)

@Serializable
data class FaceVideoStoryReaction(
    @SerialName("story_id") val storyId: String,
    @SerialName("user_id") val userId: String,
    val reaction: String,
    @SerialName("created_at") val createdAt: String
)

@Serializable
data class FaceVideoMessageReaction(
    val id: String,
    @SerialName("message_id") val messageId: String,
    @SerialName("chat_id") val chatId: String,
    @SerialName("user_id") val userId: String,
    val reaction: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String
)

@Serializable
data class FaceVideoChatNotificationMute(
    @SerialName("user_id") val userId: String,
    @SerialName("chat_id") val chatId: String,
    @SerialName("muted_at") val mutedAt: String,
    @SerialName("is_muted") val isMuted: Boolean = true
)

@Serializable
private data class SetFaceVideoStoryReactionArguments(
    @SerialName("p_story_id") val storyId: String,
    @SerialName("p_reaction") val reaction: String?
)

@Serializable
private data class SetFaceVideoMessageReactionArguments(
    @SerialName("p_message_id") val messageId: String,
    @SerialName("p_chat_id") val chatId: String,
    @SerialName("p_reaction") val reaction: String?
)

@Serializable
private data class SetFaceVideoChatNotificationMuteArguments(
    @SerialName("p_chat_id") val chatId: String,
    @SerialName("p_muted") val muted: Boolean
)

@Serializable
private data class EditFaceVideoMessageArguments(
    @SerialName("p_message_id") val messageId: String,
    @SerialName("p_chat_id") val chatId: String,
    @SerialName("p_body") val body: String
)

@Serializable
private data class NewFaceVideoStory(
    val id: String,
    @SerialName("user_id") val userId: String,
    @SerialName("media_path") val mediaPath: String,
    val caption: String,
    @SerialName("expires_at") val expiresAt: String
)



@Serializable
data class FaceVideoMessage(
    val id: String,
    @SerialName("chat_id") val chatId: String,
    @SerialName("topic_id") val topicId: String? = null,
    @SerialName("sender_id") val senderId: String,
    val body: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("reply_to_message_id") val replyToMessageId: String? = null,
    @SerialName("attachment_path") val attachmentPath: String? = null,
    @SerialName("attachment_mime_type") val attachmentMimeType: String? = null,
    @SerialName("attachment_file_name") val attachmentFileName: String? = null,
    @SerialName("attachment_size") val attachmentSize: Long? = null,
    @SerialName("attachment_duration_ms") val attachmentDurationMs: Long? = null,
    @SerialName("attachment_waveform") val attachmentWaveform: List<Int>? = null,
    @SerialName("deleted_at") val deletedAt: String? = null,
    @SerialName("deleted_by") val deletedBy: String? = null,
    @SerialName("forwarded_from_sender_id") val forwardedFromSenderId: String? = null,
    @SerialName("forwarded_from_name") val forwardedFromName: String? = null,
    @SerialName("edited_at") val editedAt: String? = null,
    @SerialName("message_type") val messageType: String = "text",
    @SerialName("call_id") val callId: String? = null,
    @SerialName("call_media_type") val callMediaType: String? = null,
    @SerialName("call_status") val callStatus: String? = null,
    @SerialName("call_duration_seconds") val callDurationSeconds: Int? = null
)

@Serializable
data class FaceVideoScheduledMessage(
    val id: String,
    @SerialName("chat_id") val chatId: String,
    @SerialName("sender_id") val senderId: String,
    val body: String,
    @SerialName("scheduled_for") val scheduledFor: String,
    val status: String,
    @SerialName("sent_message_id") val sentMessageId: String? = null,
    @SerialName("created_at") val createdAt: String,
    @SerialName("sent_at") val sentAt: String? = null,
    @SerialName("failure_code") val failureCode: String? = null
)

@Serializable
data class FaceVideoGroup(
    val id: String,
    val title: String?,
    val description: String = "",
    @SerialName("is_group") val isGroup: Boolean,
    @SerialName("created_by") val createdBy: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("avatar_url") val avatarUrl: String? = null
)

@Serializable
data class FaceVideoGroupTopic(
    val id: String,
    @SerialName("chat_id") val chatId: String,
    val title: String,
    val icon: String = "💬",
    @SerialName("sort_order") val sortOrder: Int = 0,
    @SerialName("created_by") val createdBy: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String
)

data class GroupTopicDestination(
    val id: String?,
    val title: String,
    val icon: String,
    val isGeneral: Boolean = false
)

@Serializable
private data class NewFaceVideoGroupTopic(
    @SerialName("chat_id") val chatId: String,
    val title: String,
    val icon: String
)

@Serializable
private data class UpdateFaceVideoGroupTopic(
    val title: String,
    val icon: String,
    @SerialName("updated_at") val updatedAt: String
)

@Serializable
data class FaceVideoGroupMember(
    @SerialName("chat_id") val chatId: String,
    @SerialName("user_id") val userId: String,
    val role: String,
    @SerialName("joined_at") val joinedAt: String,
    @SerialName("can_change_info") val canChangeInfo: Boolean = false,
    @SerialName("can_invite_users") val canInviteUsers: Boolean = false,
    @SerialName("can_remove_users") val canRemoveUsers: Boolean = false
)

@Serializable
data class FaceVideoGroupMemberProfile(
    val member: FaceVideoGroupMember,
    val profile: FaceVideoProfile?
)

@Serializable
data class FaceVideoChatUnreadCount(
    @SerialName("chat_id") val chatId: String,
    @SerialName("unread_count") val unreadCount: Long
)

@Serializable
data class FaceVideoChatUnreadSummary(
    @SerialName("chat_id") val chatId: String,
    @SerialName("unread_count") val unreadCount: Long,
    @SerialName("last_unread_body") val lastUnreadBody: String? = null,
    @SerialName("last_unread_at") val lastUnreadAt: String? = null
)

@Serializable
data class FaceVideoMessageReceipt(
    val id: String,
    @SerialName("message_id") val messageId: String,
    @SerialName("chat_id") val chatId: String,
    @SerialName("sender_id") val senderId: String,
    @SerialName("recipient_id") val recipientId: String,
    @SerialName("delivered_at") val deliveredAt: String? = null,
    @SerialName("read_at") val readAt: String? = null
)

@Serializable
private data class FaceVideoChatMemberUserId(
    @SerialName("user_id") val userId: String
)

@Serializable
private data class FaceVideoChatAvatarMember(
    @SerialName("chat_id") val chatId: String,
    @SerialName("user_id") val userId: String
)

@Serializable
private data class MarkChatReadArguments(
    @SerialName("p_chat_id") val chatId: String
)

@Serializable
private data class MarkMessagesDeliveredArguments(
    @SerialName("p_message_ids") val messageIds: List<String>
)

@Serializable
private data class CreateChatArguments(
    @SerialName("p_member_ids") val memberIds: List<String>,
    @SerialName("p_title") val title: String? = null,
    @SerialName("p_is_group") val isGroup: Boolean = false
)

@Serializable
private data class UpdateGroupArguments(
    @SerialName("p_chat_id") val chatId: String,
    @SerialName("p_title") val title: String,
    @SerialName("p_description") val description: String
)

@Serializable
private data class AddGroupMembersArguments(
    @SerialName("p_chat_id") val chatId: String,
    @SerialName("p_member_ids") val memberIds: List<String>
)

@Serializable
private data class GroupMemberRoleArguments(
    @SerialName("p_chat_id") val chatId: String,
    @SerialName("p_target_user_id") val targetUserId: String,
    @SerialName("p_role") val role: String
)

@Serializable
private data class GroupMemberPermissionsArguments(
    @SerialName("p_chat_id") val chatId: String,
    @SerialName("p_target_user_id") val targetUserId: String,
    @SerialName("p_can_change_info") val canChangeInfo: Boolean,
    @SerialName("p_can_invite_users") val canInviteUsers: Boolean,
    @SerialName("p_can_remove_users") val canRemoveUsers: Boolean
)

@Serializable
private data class GroupMemberTargetArguments(
    @SerialName("p_chat_id") val chatId: String,
    @SerialName("p_target_user_id") val targetUserId: String
)

@Serializable
private data class GroupChatTargetArguments(
    @SerialName("p_chat_id") val chatId: String
)

@Serializable
private data class CreateChannelArguments(
    @SerialName("p_title") val title: String,
    @SerialName("p_description") val description: String,
    @SerialName("p_is_public") val isPublic: Boolean = true
)

@Serializable
private data class FaceVideoChannelMembership(
    @SerialName("channel_id") val channelId: String,
    @SerialName("user_id") val userId: String,
    val role: String
)

@Serializable
private data class NewFaceVideoChannelMembership(
    @SerialName("channel_id") val channelId: String,
    @SerialName("user_id") val userId: String,
    val role: String = "subscriber"
)

@Serializable
private data class AddChannelMembersArguments(
    @SerialName("p_channel_id") val channelId: String,
    @SerialName("p_member_ids") val memberIds: List<String>
)

@Serializable
private data class ChannelMemberRoleArguments(
    @SerialName("p_channel_id") val channelId: String,
    @SerialName("p_target_user_id") val targetUserId: String,
    @SerialName("p_role") val role: String
)

@Serializable
private data class ChannelMemberPermissionsArguments(
    @SerialName("p_channel_id") val channelId: String,
    @SerialName("p_target_user_id") val targetUserId: String,
    @SerialName("p_can_change_info") val canChangeInfo: Boolean,
    @SerialName("p_can_invite_users") val canInviteUsers: Boolean,
    @SerialName("p_can_remove_users") val canRemoveUsers: Boolean,
    @SerialName("p_can_publish_posts") val canPublishPosts: Boolean
)

@Serializable
private data class ChannelMemberTargetArguments(
    @SerialName("p_channel_id") val channelId: String,
    @SerialName("p_target_user_id") val targetUserId: String
)

@Serializable
private data class NewFaceVideoChannelPost(
    @SerialName("channel_id") val channelId: String,
    @SerialName("author_id") val authorId: String,
    val body: String
)

@Serializable
private data class UpdateFaceVideoChannel(
    val title: String,
    val description: String,
    @SerialName("updated_at") val updatedAt: String
)

@Serializable
private data class UpdateFaceVideoChannelPost(
    val body: String
)

@Serializable
private data class UpdateAvatarUrl(
    @SerialName("avatar_url") val avatarUrl: String?
)

@Serializable
private data class HiddenMessage(@SerialName("user_id") val userId: String, @SerialName("message_id") val messageId: String)

@Serializable
private data class HiddenChat(@SerialName("user_id") val userId: String, @SerialName("chat_id") val chatId: String)

@Serializable
private data class FriendTargetArguments(
    @SerialName("p_target_user_id") val targetUserId: String
)

@Serializable
private data class GetProfileStatsArguments(
    @SerialName("p_user_id") val userId: String
)

@Serializable
private data class RespondFriendRequestArguments(
    @SerialName("p_target_user_id") val targetUserId: String,
    @SerialName("p_accept") val accept: Boolean
)


@Serializable
private data class DeletedMessage(
    @SerialName("deleted_at") val deletedAt: String,
    @SerialName("deleted_by") val deletedBy: String,
    val body: String
)

@Serializable
private data class NewMessage(
    @SerialName("chat_id") val chatId: String,
    @SerialName("topic_id") val topicId: String? = null,
    val body: String,
    @SerialName("reply_to_message_id") val replyToMessageId: String? = null,
    @SerialName("attachment_path") val attachmentPath: String? = null,
    @SerialName("attachment_mime_type") val attachmentMimeType: String? = null,
    @SerialName("attachment_file_name") val attachmentFileName: String? = null,
    @SerialName("attachment_size") val attachmentSize: Long? = null,
    @SerialName("attachment_duration_ms") val attachmentDurationMs: Long? = null,
    @SerialName("attachment_waveform") val attachmentWaveform: List<Int>? = null,
    @SerialName("forwarded_from_sender_id") val forwardedFromSenderId: String? = null,
    @SerialName("forwarded_from_name") val forwardedFromName: String? = null
)

@Serializable
private data class NewScheduledMessage(
    @SerialName("chat_id") val chatId: String,
    val body: String,
    @SerialName("scheduled_for") val scheduledFor: String
)

@Serializable
private data class UpdateScheduledMessage(
    val body: String,
    @SerialName("scheduled_for") val scheduledFor: String
)

@Serializable
private data class UpdateFaceVideoProfile(
    val username: String,
    @SerialName("display_name") val displayName: String,
    @SerialName("status_text") val statusText: String,
    val about: String,
    @SerialName("avatar_url") val avatarUrl: String?
)

@Serializable
private data class NewFaceVideoPushToken(
    @SerialName("user_id") val userId: String,
    val token: String,
    val platform: String = "android"
)

/**
 * User-scoped operations. The Supabase database enforces access through RLS.
 * Never add a service_role key to this Android client.
 */
class SupabaseChatRepository(
    private val client: SupabaseClient
) {
    companion object {
        private const val STORIES_BUCKET = "face-video-stories"
    }


    suspend fun getMyProfile(userId: String): FaceVideoProfile? =
        client.from("face_video_profiles")
            .select {
                filter { eq("id", userId) }
            }
            .decodeList<FaceVideoProfile>()
            .firstOrNull()

    suspend fun getProfile(userId: String): FaceVideoProfile? =
        client.from("face_video_profiles")
            .select { filter { eq("id", userId) } }
            .decodeList<FaceVideoProfile>()
            .firstOrNull()

    /** Aggregate public counters only; private friend and group membership rows stay hidden. */
    suspend fun getProfileStats(userId: String): FaceVideoProfileStats =
        client.postgrest.rpc(
            "face_video_get_profile_stats",
            GetProfileStatsArguments(userId)
        ).decodeList<FaceVideoProfileStats>().firstOrNull() ?: FaceVideoProfileStats()

    /** Lists relationships visible to this user (accepted friends and pending requests). */
    suspend fun listMyFriendships(userId: String): List<FaceVideoFriendship> {
        val asLow = client.from("face_video_friendships").select {
            filter { eq("user_low", userId) }
            order("created_at", Order.DESCENDING)
        }.decodeList<FaceVideoFriendship>()
        val asHigh = client.from("face_video_friendships").select {
            filter { eq("user_high", userId) }
            order("created_at", Order.DESCENDING)
        }.decodeList<FaceVideoFriendship>()
        return (asLow + asHigh).distinctBy { it.id }
    }

    suspend fun getFriendshipWith(userId: String, targetUserId: String): FaceVideoFriendship? =
        listMyFriendships(userId).firstOrNull { row ->
            (row.userLow == userId && row.userHigh == targetUserId) ||
                (row.userHigh == userId && row.userLow == targetUserId)
        }

    suspend fun sendFriendRequest(targetUserId: String): String =
        client.postgrest.rpc(
            "face_video_send_friend_request",
            FriendTargetArguments(targetUserId)
        ).decodeAs<String>()

    suspend fun respondToFriendRequest(targetUserId: String, accept: Boolean): String =
        client.postgrest.rpc(
            "face_video_respond_friend_request",
            RespondFriendRequestArguments(targetUserId, accept)
        ).decodeAs<String>()

    suspend fun cancelFriendRequest(targetUserId: String): Boolean =
        client.postgrest.rpc(
            "face_video_cancel_friend_request",
            FriendTargetArguments(targetUserId)
        ).decodeAs<Boolean>()

    suspend fun removeFriend(targetUserId: String): Boolean =
        client.postgrest.rpc(
            "face_video_remove_friend",
            FriendTargetArguments(targetUserId)
        ).decodeAs<Boolean>()

    /**
     * Story rows are filtered by RLS: only the author and their accepted friends
     * can receive them, and expired entries are never returned.
     */
    suspend fun listVisibleStories(
        storyOwnerId: String? = null,
        includeMediaUrls: Boolean = true
    ): List<FaceVideoStoryCard> {
        val now = java.time.Instant.now()
        val rows = client.from("face_video_stories").select {
            if (storyOwnerId != null) {
                filter { eq("user_id", storyOwnerId) }
            }
            order("created_at", Order.DESCENDING)
        }.decodeList<FaceVideoStory>()
            .filter { row ->
                runCatching { java.time.Instant.parse(row.expiresAt).isAfter(now) }
                    .getOrDefault(false)
            }
        if (rows.isEmpty()) return emptyList()

        val visibleUserIds = rows.mapTo(mutableSetOf()) { it.userId }
        val profiles = client.from("face_video_profiles").select {
            filter { isIn("id", visibleUserIds.toList()) }
        }.decodeList<FaceVideoProfile>().associateBy { it.id }

        return rows.mapNotNull { story ->
            val profile = profiles[story.userId] ?: return@mapNotNull null
            val signedUrl = if (includeMediaUrls) createStoryMediaUrl(story.mediaPath) else ""
            FaceVideoStoryCard(
                storyId = story.id,
                userId = story.userId,
                username = profile.username,
                displayName = profile.displayName,
                avatarUrl = profile.avatarUrl,
                mediaUrl = signedUrl,
                caption = story.caption,
                createdAt = story.createdAt,
                expiresAt = story.expiresAt,
                mediaPath = story.mediaPath
            )
        }
    }

    /**
     * Returns all of the signed-in user's stories, including expired stories.
     * Expired records are kept for the owner's private archive; storage remains
     * private and the database policy prevents friends from reading this history.
     */
    suspend fun listMyStories(
        userId: String,
        includeMediaUrls: Boolean = true
    ): List<FaceVideoStoryCard> {
        val rows = client.from("face_video_stories").select {
            filter { eq("user_id", userId) }
            order("created_at", Order.DESCENDING)
        }.decodeList<FaceVideoStory>()
        if (rows.isEmpty()) return emptyList()

        val profile = getProfile(userId) ?: return emptyList()
        return rows.map { story ->
            val signedUrl = if (includeMediaUrls) createStoryMediaUrl(story.mediaPath) else ""
            FaceVideoStoryCard(
                storyId = story.id,
                userId = userId,
                username = profile.username,
                displayName = profile.displayName,
                avatarUrl = profile.avatarUrl,
                mediaUrl = signedUrl,
                caption = story.caption,
                createdAt = story.createdAt,
                expiresAt = story.expiresAt,
                mediaPath = story.mediaPath
            )
        }
    }

    /** Returns only expired own stories, newest first, for the Telegram-style archive. */
    suspend fun listMyStoryArchive(userId: String): List<FaceVideoStoryCard> {
        val now = java.time.Instant.now()
        return listMyStories(userId, includeMediaUrls = true).filter { story ->
            runCatching { java.time.Instant.parse(story.expiresAt).isBefore(now) }
                .getOrDefault(false)
        }
    }

    /** Counts every own story, including entries that have moved into the archive. */
    suspend fun countMyStories(userId: String): Int =
        client.from("face_video_stories").select {
            filter { eq("user_id", userId) }
        }.decodeList<FaceVideoStory>().size

    /** Counts reactions visible to the current viewer and returns their own selection. */
    suspend fun getStoryReactionSummary(
        storyId: String,
        currentUserId: String
    ): StoryReactionSummary {
        val rows = client.from("face_video_story_reactions").select {
            filter { eq("story_id", storyId) }
        }.decodeList<FaceVideoStoryReaction>()
        return summarizeStoryReactions(
            rows.map { StoryReactionEntry(userId = it.userId, reaction = it.reaction) },
            currentUserId
        )
    }

    /**
     * Stores one reaction per authenticated user and story.
     * The database defaults user_id to auth.uid(); RLS rejects reactions to own or inaccessible stories.
     */
    suspend fun setStoryReaction(
        storyId: String,
        currentUserId: String,
        reaction: String?
    ): StoryReactionSummary {
        require(reaction == null || reaction in STORY_REACTION_OPTIONS) {
            "Неподдерживаемая реакция на историю."
        }
        client.postgrest.rpc(
            "face_video_set_story_reaction",
            SetFaceVideoStoryReactionArguments(
                storyId = storyId,
                reaction = reaction
            )
        ).decodeAs<Boolean>()
        return getStoryReactionSummary(storyId, currentUserId)
    }

    /**
     * Adds, changes, or removes the signed-in user's reaction on one message.
     * The database RPC enforces chat membership and one reaction per user/message.
     */
    suspend fun setMessageReaction(
        messageId: String,
        chatId: String,
        reaction: String?
    ): Boolean {
        require(reaction == null || reaction in MESSAGE_REACTION_OPTIONS) {
            "Неподдерживаемая реакция на сообщение."
        }
        return client.postgrest.rpc(
            "face_video_set_message_reaction",
            SetFaceVideoMessageReactionArguments(
                messageId = messageId,
                chatId = chatId,
                reaction = reaction
            )
        ).decodeAs<Boolean>()
    }

    /** Signed URLs are short-lived; only create them when a story image is about to load. */
    suspend fun createStoryMediaUrl(mediaPath: String): String =
        client.storage.from(STORIES_BUCKET).createSignedUrl(
            path = mediaPath,
            expiresIn = 15.minutes
        )

    /** Publishes a JPEG photo story. The database enforces a 24-hour lifetime. */
    suspend fun publishStory(userId: String, bytes: ByteArray, caption: String): FaceVideoStoryCard {
        require(bytes.isNotEmpty() && bytes.size <= 10 * 1024 * 1024) {
            "Фото для истории должно быть не больше 10 МБ."
        }
        val cleanCaption = caption.trim().take(500)
        val storyId = UUID.randomUUID().toString()
        val path = "$userId/$storyId.jpg"
        client.storage.from(STORIES_BUCKET).upload(path = path, data = bytes) {
            contentType = ContentType.Image.JPEG
        }

        val row = client.from("face_video_stories").insert(
            NewFaceVideoStory(
                id = storyId,
                userId = userId,
                mediaPath = path,
                caption = cleanCaption,
                // Trigger overwrites this with server time + 24 hours.
                expiresAt = java.time.Instant.now().plusSeconds(24 * 60 * 60).toString()
            )
        ) { select() }.decodeSingle<FaceVideoStory>()

        val profile = getProfile(userId) ?: throw IllegalStateException("Профиль пользователя не найден.")
        val signedUrl = client.storage.from(STORIES_BUCKET).createSignedUrl(
            path = row.mediaPath,
            expiresIn = 3.minutes
        )
        return FaceVideoStoryCard(
            storyId = row.id,
            userId = userId,
            username = profile.username,
            displayName = profile.displayName,
            avatarUrl = profile.avatarUrl,
            mediaUrl = signedUrl,
            caption = row.caption,
            createdAt = row.createdAt,
            expiresAt = row.expiresAt,
            mediaPath = row.mediaPath
        )
    }

    suspend fun deleteStory(storyId: String, mediaPath: String) {
        client.from("face_video_stories").delete {
            filter { eq("id", storyId) }
        }
        client.storage.from(STORIES_BUCKET).delete(mediaPath)
    }

    suspend fun updateMyProfile(
        userId: String,
        username: String,
        displayName: String,
        statusText: String = "",
        about: String = "",
        avatarUrl: String? = null
    ): FaceVideoProfile {
        val cleanUsername = username.trim().removePrefix("@").lowercase()
        val cleanDisplayName = displayName.trim()
        val cleanStatusText = statusText.trim()
        val cleanAbout = about.trim()
        require(cleanUsername.matches(Regex("^[a-z0-9_]{3,24}$"))) {
            "Псевдоним должен содержать 3–24 символа: латинские буквы, цифры или _."
        }
        require(cleanDisplayName.length <= 48) {
            "Имя должно содержать не более 48 символов."
        }
        require(cleanStatusText.length <= 80) { "Статус должен содержать не более 80 символов." }
        require(cleanAbout.length <= 500) { "Раздел «О себе» должен содержать не более 500 символов." }
        val existing = getMyProfile(userId)
        return client.from("face_video_profiles")
            .update(UpdateFaceVideoProfile(
                username = cleanUsername,
                displayName = cleanDisplayName,
                statusText = cleanStatusText,
                about = cleanAbout,
                avatarUrl = avatarUrl ?: existing?.avatarUrl
            )) {
                select()
                filter { eq("id", userId) }
            }
            .decodeSingle<FaceVideoProfile>()
    }
    /** Uploads a profile avatar to the user's own Storage folder and returns its public URL. */
    suspend fun uploadProfileAvatar(userId: String, bytes: ByteArray, mimeType: String = "image/jpeg"): String {
        require(bytes.isNotEmpty() && bytes.size <= 5 * 1024 * 1024) {
            "Фото профиля должно быть не больше 5 МБ."
        }
        require(mimeType in setOf("image/jpeg", "image/png", "image/webp")) {
            "Поддерживаются JPEG, PNG и WebP."
        }
        val extension = when (mimeType) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            else -> "jpg"
        }
        // Versioned object paths prevent an old CDN or device cache from serving
        // the previous avatar after the user changes their photo.
        val path = "$userId/${UUID.randomUUID()}.$extension"
        client.storage.from("arturchat-avatars").upload(path = path, data = bytes) {
            contentType = ContentType.parse(mimeType)
            upsert = true
        }
        return client.storage.from("arturchat-avatars").publicUrl(path)
    }

    /**
     * Loads chat summaries and enriches direct chats with the other participant's
     * profile photo. Two batched queries avoid an N+1 request per chat row.
     */
    /** Privacy settings are stored in Supabase and follow the current authenticated session. */
    suspend fun getPrivacySettings(): FaceVideoPrivacySettings =
        client.postgrest.rpc("face_video_get_privacy_settings")
            .decodeList<FaceVideoPrivacySettings>()
            .firstOrNull()
            ?: throw IllegalStateException("Не удалось загрузить настройки приватности.")

    suspend fun updatePrivacySettings(
        lastSeenVisibility: String,
        readReceiptsEnabled: Boolean
    ): FaceVideoPrivacySettings {
        require(lastSeenVisibility in setOf("everyone", "friends", "nobody")) {
            "Выбран недопустимый вариант видимости активности."
        }
        return client.postgrest.rpc(
            "face_video_set_privacy_settings",
            SetFaceVideoPrivacySettingsArguments(
                lastSeenVisibility = lastSeenVisibility,
                readReceiptsEnabled = readReceiptsEnabled
            )
        ).decodeList<FaceVideoPrivacySettings>().firstOrNull()
            ?: throw IllegalStateException("Не удалось сохранить настройки приватности.")
    }

    /** Save the current user's latest online heartbeat without depending on Realtime. */
    suspend fun heartbeatOnlinePresence(userId: String) {
        val row = FaceVideoOnlinePresenceRow(
            userId = userId,
            lastSeenAt = java.time.Instant.now().toString()
        )
        val updated = client.from("face_video_online_presence").update(row) {
            select()
            filter { eq("user_id", userId) }
        }.decodeList<FaceVideoOnlinePresenceRow>()

        if (updated.isEmpty()) {
            try {
                client.from("face_video_online_presence").insert(row)
            } catch (insertError: Exception) {
                // Another signed-in device may have created this shared account row
                // between our UPDATE and INSERT. Retry as UPDATE in that case.
                client.from("face_video_online_presence").update(row) {
                    filter { eq("user_id", userId) }
                }
            }
        }
    }

    /** Users with a heartbeat in the last 45 seconds are treated as online. */
    suspend fun listOnlineUserIds(): Set<String> {
        val cutoff = java.time.Instant.now().minusSeconds(45).toString()
        return client.from("face_video_online_presence").select {
            filter { gt("last_seen_at", cutoff) }
        }.decodeList<FaceVideoOnlinePresenceRow>()
            .mapTo(mutableSetOf()) { it.userId }
    }

    /** Returns the most recent heartbeat for a batch of visible users. */
    suspend fun listLastSeenAt(userIds: Collection<String>): Map<String, String> {
        val requestedIds = userIds.filter { it.isNotBlank() }.distinct()
        if (requestedIds.isEmpty()) return emptyMap()

        return client.from("face_video_online_presence").select {
            filter { isIn("user_id", requestedIds) }
        }.decodeList<FaceVideoOnlinePresenceRow>()
            .associate { it.userId to it.lastSeenAt }
    }

    suspend fun listMyChats(currentUserId: String): List<FaceVideoChatSummary> {
        val chats = client.from("face_video_chat_summaries")
            .select()
            .decodeList<FaceVideoChatSummary>()
        val directChatIds = chats.filterNot { it.isGroup }.map { it.id }.distinct()
        if (directChatIds.isEmpty()) return chats

        val memberships = client.from("face_video_chat_members").select {
            filter { isIn("chat_id", directChatIds) }
        }.decodeList<FaceVideoChatAvatarMember>()
        val peerByChat = memberships.groupBy { it.chatId }.mapNotNull { (chatId, rows) ->
            rows.firstOrNull { it.userId != currentUserId }?.userId?.let { chatId to it }
        }.toMap()
        val peerIds = peerByChat.values.distinct()
        if (peerIds.isEmpty()) return chats

        val profiles = client.from("face_video_profiles").select {
            filter { isIn("id", peerIds) }
        }.decodeList<FaceVideoProfile>().associateBy { it.id }

        val enrichedChats = chats.map { chat ->
            val peerId = peerByChat[chat.id]
            chat.copy(
                peerUserId = peerId,
                peerAvatarUrl = peerId?.let { profiles[it]?.avatarUrl }
            )
        }
        return refreshChatPeerActivity(enrichedChats)
    }

    /**
     * Refreshes one-to-one chat activity timestamps from the peers' last-seen
     * heartbeat. Message timestamps remain intact so the inbox can display the
     * preview time separately from the peer's latest activity.
     */
    suspend fun refreshChatPeerActivity(
        chats: List<FaceVideoChatSummary>
    ): List<FaceVideoChatSummary> {
        val peerIds = chats.mapNotNull { it.peerUserId }.distinct()
        if (peerIds.isEmpty()) return chats

        val presenceByUser = runCatching {
            client.from("face_video_online_presence").select {
                filter { isIn("user_id", peerIds) }
            }.decodeList<FaceVideoOnlinePresenceRow>()
                .associate { it.userId to it.lastSeenAt }
        }.getOrElse { error ->
            android.util.Log.w(
                "ArturChatPresence",
                "Could not refresh peer activity for inbox ordering",
                error
            )
            return chats
        }

        return chats.map { chat ->
            chat.copy(
                peerLastSeenAt = chat.peerUserId?.let { presenceByUser[it] }
                    ?: chat.peerLastSeenAt
            )
        }
    }

    suspend fun getChat(chatId: String): FaceVideoChatSummary? =
        client.from("face_video_chat_summaries")
            .select {
                filter { eq("id", chatId) }
            }
            .decodeList<FaceVideoChatSummary>()
            .firstOrNull()

    /** Returns the other participant of a direct chat; RLS limits rows to chat members. */
    suspend fun getDirectChatPeerId(chatId: String, currentUserId: String): String? =
        client.from("face_video_chat_members")
            .select {
                filter { eq("chat_id", chatId) }
            }
            .decodeList<FaceVideoChatMemberUserId>()
            .firstOrNull { it.userId != currentUserId }
            ?.userId

    suspend fun findUser(username: String): FaceVideoProfile? {
        val clean = username.trim().removePrefix("@").lowercase()
        if (!clean.matches(Regex("^[a-z0-9_]{3,24}$"))) return null
        return client.from("face_video_profiles")
            .select {
                filter { eq("username", clean) }
            }
            .decodeList<FaceVideoProfile>()
            .firstOrNull()
    }

    /** Reuse an existing direct conversation before creating a new one. */
    suspend fun getOrCreateDirectChat(
        otherUserId: String,
        currentUserId: String
    ): FaceVideoChatSummary? {
        val existing = findExistingDirectChat(
            chats = listMyChats(currentUserId),
            otherUserId = otherUserId
        )
        if (existing != null) return existing
        val chatId = createDirectChat(otherUserId)
        return getChat(chatId)
    }

    suspend fun createDirectChat(otherUserId: String): String {
        val result = client.postgrest.rpc(
            "face_video_create_chat",
            CreateChatArguments(memberIds = listOf(otherUserId))
        )
        return result.decodeAs<String>()
    }

    suspend fun createGroupChat(memberIds: List<String>, title: String): String {
        val cleanTitle = title.trim()
        val cleanMemberIds = memberIds.distinct()
        require(cleanTitle.length in 2..80) {
            "Название группы должно содержать от 2 до 80 символов."
        }
        require(cleanMemberIds.isNotEmpty() && cleanMemberIds.size <= 49) {
            "Добавь от 1 до 49 друзей в группу."
        }
        return client.postgrest.rpc(
            "face_video_create_chat",
            CreateChatArguments(
                memberIds = cleanMemberIds,
                title = cleanTitle,
                isGroup = true
            )
        ).decodeAs<String>()
    }

    suspend fun createChannel(
        title: String,
        description: String = "",
        isPublic: Boolean = true
    ): FaceVideoChannel {
        val cleanTitle = title.trim()
        val cleanDescription = description.trim()
        require(cleanTitle.length in 2..80) {
            "Название канала должно содержать от 2 до 80 символов."
        }
        require(cleanDescription.length <= 500) {
            "Описание канала должно содержать не более 500 символов."
        }
        val channelId = client.postgrest.rpc(
            "face_video_create_channel",
            CreateChannelArguments(
                title = cleanTitle,
                description = cleanDescription,
                isPublic = isPublic
            )
        ).decodeAs<String>()
        return getChannel(channelId)
            ?: throw IllegalStateException("Канал создан, но не удалось загрузить его данные.")
    }

    suspend fun getChannel(channelId: String): FaceVideoChannel? =
        client.from("face_video_channels").select {
            filter { eq("id", channelId) }
        }.decodeList<FaceVideoChannel>().firstOrNull()

    suspend fun listChannels(currentUserId: String): List<FaceVideoChannelEntry> {
        val channels = client.from("face_video_channels").select {
            order("created_at", Order.DESCENDING)
        }.decodeList<FaceVideoChannel>()
        if (channels.isEmpty()) return emptyList()

        val memberships = client.from("face_video_channel_members").select {
            filter { eq("user_id", currentUserId) }
        }.decodeList<FaceVideoChannelMembership>()
        val subscribedIds = memberships.mapTo(mutableSetOf()) { it.channelId }

        return channels.map { channel ->
            FaceVideoChannelEntry(
                channel = channel,
                isSubscribed = channel.createdBy == currentUserId || channel.id in subscribedIds
            )
        }
    }

    suspend fun joinChannel(channelId: String, userId: String) {
        client.from("face_video_channel_members").insert(
            NewFaceVideoChannelMembership(
                channelId = channelId,
                userId = userId
            )
        )
    }

    suspend fun leaveChannel(channelId: String, userId: String) {
        client.from("face_video_channel_members").delete {
            filter {
                eq("channel_id", channelId)
                eq("user_id", userId)
                eq("role", "subscriber")
            }
        }
    }

    suspend fun listChannelPosts(channelId: String): List<FaceVideoChannelPost> =
        client.from("face_video_channel_posts").select {
            filter { eq("channel_id", channelId) }
            order("created_at", Order.DESCENDING)
        }.decodeList<FaceVideoChannelPost>()

    suspend fun createChannelPost(
        channelId: String,
        authorId: String,
        body: String
    ): FaceVideoChannelPost {
        val cleanBody = body.trim()
        require(cleanBody.isNotEmpty() && cleanBody.length <= 4000) {
            "Публикация должна содержать от 1 до 4000 символов."
        }
        return client.from("face_video_channel_posts").insert(
            NewFaceVideoChannelPost(
                channelId = channelId,
                authorId = authorId,
                body = cleanBody
            )
        ) { select() }.decodeSingle<FaceVideoChannelPost>()
    }

    suspend fun updateChannel(
        channelId: String,
        userId: String,
        title: String,
        description: String
    ): FaceVideoChannel {
        val cleanTitle = title.trim()
        val cleanDescription = description.trim()
        require(cleanTitle.length in 2..80) {
            "Название канала должно содержать от 2 до 80 символов."
        }
        require(cleanDescription.length <= 500) {
            "Описание канала должно содержать не более 500 символов."
        }
        return client.from("face_video_channels").update(
            UpdateFaceVideoChannel(
                title = cleanTitle,
                description = cleanDescription,
                updatedAt = java.time.Instant.now().toString()
            )
        ) {
            filter {
                eq("id", channelId)
            }
            select()
        }.decodeSingle<FaceVideoChannel>()
    }

    suspend fun addChannelMembers(channelId: String, memberIds: List<String>): Int {
        val ids = memberIds.distinct()
        require(ids.isNotEmpty()) { "Выбери хотя бы одного друга." }
        return client.postgrest.rpc(
            "face_video_add_channel_members",
            AddChannelMembersArguments(channelId = channelId, memberIds = ids)
        ).decodeAs<Int>()
    }

    suspend fun setChannelMemberRole(channelId: String, targetUserId: String, role: String) {
        require(role in setOf("admin", "subscriber")) { "Недопустимая роль участника канала." }
        client.postgrest.rpc(
            "face_video_set_channel_member_role",
            ChannelMemberRoleArguments(
                channelId = channelId,
                targetUserId = targetUserId,
                role = role
            )
        ).decodeAs<Boolean>()
    }

    suspend fun setChannelAdminPermissions(
        channelId: String,
        targetUserId: String,
        canChangeInfo: Boolean,
        canInviteUsers: Boolean,
        canRemoveUsers: Boolean,
        canPublishPosts: Boolean
    ) {
        client.postgrest.rpc(
            "face_video_set_channel_admin_permissions",
            ChannelMemberPermissionsArguments(
                channelId = channelId,
                targetUserId = targetUserId,
                canChangeInfo = canChangeInfo,
                canInviteUsers = canInviteUsers,
                canRemoveUsers = canRemoveUsers,
                canPublishPosts = canPublishPosts
            )
        ).decodeAs<Boolean>()
    }

    suspend fun removeChannelMember(channelId: String, targetUserId: String) {
        client.postgrest.rpc(
            "face_video_remove_channel_member",
            ChannelMemberTargetArguments(
                channelId = channelId,
                targetUserId = targetUserId
            )
        ).decodeAs<Boolean>()
    }

    suspend fun deleteChannel(channelId: String, userId: String) {
        client.from("face_video_channels").delete {
            filter {
                eq("id", channelId)
                eq("created_by", userId)
            }
        }
    }

    suspend fun listChannelMembers(channelId: String): List<FaceVideoChannelMemberProfile> {
        val members = client.from("face_video_channel_members").select {
            filter { eq("channel_id", channelId) }
            order("joined_at", Order.ASCENDING)
        }.decodeList<FaceVideoChannelMember>()
        if (members.isEmpty()) return emptyList()

        val profiles = listProfiles(members.map { it.userId }).associateBy { it.id }
        return members.map { member ->
            FaceVideoChannelMemberProfile(
                member = member,
                profile = profiles[member.userId]
            )
        }
    }

    suspend fun updateChannelPost(
        channelId: String,
        postId: String,
        body: String
    ): FaceVideoChannelPost {
        val cleanBody = body.trim()
        require(cleanBody.isNotEmpty() && cleanBody.length <= 4000) {
            "Публикация должна содержать от 1 до 4000 символов."
        }
        return client.from("face_video_channel_posts").update(
            UpdateFaceVideoChannelPost(body = cleanBody)
        ) {
            filter {
                eq("id", postId)
                eq("channel_id", channelId)
            }
            select()
        }.decodeSingle<FaceVideoChannelPost>()
    }

    suspend fun deleteChannelPost(channelId: String, postId: String) {
        client.from("face_video_channel_posts").delete {
            filter {
                eq("id", postId)
                eq("channel_id", channelId)
            }
        }
    }

    suspend fun getGroupDetails(chatId: String): FaceVideoGroup? =
        client.from("face_video_chats").select {
            filter { eq("id", chatId) }
        }.decodeList<FaceVideoGroup>().firstOrNull { it.isGroup }

    suspend fun listGroupTopics(chatId: String): List<FaceVideoGroupTopic> =
        client.from("face_video_group_topics").select {
            filter { eq("chat_id", chatId) }
            order("sort_order", Order.ASCENDING)
            order("created_at", Order.ASCENDING)
        }.decodeList<FaceVideoGroupTopic>()

    suspend fun createGroupTopic(
        chatId: String,
        title: String,
        icon: String = "💬"
    ): FaceVideoGroupTopic {
        val cleanTitle = title.trim()
        val cleanIcon = icon.trim().take(8).ifBlank { "💬" }
        require(cleanTitle.length in 2..48) {
            "Название темы должно содержать от 2 до 48 символов."
        }
        require(!cleanTitle.equals("Общие", ignoreCase = true)) {
            "Название «Общие» зарезервировано для основной переписки."
        }
        return client.from("face_video_group_topics")
            .insert(NewFaceVideoGroupTopic(chatId, cleanTitle, cleanIcon)) {
                select()
            }
            .decodeSingle<FaceVideoGroupTopic>()
    }

    suspend fun updateGroupTopic(
        chatId: String,
        topicId: String,
        title: String,
        icon: String
    ): FaceVideoGroupTopic {
        val cleanTitle = title.trim()
        val cleanIcon = icon.trim().take(8).ifBlank { "💬" }
        require(cleanTitle.length in 2..48) {
            "Название темы должно содержать от 2 до 48 символов."
        }
        require(!cleanTitle.equals("Общие", ignoreCase = true)) {
            "Название «Общие» зарезервировано для основной переписки."
        }
        return client.from("face_video_group_topics").update(
            UpdateFaceVideoGroupTopic(
                title = cleanTitle,
                icon = cleanIcon,
                updatedAt = java.time.Instant.now().toString()
            )
        ) {
            filter {
                eq("id", topicId)
                eq("chat_id", chatId)
            }
            select()
        }.decodeSingle<FaceVideoGroupTopic>()
    }

    suspend fun deleteGroupTopic(chatId: String, topicId: String) {
        client.from("face_video_group_topics").delete {
            filter {
                eq("id", topicId)
                eq("chat_id", chatId)
            }
        }
    }

    @OptIn(SupabaseExperimental::class)
    fun observeGroupTopics(chatId: String): Flow<List<FaceVideoGroupTopic>> =
        client.from("face_video_group_topics").selectAsFlow(FaceVideoGroupTopic::id) {
            eq("chat_id", chatId)
        }

    suspend fun listGroupMembers(chatId: String): List<FaceVideoGroupMemberProfile> {
        val members = client.from("face_video_chat_members").select {
            filter { eq("chat_id", chatId) }
            order("joined_at", Order.ASCENDING)
        }.decodeList<FaceVideoGroupMember>()
        if (members.isEmpty()) return emptyList()

        val profiles = listProfiles(members.map { it.userId })
            .associateBy { it.id }
        return members.map { member ->
            FaceVideoGroupMemberProfile(
                member = member,
                profile = profiles[member.userId]
            )
        }
    }

    suspend fun listProfiles(userIds: List<String>): List<FaceVideoProfile> {
        val distinctIds = userIds.distinct()
        if (distinctIds.isEmpty()) return emptyList()
        return client.from("face_video_profiles").select {
            filter { isIn("id", distinctIds) }
        }.decodeList<FaceVideoProfile>()
    }

    private fun validateCommunityAvatar(bytes: ByteArray) {
        require(bytes.isNotEmpty() && bytes.size <= 4 * 1024 * 1024) {
            "Фото должно быть не больше 4 МБ."
        }
    }

    private suspend fun uploadCommunityAvatar(folder: String, bytes: ByteArray): String {
        validateCommunityAvatar(bytes)
        val path = "$folder/${UUID.randomUUID()}.jpg"
        client.storage.from("arturchat-avatars").upload(path = path, data = bytes) {
            contentType = ContentType.parse("image/jpeg")
            upsert = false
        }
        return client.storage.from("arturchat-avatars").publicUrl(path)
    }

    private fun communityAvatarPath(url: String?, folderPrefix: String): String? {
        if (url.isNullOrBlank()) return null
        val marker = "/storage/v1/object/public/arturchat-avatars/"
        val path = url.substringAfter(marker, "").substringBefore('?')
        return path.takeIf { it.startsWith(folderPrefix) && !it.contains("..") }
    }

    private suspend fun deleteCommunityAvatar(url: String?, folderPrefix: String) {
        val path = communityAvatarPath(url, folderPrefix) ?: return
        runCatching { client.storage.from("arturchat-avatars").delete(path) }
    }

    suspend fun uploadGroupAvatar(chatId: String, bytes: ByteArray): String =
        uploadCommunityAvatar("groups/$chatId", bytes)

    suspend fun setGroupAvatar(chatId: String, avatarUrl: String?): FaceVideoGroup {
        val prefix = "groups/$chatId/"
        require(avatarUrl == null || communityAvatarPath(avatarUrl, prefix) != null) {
            "Недопустимый адрес фотографии группы."
        }
        val existing = getGroupDetails(chatId)
        val updated = client.from("face_video_chats").update(UpdateAvatarUrl(avatarUrl)) {
            filter { eq("id", chatId) }
            select()
        }.decodeSingle<FaceVideoGroup>()
        if (existing?.avatarUrl != avatarUrl) {
            deleteCommunityAvatar(existing?.avatarUrl, prefix)
        }
        return updated
    }

    suspend fun uploadChannelAvatar(channelId: String, bytes: ByteArray): String =
        uploadCommunityAvatar("channels/$channelId", bytes)

    suspend fun setChannelAvatar(channelId: String, avatarUrl: String?): FaceVideoChannel {
        val prefix = "channels/$channelId/"
        require(avatarUrl == null || communityAvatarPath(avatarUrl, prefix) != null) {
            "Недопустимый адрес фотографии канала."
        }
        val existing = client.from("face_video_channels").select {
            filter { eq("id", channelId) }
        }.decodeSingle<FaceVideoChannel>()
        val updated = client.from("face_video_channels").update(UpdateAvatarUrl(avatarUrl)) {
            filter { eq("id", channelId) }
            select()
        }.decodeSingle<FaceVideoChannel>()
        if (existing.avatarUrl != avatarUrl) {
            deleteCommunityAvatar(existing.avatarUrl, prefix)
        }
        return updated
    }

    suspend fun updateGroup(
        chatId: String,
        title: String,
        description: String
    ) {
        val cleanTitle = title.trim()
        val cleanDescription = description.trim()
        require(cleanTitle.length in 2..80) {
            "Название группы должно содержать от 2 до 80 символов."
        }
        require(cleanDescription.length <= 500) {
            "Описание группы должно содержать не более 500 символов."
        }
        client.postgrest.rpc(
            "face_video_update_group",
            UpdateGroupArguments(
                chatId = chatId,
                title = cleanTitle,
                description = cleanDescription
            )
        ).decodeAs<Boolean>()
    }

    suspend fun addGroupMembers(chatId: String, memberIds: List<String>): Int {
        val ids = memberIds.distinct()
        require(ids.isNotEmpty()) { "Выбери хотя бы одного друга." }
        return client.postgrest.rpc(
            "face_video_add_group_members",
            AddGroupMembersArguments(chatId = chatId, memberIds = ids)
        ).decodeAs<Int>()
    }

    suspend fun setGroupMemberRole(
        chatId: String,
        targetUserId: String,
        role: String
    ) {
        require(role == "admin" || role == "member")
        client.postgrest.rpc(
            "face_video_set_group_member_role",
            GroupMemberRoleArguments(
                chatId = chatId,
                targetUserId = targetUserId,
                role = role
            )
        ).decodeAs<Boolean>()
    }

    suspend fun setGroupAdminPermissions(
        chatId: String,
        targetUserId: String,
        canChangeInfo: Boolean,
        canInviteUsers: Boolean,
        canRemoveUsers: Boolean
    ) {
        client.postgrest.rpc(
            "face_video_set_group_admin_permissions",
            GroupMemberPermissionsArguments(
                chatId = chatId,
                targetUserId = targetUserId,
                canChangeInfo = canChangeInfo,
                canInviteUsers = canInviteUsers,
                canRemoveUsers = canRemoveUsers
            )
        ).decodeAs<Boolean>()
    }

    suspend fun removeGroupMember(chatId: String, targetUserId: String) {
        client.postgrest.rpc(
            "face_video_remove_group_member",
            GroupMemberTargetArguments(chatId = chatId, targetUserId = targetUserId)
        ).decodeAs<Boolean>()
    }

    suspend fun leaveGroup(chatId: String) {
        client.postgrest.rpc(
            "face_video_leave_group",
            GroupChatTargetArguments(chatId = chatId)
        ).decodeAs<Boolean>()
    }

    suspend fun deleteGroup(chatId: String) {
        client.postgrest.rpc(
            "face_video_delete_group",
            GroupChatTargetArguments(chatId = chatId)
        ).decodeAs<Boolean>()
    }

    suspend fun listMessages(chatId: String): List<FaceVideoMessage> =
        client.from("face_video_messages")
            .select {
                filter { eq("chat_id", chatId) }
                order("created_at", Order.ASCENDING)
            }
            .decodeList<FaceVideoMessage>()

    /** Returns this user's pending or failed scheduled text messages in one chat. */
    suspend fun listScheduledMessages(chatId: String): List<FaceVideoScheduledMessage> =
        client.from("face_video_scheduled_messages")
            .select {
                filter {
                    eq("chat_id", chatId)
                    isIn("status", listOf("pending", "failed"))
                }
                order("scheduled_for", Order.ASCENDING)
            }
            .decodeList<FaceVideoScheduledMessage>()

    /** Schedules plain text; server-side RLS validates account ownership and chat membership. */
    suspend fun createScheduledMessage(
        chatId: String,
        text: String,
        scheduledFor: String
    ): FaceVideoScheduledMessage {
        val cleanText = text.trim()
        require(cleanText.isNotEmpty() && cleanText.length <= 4000) {
            "Сообщение должно содержать от 1 до 4000 символов."
        }
        require(java.time.Instant.parse(scheduledFor).isAfter(java.time.Instant.now().plusSeconds(60))) {
            "Выбери время отправки минимум через одну минуту."
        }
        return client.from("face_video_scheduled_messages")
            .insert(NewScheduledMessage(chatId = chatId, body = cleanText, scheduledFor = scheduledFor)) {
                select()
            }
            .decodeSingle<FaceVideoScheduledMessage>()
    }

    /** Changes text/time of an existing pending schedule without changing its owner or chat. */
    suspend fun updateScheduledMessage(
        id: String,
        text: String,
        scheduledFor: String
    ): FaceVideoScheduledMessage {
        val cleanText = text.trim()
        require(cleanText.isNotEmpty() && cleanText.length <= 4000) {
            "Сообщение должно содержать от 1 до 4000 символов."
        }
        require(java.time.Instant.parse(scheduledFor).isAfter(java.time.Instant.now().plusSeconds(60))) {
            "Выбери время отправки минимум через одну минуту."
        }
        val updated = client.from("face_video_scheduled_messages")
            .update(UpdateScheduledMessage(body = cleanText, scheduledFor = scheduledFor)) {
                filter {
                    eq("id", id)
                    eq("status", "pending")
                }
                select()
            }
            .decodeList<FaceVideoScheduledMessage>()
        return updated.firstOrNull()
            ?: throw IllegalStateException("Отложенное сообщение уже отправлено или недоступно.")
    }

    /** Deletes only a not-yet-sent schedule owned by the current user (enforced by RLS). */
    suspend fun cancelScheduledMessage(id: String) {
        client.from("face_video_scheduled_messages").delete {
            filter { eq("id", id) }
        }
    }

    suspend fun hideMessagesForMe(messageIds: List<String>, userId: String) {
        messageIds.distinct().forEach { id ->
            client.from("face_video_hidden_messages").insert(
                HiddenMessage(userId = userId, messageId = id)
            )
        }
    }

    suspend fun hideChatForMe(chatId: String, userId: String) {
        client.from("face_video_hidden_chats").insert(
            HiddenChat(userId = userId, chatId = chatId)
        )
    }

    suspend fun deleteMessageForEveryone(messageId: String, userId: String) {
        client.from("face_video_messages").update(
            DeletedMessage(
                deletedAt = java.time.Instant.now().toString(),
                deletedBy = userId,
                body = "Это сообщение удалено"
            )
        ) {
            filter { eq("id", messageId) }
        }
    }

    suspend fun forwardMessage(
        source: FaceVideoMessage,
        targetChatId: String,
        senderId: String,
        sourceName: String
    ): FaceVideoMessage {
        if (source.deletedAt != null) throw IllegalArgumentException("Удалённое сообщение нельзя переслать.")
        if (source.attachmentPath != null) {
            val mimeType = source.attachmentMimeType
                ?: throw IllegalArgumentException("Неизвестный тип вложения.")
            val bytes = downloadChatAttachment(source.attachmentPath)
            val newPath = uploadChatAttachment(targetChatId, senderId, bytes, mimeType)
            return client.from("face_video_messages").insert(
                NewMessage(
                    chatId = targetChatId,
                    body = source.body,
                    attachmentPath = newPath,
                    attachmentMimeType = mimeType,
                    attachmentFileName = source.attachmentFileName,
                    attachmentSize = source.attachmentSize,
                    attachmentDurationMs = source.attachmentDurationMs,
                    attachmentWaveform = source.attachmentWaveform,
                    forwardedFromSenderId = source.senderId,
                    forwardedFromName = sourceName
                )
            ) { select() }.decodeSingle<FaceVideoMessage>()
        }
        return client.from("face_video_messages").insert(
            NewMessage(
                chatId = targetChatId,
                body = source.body,
                forwardedFromSenderId = source.senderId,
                forwardedFromName = sourceName
            )
        ) { select() }.decodeSingle<FaceVideoMessage>()
    }

    /** Returns unread counts and the newest incoming unread message for every chat. */
    suspend fun getUnreadSummaries(): Map<String, FaceVideoChatUnreadSummary> {
        val rows = client.postgrest.rpc("face_video_get_unread_summaries")
            .decodeList<FaceVideoChatUnreadSummary>()
        return rows.associateBy { it.chatId }
    }

    /** Marks newly received messages as delivered for this signed-in recipient. */
    suspend fun markMessagesDelivered(messageIds: List<String>) {
        messageIds.distinct().chunked(100).forEach { batch ->
            if (batch.isNotEmpty()) {
                client.postgrest.rpc(
                    "face_video_mark_messages_delivered",
                    MarkMessagesDeliveredArguments(batch)
                )
            }
        }
    }

    /** Advances the current user's read watermark and receipt state for this chat. */
    suspend fun markChatRead(chatId: String) {
        client.postgrest.rpc(
            "face_video_mark_chat_read",
            MarkChatReadArguments(chatId)
        )
    }

    /**
     * Inserts a message and returns the persisted row. The caller can render this
     * immediately, without waiting for the Realtime subscription to echo the INSERT.
     */
    suspend fun sendText(
        chatId: String,
        text: String,
        replyToMessageId: String? = null,
        topicId: String? = null
    ): FaceVideoMessage {
        val cleanText = text.trim()
        require(cleanText.isNotEmpty() && cleanText.length <= 4000) {
            "Сообщение должно содержать от 1 до 4000 символов."
        }
        return client.from("face_video_messages")
            .insert(
                NewMessage(
                    chatId = chatId,
                    topicId = topicId,
                    body = cleanText,
                    replyToMessageId = replyToMessageId
                )
            ) {
                select()
            }
            .decodeSingle<FaceVideoMessage>()
    }

    /**
     * Edits an existing text-only message authored by the current user.
     * Supabase RLS and the invoker RPC re-check ownership and chat membership.
     */
    suspend fun editMessage(
        messageId: String,
        chatId: String,
        text: String
    ): FaceVideoMessage {
        val cleanText = text.trim()
        require(cleanText.isNotEmpty() && cleanText.length <= 4000) {
            "Сообщение должно содержать от 1 до 4000 символов."
        }
        client.postgrest.rpc(
            "face_video_edit_message",
            EditFaceVideoMessageArguments(
                messageId = messageId,
                chatId = chatId,
                body = cleanText
            )
        ).decodeAs<Boolean>()

        return client.from("face_video_messages").select {
            filter {
                eq("id", messageId)
                eq("chat_id", chatId)
            }
        }.decodeSingle<FaceVideoMessage>()
    }

    /**
     * Uploads an image to a private conversation bucket.
     * The storage RLS policy checks both the conversation membership and the sender folder.
     * Images are normalized to JPEG on the device before they reach this method.
     */
    suspend fun uploadChatImage(
        chatId: String,
        senderId: String,
        bytes: ByteArray
    ): String = uploadChatAttachment(chatId, senderId, bytes, "image/jpeg")

    /** Uploads recorded voice into the same private chat bucket. */
    suspend fun uploadChatVoice(
        chatId: String,
        senderId: String,
        bytes: ByteArray
    ): String = uploadChatAttachment(chatId, senderId, bytes, "audio/mp4")

    /** Uploads a short circular video note to the same private chat bucket. */
    suspend fun uploadChatVideoNote(
        chatId: String,
        senderId: String,
        bytes: ByteArray
    ): String = uploadChatAttachment(chatId, senderId, bytes, "video/mp4")

    /** Uploads an ordinary document to the same private conversation bucket. */
    suspend fun uploadChatFile(
        chatId: String,
        senderId: String,
        bytes: ByteArray,
        mimeType: String,
        fileName: String
    ): String {
        require(mimeType in CHAT_DOCUMENT_MIME_EXTENSIONS) {
            "Этот тип файла не поддерживается."
        }
        val requestedExtension = fileName.substringAfterLast('.', "")
            .lowercase()
            .filter { it in 'a'..'z' || it in '0'..'9' }
            .take(12)
        val extension = requestedExtension.ifBlank {
            CHAT_DOCUMENT_MIME_EXTENSIONS[mimeType] ?: "bin"
        }
        return uploadChatAttachment(
            chatId = chatId,
            senderId = senderId,
            bytes = bytes,
            mimeType = mimeType,
            extensionOverride = extension
        )
    }

    private suspend fun uploadChatAttachment(
        chatId: String,
        senderId: String,
        bytes: ByteArray,
        mimeType: String,
        extensionOverride: String? = null
    ): String {
        require(bytes.isNotEmpty() && bytes.size <= MAX_CHAT_ATTACHMENT_BYTES) {
            "Вложение должно быть не больше 10 МБ."
        }
        val extension = extensionOverride
            ?.lowercase()
            ?.filter { it in 'a'..'z' || it in '0'..'9' }
            ?.take(12)
            ?.takeIf { it.isNotBlank() }
            ?: when (mimeType) {
                "image/jpeg" -> "jpg"
                "audio/mp4" -> "m4a"
                "video/mp4" -> "mp4"
                else -> CHAT_DOCUMENT_MIME_EXTENSIONS[mimeType]
                    ?: throw IllegalArgumentException("Этот тип вложения не поддерживается.")
            }
        val path = chatId + "/" + senderId + "/" + UUID.randomUUID().toString() + "." + extension
        client.storage.from(CHAT_ATTACHMENTS_BUCKET).upload(
            path = path,
            data = bytes
        ) {
            contentType = ContentType.parse(mimeType)
        }
        return path
    }

    /** Inserts the image message only after its file has been uploaded successfully. */
    suspend fun sendImage(
        chatId: String,
        imagePath: String,
        fileName: String,
        fileSize: Long,
        replyToMessageId: String? = null,
        topicId: String? = null
    ): FaceVideoMessage {
        require(imagePath.startsWith("$chatId/")) {
            "Вложение не относится к этой переписке."
        }
        require(fileSize in 1..MAX_CHAT_ATTACHMENT_BYTES.toLong()) {
            "Фото должно быть не больше 10 МБ."
        }
        val safeName = fileName.trim().take(255).ifBlank { "photo.jpg" }
        return client.from("face_video_messages")
            .insert(
                NewMessage(
                    chatId = chatId,
                    topicId = topicId,
                    body = "[Фото]",
                    replyToMessageId = replyToMessageId,
                    attachmentPath = imagePath,
                    attachmentMimeType = "image/jpeg",
                    attachmentFileName = safeName,
                    attachmentSize = fileSize
                )
            ) {
                select()
            }
            .decodeSingle<FaceVideoMessage>()
    }

    /** Inserts generic document metadata after the file has uploaded successfully. */
    suspend fun sendFileAttachment(
        chatId: String,
        filePath: String,
        mimeType: String,
        fileName: String,
        fileSize: Long,
        replyToMessageId: String? = null,
        topicId: String? = null
    ): FaceVideoMessage {
        require(filePath.startsWith("$chatId/")) {
            "Вложение не относится к этой переписке."
        }
        require(mimeType in CHAT_DOCUMENT_MIME_EXTENSIONS) {
            "Этот тип файла не поддерживается."
        }
        require(fileSize in 1..MAX_CHAT_ATTACHMENT_BYTES.toLong()) {
            "Файл должен быть не больше 10 МБ."
        }
        val safeName = fileName.trim().take(255).ifBlank { "document" }
        return client.from("face_video_messages")
            .insert(
                NewMessage(
                    chatId = chatId,
                    topicId = topicId,
                    body = "Файл",
                    replyToMessageId = replyToMessageId,
                    attachmentPath = filePath,
                    attachmentMimeType = mimeType,
                    attachmentFileName = safeName,
                    attachmentSize = fileSize
                )
            ) {
                select()
            }
            .decodeSingle<FaceVideoMessage>()
    }

    /** Inserts voice metadata after its audio file has uploaded successfully. */
    suspend fun sendVoiceMessage(
        chatId: String,
        audioPath: String,
        fileName: String,
        fileSize: Long,
        durationMs: Long,
        waveform: List<Int>,
        replyToMessageId: String? = null,
        topicId: String? = null
    ): FaceVideoMessage {
        require(audioPath.startsWith(chatId + "/")) {
            "Голосовое сообщение не относится к этой переписке."
        }
        require(fileSize in 1..MAX_CHAT_ATTACHMENT_BYTES.toLong()) {
            "Голосовое сообщение должно быть не больше 10 МБ."
        }
        require(durationMs in 1_000L..600_000L) {
            "Длительность голосового сообщения должна быть от 1 секунды до 10 минут."
        }
        require(waveform.size in 16..96 && waveform.all { it in 0..100 }) {
            "Некорректная звуковая дорожка голосового сообщения."
        }
        val safeName = fileName.trim().take(255).ifBlank { "voice-message.m4a" }
        return client.from("face_video_messages")
            .insert(
                NewMessage(
                    chatId = chatId,
                    topicId = topicId,
                    body = "Голосовое сообщение",
                    replyToMessageId = replyToMessageId,
                    attachmentPath = audioPath,
                    attachmentMimeType = "audio/mp4",
                    attachmentFileName = safeName,
                    attachmentSize = fileSize,
                    attachmentDurationMs = durationMs,
                    attachmentWaveform = waveform
                )
            ) {
                select()
            }
            .decodeSingle<FaceVideoMessage>()
    }

    /** Inserts one circular video-note attachment after the upload has completed. */
    suspend fun sendVideoNote(
        chatId: String,
        videoPath: String,
        fileSize: Long,
        durationMs: Long,
        replyToMessageId: String? = null,
        topicId: String? = null
    ): FaceVideoMessage {
        require(videoPath.startsWith(chatId + "/")) {
            "Видеосообщение не относится к этой переписке."
        }
        require(fileSize in 1..MAX_CHAT_ATTACHMENT_BYTES.toLong()) {
            "Видеосообщение должно быть не больше 10 МБ."
        }
        require(durationMs in 1_000L..60_000L) {
            "Длительность видеосообщения должна быть от 1 до 60 секунд."
        }
        return client.from("face_video_messages")
            .insert(
                NewMessage(
                    chatId = chatId,
                    topicId = topicId,
                    body = "Видеосообщение",
                    replyToMessageId = replyToMessageId,
                    attachmentPath = videoPath,
                    attachmentMimeType = "video/mp4",
                    attachmentFileName = "video-note.mp4",
                    attachmentSize = fileSize,
                    attachmentDurationMs = durationMs
                )
            ) {
                select()
            }
            .decodeSingle<FaceVideoMessage>()
    }

    /** Downloads a private attachment using the current signed-in user's JWT. */
    suspend fun downloadChatAttachment(path: String): ByteArray {
        require(path.split('/').size == 3) { "Некорректный путь вложения." }
        return client.storage.from(CHAT_ATTACHMENTS_BUCKET).downloadAuthenticated(path)
    }

    @OptIn(SupabaseExperimental::class)
    fun observeMessages(chatId: String): Flow<List<FaceVideoMessage>> =
        client.from("face_video_messages").selectAsFlow(FaceVideoMessage::id) {
            eq("chat_id", chatId)
        }

    /** Realtime reaction rows for the active chat. RLS restricts them to chat members. */
    @OptIn(SupabaseExperimental::class)
    fun observeMessageReactions(chatId: String): Flow<List<FaceVideoMessageReaction>> =
        client.from("face_video_message_reactions").selectAsFlow(FaceVideoMessageReaction::id) {
            eq("chat_id", chatId)
        }

    /** Live delivery/read receipts visible to the sender and recipient. */
    @OptIn(SupabaseExperimental::class)
    fun observeMessageReceipts(chatId: String): Flow<List<FaceVideoMessageReceipt>> =
        client.from("face_video_message_receipts").selectAsFlow(FaceVideoMessageReceipt::id) {
            eq("chat_id", chatId)
        }

    /**
     * Realtime feed for all messages visible to the signed-in user.
     * Row Level Security limits this feed to chats the user belongs to.
     */
    @OptIn(SupabaseExperimental::class)
    fun observeMyMessages(): Flow<List<FaceVideoMessage>> =
        client.from("face_video_messages").selectAsFlow(FaceVideoMessage::id) {}

    /** Live mute state for this account; RLS limits rows to the signed-in user's chats. */
    @OptIn(SupabaseExperimental::class)
    fun observeMutedChatIds(userId: String): Flow<Set<String>> =
        client.from("face_video_chat_notification_settings")
            .selectAsFlow(FaceVideoChatNotificationMute::chatId) {
                eq("user_id", userId)
            }
            .map { rows -> rows.filter { it.isMuted }.mapTo(mutableSetOf()) { it.chatId } }

    /** One-shot fallback if the Realtime subscription cannot be established. */
    suspend fun listMutedChatIds(userId: String): Set<String> =
        client.from("face_video_chat_notification_settings").select {
            filter {
                eq("user_id", userId)
                eq("is_muted", true)
            }
        }.decodeList<FaceVideoChatNotificationMute>()
            .mapTo(mutableSetOf()) { it.chatId }

    /** Toggles notifications for one conversation; database RLS checks membership and ownership. */
    suspend fun setChatNotificationsMuted(chatId: String, muted: Boolean): Boolean =
        client.postgrest.rpc(
            "face_video_set_chat_notification_mute",
            SetFaceVideoChatNotificationMuteArguments(
                chatId = chatId,
                muted = muted
            )
        ).decodeAs<Boolean>()

    suspend fun registerPushToken(userId: String, token: String) {
        require(token.length in 20..4096) { "Недопустимый FCM-токен." }
        val existing = client.from("face_video_push_tokens").select {
            filter {
                eq("user_id", userId)
                eq("token", token)
            }
        }.decodeList<NewFaceVideoPushToken>()
        if (existing.isEmpty()) {
            client.from("face_video_push_tokens").insert(
                NewFaceVideoPushToken(userId = userId, token = token)
            )
        }
    }

    suspend fun removePushToken(userId: String, token: String) {
        client.from("face_video_push_tokens").delete {
            filter {
                eq("user_id", userId)
                eq("token", token)
            }
        }
    }
}


private const val CHAT_ATTACHMENTS_BUCKET = "chat-attachments"
private const val MAX_CHAT_ATTACHMENT_BYTES = 10 * 1024 * 1024

private val CHAT_DOCUMENT_MIME_EXTENSIONS = mapOf(
    "application/pdf" to "pdf",
    "text/plain" to "txt",
    "text/csv" to "csv",
    "application/zip" to "zip",
    "application/msword" to "doc",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document" to "docx",
    "application/vnd.ms-excel" to "xls",
    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" to "xlsx",
    "application/vnd.ms-powerpoint" to "ppt",
    "application/vnd.openxmlformats-officedocument.presentationml.presentation" to "pptx",
    "application/vnd.oasis.opendocument.text" to "odt",
    "application/vnd.oasis.opendocument.spreadsheet" to "ods",
    "application/vnd.oasis.opendocument.presentation" to "odp",
    "application/rtf" to "rtf",
    "text/markdown" to "md",
    "application/json" to "json",
    "application/xml" to "xml",
    "application/octet-stream" to "bin"
)
