package com.garan.drytoast.barcode

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.garan.drytoast.MainActivity
import com.garan.drytoast.R

/**
 * Publishes or removes Dry Toast's dynamic `Scan Tag` app shortcut based on camera hardware
 * availability and provides idempotent `EXTRA_CONSUMED` intent parsing for [MainActivity].
 */
object BarcodeScanShortcutManager {
    const val SHORTCUT_ID_SCAN_TAG = "drytoast_scan_tag"
    const val ACTION_SCAN_TAG = "com.garan.drytoast.action.SCAN_TAG"
    private const val EXTRA_CONSUMED = "com.garan.drytoast.extra.SCAN_TAG_CONSUMED"

    fun syncDynamicShortcut(
        context: Context,
        hasCameraHardware: Boolean,
        shortLabelOverride: String? = null,
        longLabelOverride: String? = null,
    ) {
        val appContext = context.applicationContext ?: context
        val shortLabel = shortLabelOverride ?: context.getString(R.string.action_scan_tag)
        val longLabel = longLabelOverride ?: context.getString(R.string.cd_scan_tag)
        runCatching {
            if (!hasCameraHardware) {
                ShortcutManagerCompat.removeDynamicShortcuts(appContext, listOf(SHORTCUT_ID_SCAN_TAG))
                return
            }
            val shortcutIntent = Intent(appContext, MainActivity::class.java).apply {
                action = ACTION_SCAN_TAG
            }
            val shortcut = ShortcutInfoCompat.Builder(appContext, SHORTCUT_ID_SCAN_TAG)
                .setShortLabel(shortLabel)
                .setLongLabel(longLabel)
                .setIcon(IconCompat.createWithResource(appContext, R.drawable.ic_dry_toast_caret))
                .setIntent(shortcutIntent)
                .build()
            ShortcutManagerCompat.pushDynamicShortcut(appContext, shortcut)
        }
    }

    fun isValidScanIntent(intent: Intent?): Boolean {
        if (intent?.action != ACTION_SCAN_TAG) return false
        return !intent.getBooleanExtra(EXTRA_CONSUMED, false)
    }

    fun markConsumed(intent: Intent?) {
        intent?.putExtra(EXTRA_CONSUMED, true)
    }
}
