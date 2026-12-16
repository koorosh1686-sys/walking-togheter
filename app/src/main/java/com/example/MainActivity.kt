package com.example

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.navigation.WalkingTogetherRoot
import com.example.ui.theme.WalkingTogetherTheme
import com.example.ui.viewmodel.ActiveTrackingViewModel
import com.example.ui.viewmodel.MainAppViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
                        sessionManager = container.trackingSessionManager
                    )
                )

                WalkingTogetherRoot(
                    mainViewModel = mainViewModel,
                    trackingViewModel = trackingViewModel
                )
            }
        }
    }
}
