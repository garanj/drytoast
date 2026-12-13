package com.garan.drytoast.dpc

import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.UserManager
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import com.garan.drytoast.MainActivity
import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.security.ChallengeResponseVerifier
import com.garan.drytoast.core.security.VerificationDomain
import com.garan.drytoast.settings.SettingsLockReceiver
import com.garan.drytoast.ui.pollFresh
import com.garan.drytoast.ui.settings.HardenedModeDeepLink
import com.garan.drytoast.ui.settings.HardenedModeTestTags
import com.garan.drytoast.ui.waitForFresh
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Group 1 real-OS Hardened Mode (Device Owner) integration tests covering:
 * 1. Kernel anti-tamper self-protection (`pm uninstall` block, `UserManager` restrictions,
 *    backup service re-enablement, and persistent preferred `CATEGORY_HOME` routing).
 * 2. Lock-screen organization name & lock-screen info persistence in `DevicePolicyManager`.
 * 3. `SettingsLockReceiver` ADB broadcast commands + `android.permission.DUMP` privilege boundary.
 * 4. End-to-end QR deep-link + focus-locked 3-digit challenge + 6-digit TOTP deactivation UI.
 */
@RunWith(AndroidJUnit4::class)
class DryToastHardenedModeLifecycleInstrumentedTest {

    private lateinit var env: HardenedModeEmulatorTestSupport
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun setUp() {
        env = HardenedModeEmulatorTestSupport()
        env.setUpDeviceOwnerAndDummyApp()
    }

    @After
    fun tearDown() {
        runCatching { scenario?.close() }
        scenario = null
        env.tearDownDeviceOwnerAndDummyApp()
    }

    @Test
    fun selfProtection_blocksRealPmUninstallEnforcesUserRestrictionsReEnablesBackupAndPinsHome() {
        val selfPkg = env.targetContext.packageName
        val applied = runBlocking { env.container.appAccessController.enforceHardenedSelfProtection() }
        assertThat(applied).isTrue()

        // 1. OS-level uninstall block rejects real `pm uninstall com.garan.drytoast`
        assertThat(env.dpm.isUninstallBlocked(env.adminComponent, selfPkg)).isTrue()
        val uninstallAttempt = env.device.executeShellCommand("pm uninstall $selfPkg")
        assertThat(uninstallAttempt).doesNotContain("Success")
        assertThat(env.dpm.isDeviceOwnerApp(selfPkg)).isTrue()

        // 2. Real UserManager enforces all 3 anti-tamper user restrictions
        assertThat(env.userManager.hasUserRestriction(UserManager.DISALLOW_SAFE_BOOT)).isTrue()
        assertThat(env.userManager.hasUserRestriction(UserManager.DISALLOW_ADD_USER)).isTrue()
        assertThat(env.userManager.hasUserRestriction(UserManager.DISALLOW_CONFIG_DATE_TIME)).isTrue()

        // 3. System Backup Service is explicitly re-enabled (Device Owner disables it by default)
        assertThat(env.dpm.isBackupServiceEnabled(env.adminComponent)).isTrue()

        // 4. Persistent preferred CATEGORY_HOME routes hardware Home press directly to Dry Toast
        env.device.pressHome()
        val landedOnDryToast = pollFresh(5_000L) {
            env.device.currentPackageName == selfPkg
        }
        assertThat(landedOnDryToast).isTrue()
    }

    @Test
    fun lockScreenBranding_persistsAndClearsOrganizationNameAndLockScreenInfoInDevicePolicyEngine() {
        runBlocking {
            env.container.settingsRepository.transformGeneralSettings {
                it.copy(
                    hardenedOwnerName = "Garan Instrument",
                    hardenedLockScreenInfo = "If found, email owner@drytoast.app",
                )
            }
            env.container.reconcileDpcFromSettings()
        }

        // Note: `DevicePolicyManager.getOrganizationName(admin)` is restricted by AOSP to secondary
        // managed profiles; for Device Owners on User 0, verify active organizationName via the live
        // `device_policy` system service dump alongside the public `deviceOwnerLockScreenInfo` getter.
        val activePolicyDump = env.device.executeShellCommand("dumpsys device_policy")
        assertThat(activePolicyDump).contains("Garan Instrument")
        assertThat(env.dpm.deviceOwnerLockScreenInfo?.toString())
            .isEqualTo("If found, email owner@drytoast.app")

        // Clearing custom values reverts owner name to default "Dry Toast" and lock-screen info to null
        runBlocking {
            env.container.settingsRepository.transformGeneralSettings {
                it.copy(
                    hardenedOwnerName = "   ",
                    hardenedLockScreenInfo = "   ",
                )
            }
            env.container.reconcileDpcFromSettings()
        }

        val clearedPolicyDump = env.device.executeShellCommand("dumpsys device_policy")
        assertThat(clearedPolicyDump).doesNotContain("Garan Instrument")
        assertThat(clearedPolicyDump).contains(AndroidAppAccessController.HARDENED_ORGANIZATION_NAME)
        assertThat(env.dpm.deviceOwnerLockScreenInfo).isNull()
    }

    @Test
    fun settingsLockReceiver_blocksUnprivilegedAppBroadcastsAndExecutesAdbShellCommands() {
        val selfPkg = env.targetContext.packageName
        val receiverComponent = ComponentName(env.targetContext, SettingsLockReceiver::class.java)
        val receiverFlat = "$selfPkg/${SettingsLockReceiver::class.java.name}"

        // 0. Manifest receiver guard: exported strictly behind signature|privileged `DUMP` permission
        val receiverInfo = env.targetContext.packageManager.getReceiverInfo(receiverComponent, 0)
        assertThat(receiverInfo.exported).isTrue()
        assertThat(receiverInfo.permission).isEqualTo(android.Manifest.permission.DUMP)

        // 1. Security negative proof: real cross-app third-party UID (`dummyPackage`, lacking `DUMP`)
        // attempting explicit broadcasts is silently rejected by Android's BroadcastQueue
        env.device.executeShellCommand(
            "run-as ${env.dummyPackage} cmd activity broadcast --user 0 " +
                "-a ${SettingsLockReceiver.ACTION_LOCK_SETTINGS} -n $receiverFlat",
        )
        env.device.executeShellCommand(
            "run-as ${env.dummyPackage} cmd activity broadcast --user 0 " +
                "-a ${SettingsLockReceiver.ACTION_DISABLE_HARDENED_MODE} -n $receiverFlat",
        )
        env.device.executeShellCommand("am wait-for-broadcast-idle")

        val afterSpoofSettings = runBlocking { env.container.settingsRepository.getSettings() }
        assertThat(afterSpoofSettings.isSettingsLocked).isFalse()
        assertThat(env.dpm.isDeviceOwnerApp(selfPkg)).isTrue()

        // 2. Authorized ADB shell (`UID 2000` holding `DUMP`) locks settings & rejects mutations
        env.device.executeShellCommand(
            "am broadcast -a ${SettingsLockReceiver.ACTION_LOCK_SETTINGS} -n $receiverFlat",
        )
        assertThat(
            pollFresh(5_000L) {
                runBlocking { env.container.settingsRepository.getSettings().isSettingsLocked }
            },
        ).isTrue()

        runBlocking {
            env.container.settingsRepository.updateBaseProfile(
                BaseProfileSettings(appAssignments = mapOf(env.dummyComponent to AppAssignment.Blocked)),
            )
            assertThat(env.container.settingsRepository.getSettings().baseProfile.appAssignments).isEmpty()
        }

        // 3. Authorized ADB shell unlocks settings -> mutation succeeds -> SYNC_HARDENED_MODE suspends dummy app
        env.device.executeShellCommand(
            "am broadcast -a ${SettingsLockReceiver.ACTION_UNLOCK_SETTINGS} -n $receiverFlat",
        )
        assertThat(
            pollFresh(5_000L) {
                runBlocking { !env.container.settingsRepository.getSettings().isSettingsLocked }
            },
        ).isTrue()

        runBlocking {
            env.container.settingsRepository.updateBaseProfile(
                BaseProfileSettings(appAssignments = mapOf(env.dummyComponent to AppAssignment.Blocked)),
            )
        }
        env.device.executeShellCommand(
            "am broadcast -a ${SettingsLockReceiver.ACTION_SYNC_HARDENED_MODE} -n $receiverFlat",
        )
        assertThat(
            pollFresh(5_000L) {
                env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage) &&
                    env.dpm.isUninstallBlocked(env.adminComponent, selfPkg)
            },
        ).isTrue()

        // 4. Authorized ADB shell DISABLE_HARDENED_MODE unsuspends apps, clears restrictions, & drops Device Owner
        env.device.executeShellCommand(
            "am broadcast -a ${SettingsLockReceiver.ACTION_DISABLE_HARDENED_MODE} -n $receiverFlat",
        )
        assertThat(
            pollFresh(5_000L) {
                !env.dpm.isDeviceOwnerApp(selfPkg) &&
                    !isPackageSuspendedInPackageManager(env.dummyPackage) &&
                    !env.userManager.hasUserRestriction(UserManager.DISALLOW_SAFE_BOOT)
            },
        ).isTrue()
    }

    @Test
    fun qrDeepLinkDisableCeremony_rejectsWrongTotpAndDeactivatesRealDeviceOwnerOnValidTotp() {
        val selfPkg = env.targetContext.packageName
        runBlocking {
            env.container.appAccessController.enforceHardenedSelfProtection()
            env.container.settingsRepository.updateBaseProfile(
                BaseProfileSettings(appAssignments = mapOf(env.dummyComponent to AppAssignment.Blocked)),
            )
            env.container.reconcileDpcFromSettings()
            // Lock Settings to prove the QR deactivation deep-link still functions while locked
            env.container.settingsRepository.setSettingsLocked(true)
        }
        assertThat(env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage)).isTrue()

        val deepLinkIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse(HardenedModeDeepLink.FULL_DISABLE_URI),
        ).apply {
            setClass(env.targetContext, MainActivity::class.java)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        scenario = ActivityScenario.launch(deepLinkIntent)
        scenario?.onActivity { activity ->
            activity.setShowWhenLocked(true)
            activity.setTurnScreenOn(true)
        }

        val challengeNode = checkNotNull(
            env.device.waitForFresh(By.res(HardenedModeTestTags.CHALLENGE_CODE_VALUE), 10_000L),
        ) { "Expected 3-digit challenge code on DisableHardenedModeScreen" }
        val initialChallenge = challengeNode.text
        assertThat(initialChallenge).hasLength(3)

        val currentBucket = ChallengeResponseVerifier.timeBucket(System.currentTimeMillis())
        val validCodeForInitial = ChallengeResponseVerifier.computeCodeForBucket(
            domain = VerificationDomain.HARDENED_DISABLE,
            challenge = initialChallenge,
            bucket = currentBucket,
        )
        val wrongCode = ((validCodeForInitial.toInt() + 137) % 1_000_000).toString().padStart(6, '0')

        // 1. Enter wrong 6-digit code via on-screen keypad -> error displayed, Device Owner stays active!
        tapSixDigitsAndSubmit(wrongCode)
        assertThat(
            env.device.waitForFresh(By.res(HardenedModeTestTags.CHALLENGE_ERROR_TEXT), 5_000L),
        ).isNotNull()
        assertThat(env.dpm.isDeviceOwnerApp(selfPkg)).isTrue()
        assertThat(env.dpm.isPackageSuspended(env.adminComponent, env.dummyPackage)).isTrue()

        // 2. Read current challenge, compute genuine 6-digit TOTP response, and confirm deactivation
        val activeChallenge = checkNotNull(
            env.device.waitForFresh(By.res(HardenedModeTestTags.CHALLENGE_CODE_VALUE), 5_000L),
        ).text
        val validCode = ChallengeResponseVerifier.computeCodeForBucket(
            domain = VerificationDomain.HARDENED_DISABLE,
            challenge = activeChallenge,
            bucket = ChallengeResponseVerifier.timeBucket(System.currentTimeMillis()),
        )
        tapSixDigitsAndSubmit(validCode)

        val deactivatedInOs = pollFresh(8_000L) {
            !env.dpm.isDeviceOwnerApp(selfPkg) &&
                !isPackageSuspendedInPackageManager(env.dummyPackage) &&
                !env.userManager.hasUserRestriction(UserManager.DISALLOW_SAFE_BOOT)
        }
        assertThat(deactivatedInOs).isTrue()
    }

    private fun isPackageSuspendedInPackageManager(packageName: String): Boolean {
        val appInfo = env.targetContext.packageManager.getApplicationInfo(packageName, 0)
        return (appInfo.flags and ApplicationInfo.FLAG_SUSPENDED) != 0
    }

    private fun tapSixDigitsAndSubmit(sixDigitCode: String) {
        for (ch in sixDigitCode) {
            val digit = ch.digitToInt()
            val keyButton = checkNotNull(
                env.device.waitForFresh(By.res(HardenedModeTestTags.keypadDigitTag(digit)), 5_000L),
            ) { "Missing keypad button for digit $digit" }
            keyButton.click()
        }
        val confirmBtn = env.device.waitForFresh(
            By.res(HardenedModeTestTags.CONFIRM_DISABLE_BUTTON),
            2_000L,
        )
        if (confirmBtn != null) {
            confirmBtn.click()
        } else {
            // On compact viewports where the confirm button sits below the fold, press Enter (supported by keypad)
            env.device.pressEnter()
        }
    }
}
