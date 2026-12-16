package com.garan.drytoast.dpc

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.garan.drytoast.core.model.AppRestrictionType
import com.garan.drytoast.core.model.ResolvedRestrictionValue
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Real Device Owner instrumented test verifying end-to-end Managed App Restrictions delivery
 * against the bundled `fixtures/dummy-app` APK (`com.garan.drytoast.fixtures.dummy`):
 * 1. `RestrictionsManager.getManifestRestrictions` reads `res/xml/app_restrictions.xml`.
 * 2. `DevicePolicyManager.setApplicationRestrictions` delivers `Bool`, `IntVal`, `Str`, and
 *    `StrArray` values into `dummy-app`'s own `RestrictionsManager.getApplicationRestrictions()`.
 * 3. Clearing restrictions empties `dummy-app`'s active restrictions bundle.
 */
@RunWith(AndroidJUnit4::class)
class DpcAppRestrictionsInstrumentedTest {

    private lateinit var support: HardenedModeEmulatorTestSupport
    private val probeAction = "com.garan.drytoast.fixtures.dummy.PROBE_RESTRICTIONS"

    @Before
    fun setUp() {
        support = HardenedModeEmulatorTestSupport()
        support.setUpDeviceOwnerAndDummyApp()
    }

    @After
    fun tearDown() {
        support.tearDownDeviceOwnerAndDummyApp()
    }

    @Test
    fun deviceOwner_readsManifestSchema_deliversAllTypes_andClearsRestrictionsOnDummyApp() = runBlocking {
        val context = support.targetContext
        val container = support.container
        val dummyPkg = support.dummyPackage

        // 1. Verify real RestrictionsManager.getManifestRestrictions parsing
        val schema = container.appRestrictionSchemaSource.getRestrictionsForPackage(dummyPkg)
        assertThat(schema.map { it.key }).containsAtLeast(
            "safe_search",
            "max_tabs",
            "homepage_url",
            "incognito_mode",
            "blocked_categories",
            "URLBlocklist",
            "URLAllowlist",
        )
        assertThat(schema.first { it.key == "safe_search" }.type).isEqualTo(AppRestrictionType.BOOLEAN)
        assertThat(schema.first { it.key == "max_tabs" }.type).isEqualTo(AppRestrictionType.INTEGER)
        assertThat(schema.first { it.key == "incognito_mode" }.type).isEqualTo(AppRestrictionType.CHOICE)
        assertThat(schema.first { it.key == "blocked_categories" }.type).isEqualTo(AppRestrictionType.MULTI_SELECT)

        // 2. Push real restrictions via AndroidAppAccessController
        val desired = mapOf(
            dummyPkg to mapOf(
                "safe_search" to ResolvedRestrictionValue.Bool(true),
                "max_tabs" to ResolvedRestrictionValue.IntVal(3),
                "homepage_url" to ResolvedRestrictionValue.Str("https://drytoast.app"),
                "blocked_categories" to ResolvedRestrictionValue.StrArray(listOf("social", "video")),
                "URLBlocklist" to ResolvedRestrictionValue.Str("""["reddit.com"]"""),
            ),
        )
        val managed = container.appAccessController.reconcileAppRestrictions(
            effectiveRestrictions = desired,
            defaultDialerPackage = container.dialerPackageResolver(),
        )
        assertThat(managed).containsExactly(dummyPkg)
        assertThat(container.settingsRepository.getSettings().dpcRestrictedPackages).containsExactly(dummyPkg)

        // 3. Probe dummy-app's own RestrictionsManager.getApplicationRestrictions() via ordered broadcast
        val appliedJson = probeDummyAppRestrictions(context, dummyPkg)
        assertThat(appliedJson.getBoolean("safe_search")).isTrue()
        assertThat(appliedJson.getInt("max_tabs")).isEqualTo(3)
        assertThat(appliedJson.getString("homepage_url")).isEqualTo("https://drytoast.app")
        assertThat(appliedJson.getString("URLBlocklist")).isEqualTo("""["reddit.com"]""")
        val categories = appliedJson.getJSONArray("blocked_categories")
        assertThat((0 until categories.length()).map { categories.getString(it) })
            .containsExactly("social", "video")
            .inOrder()

        // 4. Clear restrictions and verify dummy-app receives an empty Bundle
        val afterClear = container.appAccessController.reconcileAppRestrictions(
            effectiveRestrictions = emptyMap(),
            defaultDialerPackage = container.dialerPackageResolver(),
        )
        assertThat(afterClear).isEmpty()
        assertThat(container.settingsRepository.getSettings().dpcRestrictedPackages).isEmpty()
        val clearedJson = probeDummyAppRestrictions(context, dummyPkg)
        assertThat(clearedJson.length()).isEqualTo(0)
    }

    private fun probeDummyAppRestrictions(context: Context, dummyPkg: String): JSONObject {
        val latch = CountDownLatch(1)
        val payload = AtomicReference<String?>(null)
        val intent = Intent(probeAction).apply {
            component = ComponentName(dummyPkg, "$dummyPkg.RestrictionsProbeReceiver")
            addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
        }
        context.sendOrderedBroadcast(
            intent,
            null,
            object : BroadcastReceiver() {
                override fun onReceive(ctx: Context, intent: Intent) {
                    payload.set(resultData)
                    latch.countDown()
                }
            },
            null,
            0,
            null,
            null,
        )
        assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue()
        val raw = payload.get()
        assertThat(raw).isNotNull()
        return JSONObject(raw!!)
    }
}
