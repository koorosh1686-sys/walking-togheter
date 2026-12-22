package com.example.i18n

import androidx.annotation.StringRes
import com.example.R
import com.example.domain.model.AntiCheatStatus
import com.example.domain.model.LeaderboardCategory
import com.example.domain.model.RaceMode

@StringRes
fun RaceMode.labelRes(): Int = when (this) {
    RaceMode.SPRINT -> R.string.mode_sprint
    RaceMode.ENDURANCE -> R.string.mode_endurance
    RaceMode.SOLO -> R.string.mode_solo
}

@StringRes
fun RaceMode.fullLabelRes(): Int = when (this) {
    RaceMode.SPRINT -> R.string.mode_sprint_full
    RaceMode.ENDURANCE -> R.string.mode_endurance_full
    RaceMode.SOLO -> R.string.mode_solo_full
}

@StringRes
fun AntiCheatStatus.labelRes(): Int = when (this) {
    AntiCheatStatus.VALID -> R.string.anticheat_valid
    AntiCheatStatus.SLIGHTLY_SUSPICIOUS -> R.string.anticheat_slightly_suspicious
    AntiCheatStatus.NEEDS_MANUAL_REVIEW -> R.string.anticheat_manual_review
    AntiCheatStatus.INVALIDATED -> R.string.anticheat_invalidated
}

@StringRes
fun AntiCheatStatus.summaryRes(): Int = when (this) {
    AntiCheatStatus.VALID -> R.string.anticheat_valid_summary
    AntiCheatStatus.SLIGHTLY_SUSPICIOUS -> R.string.anticheat_slightly_summary
    AntiCheatStatus.NEEDS_MANUAL_REVIEW -> R.string.anticheat_review_summary
    AntiCheatStatus.INVALIDATED -> R.string.anticheat_invalid_summary
}

@StringRes
fun LeaderboardCategory.labelRes(): Int = when (this) {
    LeaderboardCategory.TOP_DISTANCE -> R.string.leaderboard_tab_distance
    LeaderboardCategory.MOST_WINS -> R.string.leaderboard_tab_wins
    LeaderboardCategory.HIGHEST_LEVEL -> R.string.leaderboard_tab_level
}

@StringRes
fun trainingDayTitleRes(dayNumber: Int): Int = when (dayNumber) {
    1 -> R.string.plan_day1_title
    2 -> R.string.plan_day2_title
    3 -> R.string.plan_day3_title
    4 -> R.string.plan_day4_title
    5 -> R.string.plan_day5_title
    6 -> R.string.plan_day6_title
    7 -> R.string.plan_day7_title
    else -> R.string.plan_day1_title
}

@StringRes
fun trainingDayFocusRes(dayNumber: Int): Int = when (dayNumber) {
    1 -> R.string.plan_day1_focus
    2 -> R.string.plan_day2_focus
    3 -> R.string.plan_day3_focus
    4 -> R.string.plan_day4_focus
    5 -> R.string.plan_day5_focus
    6 -> R.string.plan_day6_focus
    7 -> R.string.plan_day7_focus
    else -> R.string.plan_day1_focus
}

@StringRes
fun trainingDayTipRes(dayNumber: Int): Int = when (dayNumber) {
    1 -> R.string.plan_day1_tip
    2 -> R.string.plan_day2_tip
    3 -> R.string.plan_day3_tip
    4 -> R.string.plan_day4_tip
    5 -> R.string.plan_day5_tip
    6 -> R.string.plan_day6_tip
    7 -> R.string.plan_day7_tip
    else -> R.string.plan_day1_tip
}
