package com.garan.drytoast.core.settings

import com.garan.drytoast.core.model.BarcodeTagHasher
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.DryToastSettings
import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.core.model.GeoTrigger
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.model.NfcDailyUsage
import com.garan.drytoast.core.model.NfcLatchState
import com.garan.drytoast.core.model.NfcTagEntry
import com.garan.drytoast.core.model.NfcTrigger
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.RegisteredTag
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.SavedUrlList
import com.garan.drytoast.core.model.StagedSettingsSnapshot
import com.garan.drytoast.core.model.TriggerRule
import com.garan.drytoast.core.restrictions.AppRestrictionDenylist
import com.garan.drytoast.core.restrictions.AppRestrictionLimits
import com.garan.drytoast.core.restrictions.RestrictionByteBudget

/**
 * Pure-Kotlin canonicalizer and legacy-schema migrator for [DryToastSettings] and
 * [StagedSettingsSnapshot].
 *
 * Centralizes all field trimming, bounds clamping, deduplication, and inline-trigger migration
 * across DataStore persistence, staged reboot shadows, and in-memory test repositories so
 * normalization semantics never drift.
 */
object SettingsNormalizer {

    fun normalizeGeneral(general: GeneralSettings): GeneralSettings = general.normalizedConfig()

    /**
     * Filters malformed Quick Action entries, normalizes optional shortcut metadata, deduplicates
     * by [InstalledApp.quickActionKey] (preserving first-seen slot order), and clamps to
     * [BaseProfileSettings.MAX_QUICK_ACTIONS].
     */
    fun normalizeQuickActions(quickActions: List<InstalledApp>): List<InstalledApp> {
        if (quickActions.isEmpty()) return emptyList()
        val seenKeys = HashSet<String>(quickActions.size)
        val normalized = ArrayList<InstalledApp>(
            minOf(quickActions.size, BaseProfileSettings.MAX_QUICK_ACTIONS),
        )
        for (app in quickActions) {
            if (normalized.size >= BaseProfileSettings.MAX_QUICK_ACTIONS) break
            if (app.label.isBlank() ||
                app.component.packageName.isBlank() ||
                app.component.activityName.isBlank()
            ) {
                continue
            }
            val shortcutId = app.shortcutId?.trim()?.ifEmpty { null }
            val parentLabel = if (shortcutId != null) {
                app.parentAppLabel?.trim()?.ifEmpty { null } ?: continue
            } else {
                null
            }
            val candidate = InstalledApp(
                component = app.component,
                label = app.label,
                shortcutId = shortcutId,
                parentAppLabel = parentLabel,
            )
            if (seenKeys.add(candidate.quickActionKey)) {
                normalized.add(candidate)
            }
        }
        return normalized
    }

    fun normalizeBaseProfile(baseProfile: BaseProfileSettings): BaseProfileSettings = baseProfile.copy(
        quickActions = normalizeQuickActions(baseProfile.quickActions),
        appRestrictions = RestrictionByteBudget.fitBaseRestrictions(baseProfile.appRestrictions),
    )

    fun barcodeCollidesWithBreakGlass(
        candidate: RegisteredTag.Barcode,
        reservedBreakGlass: RegisteredTag.Barcode?,
    ): Boolean {
        val bg = reservedBreakGlass ?: return false
        return candidate.id.trim() == bg.id.trim() ||
            (
                candidate.saltBase64.trim() == bg.saltBase64.trim() &&
                    candidate.verifierHashBase64.trim() == bg.verifierHashBase64.trim()
                )
    }

    fun normalizeProfileTrigger(
        trigger: ProfileTrigger,
        reservedBreakGlassTagUid: String? = null,
        reservedBreakGlassBarcodeTag: RegisteredTag.Barcode? = null,
    ): ProfileTrigger = when (trigger) {
        is ProfileTrigger.Schedule -> trigger
        is ProfileTrigger.Geo -> ProfileTrigger.Geo(
            GeoTrigger(
                latitude = trigger.geo.latitude.coerceIn(-90.0, 90.0),
                longitude = trigger.geo.longitude.coerceIn(-180.0, 180.0),
                radiusMeters = trigger.geo.radiusMeters.coerceAtLeast(1),
                mode = trigger.geo.mode,
            ),
        )
        is ProfileTrigger.Nfc -> {
            val normalizedReserved = reservedBreakGlassTagUid
                ?.let(NfcTagEntry::normalizeUid)
                ?.ifBlank { null }
            val seenNfcUids = HashSet<String>()
            val normalizedTags = trigger.nfc.tags.mapNotNull { tag ->
                val normalizedUid = NfcTagEntry.normalizeUid(tag.uid)
                if (normalizedUid.isNotBlank() &&
                    normalizedUid != normalizedReserved &&
                    seenNfcUids.add(normalizedUid)
                ) {
                    NfcTagEntry(uid = normalizedUid, label = tag.label)
                } else {
                    null
                }
            }
            val seenBarcodeIds = HashSet<String>()
            val normalizedBarcodeTags = trigger.nfc.barcodeTags.mapNotNull { tag ->
                val trimmedId = tag.id.trim()
                if (trimmedId.isNotEmpty() &&
                    !barcodeCollidesWithBreakGlass(tag, reservedBreakGlassBarcodeTag) &&
                    seenBarcodeIds.add(trimmedId) &&
                    BarcodeTagHasher.isValidBase64Verifier(tag)
                ) {
                    tag.copy(id = trimmedId, label = tag.label.trim())
                } else {
                    null
                }
            }
            val canonicalAutoLockDays = DayOfWeek.entries.filterTo(linkedSetOf()) {
                it in trigger.nfc.autoLockDays
            }
            ProfileTrigger.Nfc(
                NfcTrigger(
                    tags = normalizedTags,
                    barcodeTags = normalizedBarcodeTags,
                    mode = trigger.nfc.mode,
                    durationMinutes = trigger.nfc.durationMinutes.coerceIn(
                        NfcTrigger.MIN_DURATION_MINUTES,
                        NfcTrigger.MAX_DURATION_MINUTES,
                    ),
                    maxDailyUses = trigger.nfc.maxDailyUses
                        ?.takeIf { it >= NfcTrigger.MIN_DAILY_USES }
                        ?.coerceIn(NfcTrigger.MIN_DAILY_USES, NfcTrigger.MAX_DAILY_USES),
                    autoLockDays = canonicalAutoLockDays,
                    autoLockTime = trigger.nfc.autoLockTime,
                    autoLockEndTime = trigger.nfc.autoLockEndTime?.takeIf { it != trigger.nfc.autoLockTime },
                    lockSettingsWhileActive = trigger.nfc.lockSettingsWhileActive,
                ),
            )
        }
    }

    /**
     * Trims trigger IDs and names, drops blank entries, normalizes trigger parameters, and
     * deduplicates colliding trimmed IDs in-place (preserving initial slot position while keeping
     * the latest definition).
     */
    fun normalizeTriggersOnly(
        triggers: List<SavedTrigger>,
        reservedBreakGlassTagUid: String? = null,
        reservedBreakGlassBarcodeTag: RegisteredTag.Barcode? = null,
    ): List<SavedTrigger> {
        if (triggers.isEmpty()) return emptyList()
        val byId = LinkedHashMap<String, SavedTrigger>(triggers.size)
        for (saved in triggers) {
            val id = saved.id.trim()
            val name = saved.name.trim()
            if (id.isEmpty() || name.isEmpty()) continue
            byId[id] = SavedTrigger(
                id = id,
                name = name,
                trigger = normalizeProfileTrigger(
                    trigger = saved.trigger,
                    reservedBreakGlassTagUid = reservedBreakGlassTagUid,
                    reservedBreakGlassBarcodeTag = reservedBreakGlassBarcodeTag,
                ),
            )
        }
        return byId.values.toList()
    }

    /**
     * Trims profile IDs, names, and referenced trigger IDs, drops blank entries, deduplicates
     * colliding trimmed IDs in-place, and orders by ascending [CustomProfile.priority].
     */
    fun normalizeProfilesOnly(
        profiles: List<CustomProfile>,
        reservedBreakGlassTagUid: String? = null,
        reservedBreakGlassBarcodeTag: RegisteredTag.Barcode? = null,
    ): List<CustomProfile> {
        if (profiles.isEmpty()) return emptyList()
        val byId = LinkedHashMap<String, CustomProfile>(profiles.size)
        for (profile in profiles) {
            val id = profile.id.trim()
            val name = profile.name.trim()
            if (id.isEmpty() || name.isEmpty()) continue
            val cleanedRules = profile.activationRules.mapNotNull { rule ->
                val ids = rule.triggerIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                if (ids.isNotEmpty()) TriggerRule(ids) else null
            }
            byId[id] = profile.copy(
                id = id,
                name = name,
                activationRules = cleanedRules,
                appRestrictions = RestrictionByteBudget.fitProfileRestrictions(profile.appRestrictions),
                trigger = profile.trigger?.let {
                    normalizeProfileTrigger(
                        trigger = it,
                        reservedBreakGlassTagUid = reservedBreakGlassTagUid,
                        reservedBreakGlassBarcodeTag = reservedBreakGlassBarcodeTag,
                    )
                },
            )
        }
        return byId.values.sortedBy { it.priority }
    }

    /**
     * Normalizes [triggers] and [profiles] and migrates legacy v0.1 inline [CustomProfile.trigger]
     * definitions (when [CustomProfile.activationRules] is empty) into synthesized [SavedTrigger]
     * entries (`"trigger-<profile.id>"`) linked via a single-trigger [TriggerRule].
     */
    fun migrateAndNormalizeTriggersAndProfiles(
        triggers: List<SavedTrigger>,
        profiles: List<CustomProfile>,
        reservedBreakGlassTagUid: String? = null,
        reservedBreakGlassBarcodeTag: RegisteredTag.Barcode? = null,
    ): Pair<List<SavedTrigger>, List<CustomProfile>> {
        val triggersList = normalizeTriggersOnly(
            triggers = triggers,
            reservedBreakGlassTagUid = reservedBreakGlassTagUid,
            reservedBreakGlassBarcodeTag = reservedBreakGlassBarcodeTag,
        ).toMutableList()
        val existingTriggerIds = triggersList.mapTo(HashSet()) { it.id }
        val sortedProfiles = normalizeProfilesOnly(
            profiles = profiles,
            reservedBreakGlassTagUid = reservedBreakGlassTagUid,
            reservedBreakGlassBarcodeTag = reservedBreakGlassBarcodeTag,
        )
        val triggersById = triggersList.associateByTo(HashMap()) { it.id }
        val migratedProfiles = sortedProfiles.map { profile ->
            val inlineTrigger = profile.trigger
            val withMigratedRules = if (profile.activationRules.isEmpty() && inlineTrigger != null) {
                val migratedTriggerId = "trigger-${profile.id}"
                if (existingTriggerIds.add(migratedTriggerId)) {
                    val saved = SavedTrigger(
                        id = migratedTriggerId,
                        name = profile.name,
                        trigger = inlineTrigger,
                    )
                    triggersList.add(saved)
                    triggersById[migratedTriggerId] = saved
                }
                profile.copy(
                    activationRules = listOf(TriggerRule(listOf(migratedTriggerId))),
                )
            } else {
                profile
            }
            val singleNfcRules = withMigratedRules.activationRules.mapNotNull { rule ->
                var hasSeenNfc = false
                val filteredIds = rule.triggerIds.filter { tid ->
                    val isNfc = triggersById[tid]?.trigger is ProfileTrigger.Nfc
                    if (!isNfc) {
                        true
                    } else if (!hasSeenNfc) {
                        hasSeenNfc = true
                        true
                    } else {
                        false
                    }
                }
                if (filteredIds.isNotEmpty()) TriggerRule(filteredIds) else null
            }
            if (singleNfcRules == withMigratedRules.activationRules) {
                withMigratedRules
            } else {
                withMigratedRules.copy(activationRules = singleNfcRules)
            }
        }
        return triggersList to migratedProfiles
    }

    /**
     * Produces an export-safe [StagedSettingsSnapshot] guaranteed free of dangling trigger IDs so
     * user-exported backups always re-import cleanly via `ConfigBackupCodec.decode`.
     */
    fun sanitizeSnapshotForExport(snapshot: StagedSettingsSnapshot): StagedSettingsSnapshot {
        val normalized = normalizeStagedSnapshot(snapshot, runtimeGeneralSource = snapshot.general)
        val knownTriggerIds = normalized.savedTriggers.mapTo(HashSet()) { it.id }
        val cleanedProfiles = normalized.customProfiles.map { profile ->
            if (profile.activationRules.isEmpty()) {
                profile
            } else {
                val validRules = profile.activationRules.mapNotNull { rule ->
                    val validIds = rule.triggerIds.filter { it in knownTriggerIds }
                    if (validIds.isNotEmpty()) TriggerRule(validIds) else null
                }
                if (validRules.isEmpty()) {
                    profile.copy(enabled = false, trigger = null, activationRules = emptyList())
                } else if (validRules != profile.activationRules) {
                    profile.copy(activationRules = validRules)
                } else {
                    profile
                }
            }
        }
        return normalized.copy(customProfiles = cleanedProfiles)
    }

    /**
     * Canonicalizes a [StagedSettingsSnapshot] (including legacy inline-trigger migration so staged
     * snapshots behave identically to live settings) and syncs immediate runtime flags from
     * [runtimeGeneralSource].
     */
    fun normalizeUrlLists(lists: List<SavedUrlList>): List<SavedUrlList> {
        if (lists.isEmpty()) return emptyList()
        val byId = LinkedHashMap<String, SavedUrlList>(minOf(lists.size, AppRestrictionLimits.MAX_URL_LISTS))
        var totalEntries = 0
        for (rawList in lists) {
            val id = rawList.id.trim()
            val name = rawList.name.trim()
            if (id.isEmpty() || id.length > AppRestrictionLimits.MAX_ID_CHARS) continue
            if (name.isEmpty() || name.length > AppRestrictionLimits.MAX_NAME_CHARS) continue
            if (id !in byId && byId.size >= AppRestrictionLimits.MAX_URL_LISTS) continue
            val seenEntries = LinkedHashSet<String>()
            val cleanedEntries = ArrayList<String>()
            for (rawEntry in rawList.entries) {
                val entry = rawEntry.trim()
                if (entry.isEmpty() || entry.length > AppRestrictionLimits.MAX_URL_ENTRY_CHARS) continue
                if (AppRestrictionDenylist.isUrlEntryDenylisted(entry)) continue
                if (!seenEntries.add(entry)) continue
                if (cleanedEntries.size >= AppRestrictionLimits.MAX_ENTRIES_PER_URL_LIST) break
                if (totalEntries >= AppRestrictionLimits.MAX_TOTAL_URL_ENTRIES) break
                cleanedEntries.add(entry)
                totalEntries++
            }
            byId[id] = SavedUrlList(id = id, name = name, entries = cleanedEntries)
        }
        return RestrictionByteBudget.fitUrlLists(byId.values.toList())
    }

    fun normalizeStagedSnapshot(
        snapshot: StagedSettingsSnapshot,
        runtimeGeneralSource: GeneralSettings = snapshot.general,
    ): StagedSettingsSnapshot {
        val normalizedGen = normalizeGeneral(snapshot.general).withRuntimeFlagsFrom(runtimeGeneralSource)
        val (migratedTriggers, migratedProfiles) = migrateAndNormalizeTriggersAndProfiles(
            triggers = snapshot.savedTriggers,
            profiles = snapshot.customProfiles,
            reservedBreakGlassTagUid = normalizedGen.normalizedBreakGlassTagUid(),
            reservedBreakGlassBarcodeTag = normalizedGen.normalizedBreakGlassBarcodeTag(),
        )
        return StagedSettingsSnapshot(
            general = normalizedGen,
            baseProfile = normalizeBaseProfile(snapshot.baseProfile),
            customProfiles = migratedProfiles,
            savedTriggers = migratedTriggers,
            savedUrlLists = normalizeUrlLists(snapshot.savedUrlLists),
        )
    }

    fun normalizeNfcLatches(latches: Map<String, NfcLatchState>): Map<String, NfcLatchState> {
        if (latches.isEmpty()) return emptyMap()
        val map = LinkedHashMap<String, NfcLatchState>(latches.size)
        for (latch in latches.values) {
            val triggerId = latch.triggerId.trim()
            if (triggerId.isEmpty()) continue
            val normalizedUid = latch.latchedByTagUid
                ?.let(RegisteredTag::normalizeLatchedTagKey)
            map[triggerId] = latch.copy(
                triggerId = triggerId,
                latchedByTagUid = normalizedUid,
            )
        }
        return map
    }

    fun normalizeNfcDailyUsage(dailyUsage: Map<String, NfcDailyUsage>): Map<String, NfcDailyUsage> {
        if (dailyUsage.isEmpty()) return emptyMap()
        val map = LinkedHashMap<String, NfcDailyUsage>(dailyUsage.size)
        for ((rawTriggerId, usage) in dailyUsage) {
            val triggerId = rawTriggerId.trim()
            if (triggerId.isNotEmpty() && usage.localDate.isNotBlank() && usage.tapCount > 0) {
                map[triggerId] = usage
            }
        }
        return map
    }

    fun normalizeNfcAutoLockHandledCycles(cycles: Map<String, String>): Map<String, String> {
        if (cycles.isEmpty()) return emptyMap()
        val map = LinkedHashMap<String, String>(cycles.size)
        for ((rawId, rawCycleKey) in cycles) {
            val id = rawId.trim()
            val cycleKey = rawCycleKey.trim()
            if (id.isNotEmpty() && cycleKey.isNotEmpty()) {
                map[id] = cycleKey
            }
        }
        return map
    }

    fun normalizeDpcSuspendedPackages(packages: Set<String>): Set<String> {
        if (packages.isEmpty()) return emptySet()
        return packages.asSequence().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }

    fun normalizeSettings(raw: DryToastSettings): DryToastSettings {
        val normalizedGen = normalizeGeneral(raw.general)
        val (migratedTriggers, migratedProfiles) = migrateAndNormalizeTriggersAndProfiles(
            triggers = raw.savedTriggers,
            profiles = raw.customProfiles,
            reservedBreakGlassTagUid = normalizedGen.normalizedBreakGlassTagUid(),
            reservedBreakGlassBarcodeTag = normalizedGen.normalizedBreakGlassBarcodeTag(),
        )
        val normalizedShadow = raw.stagedShadow?.let { shadow ->
            normalizeStagedSnapshot(
                snapshot = shadow,
                runtimeGeneralSource = normalizedGen,
            )
        }
        val base = raw.copy(
            general = normalizedGen,
            baseProfile = normalizeBaseProfile(raw.baseProfile),
            customProfiles = migratedProfiles,
            savedTriggers = migratedTriggers,
            savedUrlLists = normalizeUrlLists(raw.savedUrlLists),
            nfcLatches = normalizeNfcLatches(raw.nfcLatches),
            nfcDailyUsage = normalizeNfcDailyUsage(raw.nfcDailyUsage),
            nfcAutoLockHandledCycles = normalizeNfcAutoLockHandledCycles(raw.nfcAutoLockHandledCycles),
            dpcSuspendedPackages = normalizeDpcSuspendedPackages(raw.dpcSuspendedPackages),
            dpcRestrictedPackages = normalizeDpcSuspendedPackages(raw.dpcRestrictedPackages),
            breakGlassUntilEpochMillis = raw.breakGlassUntilEpochMillis?.takeIf { it > 0L },
            stagedShadow = null,
        )
        return if (normalizedShadow != null && !base.hasSameConfigurationAs(normalizedShadow)) {
            base.copy(stagedShadow = normalizedShadow)
        } else {
            base
        }
    }

    /**
     * Reconciles active [nfcLatches] and [nfcDailyUsage] against an updated live [savedTriggers]
     * list (dropping latches/usage for deleted or non-NFC triggers and clamping active timed-session
     * deadlines when a trigger's mode or duration changes).
     */
    fun reconcileLatchesAndUsageForTriggers(
        nfcLatches: Map<String, NfcLatchState>,
        nfcDailyUsage: Map<String, NfcDailyUsage>,
        savedTriggers: List<SavedTrigger>,
    ): Pair<Map<String, NfcLatchState>, Map<String, NfcDailyUsage>> {
        if (nfcLatches.isEmpty() && nfcDailyUsage.isEmpty()) {
            return nfcLatches to nfcDailyUsage
        }
        val triggersById = savedTriggers.associateBy { it.id }
        val reconciledLatches = if (nfcLatches.isNotEmpty()) {
            val map = LinkedHashMap<String, NfcLatchState>()
            for ((triggerId, existingLatch) in nfcLatches) {
                val nfcSpec = (triggersById[triggerId]?.trigger as? ProfileTrigger.Nfc)?.nfc ?: continue
                val reconciled = existingLatch.reconcileWith(nfcSpec, nowEpochMillis = Long.MIN_VALUE) ?: continue
                map[triggerId] = reconciled
            }
            map
        } else {
            nfcLatches
        }
        val prunedUsage = if (nfcDailyUsage.isNotEmpty()) {
            nfcDailyUsage.filterKeys { it in triggersById }
        } else {
            nfcDailyUsage
        }
        return reconciledLatches to prunedUsage
    }
}
