package com.garan.drytoast.dpc

import android.content.RestrictionEntry
import androidx.test.core.app.ApplicationProvider
import com.garan.drytoast.core.model.AppRestrictionType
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
class AndroidAppRestrictionSchemaSourceTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    @Test
    fun getRestrictionsForPackage_mapsSupportedTypes_skipsUnsupportedAndDenylisted_andCachesByVersionCode() =
        runTest(testDispatcher) {
            var providerCalls = 0
            var currentVersion = 100L
            val source = AndroidAppRestrictionSchemaSource(
                context = ApplicationProvider.getApplicationContext(),
                ioDispatcher = testDispatcher,
                dialerPackageProvider = { "com.google.android.dialer" },
                packageVersionCodeProvider = { pkg -> if (pkg == "com.android.chrome") currentVersion else null },
                manifestRestrictionsProvider = {
                    providerCalls++
                    listOf(
                        RestrictionEntry("safe_search", false).apply {
                            title = "Safe Search"
                            description = "Force safe search"
                        },
                        RestrictionEntry("max_tabs", 5).apply {
                            title = "Max Tabs"
                        },
                        RestrictionEntry(RestrictionEntry.TYPE_STRING, "homepage").apply {
                            title = "Homepage"
                        },
                        RestrictionEntry(RestrictionEntry.TYPE_CHOICE, "incognito").apply {
                            title = "Incognito"
                            choiceEntries = arrayOf("Enabled", "Disabled")
                            choiceValues = arrayOf("0", "1")
                        },
                        RestrictionEntry("categories", arrayOf("social")).apply {
                            title = "Categories"
                            choiceEntries = arrayOf("Social", "Video")
                            choiceValues = arrayOf("social", "video")
                        },
                        // Unsupported nested types must be skipped
                        RestrictionEntry.createBundleEntry("nested_bundle", emptyArray()),
                        RestrictionEntry.createBundleArrayEntry("nested_array", emptyArray()),
                        // D4 denylisted key must be filtered out
                        RestrictionEntry(RestrictionEntry.TYPE_STRING, "CloudManagementEnrollmentToken").apply {
                            title = "Enrollment Token"
                        },
                    )
                },
            )

            val first = source.getRestrictionsForPackage("com.android.chrome")
            assertThat(providerCalls).isEqualTo(1)
            assertThat(first.map { it.key }).containsExactly(
                "safe_search",
                "max_tabs",
                "homepage",
                "incognito",
                "categories",
            ).inOrder()
            assertThat(first.map { it.type }).containsExactly(
                AppRestrictionType.BOOLEAN,
                AppRestrictionType.INTEGER,
                AppRestrictionType.STRING,
                AppRestrictionType.CHOICE,
                AppRestrictionType.MULTI_SELECT,
            ).inOrder()
            assertThat(first[3].choiceEntries).containsExactly("Enabled", "Disabled").inOrder()
            assertThat(first[3].choiceValues).containsExactly("0", "1").inOrder()

            // Same versionCode hits cache
            val second = source.getRestrictionsForPackage("com.android.chrome")
            assertThat(providerCalls).isEqualTo(1)
            assertThat(second).isEqualTo(first)

            // Bumped versionCode invalidates cache and reloads
            currentVersion = 101L
            source.getRestrictionsForPackage("com.android.chrome")
            assertThat(providerCalls).isEqualTo(2)

            // Explicit invalidateCache reloads even at same versionCode
            source.invalidateCache("com.android.chrome")
            source.getRestrictionsForPackage("com.android.chrome")
            assertThat(providerCalls).isEqualTo(3)
        }

    @Test
    fun getManagedApps_filtersDenylistedAndZeroRestrictionApps_andSortsByLabel() = runTest(testDispatcher) {
        val source = AndroidAppRestrictionSchemaSource(
            context = ApplicationProvider.getApplicationContext(),
            ioDispatcher = testDispatcher,
            selfPackageName = "com.garan.drytoast",
            dialerPackageProvider = { "com.google.android.dialer" },
            installedPackagesProvider = {
                listOf(
                    "com.garan.drytoast" to "Dry Toast",
                    "com.google.android.dialer" to "Phone",
                    "com.android.settings" to "Settings",
                    "org.mozilla.firefox" to "Firefox",
                    "com.android.chrome" to "Chrome",
                    "com.example.unmanaged" to "Plain App",
                )
            },
            packageVersionCodeProvider = { 1L },
            manifestRestrictionsProvider = { pkg ->
                when (pkg) {
                    "com.android.chrome" -> listOf(
                        RestrictionEntry("safe_search", false),
                        RestrictionEntry(RestrictionEntry.TYPE_STRING, "URLBlocklist"),
                    )
                    "org.mozilla.firefox" -> listOf(
                        RestrictionEntry("disable_telemetry", true),
                    )
                    "com.android.settings", "com.google.android.dialer", "com.garan.drytoast" -> listOf(
                        RestrictionEntry("should_never_appear", true),
                    )
                    else -> emptyList()
                }
            },
        )

        val managed = source.getManagedApps()
        assertThat(managed.map { it.packageName }).containsExactly(
            "com.android.chrome",
            "org.mozilla.firefox",
        ).inOrder()
        assertThat(managed[0].restrictionCount).isEqualTo(2)
        assertThat(managed[1].restrictionCount).isEqualTo(1)
    }
}
