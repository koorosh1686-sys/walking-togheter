package com.example

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.notifications.NotificationHelper
import com.example.ui.navigation.DeepLinkPayload
import com.example.ui.navigation.WalkingTogetherRoot
import com.example.ui.theme.WalkingTogetherTheme
import com.example.ui.viewmodel.ActiveTrackingViewModel
import com.example.ui.viewmodel.FriendsViewModel
import com.example.ui.viewmodel.MainAppViewModel
import com.example.ui.viewmodel.PublicProfileViewModel
import com.example.ui.viewmodel.RacePortalViewModel
import com.example.ui.viewmodel.SocialViewModel

class MainActivity : ComponentActivity() {
    private val pendingDeepLink = mutableStateOf<DeepLinkPayload?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NotificationHelper.ensureChannels(this)
        handleIntentDeepLink(intent)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )

        val container = (application as WalkingTogetherApp).container

        setContent {
            WalkingTogetherTheme {
                val mainViewModel: MainAppViewModel = viewModel(
                    factory = MainAppViewModel.Factory(
                        raceRepository = container.raceRepository,
                        userRepository = container.userRepository
                    )
                )
                val trackingViewModel: ActiveTrackingViewModel = viewModel(
                    factory = ActiveTrackingViewModel.Factory(
                        sessionManager = container.trackingSessionManager,
                        networkClient = container.networkClient
                    )
                )
                val socialViewModel: SocialViewModel = viewModel(
                    factory = SocialViewModel.Factory(
                        networkClient = container.networkClient,
                        socketClient = container.realtimeSocketClient,
                        callManager = container.callManager
                    )
                )
                val racePortalViewModel: RacePortalViewModel = viewModel(
                    factory = RacePortalViewModel.Factory(
                        networkClient = container.networkClient,
                        socketClient = container.realtimeSocketClient
                    )
                )
                val friendsViewModel: FriendsViewModel = viewModel(
                    factory = FriendsViewModel.Factory(
                        networkClient = container.networkClient,
                        socketClient = container.realtimeSocketClient
                    )
                )
                val publicProfileViewModel: PublicProfileViewModel = viewModel(
                    factory = PublicProfileViewModel.Factory(
                        networkClient = container.networkClient
                    )
                )

                WalkingTogetherRoot(
                    mainViewModel = mainViewModel,
                    trackingViewModel = trackingViewModel,
                    socialViewModel = socialViewModel,
                    racePortalViewModel = racePortalViewModel,
                    friendsViewModel = friendsViewModel,
                    publicProfileViewModel = publicProfileViewModel,
                    deepLinkPayload = pendingDeepLink.value,
                    onConsumeDeepLink = { pendingDeepLink.value = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntentDeepLink(intent)
    }

    private fun handleIntentDeepLink(intent: Intent?) {
        if (intent == null) return
        val conversationId = intent.getStringExtra("conversationId")
            ?: intent.getStringExtra("conversation_id")
        val callId = intent.getStringExtra("callId")
            ?: intent.getStringExtra("call_id")
        val screen = intent.getStringExtra("screen")
        if (!conversationId.isNullOrBlank() || !callId.isNullOrBlank() || !screen.isNullOrBlank()) {
            pendingDeepLink.value = DeepLinkPayload(
                conversationId = conversationId,
                callId = callId,
                screen = screen
            )
        }
    }
}
