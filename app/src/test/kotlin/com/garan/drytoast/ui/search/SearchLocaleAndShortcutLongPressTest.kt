package com.garan.drytoast.ui.search

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.garan.drytoast.core.model.AppAccessState
import com.garan.drytoast.core.model.AppShortcut
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.port.PackageChangeEvent
import com.garan.drytoast.core.port.PackageIndexSource
import com.garan.drytoast.core.search.MatchType
import com.garan.drytoast.core.search.SearchItem
import com.garan.drytoast.core.search.SearchResult
import com.garan.drytoast.ui.theme.DryToastTheme
import com.google.common.truth.Truth.assertThat
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class SearchLocaleAndShortcutLongPressTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun warmProcessLocaleChange_refreshesLoadedAppsAndShortcuts_whileSkippingUnloadedColdIndex() = runTest {
        val clockComp = ComponentKey("com.android.deskclock", "com.android.deskclock.DeskClock", 0L)
        var activeLocale = "en-US"
        var getInstalledAppsCalls = 0
        var getStaticShortcutsCalls = 0
        val fakePackageIndex = object : PackageIndexSource {
            override suspend fun getInstalledApps(): List<InstalledApp> {
                getInstalledAppsCalls++
                val label = when (activeLocale) {
                    "de-DE" -> "Uhr"
                    "fr-FR" -> "Horloge"
                    else -> "Clock"
                }
                return listOf(InstalledApp(clockComp, label))
            }

            override suspend fun getStaticShortcuts(): List<AppShortcut> {
                getStaticShortcutsCalls++
                val (appLabel, shortcutLabel) = when (activeLocale) {
                    "de-DE" -> "Uhr" to "Neuer Wecker"
                    "fr-FR" -> "Horloge" to "Nouvelle alarme"
                    else -> "Clock" to "New alarm"
                }
                return listOf(
                    AppShortcut(
                        parentComponent = clockComp,
                        shortcutId = "new_alarm",
                        label = shortcutLabel,
                        parentAppLabel = appLabel,
                    ),
                )
            }

            override fun observePackageChanges(): Flow<PackageChangeEvent> = emptyFlow()
        }

        val testDispatcher = UnconfinedTestDispatcher(testScheduler)
        val vmStore = ViewModelStore()
        val vm = ViewModelProvider(
            vmStore,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = SearchViewModel(
                    packageIndexSource = fakePackageIndex,
                    ioDispatcher = testDispatcher,
                ) as T
            },
        )[SearchViewModel::class.java]

        try {
            // 1. Cold/ambient Home (index NOT loaded yet): locale changes MUST NOT eagerly load foreign APK labels
            vm.onLocaleChanged("en-US")
            activeLocale = "de-DE"
            vm.onLocaleChanged("de-DE")
            assertThat(vm.isIndexLoaded).isFalse()
            assertThat(getInstalledAppsCalls).isEqualTo(0)
            assertThat(getStaticShortcutsCalls).isEqualTo(0)

            // 2. First search activation loads German labels
            vm.activateSearch()
            vm.onQueryChanged("uhr")
            assertThat(getInstalledAppsCalls).isEqualTo(1)
            assertThat(vm.uiState.value.results.map { it.item.label }).contains("Uhr")

            // 3. Same locale tag (e.g. orientation change) does not re-query PackageIndexSource
            vm.onLocaleChanged("de-DE")
            assertThat(getInstalledAppsCalls).isEqualTo(1)

            // 4. Warm-process OS / Per-App language switch to French refreshes both apps and static shortcuts
            activeLocale = "fr-FR"
            vm.onLocaleChanged("fr-FR")
            assertThat(getInstalledAppsCalls).isEqualTo(2)
            assertThat(getStaticShortcutsCalls).isEqualTo(2)

            vm.onQueryChanged("horloge")
            assertThat(vm.uiState.value.results.map { it.item.label }).contains("Horloge")
            vm.onQueryChanged("alarme")
            assertThat(vm.uiState.value.results.map { it.item.label }).contains("Nouvelle alarme")
        } finally {
            vmStore.clear()
        }
    }

    @Test
    fun dryToastSearchSurface_longPressingShortcutRow_invokesOnItemLongClick() {
        val parentComp = ComponentKey("com.example.calendar", "com.example.calendar.MainActivity", 0L)
        val shortcutItem = SearchItem.Shortcut(
            shortcut = AppShortcut(
                parentComponent = parentComp,
                shortcutId = "new_event",
                label = "New event",
                parentAppLabel = "Calendar",
            ),
            accessState = AppAccessState.Direct,
        )
        var longClickedItem: SearchItem? = null

        composeRule.setContent {
            DryToastTheme {
                DryToastSearchSurface(
                    query = "new",
                    onQueryChange = {},
                    results = persistentListOf(
                        SearchResult(
                            item = shortcutItem,
                            score = 95,
                            matchType = MatchType.PREFIX,
                        ),
                    ),
                    onItemClick = {},
                    onItemLongClick = { longClickedItem = it },
                )
            }
        }

        composeRule.onNodeWithText("New event").performTouchInput { longClick() }
        composeRule.waitForIdle()

        assertThat(longClickedItem).isEqualTo(shortcutItem)
    }
}
