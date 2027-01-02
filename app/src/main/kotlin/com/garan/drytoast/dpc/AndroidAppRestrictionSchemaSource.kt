package com.garan.drytoast.dpc

import android.content.Context
import android.content.RestrictionEntry
import android.content.RestrictionsManager
import android.content.pm.PackageManager
import android.os.Build
import com.garan.drytoast.core.model.AppRestrictionDefinition
import com.garan.drytoast.core.model.AppRestrictionType
import com.garan.drytoast.core.port.AppRestrictionSchemaSource
import com.garan.drytoast.core.port.ManagedAppSchemaSummary
import com.garan.drytoast.core.restrictions.AppRestrictionDenylist
import com.garan.drytoast.ui.launcher.DialerPackageResolver
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Android [RestrictionsManager]-backed implementation of [AppRestrictionSchemaSource].
 *
 * Reads app-declared `android.content.APP_RESTRICTIONS` XML schemas on demand, enforces D4
 * package/key denylists, maps supported flat restriction types (`BOOL`, `INTEGER`, `STRING`,
 * `CHOICE`, `MULTI_SELECT`), and caches results keyed by `(packageName, longVersionCode)`.
 */
class AndroidAppRestrictionSchemaSource(
    context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val selfPackageName: String = (context.applicationContext ?: context).packageName,
    private val dialerPackageProvider: () -> String = {
        DialerPackageResolver.resolveDefaultDialerPackage(context.applicationContext ?: context)
    },
    private val installedPackagesProvider: () -> List<Pair<String, String>> = {
        defaultInstalledPackages(context.applicationContext ?: context)
    },
    private val packageVersionCodeProvider: (String) -> Long? = { pkg ->
        defaultVersionCode(context.applicationContext ?: context, pkg)
    },
    private val manifestRestrictionsProvider: (String) -> List<RestrictionEntry> = { pkg ->
        defaultManifestRestrictions(context.applicationContext ?: context, pkg)
    },
    private val localeTagsProvider: () -> String = {
        (context.applicationContext ?: context).resources.configuration.locales.toLanguageTags()
    },
) : AppRestrictionSchemaSource {

    private data class CachedSchema(
        val versionCode: Long,
        val localeTags: String,
        val definitions: List<AppRestrictionDefinition>,
    )

    private val schemaCache = ConcurrentHashMap<String, CachedSchema>()

    override suspend fun getManagedApps(): List<ManagedAppSchemaSummary> = withContext(ioDispatcher) {
        val dialerPkg = dialerPackageProvider()
        val summaries = mutableListOf<ManagedAppSchemaSummary>()
        for ((pkg, label) in installedPackagesProvider()) {
            if (!AppRestrictionDenylist.isPackageAllowed(
                    packageName = pkg,
                    selfPackageName = selfPackageName,
                    dialerPackageName = dialerPkg,
                )
            ) {
                continue
            }
            val definitions = loadDefinitionsForPackage(pkg, dialerPkg)
            if (definitions.isNotEmpty()) {
                summaries.add(
                    ManagedAppSchemaSummary(
                        packageName = pkg,
                        label = label.ifBlank { pkg },
                        restrictionCount = definitions.size,
                    ),
                )
            }
        }
        summaries.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
    }

    override suspend fun getRestrictionsForPackage(packageName: String): List<AppRestrictionDefinition> =
        withContext(ioDispatcher) {
            loadDefinitionsForPackage(packageName, dialerPackageProvider())
        }

    fun invalidateCache(packageName: String? = null) {
        if (packageName.isNullOrBlank()) {
            schemaCache.clear()
        } else {
            schemaCache.remove(packageName)
        }
    }

    private fun loadDefinitionsForPackage(
        packageName: String,
        dialerPackageName: String,
    ): List<AppRestrictionDefinition> {
        if (!AppRestrictionDenylist.isPackageAllowed(
                packageName = packageName,
                selfPackageName = selfPackageName,
                dialerPackageName = dialerPackageName,
            )
        ) {
            return emptyList()
        }
        val versionCode = packageVersionCodeProvider(packageName) ?: run {
            schemaCache.remove(packageName)
            return emptyList()
        }
        val currentLocaleTags = localeTagsProvider()
        val cached = schemaCache[packageName]
        if (cached != null && cached.versionCode == versionCode && cached.localeTags == currentLocaleTags) {
            return cached.definitions
        }
        val rawEntries = runCatching { manifestRestrictionsProvider(packageName) }.getOrDefault(emptyList())
        val parsed = rawEntries.mapNotNull(::toDefinition)
        schemaCache[packageName] = CachedSchema(
            versionCode = versionCode,
            localeTags = currentLocaleTags,
            definitions = parsed,
        )
        return parsed
    }

    private fun toDefinition(entry: RestrictionEntry): AppRestrictionDefinition? {
        val key = entry.key?.trim().orEmpty()
        if (key.isEmpty() || !AppRestrictionDenylist.isKeyAllowed(key)) return null
        val type = when (entry.type) {
            RestrictionEntry.TYPE_BOOLEAN -> AppRestrictionType.BOOLEAN
            RestrictionEntry.TYPE_INTEGER -> AppRestrictionType.INTEGER
            RestrictionEntry.TYPE_STRING -> AppRestrictionType.STRING
            RestrictionEntry.TYPE_CHOICE -> AppRestrictionType.CHOICE
            RestrictionEntry.TYPE_MULTI_SELECT -> AppRestrictionType.MULTI_SELECT
            else -> return null
        }
        val title = entry.title?.trim().orEmpty().ifEmpty { key }
        val description = entry.description?.trim().orEmpty()
        val choiceValues = entry.choiceValues?.filterNotNull().orEmpty()
        val choiceEntries = entry.choiceEntries?.filterNotNull().orEmpty()
        return AppRestrictionDefinition(
            key = key,
            title = title,
            description = description,
            type = type,
            choiceEntries = choiceEntries,
            choiceValues = choiceValues,
        )
    }

    companion object {
        internal fun defaultInstalledPackages(context: Context): List<Pair<String, String>> = runCatching {
            val pm = context.packageManager
            val apps = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledApplications(
                    PackageManager.ApplicationInfoFlags.of(PackageManager.GET_META_DATA.toLong()),
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledApplications(PackageManager.GET_META_DATA)
            }
            apps.mapNotNull { appInfo ->
                if (appInfo.metaData?.containsKey(RestrictionsManager.META_DATA_APP_RESTRICTIONS) != true) {
                    return@mapNotNull null
                }
                val pkg = appInfo.packageName?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val label = runCatching { pm.getApplicationLabel(appInfo).toString() }.getOrDefault("")
                pkg to label
            }
        }.getOrDefault(emptyList())

        private fun defaultVersionCode(context: Context, packageName: String): Long? = runCatching {
            val pm = context.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, 0)
            }
            info.longVersionCode
        }.getOrNull()

        private fun defaultManifestRestrictions(context: Context, packageName: String): List<RestrictionEntry> {
            val rm = context.getSystemService(Context.RESTRICTIONS_SERVICE) as? RestrictionsManager
                ?: return emptyList()
            return runCatching { rm.getManifestRestrictions(packageName).orEmpty() }.getOrDefault(emptyList())
        }
    }
}
