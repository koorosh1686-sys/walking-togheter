package com.example.data.remote

import com.squareup.moshi.Json

data class ApiEnvelope<T>(
    val success: Boolean = false,
    val data: T? = null,
    val message: String? = null
)

data class ApiUserDto(
    val id: String = "",
    val email: String? = null,
    @Json(name = "email_verified") val emailVerified: Boolean = false,
    @Json(name = "display_name") val displayName: String = "Runner",
    @Json(name = "avatar_url") val avatarUrl: String? = null,
    val bio: String? = null,
    @Json(name = "friend_code") val friendCode: String? = null,
    @Json(name = "weight_kg") val weightKg: Float? = null,
    @Json(name = "daily_goal_km") val dailyGoalKm: Float? = null,
    @Json(name = "total_distance_meters") val totalDistanceMeters: Double = 0.0,
    @Json(name = "total_wins") val totalWins: Int = 0,
    val level: Int = 1,
    @Json(name = "total_calories") val totalCalories: Double = 0.0,
    @Json(name = "races_completed") val racesCompleted: Int = 0,
    @Json(name = "preferred_locale") val preferredLocale: String? = null
)

data class UpdateProfileRequest(
    @Json(name = "display_name") val displayName: String? = null,
    val bio: String? = null,
    @Json(name = "weight_kg") val weightKg: Float? = null,
    @Json(name = "daily_goal_km") val dailyGoalKm: Float? = null,
    @Json(name = "preferred_locale") val preferredLocale: String? = null
)

data class UpdateLocaleRequest(
    @Json(name = "preferred_locale") val preferredLocale: String
)

data class BackendRegisterRequest(
    val email: String,
    val password: String,
    @Json(name = "display_name") val displayName: String,
    @Json(name = "weight_kg") val weightKg: Float? = null,
    @Json(name = "daily_goal_km") val dailyGoalKm: Float? = null
)

data class BackendLoginRequest(
    val email: String,
    val password: String
)

data class BackendRefreshRequest(
    @Json(name = "refresh_token") val refreshToken: String
)

data class BackendAuthResponseDto(
    val user: ApiUserDto,
    @Json(name = "access_token") val accessToken: String = "",
    @Json(name = "refresh_token") val refreshToken: String = "",
    @Json(name = "token_type") val tokenType: String = "Bearer",
    @Json(name = "expires_in") val expiresIn: String = "15m"
)

data class LocalePreferenceDto(
    @Json(name = "preferred_locale") val preferredLocale: String = "en"
)

data class BackendGuestLoginRequest(
    @Json(name = "display_name") val displayName: String? = null
)

data class PasswordResetRequest(
    val email: String
)

data class PasswordResetConfirmRequest(
    val email: String,
    val code: String,
    @Json(name = "new_password") val newPassword: String
)

data class EmailVerificationConfirmRequest(
    val code: String
)

data class NotificationItemDto(
    val id: String = "",
    val type: String = "SYSTEM",
    val title: String = "",
    val body: String = "",
    val data: Map<String, Any?>? = null,
    @Json(name = "is_read") val isRead: Boolean = false,
    @Json(name = "created_at") val createdAt: String = ""
)

data class NotificationsListDto(
    val items: List<NotificationItemDto> = emptyList(),
    @Json(name = "unread_count") val unreadCount: Int = 0,
    val page: Int = 1,
    val limit: Int = 30,
    val total: Int = 0
)

data class NotificationReadResultDto(
    val id: String = "",
    @Json(name = "is_read") val isRead: Boolean = true
)

data class NotificationMarkAllResultDto(
    @Json(name = "updated_count") val updatedCount: Int = 0
)

data class LeaderboardItemDto(
    val rank: Int = 0,
    @Json(name = "user_id") val userId: String = "",
    @Json(name = "display_name") val displayName: String = "Runner",
    @Json(name = "total_distance_km") val totalDistanceKm: Double = 0.0,
    @Json(name = "total_wins") val totalWins: Int = 0,
    val level: Int = 1
)

data class PaginatedData<T>(
    val items: List<T> = emptyList(),
    val page: Int = 1,
    val limit: Int = 20,
    val total: Int = 0
)

data class CreateRaceRequest(
    val type: String,
    @Json(name = "duration_minutes") val durationMinutes: Int? = null,
    @Json(name = "is_public") val isPublic: Boolean = true,
    @Json(name = "generate_invite_code") val generateInviteCode: Boolean = true
)

data class SyncRaceRequest(
    @Json(name = "client_race_key") val clientRaceKey: String,
    val type: String,
    @Json(name = "duration_minutes") val durationMinutes: Int,
    @Json(name = "elapsed_seconds") val elapsedSeconds: Int,
    @Json(name = "distance_meters") val distanceMeters: Double,
    val steps: Int,
    val calories: Double,
    @Json(name = "completed_at_ms") val completedAtMs: Long,
    @Json(name = "client_suspicion_score") val clientSuspicionScore: Int? = null,
    @Json(name = "did_win") val didWin: Boolean? = null
)

data class JoinRaceByCodeRequest(
    @Json(name = "invite_code") val inviteCode: String
)

data class LiveRaceParticipantDto(
    @Json(name = "user_id") val userId: String = "",
    @Json(name = "display_name") val displayName: String = "Runner",
    @Json(name = "avatar_url") val avatarUrl: String? = null,
    @Json(name = "distance_meters") val distanceMeters: Double = 0.0,
    val steps: Int = 0,
    val calories: Double = 0.0
)

data class ApiRaceDto(
    val id: String = "",
    val type: String = "sprint",
    @Json(name = "duration_minutes") val durationMinutes: Int = 0,
    val status: String = "waiting",
    val creator: ApiUserDto? = null,
    val opponent: ApiUserDto? = null,
    @Json(name = "creator_distance_meters") val creatorDistanceMeters: Double = 0.0,
    @Json(name = "opponent_distance_meters") val opponentDistanceMeters: Double = 0.0,
    @Json(name = "elapsed_seconds") val elapsedSeconds: Int = 0,
    @Json(name = "remaining_seconds") val remainingSeconds: Int? = null,
    val participants: List<LiveRaceParticipantDto> = emptyList(),
    @Json(name = "invite_code") val inviteCode: String? = null,
    @Json(name = "start_time") val startTime: String? = null
)

data class UserSearchDto(
    val id: String = "",
    @Json(name = "display_name") val displayName: String = "Runner",
    @Json(name = "avatar_url") val avatarUrl: String? = null,
    @Json(name = "friend_code") val friendCode: String? = null,
    val level: Int = 1,
    @Json(name = "total_distance_km") val totalDistanceKm: Double = 0.0
)

data class ConversationMemberDto(
    @Json(name = "user_id") val userId: String = "",
    @Json(name = "display_name") val displayName: String = "Runner",
    @Json(name = "avatar_url") val avatarUrl: String? = null,
    val level: Int = 1,
    val role: String = "MEMBER"
)

data class LastMessageDto(
    val id: String = "",
    @Json(name = "sender_id") val senderId: String = "",
    @Json(name = "sender_name") val senderName: String = "",
    val type: String = "TEXT",
    val body: String = "",
    @Json(name = "created_at") val createdAt: String = ""
)

data class ConversationDto(
    val id: String = "",
    val type: String = "DIRECT",
    val title: String = "",
    val description: String? = null,
    @Json(name = "avatar_url") val avatarUrl: String? = null,
    @Json(name = "unread_count") val unreadCount: Int = 0,
    @Json(name = "member_count") val memberCount: Int = 0,
    val members: List<ConversationMemberDto> = emptyList(),
    @Json(name = "last_message") val lastMessage: LastMessageDto? = null,
    @Json(name = "updated_at") val updatedAt: String = ""
)

data class ChatMessageDto(
    val id: String = "",
    @Json(name = "conversation_id") val conversationId: String = "",
    @Json(name = "sender_id") val senderId: String = "",
    @Json(name = "sender_name") val senderName: String = "",
    val type: String = "TEXT",
    val body: String = "",
    val status: String = "SENT",
    @Json(name = "is_mine") val isMine: Boolean = false,
    @Json(name = "client_msg_id") val clientMsgId: String? = null,
    @Json(name = "created_at") val createdAt: String = ""
)

data class MessagesPageDto(
    val items: List<ChatMessageDto> = emptyList(),
    @Json(name = "has_more") val hasMore: Boolean = false
)

data class CreateDirectChatRequest(
    @Json(name = "target_user_id") val targetUserId: String
)

data class CreateGroupRequest(
    val title: String,
    val description: String? = null,
    @Json(name = "member_ids") val memberIds: List<String>
)

data class UpdateGroupRequest(
    val title: String? = null,
    val description: String? = null
)

data class AddGroupMembersRequest(
    @Json(name = "member_ids") val memberIds: List<String>
)

data class SendMessageRequest(
    val body: String,
    val type: String = "TEXT",
    @Json(name = "client_msg_id") val clientMsgId: String? = null
)

data class StartCallRequest(
    @Json(name = "conversation_id") val conversationId: String,
    val type: String
)

data class CallParticipantDto(
    @Json(name = "user_id") val userId: String = "",
    @Json(name = "display_name") val displayName: String = "Runner",
    val status: String = "INVITED"
)

data class CallSessionDto(
    val id: String = "",
    @Json(name = "conversation_id") val conversationId: String? = null,
    @Json(name = "initiator_id") val initiatorId: String = "",
    @Json(name = "room_name") val roomName: String = "",
    val type: String = "AUDIO",
    @Json(name = "is_group") val isGroup: Boolean = false,
    val status: String = "RINGING",
    val participants: List<CallParticipantDto> = emptyList()
)

data class CallJoinPayloadDto(
    val call: CallSessionDto,
    @Json(name = "livekit_url") val livekitUrl: String,
    val token: String
)

data class IncomingCallEvent(
    val callId: String,
    val conversationId: String,
    val roomName: String,
    val type: String,
    val isGroup: Boolean,
    val initiatorName: String,
    val title: String
)
