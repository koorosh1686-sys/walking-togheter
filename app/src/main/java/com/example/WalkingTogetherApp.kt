package com.example

import android.app.Application
import android.content.Context
import com.example.calls.CallManager
import com.example.data.local.UserPreferencesDataStore
import com.example.data.local.WalkingTogetherDatabase
import com.example.data.remote.ApiRaceBackend
import com.example.data.remote.FirestoreProfileRepository
import com.example.data.remote.NetworkClient
import com.example.data.remote.RealtimeSocketClient
import com.example.data.remote.RemoteRaceBackend
import com.example.data.repository.FirebaseUserRepository
import com.example.data.repository.LocalRaceRepository
import com.example.data.repository.RaceRepository
import com.example.data.repository.UserRepository
import com.example.notifications.NotificationHelper
import com.example.tracking.TrackingSessionManager

/**
 * Lightweight dependency container wiring real Firebase Auth, Cloud Firestore,
 * NestJS REST + Socket.IO backend, Room persistence, FCM, and LiveKit call manager.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val database: WalkingTogetherDatabase = WalkingTogetherDatabase.getInstance(appContext)
    private val userPrefs: UserPreferencesDataStore = UserPreferencesDataStore(appContext)

    val networkClient: NetworkClient = NetworkClient()
    val firestoreProfileRepository: FirestoreProfileRepository = FirestoreProfileRepository()
    val realtimeSocketClient: RealtimeSocketClient = RealtimeSocketClient()
    val callManager: CallManager = CallManager(appContext)

    private val remoteBackend: RemoteRaceBackend = ApiRaceBackend(networkClient)

    val raceRepository: RaceRepository = LocalRaceRepository(
        raceDao = database.raceDao(),
        remoteBackend = remoteBackend
    )

    val userRepository: UserRepository = FirebaseUserRepository(
        preferencesDataStore = userPrefs,
        firestoreProfileRepo = firestoreProfileRepository,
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
