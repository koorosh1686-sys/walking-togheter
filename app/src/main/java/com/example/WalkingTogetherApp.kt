package com.example

import android.app.Application
import android.content.Context
import com.example.calls.CallManager
import com.example.data.local.EncryptedBackendAuthTokenStore
import com.example.data.local.UserPreferencesDataStore
import com.example.data.local.WalkingTogetherDatabase
import com.example.data.remote.ApiRaceBackend
import com.example.data.remote.NetworkClient
import com.example.data.remote.RealtimeSocketClient
import com.example.data.remote.RemoteRaceBackend
import com.example.data.repository.BackendUserRepository
import com.example.data.repository.LocalRaceRepository
import com.example.data.repository.RaceRepository
import com.example.data.repository.UserRepository
import com.example.notifications.NotificationHelper
import com.example.tracking.TrackingSessionManager

/**
 * Lightweight dependency container wiring the backend-only NestJS REST + Socket.IO API,
 * encrypted Keystore JWT storage, Room persistence, local notifications, and LiveKit call manager.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val database: WalkingTogetherDatabase = WalkingTogetherDatabase.getInstance(appContext)
    private val userPrefs: UserPreferencesDataStore = UserPreferencesDataStore(appContext)

    private val backendAuthTokenStore = EncryptedBackendAuthTokenStore(appContext)
    val networkClient: NetworkClient = NetworkClient(backendTokenStore = backendAuthTokenStore)
    val realtimeSocketClient: RealtimeSocketClient = RealtimeSocketClient(
        backendAccessTokenProvider = { forceRefresh ->
            networkClient.getValidBackendAccessToken(forceRefresh)
        }
    )
    val callManager: CallManager = CallManager(appContext)

    private val remoteBackend: RemoteRaceBackend = ApiRaceBackend(networkClient)

    val raceRepository: RaceRepository = LocalRaceRepository(
        raceDao = database.raceDao(),
        remoteBackend = remoteBackend,
        backendSessionProvider = { networkClient.hasBackendSession() },
        backendUserIdProvider = { networkClient.backendTokenStore.getTokens()?.backendUserId }
    )

    val userRepository: UserRepository = BackendUserRepository(
        preferencesDataStore = userPrefs,
        networkClient = networkClient
    )

    val trackingSessionManager: TrackingSessionManager = TrackingSessionManager(
        raceRepository = raceRepository
    )
}

class WalkingTogetherApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        NotificationHelper.ensureChannels(this)
        container = AppContainer(this)
    }
}
