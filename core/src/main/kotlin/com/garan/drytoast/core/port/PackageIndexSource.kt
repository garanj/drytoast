package com.garan.drytoast.core.port

import com.garan.drytoast.core.model.AppShortcut
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.InstalledApp
import kotlinx.coroutines.flow.Flow

/**
 * Event representing lifecycle changes to installed application packages.
 */
sealed interface PackageChangeEvent {
    data class Added(val app: InstalledApp) : PackageChangeEvent {
        val component: ComponentKey get() = app.component
    }

    data class Removed(
        val component: ComponentKey,
        val isTemporaryUnavailable: Boolean = false,
        val isPackageRemoved: Boolean = true,
    ) : PackageChangeEvent {
        companion object {
            /**
             * Synthetic activity token emitted when a package is uninstalled before the full
             * launcher activity index was lazily loaded into memory.
             */
            const val PACKAGE_LEVEL_ACTIVITY = "__package_removed__"
        }
    }

    data class Changed(val app: InstalledApp) : PackageChangeEvent {
        val component: ComponentKey get() = app.component
    }
}

/**
 * Outbound port for querying and observing launchable application components installed on the system.
 * Implementations in `:data` or `:app` interface with Android's `LauncherApps` and `PackageManager`.
 */
interface PackageIndexSource {

    /**
     * Retrieves all launchable applications currently installed across available user profiles.
     */
    suspend fun getInstalledApps(): List<InstalledApp>

    /**
     * Retrieves all launchable component keys currently installed across available user profiles.
     */
    suspend fun getInstalledComponents(): List<ComponentKey> = getInstalledApps().map { it.component }

    /**
     * Returns package names of launchable applications classified by the OS as games
     * (`ApplicationInfo.CATEGORY_GAME`), used once during Quick Start onboarding.
     */
    suspend fun getGamePackageNames(): Set<String> = emptySet()

    /**
     * Retrieves an individual installed application matching [component], if present.
     */
    suspend fun getApp(component: ComponentKey): InstalledApp? = getInstalledApps().firstOrNull {
        it.component ==
            component
    }

    /**
     * Retrieves all enabled static manifest shortcuts (`ShortcutQuery.FLAG_MATCH_MANIFEST`)
     * across available user profiles, linked to their launchable parent application.
     */
    suspend fun getStaticShortcuts(): List<AppShortcut> = emptyList()

    /**
     * Observes real-time package install, uninstall, and update events.
     */
    fun observePackageChanges(): Flow<PackageChangeEvent>
}
