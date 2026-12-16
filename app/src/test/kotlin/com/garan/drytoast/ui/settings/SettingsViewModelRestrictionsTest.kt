package com.garan.drytoast.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.garan.drytoast.core.model.AppRestrictionDefinition
import com.garan.drytoast.core.model.AppRestrictionType
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.model.RestrictionOverride
import com.garan.drytoast.core.model.RestrictionValue
import com.garan.drytoast.core.model.SavedUrlList
import com.garan.drytoast.core.port.AppRestrictionSchemaSource
import com.garan.drytoast.core.port.ManagedAppSchemaSummary
import com.garan.drytoast.core.port.PackageChangeEvent
import com.garan.drytoast.core.port.PackageIndexSource
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelRestrictionsTest {

    private val testDispatcher = StandardTestDispatcher()
    private val emptyPackageIndex = object : PackageIndexSource {
        override suspend fun getInstalledApps(): List<InstalledApp> = emptyList()
        override fun observePackageChanges(): Flow<PackageChangeEvent> = MutableSharedFlow()
    }
    private val fakeSchemaSource = object : AppRestrictionSchemaSource {
        override suspend fun getManagedApps(): List<ManagedAppSchemaSummary> = listOf(
            ManagedAppSchemaSummary("com.android.chrome", "Chrome", 12),
            ManagedAppSchemaSummary("org.mozilla.firefox", "Firefox", 5),
        )

        override suspend fun getRestrictionsForPackage(packageName: String): List<AppRestrictionDefinition> =
            if (packageName == "com.android.chrome") {
                listOf(
                    AppRestrictionDefinition(
                        key = "IncognitoModeAvailability",
                        type = AppRestrictionType.CHOICE,
                        title = "Incognito mode availability",
                        choiceEntries = listOf("Enabled", "Disabled"),
                        choiceValues = listOf("0", "1"),
                    ),
                )
            } else {
                emptyList()
            }
    }

    private lateinit var vmStore: ViewModelStore
    private lateinit var fakeRepository: FakeSettingsRepository
    private var importCallbackCount: Int = 0
    private lateinit var viewModel: SettingsViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        vmStore = ViewModelStore()
        fakeRepository = FakeSettingsRepository()
        importCallbackCount = 0
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = SettingsViewModel(
                packageIndexSource = emptyPackageIndex,
                settingsRepository = fakeRepository,
                dialerPackageResolver = { "com.android.dialer" },
                ioDispatcher = testDispatcher,
                onConfigurationImported = { importCallbackCount++ },
                appRestrictionSchemaSource = fakeSchemaSource,
            ) as T
        }
        viewModel = ViewModelProvider(vmStore, factory)[SettingsViewModel::class.java]
    }

    @After
    fun tearDown() {
        vmStore.clear()
        Dispatchers.resetMain()
    }

    @Test
    fun loadManagedApps_populatesAndReleaseLoadedAppsClearsMemory() = runTest(testDispatcher) {
        assertThat(viewModel.uiState.value.managedApps).isEmpty()

        viewModel.loadManagedApps()
        advanceUntilIdle()
        assertThat(viewModel.uiState.value.managedApps).hasSize(2)
        assertThat(viewModel.uiState.value.managedApps[0].packageName).isEqualTo("com.android.chrome")

        val defs = viewModel.loadRestrictionsForPackage("com.android.chrome")
        assertThat(defs).hasSize(1)
        assertThat(defs.single().key).isEqualTo("IncognitoModeAvailability")

        viewModel.releaseLoadedApps()
        assertThat(viewModel.uiState.value.managedApps).isEmpty()
    }

    @Test
    fun saveAndDeleteUrlList_updatesStateAndAppliesD5ReferenceCleanup() = runTest(testDispatcher) {
        val social = SavedUrlList(id = "social", name = "Social", entries = listOf("reddit.com", "x.com"))
        viewModel.saveUrlList(social)
        viewModel.updateBaseAppRestriction(
            packageName = "com.android.chrome",
            key = "URLBlocklist",
            value = RestrictionValue.UrlListRefs(listIds = listOf("social"), blockAll = false),
        )
        advanceUntilIdle()

        assertThat(viewModel.uiState.value.savedUrlLists).containsExactly(social)
        assertThat(viewModel.uiState.value.baseProfile.appRestrictions["com.android.chrome"]?.get("URLBlocklist"))
            .isEqualTo(RestrictionValue.UrlListRefs(listIds = listOf("social"), blockAll = false))

        viewModel.deleteUrlList("social")
        advanceUntilIdle()

        assertThat(viewModel.uiState.value.savedUrlLists).isEmpty()
        assertThat(viewModel.uiState.value.baseProfile.appRestrictions).isEmpty()
    }

    @Test
    fun updateCustomProfileAppRestriction_setsClearsAndRevertsToInherit() = runTest(testDispatcher) {
        val work = CustomProfile(id = "p-work", name = "Work", priority = 0)
        viewModel.saveCustomProfile(work)
        advanceUntilIdle()

        viewModel.updateCustomProfileAppRestriction(
            profileId = "p-work",
            packageName = "com.android.chrome",
            key = "ForceGoogleSafeSearch",
            override = RestrictionOverride.Set(RestrictionValue.Bool(true)),
        )
        advanceUntilIdle()
        assertThat(
            viewModel.uiState.value.customProfiles.single().appRestrictions["com.android.chrome"]
                ?.get("ForceGoogleSafeSearch"),
        ).isEqualTo(RestrictionOverride.Set(RestrictionValue.Bool(true)))

        viewModel.updateCustomProfileAppRestriction(
            profileId = "p-work",
            packageName = "com.android.chrome",
            key = "ForceGoogleSafeSearch",
            override = RestrictionOverride.Clear,
        )
        advanceUntilIdle()
        assertThat(
            viewModel.uiState.value.customProfiles.single().appRestrictions["com.android.chrome"]
                ?.get("ForceGoogleSafeSearch"),
        ).isEqualTo(RestrictionOverride.Clear)

        viewModel.updateCustomProfileAppRestriction(
            profileId = "p-work",
            packageName = "com.android.chrome",
            key = "ForceGoogleSafeSearch",
            override = null,
        )
        advanceUntilIdle()
        assertThat(viewModel.uiState.value.customProfiles.single().appRestrictions).isEmpty()
    }

    @Test
    fun importV1Backup_overExistingRestrictions_promptsAndRespectsConfirmAndDismiss() = runTest(testDispatcher) {
        val v1Json = """
            {
              "format": "drytoast-config",
              "version": 1,
              "encrypted": false,
              "config": {
                "general": {},
                "baseProfile": {},
                "customProfiles": [],
                "savedTriggers": []
              }
            }
        """.trimIndent()

        // 1. With no existing restrictions, v1 imports directly without warning
        val directOutcome = viewModel.handlePickedImportJson(v1Json)
        assertThat(directOutcome).isInstanceOf(ConfigImportOutcome.Success::class.java)
        assertThat(viewModel.uiState.value.showImportV1WarningDialog).isFalse()
        assertThat(importCallbackCount).isEqualTo(1)

        // 2. Add a URL list -> v1 import pauses for confirmation
        viewModel.saveUrlList(SavedUrlList("news", "News", listOf("bbc.co.uk")))
        advanceUntilIdle()

        val warningOutcome = viewModel.handlePickedImportJson(v1Json)
        assertThat(warningOutcome).isEqualTo(ConfigImportOutcome.ConfirmV1Overwrite)
        assertThat(viewModel.uiState.value.showImportV1WarningDialog).isTrue()
        assertThat(viewModel.uiState.value.savedUrlLists).hasSize(1)
        assertThat(importCallbackCount).isEqualTo(1)

        // 3. Dismissing preserves existing URL lists
        viewModel.dismissPendingV1Import()
        assertThat(viewModel.uiState.value.showImportV1WarningDialog).isFalse()
        assertThat(viewModel.uiState.value.savedUrlLists).hasSize(1)
        assertThat(viewModel.confirmPendingV1Import()).isNull()

        // 4. Re-pick and confirm -> applies v1 snapshot (clearing URL lists)
        assertThat(viewModel.handlePickedImportJson(v1Json)).isEqualTo(ConfigImportOutcome.ConfirmV1Overwrite)
        val confirmed = viewModel.confirmPendingV1Import()
        advanceUntilIdle()
        assertThat(confirmed).isInstanceOf(ConfigImportOutcome.Success::class.java)
        assertThat(viewModel.uiState.value.showImportV1WarningDialog).isFalse()
        assertThat(viewModel.uiState.value.savedUrlLists).isEmpty()
        assertThat(importCallbackCount).isEqualTo(2)
    }
}
