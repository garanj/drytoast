package com.garan.drytoast

import android.content.Context
import com.garan.drytoast.core.search.ActionCandidate

internal fun buildLauncherActions(context: Context): List<ActionCandidate> = listOf(
    ActionCandidate(
        id = "settings",
        label = context.getString(R.string.action_dry_toast_settings),
        shortcutKeyword = "settings",
    ),
    ActionCandidate(
        id = "wallpaper",
        label = context.getString(R.string.action_set_black_wallpaper_command),
        shortcutKeyword = "wallpaper",
    ),
    ActionCandidate(
        id = "feedback",
        label = context.getString(R.string.action_send_feedback),
        shortcutKeyword = "feedback",
    ),
)
