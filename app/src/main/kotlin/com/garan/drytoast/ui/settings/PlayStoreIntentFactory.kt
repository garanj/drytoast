package com.garan.drytoast.ui.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri

object PlayStoreIntentFactory {

    internal const val PLAY_STORE_PACKAGE = "com.android.vending"
    internal const val PLAY_STORE_WEB_URL_PREFIX = "https://play.google.com/store/apps/details?id="

    fun createRateOnPlayIntent(packageName: String): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$packageName")).apply {
            setPackage(PLAY_STORE_PACKAGE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun createRateOnPlayWebIntent(packageName: String): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse("$PLAY_STORE_WEB_URL_PREFIX$packageName")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun launchRateOnPlay(context: Context, packageName: String = context.packageName): Boolean = try {
        context.startActivity(createRateOnPlayIntent(packageName))
        true
    } catch (_: ActivityNotFoundException) {
        try {
            context.startActivity(createRateOnPlayWebIntent(packageName))
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }

    fun isPlayStoreAvailable(context: Context): Boolean {
        val intent = createRateOnPlayIntent(context.packageName)
        return intent.resolveActivity(context.packageManager) != null
    }
}
