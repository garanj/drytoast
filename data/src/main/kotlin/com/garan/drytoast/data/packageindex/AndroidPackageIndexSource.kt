package com.garan.drytoast.data.packageindex

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.os.UserManager
import com.garan.drytoast.core.model.AppShortcut
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.port.PackageChangeEvent
import com.garan.drytoast.core.port.PackageIndexSource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

internal interface ShortcutHostBridge {
    fun hasShortcutHostPermission(): Boolean
    fun queryShortcuts(queryFlags: Int, user: UserHandle): List<ShortcutInfo>?
}

private class PlatformShortcutHostBridge(private val launcherApps: LauncherApps) : ShortcutHostBridge {
    override fun hasShortcutHostPermission(): Boolean =
        runCatching { launcherApps.hasShortcutHostPermission() }.getOrDefault(false)

    override fun queryShortcuts(queryFlags: Int, user: UserHandle): List<ShortcutInfo>? = runCatching {
        val query = LauncherApps.ShortcutQuery().setQueryFlags(queryFlags)
        launcherApps.getShortcuts(query, user)
    }.getOrNull()
}

/**
 * Android implementation of [PackageIndexSource] querying [LauncherApps] and observing lifecycle callbacks.
 * Supports multi-user and Android Work profiles by mapping [UserHandle] to long serial numbers via [UserManager].
 */
class AndroidPackageIndexSource internal constructor(
    private val launcherApps: LauncherApps,
    private val userManager: UserManager,
    private val mainHandler: Handler = Handler(Looper.getMainLooper()),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val selfPackageName: String = "com.garan.drytoast",
    private val shortcutHostBridge: ShortcutHostBridge = PlatformShortcutHostBridge(launcherApps),
) : PackageIndexSource {

    constructor(
        launcherApps: LauncherApps,
        userManager: UserManager,
        mainHandler: Handler = Handler(Looper.getMainLooper()),
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        selfPackageName: String = "com.garan.drytoast",
    ) : this(
        launcherApps = launcherApps,
        userManager = userManager,
        mainHandler = mainHandler,
        ioDispatcher = ioDispatcher,
        selfPackageName = selfPackageName,
        shortcutHostBridge = PlatformShortcutHostBridge(launcherApps),
    )

    constructor(context: Context, ioDispatcher: CoroutineDispatcher = Dispatchers.IO) : this(
        launcherApps = (context.applicationContext ?: context)
            .getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps,
        userManager = (context.applicationContext ?: context)
            .getSystemService(Context.USER_SERVICE) as UserManager,
        mainHandler = Handler(Looper.getMainLooper()),
        ioDispatcher = ioDispatcher,
        selfPackageName = (context.applicationContext ?: context).packageName,
    )

    // Tracks known installed components to resolve activities upon onPackageRemoved events
    private val knownComponents = ConcurrentHashMap<ComponentKey, String>()
    private val observerScope = CoroutineScope(SupervisorJob() + ioDispatcher)

    private val sharedPackageChanges: Flow<PackageChangeEvent> = callbackFlow {
        val workChannel = Channel<suspend () -> Unit>(Channel.UNLIMITED)
        launch {
            for (work in workChannel) {
                work()
            }
        }

        val callback = createLauncherCallback(
            retryScope = this,
            enqueueWork = { work -> workChannel.trySend(work) },
            onEvent = { event -> trySend(event) },
        )

        synchronized(launcherApps) {
            launcherApps.registerCallback(callback, mainHandler)
        }

        awaitClose {
            workChannel.close()
            synchronized(launcherApps) {
                launcherApps.unregisterCallback(callback)
                knownComponents.clear()
            }
        }
    }
        .flowOn(ioDispatcher)
        .shareIn(
            scope = observerScope,
            started = SharingStarted.WhileSubscribed(stopTimeoutMillis = 0L, replayExpirationMillis = 0L),
            replay = 0,
        )

    override suspend fun getInstalledApps(): List<InstalledApp> = withContext(ioDispatcher) {
        val apps = mutableListOf<InstalledApp>()
        val freshKnown = LinkedHashMap<ComponentKey, String>()
        val profiles = launcherApps.profiles

        for (user in profiles) {
            val serial = userManager.getSerialNumberForUser(user)
            val activities = launcherApps.getActivityList(null, user)

            for (info in activities) {
                val pkg = info.componentName.packageName
                if (pkg == selfPackageName) continue

                val component = ComponentKey(
                    packageName = pkg,
                    activityName = info.componentName.className,
                    userSerial = serial,
                )
                val label = info.label?.toString()?.ifBlank { null } ?: pkg
                val installedApp = InstalledApp(component = component, label = label)
                apps.add(installedApp)
                freshKnown[component] = label
            }
        }
        knownComponents.keys.retainAll(freshKnown.keys)
        knownComponents.putAll(freshKnown)

        apps
    }

    override suspend fun getGamePackageNames(): Set<String> = withContext(ioDispatcher) {
        val games = hashSetOf<String>()
        val profiles = runCatching { userManager.userProfiles }.getOrElse { emptyList() }
        for (user in profiles) {
            val activities = runCatching { launcherApps.getActivityList(null, user) }.getOrElse { emptyList() }
            for (info in activities) {
                val pkg = info.componentName.packageName
                if (pkg == selfPackageName) continue
                if (info.applicationInfo?.category == ApplicationInfo.CATEGORY_GAME) {
                    games.add(pkg)
                }
            }
        }
        games
    }

    override suspend fun getInstalledComponents(): List<ComponentKey> = withContext(ioDispatcher) {
        val components = mutableListOf<ComponentKey>()
        val profiles = launcherApps.profiles

        for (user in profiles) {
            val serial = userManager.getSerialNumberForUser(user)
            val activities = launcherApps.getActivityList(null, user)

            for (info in activities) {
                val componentName = info.componentName
                val pkg = componentName.packageName
                if (pkg == selfPackageName) continue

                components.add(
                    ComponentKey(
                        packageName = pkg,
                        activityName = componentName.className,
                        userSerial = serial,
                    ),
                )
            }
        }

        components
    }

    override suspend fun getApp(component: ComponentKey): InstalledApp? = withContext(ioDispatcher) {
        if (component.packageName == selfPackageName) return@withContext null
        val profiles = launcherApps.profiles
        for (user in profiles) {
            val serial = userManager.getSerialNumberForUser(user)
            if (serial == component.userSerial) {
                val activities = launcherApps.getActivityList(component.packageName, user)
                for (info in activities) {
                    if (info.componentName.className == component.activityName) {
                        val label = info.label?.toString()?.ifBlank { null } ?: info.componentName.packageName
                        knownComponents[component] = label
                        return@withContext InstalledApp(component = component, label = label)
                    }
                }
            }
        }
        knownComponents.remove(component)
        return@withContext null
    }

    override suspend fun getStaticShortcuts(): List<AppShortcut> = withContext(ioDispatcher) {
        if (!shortcutHostBridge.hasShortcutHostPermission()) {
            return@withContext emptyList()
        }

        val profiles = launcherApps.profiles
        val indexedShortcuts = mutableListOf<Pair<Int, AppShortcut>>()
        val seenKeys = hashSetOf<String>()

        for (user in profiles) {
            val serial = userManager.getSerialNumberForUser(user)
            val activities = runCatching { launcherApps.getActivityList(null, user) }.getOrNull().orEmpty()
            if (activities.isEmpty()) continue

            val appsByExactComponent = HashMap<Pair<String, String>, InstalledApp>(activities.size)
            val primaryAppByPackage = HashMap<String, InstalledApp>(activities.size)
            for (info in activities) {
                val pkg = info.componentName.packageName
                if (pkg == selfPackageName) continue
                val component = ComponentKey(
                    packageName = pkg,
                    activityName = info.componentName.className,
                    userSerial = serial,
                )
                val label = info.label?.toString()?.ifBlank { null } ?: pkg
                val installedApp = InstalledApp(component = component, label = label)
                knownComponents[component] = label
                appsByExactComponent[pkg to info.componentName.className] = installedApp
                primaryAppByPackage.putIfAbsent(pkg, installedApp)
            }

            val rawShortcuts = shortcutHostBridge.queryShortcuts(
                LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST,
                user,
            ).orEmpty()

            for (shortcutInfo in rawShortcuts) {
                val pkg = shortcutInfo.`package`
                if (pkg.isBlank() || pkg == selfPackageName) continue
                if (!shortcutInfo.isEnabled) continue

                val shortcutId = shortcutInfo.id.trim()
                if (shortcutId.isEmpty()) continue

                val label = shortcutInfo.shortLabel?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                    ?: shortcutInfo.longLabel?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                    ?: continue

                val targetActivityName = shortcutInfo.activity?.className
                val parentApp = if (targetActivityName != null) {
                    // Only include shortcuts bound to an enabled launcher activity; skip disabled
                    // alternate-icon <activity-alias> entries (e.g. YouTube's custom icon aliases)
                    // rather than re-attaching them onto primaryAppByPackage.
                    appsByExactComponent[pkg to targetActivityName] ?: continue
                } else {
                    primaryAppByPackage[pkg] ?: continue
                }

                val shortcut = AppShortcut(
                    parentComponent = parentApp.component,
                    shortcutId = shortcutId,
                    label = label,
                    parentAppLabel = parentApp.label,
                )
                if (seenKeys.add(shortcut.key)) {
                    indexedShortcuts.add(shortcutInfo.rank to shortcut)
                }
            }
        }

        indexedShortcuts
            .sortedWith(
                compareBy<Pair<Int, AppShortcut>> { it.second.parentAppLabel.lowercase() }
                    .thenBy { it.first }
                    .thenBy { it.second.label.lowercase() }
                    .thenBy { it.second.shortcutId },
            )
            .map { it.second }
    }

    override fun observePackageChanges(): Flow<PackageChangeEvent> = sharedPackageChanges

    internal fun createLauncherCallback(
        retryScope: CoroutineScope? = null,
        enqueueWork: ((suspend () -> Unit) -> Unit)? = null,
        onEvent: (PackageChangeEvent) -> Unit,
    ): LauncherApps.Callback = object : LauncherApps.Callback() {
        private fun handlePackageAddedSync(packageName: String, user: UserHandle, allowRetry: Boolean): Boolean {
            if (packageName == selfPackageName) return true
            val serial = userManager.getSerialNumberForUser(user)
            val activities = launcherApps.getActivityList(packageName, user)
            if (activities.isNotEmpty()) {
                emitAddedActivities(activities, serial, onEvent)
                return true
            }
            if (allowRetry && retryScope != null) {
                retryScope.launch {
                    var retries = 0
                    while (retries < 5) {
                        delay(200)
                        val delayedActivities = launcherApps.getActivityList(packageName, user)
                        if (delayedActivities.isNotEmpty()) {
                            emitAddedActivities(delayedActivities, serial, onEvent)
                            break
                        }
                        retries++
                    }
                }
            }
            return false
        }

        private suspend fun handlePackageAddedAsync(packageName: String, user: UserHandle) {
            if (packageName == selfPackageName) return
            val serial = userManager.getSerialNumberForUser(user)
            val activities = launcherApps.getActivityList(packageName, user)
            if (activities.isNotEmpty()) {
                emitAddedActivities(activities, serial, onEvent)
                return
            }
            var retries = 0
            while (retries < 5) {
                delay(200)
                val delayedActivities = launcherApps.getActivityList(packageName, user)
                if (delayedActivities.isNotEmpty()) {
                    emitAddedActivities(delayedActivities, serial, onEvent)
                    break
                }
                retries++
            }
        }

        private fun handlePackageRemovedSync(
            packageName: String,
            user: UserHandle,
            isTemporaryUnavailable: Boolean = false,
        ) {
            if (packageName == selfPackageName) return
            val serial = userManager.getSerialNumberForUser(user)
            val removed = knownComponents.keys.filter {
                it.packageName == packageName && it.userSerial == serial
            }
            if (removed.isNotEmpty()) {
                for (component in removed) {
                    knownComponents.remove(component)
                    onEvent(
                        PackageChangeEvent.Removed(
                            component = component,
                            isTemporaryUnavailable = isTemporaryUnavailable,
                        ),
                    )
                }
            } else {
                onEvent(
                    PackageChangeEvent.Removed(
                        component = ComponentKey(
                            packageName = packageName,
                            activityName = PackageChangeEvent.Removed.PACKAGE_LEVEL_ACTIVITY,
                            userSerial = serial,
                        ),
                        isTemporaryUnavailable = isTemporaryUnavailable,
                    ),
                )
            }
        }

        private fun handlePackageChangedSync(packageName: String, user: UserHandle) {
            if (packageName == selfPackageName) return
            val serial = userManager.getSerialNumberForUser(user)
            val activities = launcherApps.getActivityList(packageName, user)
            val currentComponentKeys = mutableSetOf<ComponentKey>()

            for (info in activities) {
                val component = ComponentKey(
                    packageName = info.componentName.packageName,
                    activityName = info.componentName.className,
                    userSerial = serial,
                )
                currentComponentKeys.add(component)
                val label = info.label?.toString()?.ifBlank { null } ?: info.componentName.packageName
                val app = InstalledApp(component = component, label = label)
                knownComponents[component] = label
                onEvent(PackageChangeEvent.Changed(app))
            }

            val stale = knownComponents.keys.filter {
                it.packageName == packageName && it.userSerial == serial && it !in currentComponentKeys
            }
            for (component in stale) {
                knownComponents.remove(component)
                onEvent(
                    PackageChangeEvent.Removed(
                        component = component,
                        isPackageRemoved = false,
                    ),
                )
            }
        }

        override fun onPackageAdded(packageName: String, user: UserHandle) {
            if (packageName == selfPackageName) return
            if (enqueueWork != null) {
                enqueueWork { handlePackageAddedAsync(packageName, user) }
            } else {
                handlePackageAddedSync(packageName, user, allowRetry = true)
            }
        }

        override fun onPackageRemoved(packageName: String, user: UserHandle) {
            if (packageName == selfPackageName) return
            if (enqueueWork != null) {
                enqueueWork { handlePackageRemovedSync(packageName, user) }
            } else {
                handlePackageRemovedSync(packageName, user)
            }
        }

        override fun onPackageChanged(packageName: String, user: UserHandle) {
            if (packageName == selfPackageName) return
            if (enqueueWork != null) {
                enqueueWork { handlePackageChangedSync(packageName, user) }
            } else {
                handlePackageChangedSync(packageName, user)
            }
        }

        override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) {
            val packagesSnapshot = packageNames.toList()
            if (enqueueWork != null) {
                enqueueWork {
                    for (pkg in packagesSnapshot) {
                        if (replacing) {
                            handlePackageChangedSync(pkg, user)
                        } else {
                            handlePackageAddedAsync(pkg, user)
                        }
                    }
                }
            } else {
                for (pkg in packagesSnapshot) {
                    if (replacing) {
                        handlePackageChangedSync(pkg, user)
                    } else {
                        handlePackageAddedSync(pkg, user, allowRetry = true)
                    }
                }
            }
        }

        override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) {
            if (replacing) return
            val packagesSnapshot = packageNames.toList()
            if (enqueueWork != null) {
                enqueueWork {
                    for (pkg in packagesSnapshot) {
                        handlePackageRemovedSync(pkg, user, isTemporaryUnavailable = true)
                    }
                }
            } else {
                for (pkg in packagesSnapshot) {
                    handlePackageRemovedSync(pkg, user, isTemporaryUnavailable = true)
                }
            }
        }

        override fun onPackagesSuspended(packageNames: Array<out String>, user: UserHandle) {}
        override fun onPackagesUnsuspended(packageNames: Array<out String>, user: UserHandle) {}
        override fun onShortcutsChanged(packageName: String, shortcuts: List<ShortcutInfo>, user: UserHandle) {}
    }

    private fun emitAddedActivities(
        activities: List<android.content.pm.LauncherActivityInfo>,
        serial: Long,
        onEvent: (PackageChangeEvent) -> Unit,
    ) {
        for (info in activities) {
            val pkg = info.componentName.packageName
            if (pkg == selfPackageName) continue

            val component = ComponentKey(
                packageName = pkg,
                activityName = info.componentName.className,
                userSerial = serial,
            )
            val label = info.label?.toString()?.ifBlank { null } ?: pkg
            val app = InstalledApp(component = component, label = label)
            knownComponents[component] = label
            onEvent(PackageChangeEvent.Added(app))
        }
    }
}
