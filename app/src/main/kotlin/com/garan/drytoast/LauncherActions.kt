package com.garan.drytoast

import android.content.Context
import com.garan.drytoast.core.search.ActionCandidate

internal fun buildLauncherActions(context: Context, hasCameraHardware: Boolean = false): List<ActionCandidate> =
    buildList {
        add(
            ActionCandidate(
                id = "settings",
                label = context.getString(R.string.action_dry_toast_settings),
                shortcutKeyword = "settings",
            ),
        )
        if (hasCameraHardware) {
            add(
                ActionCandidate(
                    id = "scan",
                    label = context.getString(R.string.action_scan_tag),
                    shortcutKeyword = "scan",
                ),
            )
        }
        add(
            ActionCandidate(
                id = "console_unlock",
                label = context.getString(R.string.action_verify_with_console_code),
                shortcutKeyword = "unlock",
            ),
        )
        add(
            ActionCandidate(
                id = "wallpaper",
                label = context.getString(R.string.action_set_black_wallpaper_command),
                shortcutKeyword = "wallpaper",
            ),
        )
        add(
            ActionCandidate(
                id = "feedback",
                label = context.getString(R.string.action_send_feedback),
                shortcutKeyword = "feedback",
            ),
        )
    }
