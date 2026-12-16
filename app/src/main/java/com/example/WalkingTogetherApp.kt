package com.example

import android.app.Application
import android.content.Context
import com.example.data.local.UserPreferencesDataStore
import com.example.data.local.WalkingTogetherDatabase
import com.example.data.remote.LocalCommunityBackendAdapter
import com.example.data.remote.RemoteRaceBackend
import com.example.data.repository.LocalRaceRepository
import com.example.data.repository.LocalUserRepository
import com.example.data.repository.RaceRepository
import com.example.data.repository.UserRepository
import com.example.tracking.TrackingSessionManager

/**
 * Manual dependency injection container keeping architecture lightweight,
 * testable, and ready to swap [RemoteRaceBackend] for Firebase or custom REST later.
 */
class AppContainer(context: Context) {
    private val database: WalkingTogetherDatabase = WalkingTogetherDatabase.getInstance(context)
    private val userPrefs: UserPreferencesDataStore = UserPreferencesDataStore(context)
    private val remoteBackend: RemoteRaceBackend = LocalCommunityBackendAdapter()

    val raceRepository: RaceRepository = LocalRaceRepository(
        raceDao = database.raceDao(),
        remoteBackend = remoteBackend
    )

    val userRepository: UserRepository = LocalUserRepository(
        preferencesDataStore = userPrefs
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
        container = AppContainer(this)
    }
}
