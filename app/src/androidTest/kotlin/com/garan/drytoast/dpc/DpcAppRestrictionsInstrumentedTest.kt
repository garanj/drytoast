package com.garan.drytoast.dpc

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.garan.drytoast.core.model.AppRestrictionType
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.RestrictionValue
import com.garan.drytoast.core.model.SavedUrlList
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
 * 2. Persisting `SavedUrlList` + `BaseProfileSettings.appRestrictions` and reconciling through
 *    `DryToastAppContainer.reconcileDpcFromSettings()` delivers `Bool`, `IntVal`, `Str`,
 *    `StrList`, and `UrlListRefs` into `dummy-app`'s own `RestrictionsManager.getApplicationRestrictions()`.
 * 3. Clearing `BaseProfileSettings.appRestrictions` and reconciling empties `dummy-app`'s
 *    active restrictions bundle and prunes `dpcRestrictedPackages`.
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

        // 2. Persist URL list + Base appRestrictions and reconcile through the full runtime pipeline
        val urlList = SavedUrlList(id = "social", name = "Social", entries = listOf("reddit.com"))
        container.settingsRepository.saveUrlList(urlList)
        container.settingsRepository.updateBaseProfile(
            BaseProfileSettings(
                appRestrictions = mapOf(
                    dummyPkg to mapOf(
                        "safe_search" to RestrictionValue.Bool(true),
                        "max_tabs" to RestrictionValue.IntVal(3),
                        "homepage_url" to RestrictionValue.Str("https://drytoast.app"),
                        "blocked_categories" to RestrictionValue.StrList(listOf("social", "video")),
                        "URLBlocklist" to RestrictionValue.UrlListRefs(
                            listIds = listOf(urlList.id),
                            blockAll = false,
                        ),
                    ),
                ),
            ),
        )
        container.reconcileDpcFromSettings(refreshLocationOnGeo = false)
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

        // 4. Clear restrictions in SettingsRepository and verify dummy-app receives an empty Bundle
        container.settingsRepository.updateBaseProfile(BaseProfileSettings())
        container.reconcileDpcFromSettings(refreshLocationOnGeo = false)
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
