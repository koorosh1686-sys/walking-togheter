package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.example.calls.ActiveCallPhase
import com.example.calls.CallManager
import com.example.calls.LiveCallUiState
import com.example.data.remote.ApiRaceDto
import com.example.data.remote.ApiRaceBackend
import com.example.data.remote.BackendConfig
import com.example.data.remote.ChatMessageDto
import com.example.data.remote.ConversationDto
import com.example.data.remote.LiveRaceParticipantDto
import com.example.data.remote.NetworkClient
import com.example.data.remote.RealtimeSocketClient
import com.example.data.repository.RaceRepository
import com.example.domain.logic.LevelCalculator
import com.example.domain.model.LeaderboardCategory
import com.example.domain.model.LeaderboardEntry
import com.example.domain.model.LivePublicRace
import com.example.domain.model.RaceConfiguration
import com.example.domain.model.RaceMode
import com.example.domain.model.RaceParticipationType
import com.example.domain.model.RaceResult
import com.example.domain.model.TrainingPlanDay
import com.example.domain.model.UserAggregateStats
import com.example.i18n.AppLanguage
import com.example.i18n.ProvideAppLanguage
import com.example.tracking.TrackingLifecycleState
import com.example.tracking.TrackingSessionManager
import com.example.ui.screens.CallScreen
import com.example.ui.screens.ConversationScreen
import com.example.ui.theme.WalkingTogetherTheme
import com.example.ui.viewmodel.SocialUiState
import com.example.ui.viewmodel.SocialViewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AuditRegressionTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun backendConfig_enforcesHttpsInRelease_andParsesOriginsCleanly() {
        // HTTPS / WSS always allowed
        assertTrue(BackendConfig.isAllowedBackendUrl("https://api.example.com/api/v1/", allowCleartextLocal = false))
        assertTrue(BackendConfig.isAllowedBackendUrl("wss://api.example.com", allowCleartextLocal = false))

        // Cleartext HTTP rejected in release (even loopback)
        assertFalse(BackendConfig.isAllowedBackendUrl("http://api.example.com/api/v1/", allowCleartextLocal = false))
        assertFalse(BackendConfig.isAllowedBackendUrl("http://localhost:3000/api/v1/", allowCleartextLocal = false))
        assertFalse(BackendConfig.isAllowedBackendUrl("ws://10.0.2.2:3000", allowCleartextLocal = false))

        // Debug allows loopback only, never remote cleartext
        assertTrue(BackendConfig.isAllowedBackendUrl("http://10.0.2.2:3000/api/v1", allowCleartextLocal = true))
        assertTrue(BackendConfig.isAllowedBackendUrl("http://localhost:3000/api/v1/", allowCleartextLocal = true))
        assertFalse(BackendConfig.isAllowedBackendUrl("http://api.example.com/api/v1/", allowCleartextLocal = true))

        // Origin extraction handles /api, /api/v1, and wss:// cleanly
        assertEquals(
            "https://api.example.com:8443",
            BackendConfig.extractSocketOrigin("", "https://api.example.com:8443/api/v1", allowCleartextLocal = false)
        )
        assertEquals(
            "https://ws.example.com",
            BackendConfig.extractSocketOrigin("wss://ws.example.com/custom", "https://api.example.com/api/v1", allowCleartextLocal = false)
        )
        assertEquals(
            "http://10.0.2.2:3000",
            BackendConfig.extractSocketOrigin("", "http://10.0.2.2:3000/api", allowCleartextLocal = true)
        )
        assertNull(
            BackendConfig.extractSocketOrigin("", "http://evil.example.com/api/v1", allowCleartextLocal = true)
        )
    }

    @Test
    fun callScreen_insideProvideAppLanguage_doesNotCrashOnPermissionLauncher() {
        val context = RuntimeEnvironment.getApplication()
        val callManager = CallManager(context)
        var ended = false
        composeRule.setContent {
            WalkingTogetherTheme {
                ProvideAppLanguage(AppLanguage.PERSIAN) {
                    CallScreen(
                        callState = LiveCallUiState(
                            callId = "call_1",
                            title = "Team Walk",
                            phase = ActiveCallPhase.CONNECTING,
                            isVideoCall = true,
                            isGroup = false
                        ),
                        callManager = callManager,
                        onToggleMic = {},
                        onToggleCamera = {},
                        onSwitchCamera = {},
                        onToggleSpeaker = {},
                        onEndCall = { ended = true }
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("call_end_button").assertIsDisplayed().performClick()
        assertTrue(ended)
    }

    @Test
    fun conversationScreen_preservesDraftWhenSendFails_andClearsOnSuccess() {
        var simulateSuccess = false
        val conv = ConversationDto(
            id = "c1",
            type = "DIRECT",
            title = "Alex",
            memberCount = 2
        )
        composeRule.setContent {
            WalkingTogetherTheme {
                ConversationScreen(
                    uiState = SocialUiState(
                        isBackendConfigured = true,
                        isSignedIn = true,
                        activeConversationId = "c1",
                        activeConversation = conv,
                        messages = emptyList()
                    ),
                    currentUserBackendId = "u1",
                    onBack = {},
                    onSendMessage = { _, onSuccess ->
                        if (simulateSuccess) onSuccess()
                    },
                    onTypingChanged = {},
                    onLoadOlder = {},
                    onStartAudioCall = {},
                    onStartVideoCall = {},
                    onSearchUsers = {},
                    onClearSearch = {},
                    onUpdateGroup = { _, _, _ -> },
                    onAddMembers = { _, _ -> },
                    onRemoveMember = { _, _, _ -> }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("conversation_message_input").performTextInput("Hello team")
        composeRule.onNodeWithTag("conversation_send_button").performClick()
        composeRule.waitForIdle()

        // Failed send must keep draft in input field
        val draftNodeAfterFailure = composeRule.onNodeWithTag("conversation_message_input").fetchSemanticsNode()
        assertTrue(
            "Expected message draft to be preserved after failed send",
            draftNodeAfterFailure.config.toString().contains("Hello team")
        )

        // Succeeding send clears draft
        simulateSuccess = true
        composeRule.onNodeWithTag("conversation_send_button").performClick()
        composeRule.waitForIdle()
        val draftNodeAfterSuccess = composeRule.onNodeWithTag("conversation_message_input").fetchSemanticsNode()
        assertFalse(
            "Expected message draft to be cleared after successful send",
            draftNodeAfterSuccess.config.toString().contains("Hello team")
        )
    }

    @Test
    fun trackingSessionManager_friendlyAndSolo_neverDeclareWinner() = runBlocking {
        val repo = CountingFakeRaceRepo(delayMs = 0L)
        val manager = TrackingSessionManager(repo)

        manager.beginSession(
            config = RaceConfiguration(
                mode = RaceMode.SPRINT,
                participationType = RaceParticipationType.CHALLENGE_FRIEND,
                durationMinutes = 10,
                opponentName = "Sam",
                isFriendlyMode = true
            ),
            weightKg = 70f,
            hasStepSensor = false
        )
        manager.onTimerTick(System.currentTimeMillis())
        val id = manager.finishAndSaveRace()
        assertEquals(1L, id)
        assertNull("Friendly race must not record a winner", repo.saved.single().didWin)
        assertNull("Friendly race must not record opponent distance", repo.saved.single().opponentDistanceMeters)
        assertTrue(repo.saved.single().isFriendly)
    }

    @Test
    fun trackingSessionManager_doubleFinish_savesOnlyOnce() = runBlocking {
        val repo = CountingFakeRaceRepo(delayMs = 150L)
        val manager = TrackingSessionManager(repo)
        manager.beginSession(
            config = RaceConfiguration(
                mode = RaceMode.SOLO,
                participationType = RaceParticipationType.SOLO,
                durationMinutes = 0
            ),
            weightKg = 70f,
            hasStepSensor = false
        )

        val first = async { manager.finishAndSaveRace() }
        val second = async { manager.finishAndSaveRace() }
        first.await()
        second.await()

        assertEquals("Concurrent finish calls must persist exactly once", 1, repo.saveCalls.get())
        assertEquals(TrackingLifecycleState.COMPLETED, manager.state.value.lifecycle)
    }

    @Test
    fun trackingSessionManager_dbFailure_returnsNullWithoutCrash() = runBlocking {
        val repo = CountingFakeRaceRepo(shouldThrow = true)
        val manager = TrackingSessionManager(repo)
        manager.beginSession(
            config = RaceConfiguration(
                mode = RaceMode.SOLO,
                participationType = RaceParticipationType.SOLO,
                durationMinutes = 0
            ),
            weightKg = 70f,
            hasStepSensor = false
        )

        val savedId = manager.finishAndSaveRace()
        assertNull(savedId)
        assertEquals(TrackingLifecycleState.COMPLETED, manager.state.value.lifecycle)
        assertNull(manager.state.value.lastCompletedRaceId)
    }

    @Test
    fun socialViewModel_signedOutRefresh_clearsActiveSessionState() {
        val context = RuntimeEnvironment.getApplication()
        val vm = SocialViewModel(
            networkClient = NetworkClient(),
            socketClient = RealtimeSocketClient(),
            callManager = CallManager(context)
        )
        vm.openConversation("conv_123")
        assertEquals("conv_123", vm.uiState.value.activeConversationId)

        vm.refreshAuthAndConversations()
        assertNull(vm.uiState.value.activeConversationId)
        assertTrue(vm.uiState.value.conversations.isEmpty())
        assertTrue(vm.uiState.value.messages.isEmpty())
        assertNull(vm.uiState.value.incomingCall)
    }

    @Test
    fun apiRaceBackend_mapsParticipantsPayloadAndElapsedMinutes() {
        val dto = ApiRaceDto(
            id = "race_42",
            type = "sprint",
            durationMinutes = 15,
            elapsedSeconds = 240,
            participants = listOf(
                LiveRaceParticipantDto(userId = "u1", displayName = "Ali", distanceMeters = 1250.0),
                LiveRaceParticipantDto(userId = "u2", displayName = "Sara", distanceMeters = 980.0)
            )
        )
        val mapped = ApiRaceBackend.mapLivePublicRace(dto)
        assertEquals("Ali", mapped.participantA)
        assertEquals("Sara", mapped.participantB)
        assertEquals(1.25, mapped.distanceAKm, 0.001)
        assertEquals(0.98, mapped.distanceBKm, 0.001)
        assertEquals("15m Sprint", mapped.modeLabel)
        assertEquals(4, mapped.minutesElapsed)
    }

    @Test
    fun backendConfig_parsesServerErrorJsonSafely() {
        assertEquals(
            "Authentication token is required.",
            BackendConfig.parseErrorJsonMessage("""{"success":false,"data":null,"message":"Authentication token is required."}""")
        )
        assertEquals(
            "email must be an email",
            BackendConfig.parseErrorJsonMessage("""{"success":false,"errors":["email must be an email"]}""")
        )
        assertNull(BackendConfig.parseErrorJsonMessage("<html><body>403 Forbidden</body></html>"))
        assertNull(BackendConfig.parseErrorJsonMessage(""))
    }

    @Test
    fun mainAppViewModel_sanitizeDiagnosticMessage_redactsSecretsAndHtml() {
        val sampleJwt = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.signature"
        val sanitized = com.example.ui.viewmodel.MainAppViewModel.sanitizeDiagnosticMessage(
            "Auth 403 for user@example.com with Bearer $sampleJwt"
        )
        assertFalse(sanitized.contains("user@example.com"))
        assertFalse(sanitized.contains(sampleJwt))
        assertTrue(sanitized.contains("403"))
        assertTrue(sanitized.contains("[redacted]"))
        assertEquals(
            "Unexpected server response. Please try again.",
            com.example.ui.viewmodel.MainAppViewModel.sanitizeDiagnosticMessage("<!DOCTYPE html><html><title>403 Forbidden</title></html>")
        )
    }

    @Test
    fun backendAuthTokenStore_savesRestoresAndClearsSessions() = runBlocking {
        val store = com.example.data.local.InMemoryBackendAuthTokenStore()
        assertFalse(store.hasSession())
        assertFalse(store.hasSessionFlow.value)

        val futureExpSec = (System.currentTimeMillis() / 1000L) + 900L
        val payloadB64 = android.util.Base64.encodeToString(
            """{"sub":"u-1","exp":$futureExpSec}""".toByteArray(),
            android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING
        )
        val fakeJwt = "eyJhbGciOiJIUzI1NiJ9.$payloadB64.sig"

        store.saveTokens(accessToken = fakeJwt, refreshToken = "refresh-tok-123", backendUserId = "u-1")
        assertTrue(store.hasSession())
        assertTrue(store.hasSessionFlow.value)
        val restored = store.getTokens()
        assertEquals("u-1", restored?.backendUserId)
        assertEquals(futureExpSec * 1000L, restored?.accessTokenExpiresAtMs)

        store.clear()
        assertFalse(store.hasSession())
        assertFalse(store.hasSessionFlow.value)
        assertNull(store.getTokens())
    }

    @Test
    fun socialViewModel_reflectsBackendJwtSessionState() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val tokenStore = com.example.data.local.InMemoryBackendAuthTokenStore()
        val client = NetworkClient(backendTokenStore = tokenStore)
        val vm = SocialViewModel(
            networkClient = client,
            socketClient = RealtimeSocketClient(),
            callManager = CallManager(context)
        )
        assertFalse(vm.uiState.value.isSignedIn)

        tokenStore.saveTokens("eyJhbGciOiJIUzI1NiJ9.e30.sig", "refresh-tok", "backend-u1")
        vm.refreshAuthAndConversations()
        assertTrue(vm.uiState.value.isSignedIn)

        tokenStore.clear()
        vm.refreshAuthAndConversations()
        assertFalse(vm.uiState.value.isSignedIn)
        assertTrue(vm.uiState.value.conversations.isEmpty())
    }

    @Test
    fun authTokenInterceptor_skipsPublicAuthPathsAndAttachesBackendJwtToProtectedPaths() {
        val interceptor = com.example.data.remote.BackendAuthTokenInterceptor(
            backendAccessTokenProvider = { "backend-access-jwt-123" }
        )

        fun executePath(path: String): okhttp3.Request {
            var captured: okhttp3.Request? = null
            val client = okhttp3.OkHttpClient.Builder()
                .addInterceptor(interceptor)
                .addInterceptor { chain ->
                    captured = chain.request()
                    okhttp3.Response.Builder()
                        .request(chain.request())
                        .protocol(okhttp3.Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(okhttp3.ResponseBody.create(null, "{}"))
                        .build()
                }
                .build()
            val req = okhttp3.Request.Builder().url("https://api.walkingtogether.ir$path").build()
            client.newCall(req).execute().close()
            return captured!!
        }

        assertNull(executePath("/api/v1/auth/register").header("Authorization"))
        assertNull(executePath("/api/v1/auth/login").header("Authorization"))
        assertNull(executePath("/api/v1/auth/guest").header("Authorization"))
        assertNull(executePath("/api/v1/auth/refresh").header("Authorization"))
        assertNull(executePath("/api/v1/auth/password-reset/request").header("Authorization"))
        assertNull(executePath("/api/v1/auth/password-reset/confirm").header("Authorization"))
        assertEquals(
            "Bearer backend-access-jwt-123",
            executePath("/api/v1/users/me").header("Authorization")
        )
        assertEquals(
            "Bearer backend-access-jwt-123",
            executePath("/api/v1/chat/conversations").header("Authorization")
        )
        assertEquals(
            "Bearer backend-access-jwt-123",
            executePath("/api/v1/notifications").header("Authorization")
        )
    }

    @Test
    fun backendConfig_extractsConflictAndAuthErrorMessages() {
        assertEquals(
            "An account with this email already exists.",
            BackendConfig.parseErrorJsonMessage("""{"success":false,"data":null,"message":"An account with this email already exists."}""")
        )
        assertEquals(
            "Invalid email or password.",
            BackendConfig.parseErrorJsonMessage("""{"success":false,"data":null,"message":"Invalid email or password."}""")
        )
    }

    private class CountingFakeRaceRepo(
        private val delayMs: Long = 0L,
        private val shouldThrow: Boolean = false
    ) : RaceRepository {
        override val isBackendConfigured: Boolean = false
        val saveCalls = AtomicInteger(0)
        val saved = mutableListOf<RaceResult>()
        private val racesFlow = MutableStateFlow<List<RaceResult>>(emptyList())

        override fun observeRaceHistory(): Flow<List<RaceResult>> = racesFlow
        override fun observeUserStats(): Flow<UserAggregateStats> = racesFlow.map {
            UserAggregateStats(0.0, 0, 0.0, 0, 0, LevelCalculator.calculate(0.0))
        }
        override fun observeTrainingPlan(): Flow<List<TrainingPlanDay>> = MutableStateFlow(emptyList())
        override suspend fun saveRaceResult(result: RaceResult, authenticatedUid: String): Long {
            val count = saveCalls.incrementAndGet()
            if (delayMs > 0L) delay(delayMs)
            if (shouldThrow) throw IllegalStateException("Simulated disk error")
            saved.add(result.copy(id = count.toLong()))
            return count.toLong()
        }
        override suspend fun getRaceById(raceId: Long): RaceResult? = saved.firstOrNull { it.id == raceId }
        override suspend fun toggleTrainingDay(dayNumber: Int, completed: Boolean) = Unit
        override suspend fun getLeaderboard(category: LeaderboardCategory, currentUserId: String): Result<List<LeaderboardEntry>> =
            Result.success(emptyList())
        override suspend fun getLivePublicRaces(): Result<List<LivePublicRace>> = Result.success(emptyList())
        override suspend fun createFriendInviteCode(mode: RaceMode, durationMinutes: Int): Result<String> =
            Result.failure(IllegalStateException("offline"))
        override suspend fun joinRaceByInviteCode(code: String): Result<String> =
            Result.failure(IllegalStateException("offline"))
    }
}
