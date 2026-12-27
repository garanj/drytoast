package com.garan.drytoast.dpc

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.ui.settings.FakeSettingsRepository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AndroidAppAccessControllerSystemSafetyTest {

    private lateinit var context: Context
    private lateinit var fakeRepository: FakeSettingsRepository
    private lateinit var recordingBridge: SafetyRecordingDpcPolicyBridge
    private lateinit var controller: AndroidAppAccessController
    private var currentNowMillis: Long = 1_000_000L

    private val dialerKey = ComponentKey("com.google.android.dialer", "DialtactsActivity")
    private val instagramKey = ComponentKey("com.instagram.android", "MainActivity")
    private val youtubeKey = ComponentKey("com.google.android.youtube", "HomeActivity")
    private val gboardKey = ComponentKey("com.google.android.inputmethod.latin", "SetupActivity")
    private val swiftkeyKey = ComponentKey("com.touchtype.swiftkey", "LauncherActivity")
    private val heliboardKey = ComponentKey("org.dslul.openboard.inputmethod.latin", "SettingsActivity")
    private val talkbackKey = ComponentKey("com.google.android.marvin.talkback", "TalkBackPreferencesActivity")
    private val playStoreKey = ComponentKey("com.android.vending", "AssetBrowserActivity")

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        fakeRepository = FakeSettingsRepository()
        recordingBridge = SafetyRecordingDpcPolicyBridge(isDeviceOwner = true)
        currentNowMillis = 1_000_000L
        controller = AndroidAppAccessController(
            context = context,
            settingsRepository = fakeRepository,
            bridge = recordingBridge,
            nowEpochMillisProvider = { currentNowMillis },
        )
    }

    @Test
    fun reconcileAndDirectSuspend_neverSuspendsProtectedImesOrAccessibilityServices() = runTest {
        recordingBridge.protectedSystemPackages = setOf(
            gboardKey.packageName,
            swiftkeyKey.packageName,
            talkbackKey.packageName,
        )

        val suspended = controller.reconcileBlockedPackages(
            blockedComponents = setOf(instagramKey, gboardKey, talkbackKey),
            defaultDialerPackage = dialerKey.packageName,
            guardedComponents = setOf(youtubeKey, swiftkeyKey),
        )

        assertThat(suspended).containsExactly("com.instagram.android", "com.google.android.youtube")
        assertThat(recordingBridge.suspendCalls).containsExactly(
            SuspendCall(
                packages = listOf("com.google.android.youtube", "com.instagram.android"),
                suspended = true,
            ),
        )
        assertThat(fakeRepository.getSettings().dpcSuspendedPackages)
            .containsExactly("com.instagram.android", "com.google.android.youtube")

        // Guarded session lease is not needed or granted on non-suspendable IME package
        recordingBridge.suspendCalls.clear()
        val granted = controller.grantGuardedSession(
            component = swiftkeyKey,
            graceDurationMillis = 5 * 60_000L,
            defaultDialerPackage = dialerKey.packageName,
        )
        assertThat(granted).isFalse()
        assertThat(recordingBridge.suspendCalls).isEmpty()

        // Direct setPackagesSuspended(true) also respects dynamic protected IMEs, while unsuspend(false) is allowed
        controller.setPackagesSuspended(setOf(swiftkeyKey, instagramKey), suspended = true)
        assertThat(recordingBridge.suspendCalls).containsExactly(
            SuspendCall(packages = listOf("com.instagram.android"), suspended = true),
        )
        recordingBridge.suspendCalls.clear()
        controller.setPackagesSuspended(setOf(swiftkeyKey), suspended = false)
        assertThat(recordingBridge.suspendCalls).containsExactly(
            SuspendCall(packages = listOf("com.touchtype.swiftkey"), suspended = false),
        )
    }

    @Test
    fun enablingPreviouslySuspendedKeyboard_invalidatesFastPathAndImmediatelyUnsuspendsIt() = runTest {
        // 1. Gboard is enabled, HeliBoard is disabled -> under BLOCK_ALL, HeliBoard & Instagram are suspended
        recordingBridge.protectedSystemPackages = setOf(gboardKey.packageName)
        val allLauncherApps = setOf(gboardKey, heliboardKey, instagramKey)

        val initial = controller.reconcileBlockedPackages(
            blockedComponents = allLauncherApps,
            defaultDialerPackage = dialerKey.packageName,
        )
        assertThat(initial).containsExactly(
            "com.instagram.android",
            "org.dslul.openboard.inputmethod.latin",
        )
        assertThat(recordingBridge.currentlySuspendedInOs).contains("org.dslul.openboard.inputmethod.latin")
        recordingBridge.suspendCalls.clear()

        // 2. User enables HeliBoard in Android Settings while blockedComponents & dialer remain unchanged
        recordingBridge.protectedSystemPackages = setOf(
            gboardKey.packageName,
            heliboardKey.packageName,
        )
        val afterImeEnabled = controller.reconcileBlockedPackages(
            blockedComponents = allLauncherApps,
            defaultDialerPackage = dialerKey.packageName,
        )

        assertThat(afterImeEnabled).containsExactly("com.instagram.android")
        assertThat(recordingBridge.suspendCalls).containsExactly(
            SuspendCall(packages = listOf("org.dslul.openboard.inputmethod.latin"), suspended = false),
        )
        assertThat(recordingBridge.currentlySuspendedInOs)
            .doesNotContain("org.dslul.openboard.inputmethod.latin")
        assertThat(fakeRepository.getSettings().dpcSuspendedPackages)
            .containsExactly("com.instagram.android")

        // 3. Steady-state next reconcile hits O(1) fast-path with zero DPC IPC
        recordingBridge.suspendCalls.clear()
        recordingBridge.resetQueryCounters()
        controller.reconcileBlockedPackages(
            blockedComponents = allLauncherApps,
            defaultDialerPackage = dialerKey.packageName,
        )
        assertThat(recordingBridge.suspendCalls).isEmpty()
        assertThat(recordingBridge.isPackageInstalledQueries).isEqualTo(0)

        // 4. User later disables HeliBoard while BLOCK_ALL is still active -> HeliBoard is suspended again
        recordingBridge.protectedSystemPackages = setOf(gboardKey.packageName)
        val afterImeDisabled = controller.reconcileBlockedPackages(
            blockedComponents = allLauncherApps,
            defaultDialerPackage = dialerKey.packageName,
        )
        assertThat(afterImeDisabled).containsExactly(
            "com.instagram.android",
            "org.dslul.openboard.inputmethod.latin",
        )
    }

    @Test
    fun permanentOsRefusedPackage_retriesOnceThenRestoresFastPathUntilEnvironmentChanges() = runTest {
        // Simulate OS permanently refusing to suspend Play Store (PACKAGE_VERIFIER role)
        recordingBridge.packagesRefusedToSuspend = setOf(playStoreKey.packageName)

        // Pass 1: Attempts both Play Store and Instagram; Instagram succeeds, Play Store fails (strike 1)
        val pass1 = controller.reconcileBlockedPackages(
            blockedComponents = setOf(instagramKey, playStoreKey),
            defaultDialerPackage = dialerKey.packageName,
        )
        assertThat(pass1).containsExactly("com.instagram.android")
        assertThat(recordingBridge.suspendCalls).containsExactly(
            SuspendCall(
                packages = listOf("com.android.vending", "com.instagram.android"),
                suspended = true,
            ),
        )

        // Pass 2: Retries Play Store once for transient safety; fails again (strike 2 -> cached as OS-refused)
        recordingBridge.suspendCalls.clear()
        val pass2 = controller.reconcileBlockedPackages(
            blockedComponents = setOf(instagramKey, playStoreKey),
            defaultDialerPackage = dialerKey.packageName,
        )
        assertThat(pass2).containsExactly("com.instagram.android")
        assertThat(recordingBridge.suspendCalls).containsExactly(
            SuspendCall(packages = listOf("com.android.vending"), suspended = true),
        )

        // Pass 3 & Pass 4: O(1) fast-path is restored — ZERO DPC suspend calls and ZERO PackageManager queries!
        recordingBridge.suspendCalls.clear()
        recordingBridge.resetQueryCounters()
        controller.reconcileBlockedPackages(
            blockedComponents = setOf(instagramKey, playStoreKey),
            defaultDialerPackage = dialerKey.packageName,
        )
        controller.reconcileBlockedPackages(
            blockedComponents = setOf(instagramKey, playStoreKey),
            defaultDialerPackage = dialerKey.packageName,
        )
        assertThat(recordingBridge.suspendCalls).isEmpty()
        assertThat(recordingBridge.isPackageInstalledQueries).isEqualTo(0)
        assertThat(recordingBridge.isPackageSuspendedQueries).isEqualTo(0)

        // Pass 5: Blocking YouTube while Play Store remains in set does NOT re-attempt Play Store
        val pass5 = controller.reconcileBlockedPackages(
            blockedComponents = setOf(instagramKey, playStoreKey, youtubeKey),
            defaultDialerPackage = dialerKey.packageName,
        )
        assertThat(pass5).containsExactly("com.instagram.android", "com.google.android.youtube")
        assertThat(recordingBridge.suspendCalls).containsExactly(
            SuspendCall(packages = listOf("com.google.android.youtube"), suspended = true),
        )

        // Pass 6: Package/role invalidation clears OS-refused cache so newly-suspendable package is retried
        recordingBridge.suspendCalls.clear()
        recordingBridge.packagesRefusedToSuspend = emptySet()
        controller.invalidatePackageCache()
        val pass6 = controller.reconcileBlockedPackages(
            blockedComponents = setOf(instagramKey, playStoreKey, youtubeKey),
            defaultDialerPackage = dialerKey.packageName,
        )
        assertThat(pass6).containsExactly(
            "com.instagram.android",
            "com.android.vending",
            "com.google.android.youtube",
        )
        assertThat(recordingBridge.suspendCalls).containsExactly(
            SuspendCall(packages = listOf("com.android.vending"), suspended = true),
        )
    }

    @Test
    fun osRefusedPackage_whenProfileDeactivatesAndLaterReactivates_reEvaluatesFreshly() = runTest {
        recordingBridge.packagesRefusedToSuspend = setOf(playStoreKey.packageName)

        // Strike 1 + Strike 2 -> Play Store cached as OS-refused for this active profile session
        controller.reconcileBlockedPackages(
            blockedComponents = setOf(instagramKey, playStoreKey),
            defaultDialerPackage = dialerKey.packageName,
        )
        controller.reconcileBlockedPackages(
            blockedComponents = setOf(instagramKey, playStoreKey),
            defaultDialerPackage = dialerKey.packageName,
        )

        // Profile ends -> blockedComponents becomes empty, pruning Play Store from osRefusedSuspendPackages
        controller.reconcileBlockedPackages(
            blockedComponents = emptySet(),
            defaultDialerPackage = dialerKey.packageName,
        )
        recordingBridge.suspendCalls.clear()

        // Profile activates again later and Play Store is now suspendable -> suspends immediately!
        recordingBridge.packagesRefusedToSuspend = emptySet()
        val reactivated = controller.reconcileBlockedPackages(
            blockedComponents = setOf(instagramKey, playStoreKey),
            defaultDialerPackage = dialerKey.packageName,
        )
        assertThat(reactivated).containsExactly("com.instagram.android", "com.android.vending")
        assertThat(recordingBridge.suspendCalls).containsExactly(
            SuspendCall(
                packages = listOf("com.android.vending", "com.instagram.android"),
                suspended = true,
            ),
        )
    }

    @Test
    fun failedToUnsuspend_neverCapsRetries_alwaysRetriesUntilAllowedAppIsUnsuspended() = runTest {
        // 1. Suspend Instagram
        controller.reconcileBlockedPackages(
            blockedComponents = setOf(instagramKey),
            defaultDialerPackage = dialerKey.packageName,
        )
        recordingBridge.suspendCalls.clear()

        // 2. Profile ends (blockedComponents empty), but OS transiently fails to unsuspend 4 times in a row
        recordingBridge.packagesRefusedToUnsuspend = setOf("com.instagram.android")
        repeat(4) {
            val remaining = controller.reconcileBlockedPackages(
                blockedComponents = emptySet(),
                defaultDialerPackage = dialerKey.packageName,
            )
            assertThat(remaining).containsExactly("com.instagram.android")
        }
        assertThat(recordingBridge.suspendCalls).hasSize(4)
        recordingBridge.suspendCalls.forEach { call ->
            assertThat(call).isEqualTo(
                SuspendCall(packages = listOf("com.instagram.android"), suspended = false),
            )
        }

        // 3. On 5th pass OS allows unsuspend -> immediately unsuspends!
        recordingBridge.suspendCalls.clear()
        recordingBridge.packagesRefusedToUnsuspend = emptySet()
        val finalRemaining = controller.reconcileBlockedPackages(
            blockedComponents = emptySet(),
            defaultDialerPackage = dialerKey.packageName,
        )
        assertThat(finalRemaining).isEmpty()
        assertThat(recordingBridge.suspendCalls).containsExactly(
            SuspendCall(packages = listOf("com.instagram.android"), suspended = false),
        )
        assertThat(fakeRepository.getSettings().dpcSuspendedPackages).isEmpty()
    }

    @Test
    fun parseComponentPackageNames_extractsValidPackagesFromColonAndSubtypeFormattedSecureSettings() {
        assertThat(AndroidDpcPolicyBridge.parseComponentPackageNames(null)).isEmpty()
        assertThat(AndroidDpcPolicyBridge.parseComponentPackageNames("   ")).isEmpty()

        assertThat(
            AndroidDpcPolicyBridge.parseComponentPackageNames(
                "com.google.android.inputmethod.latin/com.android.inputmethod.latin.LatinIME",
            ),
        ).containsExactly("com.google.android.inputmethod.latin")

        assertThat(
            AndroidDpcPolicyBridge.parseComponentPackageNames(
                "com.touchtype.swiftkey/com.touchtype.KeyboardService;192837465;-921088104:" +
                    "org.futo.inputmethod.latin/.LatinIME",
            ),
        ).containsExactly("com.touchtype.swiftkey", "org.futo.inputmethod.latin")

        assertThat(
            AndroidDpcPolicyBridge.parseComponentPackageNames(
                ":malformed_no_slash:com.google.android.marvin.talkback/.TalkBackService:/MissingPkg:",
            ),
        ).containsExactly("com.google.android.marvin.talkback")
    }

    @Test
    fun realAndroidDpcPolicyBridge_resolvesImesAccessibilityActiveAdminsAndSystemSettingsOnly() {
        val resolver = context.contentResolver
        val oldDefaultIme = Settings.Secure.getString(resolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        val oldEnabledImes = Settings.Secure.getString(resolver, Settings.Secure.ENABLED_INPUT_METHODS)
        val oldEnabledA11y = Settings.Secure.getString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)

        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val shadowDpm = Shadows.shadowOf(dpm)
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
        val shadowImm = Shadows.shadowOf(imm)
        val otherAdmin = ComponentName("com.enterprise.companion", "com.enterprise.companion.AdminReceiver")
        val shadowPm = Shadows.shadowOf(context.packageManager)

        try {
            Settings.Secure.putString(
                resolver,
                Settings.Secure.DEFAULT_INPUT_METHOD,
                "com.touchtype.swiftkey/com.touchtype.KeyboardService",
            )
            val openBoardInfo = android.view.inputmethod.InputMethodInfo(
                "org.dslul.openboard.inputmethod.latin",
                ".LatinIME",
                "OpenBoard",
                null,
            )
            shadowImm.setEnabledInputMethodInfoList(listOf(openBoardInfo))
            Settings.Secure.putString(
                resolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                "com.google.android.marvin.talkback/.TalkBackService",
            )
            shadowDpm.setActiveAdmin(otherAdmin)

            // Register a legitimate /system OEM Settings handler AND a non-system spoofed ACTION_SETTINGS app
            val oemComponent = ComponentName("com.oem.systemsettings", "com.oem.systemsettings.MainSettings")
            val oemActivityInfo = shadowPm.addActivityIfNotPresent(oemComponent)
            oemActivityInfo.applicationInfo.flags =
                oemActivityInfo.applicationInfo.flags or ApplicationInfo.FLAG_SYSTEM
            shadowPm.addIntentFilterForActivity(
                oemComponent,
                IntentFilter(Settings.ACTION_SETTINGS).apply { addCategory(Intent.CATEGORY_DEFAULT) },
            )

            val spoofComponent = ComponentName("com.spoof.usersettings", "com.spoof.usersettings.FakeSettings")
            val spoofActivityInfo = shadowPm.addActivityIfNotPresent(spoofComponent)
            spoofActivityInfo.applicationInfo.flags =
                spoofActivityInfo.applicationInfo.flags and
                (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP).inv()
            shadowPm.addIntentFilterForActivity(
                spoofComponent,
                IntentFilter(Settings.ACTION_SETTINGS).apply { addCategory(Intent.CATEGORY_DEFAULT) },
            )

            val realBridge = AndroidDpcPolicyBridge(context)
            val protectedPackages = realBridge.resolveProtectedSystemPackages()

            assertThat(protectedPackages).containsAtLeast(
                "com.touchtype.swiftkey",
                "org.dslul.openboard.inputmethod.latin",
                "com.google.android.marvin.talkback",
                "com.enterprise.companion",
                "com.oem.systemsettings",
            )
            assertThat(protectedPackages).doesNotContain("com.spoof.usersettings")
        } finally {
            Settings.Secure.putString(resolver, Settings.Secure.DEFAULT_INPUT_METHOD, oldDefaultIme)
            Settings.Secure.putString(resolver, Settings.Secure.ENABLED_INPUT_METHODS, oldEnabledImes)
            Settings.Secure.putString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, oldEnabledA11y)
        }
    }

    @Test
    fun coldStartWithEmptyDpcSuspendedPackages_unsuspendsOrphanedOsSuspendedAppsAfterDataStoreReset() = runTest {
        // Simulate OS holding two suspended apps from before DataStore self-healed to emptyPreferences()
        recordingBridge.currentlySuspendedInOs.addAll(
            listOf("com.instagram.android", "com.slack.orphaned"),
        )
        assertThat(fakeRepository.getSettings().dpcSuspendedPackages).isEmpty()

        val activeSuspended = controller.reconcileBlockedPackages(
            blockedComponents = setOf(instagramKey),
            defaultDialerPackage = dialerKey.packageName,
        )

        // Instagram remains suspended, while orphaned Slack is automatically unsuspended on cold start!
        assertThat(activeSuspended).containsExactly("com.instagram.android")
        assertThat(recordingBridge.currentlySuspendedInOs).containsExactly("com.instagram.android")
        assertThat(recordingBridge.suspendCalls).containsExactly(
            SuspendCall(packages = listOf("com.slack.orphaned"), suspended = false),
        )
        assertThat(fakeRepository.getSettings().dpcSuspendedPackages).containsExactly("com.instagram.android")
    }

    @Test
    fun realAndroidDpcPolicyBridge_resolveOsSuspendedPackages_returnsCurrentlySuspendedInstalledApps() {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val shadowDpm = Shadows.shadowOf(dpm)
        val shadowPm = Shadows.shadowOf(context.packageManager)
        val admin = DryToastDeviceAdminReceiver.getComponentName(context)

        shadowDpm.setActiveAdmin(admin)
        shadowDpm.setDeviceOwner(admin)
        listOf("com.orphaned.blocked", "com.allowed.reader").forEach { pkg ->
            shadowPm.installPackage(
                android.content.pm.PackageInfo().apply {
                    packageName = pkg
                    applicationInfo = ApplicationInfo().apply { packageName = pkg }
                },
            )
        }
        dpm.setPackagesSuspended(admin, arrayOf("com.orphaned.blocked"), true)

        val realBridge = AndroidDpcPolicyBridge(context)
        assertThat(realBridge.resolveOsSuspendedPackages(admin)).contains("com.orphaned.blocked")
        assertThat(realBridge.resolveOsSuspendedPackages(admin)).doesNotContain("com.allowed.reader")
        assertThat(realBridge.resolveOsSuspendedPackages(admin)).doesNotContain(context.packageName)
    }

    private data class SuspendCall(val packages: List<String>, val suspended: Boolean)

    private class SafetyRecordingDpcPolicyBridge(var isDeviceOwner: Boolean) : DpcPolicyBridge {
        var protectedSystemPackages: Set<String> = emptySet()
        var packagesRefusedToSuspend: Set<String> = emptySet()
        var packagesRefusedToUnsuspend: Set<String> = emptySet()
        val currentlySuspendedInOs = mutableSetOf<String>()
        val suspendCalls = mutableListOf<SuspendCall>()
        var isPackageInstalledQueries: Int = 0
        var isPackageSuspendedQueries: Int = 0

        fun resetQueryCounters() {
            isPackageInstalledQueries = 0
            isPackageSuspendedQueries = 0
        }

        override fun isDeviceOwnerApp(packageName: String): Boolean = isDeviceOwner

        override fun isPackageInstalled(packageName: String): Boolean {
            isPackageInstalledQueries++
            return true
        }

        override fun isPackageSuspended(admin: ComponentName, packageName: String): Boolean {
            isPackageSuspendedQueries++
            return packageName in currentlySuspendedInOs
        }

        override fun resolveOsSuspendedPackages(admin: ComponentName): Set<String> = currentlySuspendedInOs.toSet()

        override fun resolveProtectedSystemPackages(): Set<String> = protectedSystemPackages

        override fun setPackagesSuspended(
            admin: ComponentName,
            packageNames: Array<String>,
            suspended: Boolean,
        ): Array<String> {
            suspendCalls.add(SuspendCall(packageNames.toList(), suspended))
            val failed = packageNames.filter { pkg ->
                (suspended && pkg in packagesRefusedToSuspend) ||
                    (!suspended && pkg in packagesRefusedToUnsuspend)
            }.toSet()
            for (pkg in packageNames) {
                if (pkg !in failed) {
                    if (suspended) currentlySuspendedInOs.add(pkg) else currentlySuspendedInOs.remove(pkg)
                }
            }
            return failed.toTypedArray()
        }

        override fun setUninstallBlocked(admin: ComponentName, packageName: String, uninstallBlocked: Boolean) = Unit
        override fun setUserControlDisabledPackages(admin: ComponentName, packages: List<String>) = Unit
        override fun addUserRestriction(admin: ComponentName, key: String) = Unit
        override fun clearUserRestriction(admin: ComponentName, key: String) = Unit
        override fun addPersistentPreferredActivity(
            admin: ComponentName,
            filter: IntentFilter,
            activity: ComponentName,
        ) = Unit
        override fun clearPackagePersistentPreferredActivities(admin: ComponentName, packageName: String) = Unit
        override fun setBackupServiceEnabled(admin: ComponentName, enabled: Boolean) = Unit
        override fun setOrganizationName(admin: ComponentName, title: CharSequence?) = Unit
        override fun setShortSupportMessage(admin: ComponentName, message: CharSequence?) = Unit
        override fun setDeviceOwnerLockScreenInfo(admin: ComponentName, info: CharSequence?) = Unit
        override fun clearDeviceOwnerApp(packageName: String) {
            isDeviceOwner = false
        }
    }
}
