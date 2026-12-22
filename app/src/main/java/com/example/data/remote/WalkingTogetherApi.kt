package com.example.data.remote

import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

interface WalkingTogetherApi {
    // Users
    @GET("users/me")
    suspend fun getMe(): ApiEnvelope<ApiUserDto>

    @PATCH("users/me")
    suspend fun updateMe(@Body request: UpdateProfileRequest): ApiEnvelope<ApiUserDto>

    @GET("users/me/locale")
    suspend fun getMyLocale(): ApiEnvelope<LocalePreferenceDto>

    @PATCH("users/me/locale")
    suspend fun updateMyLocale(@Body request: UpdateLocaleRequest): ApiEnvelope<LocalePreferenceDto>

    @DELETE("users/me")
    suspend fun deleteMe(): ApiEnvelope<Map<String, Any>>

    // Devices / FCM
    @POST("devices/register")
    suspend fun registerDevice(@Body request: RegisterDeviceRequest): ApiEnvelope<Map<String, Any>>

    @DELETE("devices/{token}")
    suspend fun unregisterDevice(@Path("token") token: String): ApiEnvelope<Map<String, Any>>

    // Leaderboards & Races
    @GET("leaderboards/{category}")
    suspend fun getLeaderboard(
        @Path("category") category: String,
        @Query("period") period: String = "all_time",
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 30
    ): ApiEnvelope<PaginatedData<LeaderboardItemDto>>

    @GET("races/live")
    suspend fun getLiveRaces(): ApiEnvelope<List<ApiRaceDto>>

    @POST("races")
    suspend fun createRace(@Body request: CreateRaceRequest): ApiEnvelope<ApiRaceDto>

    @POST("races/sync")
    suspend fun syncRace(@Body request: SyncRaceRequest): ApiEnvelope<ApiRaceDto>

    @POST("races/join-by-code")
    suspend fun joinRaceByCode(@Body request: JoinRaceByCodeRequest): ApiEnvelope<ApiRaceDto>

    // Chat & Groups
    @GET("chat/users/search")
    suspend fun searchUsers(@Query("q") query: String): ApiEnvelope<List<UserSearchDto>>

    @GET("chat/conversations")
    suspend fun listConversations(): ApiEnvelope<List<ConversationDto>>

    @POST("chat/conversations/direct")
    suspend fun createDirectChat(@Body request: CreateDirectChatRequest): ApiEnvelope<ConversationDto>

    @POST("chat/groups")
    suspend fun createGroup(@Body request: CreateGroupRequest): ApiEnvelope<ConversationDto>

    @PATCH("chat/groups/{conversationId}")
    suspend fun updateGroup(
        @Path("conversationId") conversationId: String,
        @Body request: UpdateGroupRequest
    ): ApiEnvelope<ConversationDto>

    @POST("chat/groups/{conversationId}/members")
    suspend fun addGroupMembers(
        @Path("conversationId") conversationId: String,
        @Body request: AddGroupMembersRequest
    ): ApiEnvelope<ConversationDto>

    @DELETE("chat/groups/{conversationId}/members/{targetUserId}")
    suspend fun removeGroupMember(
        @Path("conversationId") conversationId: String,
        @Path("targetUserId") targetUserId: String
    ): ApiEnvelope<Map<String, Any>>

    @GET("chat/conversations/{conversationId}/messages")
    suspend fun getMessages(
        @Path("conversationId") conversationId: String,
        @Query("limit") limit: Int = 40,
        @Query("before") before: String? = null
    ): ApiEnvelope<MessagesPageDto>

    @POST("chat/conversations/{conversationId}/messages")
    suspend fun sendMessage(
        @Path("conversationId") conversationId: String,
        @Body request: SendMessageRequest
    ): ApiEnvelope<ChatMessageDto>

    @POST("chat/conversations/{conversationId}/read")
    suspend fun markConversationRead(
        @Path("conversationId") conversationId: String
    ): ApiEnvelope<Map<String, Any>>

    // LiveKit Calls
    @GET("calls/active")
    suspend fun getActiveCalls(): ApiEnvelope<List<CallSessionDto>>

    @POST("calls")
    suspend fun startCall(@Body request: StartCallRequest): ApiEnvelope<CallJoinPayloadDto>

    @POST("calls/{callId}/accept")
    suspend fun acceptCall(@Path("callId") callId: String): ApiEnvelope<CallJoinPayloadDto>

    @POST("calls/{callId}/reject")
    suspend fun rejectCall(@Path("callId") callId: String): ApiEnvelope<Map<String, Any>>

    @POST("calls/{callId}/end")
    suspend fun endCall(@Path("callId") callId: String): ApiEnvelope<Map<String, Any>>
}
