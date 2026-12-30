package com.example.ui.navigation

/**
 * Pure, deterministic navigation policy for multiplayer race lifecycle transitions.
 * Prevents post-race back-stack ping-pong loops between ActiveTracking and RaceLobby
 * and guarantees terminal races always allow clean exit to Portal, Home, Chat, and Friends.
 */
object MultiplayerNavPolicy {
    val ACTIVE_STATUSES = setOf("COUNTDOWN", "IN_PROGRESS")
    val TERMINAL_STATUSES = setOf("COMPLETED", "CANCELLED", "EXPIRED")

    fun isActiveStatus(status: String?): Boolean = status != null && status in ACTIVE_STATUSES

    fun isTerminalStatus(status: String?): Boolean = status != null && status in TERMINAL_STATUSES

    sealed interface TrackingBackAction {
        data class GoToLobby(val roomId: String) : TrackingBackAction
        data class GoToCompletedResults(val roomId: String) : TrackingBackAction
        data object GoHome : TrackingBackAction
    }

    sealed interface LobbyBackAction {
        data object PopBackStack : LobbyBackAction
        data object ExitToPortal : LobbyBackAction
    }

    fun resolveTrackingBackAction(
        activeMultiplayerRoomId: String?,
        lastCompletedMultiplayerRoomId: String?,
        activeRoomStatus: String?
    ): TrackingBackAction {
        if (!activeMultiplayerRoomId.isNullOrBlank()) {
            return if (isTerminalStatus(activeRoomStatus)) {
                TrackingBackAction.GoToCompletedResults(activeMultiplayerRoomId)
            } else {
                TrackingBackAction.GoToLobby(activeMultiplayerRoomId)
            }
        }
        if (!lastCompletedMultiplayerRoomId.isNullOrBlank() && isTerminalStatus(activeRoomStatus)) {
            return TrackingBackAction.GoToCompletedResults(lastCompletedMultiplayerRoomId)
        }
        return TrackingBackAction.GoHome
    }

    fun resolveLobbyBackAction(
        roomStatus: String?,
        previousRoute: String?
    ): LobbyBackAction {
        if (isTerminalStatus(roomStatus) || previousRoute == AppRoutes.ACTIVE_TRACKING) {
            return LobbyBackAction.ExitToPortal
        }
        return LobbyBackAction.PopBackStack
    }

    fun shouldShowBottomNavigation(
        currentRoute: String?,
        activeRoomStatus: String?
    ): Boolean {
        if (currentRoute == null) return false
        if (currentRoute == AppRoutes.ACTIVE_TRACKING) return false
        if (currentRoute == AppRoutes.INTRO) return false
        if (currentRoute == AppRoutes.CALL) return false
        if (currentRoute.startsWith(AppRoutes.CONVERSATION)) return false
        if (currentRoute.startsWith(AppRoutes.SIGN_UP)) return false
        if (currentRoute.startsWith(AppRoutes.PUBLIC_PROFILE)) return false
        if (currentRoute.startsWith(AppRoutes.RACE_LOBBY)) {
            // Expose full bottom nav (Home, Chat, Friends, etc.) once a race is terminal
            return isTerminalStatus(activeRoomStatus)
        }
        return true
    }

    fun shouldAutoEnterTracking(
        roomStatus: String?,
        isParticipant: Boolean,
        currentRoute: String?
    ): Boolean {
        if (!isParticipant || !isActiveStatus(roomStatus)) return false
        if (currentRoute == AppRoutes.ACTIVE_TRACKING) return false
        if (currentRoute?.startsWith(AppRoutes.CONVERSATION) == true) return false
        return true
    }
}
