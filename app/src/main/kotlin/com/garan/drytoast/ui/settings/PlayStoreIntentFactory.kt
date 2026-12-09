package com.garan.drytoast.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri

object PlayStoreIntentFactory {

    internal const val PLAY_STORE_PACKAGE = "com.android.vending"

    fun createRateOnPlayIntent(packageName: String): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$packageName")).apply {
            setPackage(PLAY_STORE_PACKAGE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun isPlayStoreAvailable(context: Context): Boolean {
        val intent = createRateOnPlayIntent(context.packageName)
        return intent.resolveActivity(context.packageManager) != null
    }
}
