package com.garan.drytoast.ui.settings

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlayStoreIntentFactoryTest {

    @Test
    fun createRateOnPlayIntent_targetsPlayStorePackageWithMarketUri() {
        val intent = PlayStoreIntentFactory.createRateOnPlayIntent("com.garan.drytoast")

        assertThat(intent.action).isEqualTo(Intent.ACTION_VIEW)
        assertThat(intent.data).isEqualTo(Uri.parse("market://details?id=com.garan.drytoast"))
        assertThat(intent.`package`).isEqualTo(PlayStoreIntentFactory.PLAY_STORE_PACKAGE)
        assertThat(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK).isNotEqualTo(0)
    }

    @Test
    fun isPlayStoreAvailable_returnsFalseWhenNoHandlerInstalled() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        assertThat(PlayStoreIntentFactory.isPlayStoreAvailable(context)).isFalse()
    }

    @Test
    fun isPlayStoreAvailable_returnsFalseWhenOnlyAlternativeStoreHandlesMarketUri() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val shadowPm = shadowOf(context.packageManager)
        val altComponent = ComponentName("org.fdroid.fdroid", "org.fdroid.fdroid.views.AppDetailsActivity")
        shadowPm.addActivityIfNotPresent(altComponent)
        shadowPm.addIntentFilterForActivity(
            altComponent,
            IntentFilter(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addDataScheme("market")
            },
        )

        assertThat(PlayStoreIntentFactory.isPlayStoreAvailable(context)).isFalse()
    }

    @Test
    fun isPlayStoreAvailable_returnsTrueWhenPlayStoreHandlesMarketUri() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val shadowPm = shadowOf(context.packageManager)
        val playComponent = ComponentName(
            PlayStoreIntentFactory.PLAY_STORE_PACKAGE,
            "com.google.android.finsky.activities.MainActivity",
        )
        shadowPm.addActivityIfNotPresent(playComponent)
        shadowPm.addIntentFilterForActivity(
            playComponent,
            IntentFilter(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addDataScheme("market")
            },
        )

        assertThat(PlayStoreIntentFactory.isPlayStoreAvailable(context)).isTrue()
    }
}
