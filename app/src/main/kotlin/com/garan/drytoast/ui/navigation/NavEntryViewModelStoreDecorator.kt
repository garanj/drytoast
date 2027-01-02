package com.garan.drytoast.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigation3.runtime.NavEntryDecorator
import androidx.navigation3.runtime.NavKey
import com.garan.drytoast.BarcodeScanPurpose
import com.garan.drytoast.DryToastAppContainer
import com.garan.drytoast.DryToastRoute
import com.garan.drytoast.schedule.ScheduleTransitionNotifier
import com.garan.drytoast.ui.settings.SettingsViewModel

internal const val SETTINGS_GRAPH_VIEW_MODEL_SCOPE_KEY = "drytoast.nav.scope.settings_graph"

internal val LocalNavEntryContentKey = compositionLocalOf<Any?> { null }

internal fun createSettingsViewModelFactory(container: DryToastAppContainer): ViewModelProvider.Factory =
    object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = SettingsViewModel(
            packageIndexSource = container.packageIndexSource,
            settingsRepository = container.settingsRepository,
            dialerPackageResolver = container.dialerPackageResolver,
            appAccessController = container.appAccessController,
            appRestrictionSchemaSource = container.appRestrictionSchemaSource,
            nowEpochMillisProvider = container.activeNowEpochMillisProvider,
            onConfigurationImported = {
                container.reconcileDpcFromSettings()
                ScheduleTransitionNotifier.notifyTransition()
            },
        ) as T
    }

internal fun NavKey.isSettingsGraphRoute(): Boolean = when (this) {
    is DryToastRoute.Settings,
    is DryToastRoute.Appearance,
    is DryToastRoute.ConfigureApps,
    is DryToastRoute.Profiles,
    is DryToastRoute.HardenedMode,
    is DryToastRoute.BreakGlass,
    is DryToastRoute.ManagedApps,
    is DryToastRoute.AppRestrictionEditor,
    is DryToastRoute.UrlLists,
    -> true
    is DryToastRoute.BarcodeScanner ->
        purpose == BarcodeScanPurpose.REGISTER_PROFILE_TAG ||
            purpose == BarcodeScanPurpose.REGISTER_BREAK_GLASS
    else -> false
}

/**
 * Retained host [ViewModel] owning child [ViewModelStore]s for Jetpack Navigation 3 entries and
 * multi-screen sub-graphs (such as the Settings hierarchy).
 *
 * Lives in the outer [Activity]'s [ViewModelStore] so entry and sub-graph [ViewModel]s survive
 * configuration changes (`fontScale`, rotation, foldable unfold/fold) while clearing immediately
 * once popped entries finish exiting the composition.
 */
internal class NavScopeViewModelStoreHolder : ViewModel() {

    private val stores = HashMap<Any, ViewModelStore>()
    private val sharedScopeMembers = HashMap<Any, HashSet<Any>>()

    fun getOrCreate(key: Any): ViewModelStore = stores.getOrPut(key) { ViewModelStore() }

    fun peek(key: Any): ViewModelStore? = stores[key]

    fun retainSharedScope(sharedScopeKey: Any, memberContentKey: Any?): ViewModelStore {
        if (memberContentKey != null) {
            sharedScopeMembers.getOrPut(sharedScopeKey) { HashSet() }.add(memberContentKey)
        }
        return getOrCreate(sharedScopeKey)
    }

    fun clearScope(key: Any) {
        sharedScopeMembers.remove(key)
        stores.remove(key)?.clear()
    }

    fun onEntryPopped(contentKey: Any, isSharedScopeActiveInBackStack: (sharedScopeKey: Any) -> Boolean = { false }) {
        clearScope(contentKey)
        val iterator = sharedScopeMembers.entries.iterator()
        while (iterator.hasNext()) {
            val (sharedKey, members) = iterator.next()
            members.remove(contentKey)
            if (members.isEmpty() && !isSharedScopeActiveInBackStack(sharedKey)) {
                iterator.remove()
                stores.remove(sharedKey)?.clear()
            }
        }
    }

    override fun onCleared() {
        sharedScopeMembers.clear()
        stores.values.forEach { it.clear() }
        stores.clear()
    }
}

/**
 * Navigation 3 [NavEntryDecorator] providing an entry-scoped [LocalViewModelStoreOwner] for each
 * [androidx.navigation3.runtime.NavEntry] that survives configuration changes and clears its
 * [ViewModelStore] once popped and disposed after exit transitions.
 */
@Composable
internal fun <T : Any> rememberViewModelStoreNavEntryDecorator(
    viewModelStoreOwner: ViewModelStoreOwner = checkNotNull(LocalViewModelStoreOwner.current) {
        "No ViewModelStoreOwner was provided via LocalViewModelStoreOwner"
    },
    isSharedScopeActiveInBackStack: (sharedScopeKey: Any) -> Boolean = { false },
): NavEntryDecorator<T> {
    val holder = remember(viewModelStoreOwner) {
        ViewModelProvider(viewModelStoreOwner)[NavScopeViewModelStoreHolder::class.java]
    }
    val currentIsSharedScopeActive = rememberUpdatedState(isSharedScopeActiveInBackStack)
    return remember(holder) {
        NavEntryDecorator(
            onPop = { contentKey ->
                holder.onEntryPopped(
                    contentKey = contentKey,
                    isSharedScopeActiveInBackStack = currentIsSharedScopeActive.value,
                )
            },
            decorate = { entry ->
                val entryStore = remember(holder, entry.contentKey) {
                    holder.getOrCreate(entry.contentKey)
                }
                val entryOwner = remember(entryStore) {
                    object : ViewModelStoreOwner {
                        override val viewModelStore: ViewModelStore = entryStore
                    }
                }
                CompositionLocalProvider(
                    LocalViewModelStoreOwner provides entryOwner,
                    LocalNavEntryContentKey provides entry.contentKey,
                ) {
                    entry.Content()
                }
            },
        )
    }
}
