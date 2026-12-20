package com.garan.drytoast.settings

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.ui.settings.FakeSettingsRepository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SettingsLockReceiverUnitTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun manifestRegistration_exportsSettingsLockReceiverWithDumpPermission() {
        val pm = context.packageManager
        val component = ComponentName(context, SettingsLockReceiver::class.java)
        val receiverInfo = pm.getReceiverInfo(component, PackageManager.GET_META_DATA)

        assertThat(receiverInfo.exported).isTrue()
        assertThat(receiverInfo.permission).isEqualTo(Manifest.permission.DUMP)
    }

    @Test
    fun adbBroadcast_lockAndUnlockActions_toggleRepositoryLockAndGuardMutations() = runTest {
        val testDispatcher = UnconfinedTestDispatcher(testScheduler)
        val fakeRepository = FakeSettingsRepository()
        val receiver = SettingsLockReceiver(
            settingsRepositoryOverride = fakeRepository,
            ioDispatcher = testDispatcher,
        )

        // Simulate `adb shell am broadcast -a com.garan.drytoast.action.LOCK_SETTINGS`
        receiver.onReceive(context, Intent(SettingsLockReceiver.ACTION_LOCK_SETTINGS))
        assertThat(fakeRepository.getSettings().isSettingsLocked).isTrue()

        // Attempt to mutate settings while locked -> rejected
        fakeRepository.updateGeneralSettings(GeneralSettings(showUnlocks = false))
        assertThat(fakeRepository.getSettings().general.showUnlocks).isTrue()

        // Simulate `adb shell am broadcast -a com.garan.drytoast.action.UNLOCK_SETTINGS`
        receiver.onReceive(context, Intent(SettingsLockReceiver.ACTION_UNLOCK_SETTINGS))
        assertThat(fakeRepository.getSettings().isSettingsLocked).isFalse()

        // Mutations now succeed again
        fakeRepository.updateGeneralSettings(GeneralSettings(showUnlocks = false))
        assertThat(fakeRepository.getSettings().general.showUnlocks).isFalse()
    }
}
