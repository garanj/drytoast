package com.garan.drytoast.data.settings

import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.FrictionChoice
import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.core.model.GeoTrigger
import com.garan.drytoast.core.model.GeoTriggerMode
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.model.NfcDailyUsage
import com.garan.drytoast.core.model.NfcLatchState
import com.garan.drytoast.core.model.NfcTagEntry
import com.garan.drytoast.core.model.NfcTrigger
import com.garan.drytoast.core.model.NfcTriggerMode
import com.garan.drytoast.core.model.ProfileDefaultRule
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.ScheduleTrigger
import com.garan.drytoast.core.model.StagedSettingsSnapshot
import com.garan.drytoast.core.model.ThemeTint
import com.garan.drytoast.core.model.TimeOfDay
import com.garan.drytoast.core.model.TimeWindow
import com.garan.drytoast.core.model.TriggerRule
import com.garan.drytoast.core.restrictions.RestrictionsJson
import com.garan.drytoast.core.settings.SettingsNormalizer
import org.json.JSONArray
import org.json.JSONObject

/**
 * Wire-format JSON and flat-map encoders/decoders for [DataStoreSettingsMapper].
 *
 * Preserves 100% backward compatibility with all v0.1–v0.3 DataStore JSON payloads while
 * delegating post-parse normalization to [SettingsNormalizer].
 */
internal object DataStoreSettingsJsonCodec {

    fun serializeStagedSnapshot(snapshot: StagedSettingsSnapshot): String {
        val obj = JSONObject()
        obj.put("showUnlocks", snapshot.general.showUnlocks)
        obj.put("showRest", snapshot.general.showRest)
        obj.put("showDialerIcon", snapshot.general.showDialerIcon)
        obj.put("showHelpIcon", snapshot.general.showHelpIcon)
        obj.put("showSettingsIcon", snapshot.general.showSettingsIcon)
        obj.put("showAppShortcutsInSearch", snapshot.general.showAppShortcutsInSearch)
        obj.put("requireFullTyping", snapshot.general.requireFullTypingOfGuardedApps)
        obj.put("requireReboot", snapshot.general.requireRebootForSettingsChange)
        obj.put("guardedSessionGraceMinutes", snapshot.general.guardedSessionGraceMinutes)
        obj.put("blockNewAppInstalls", snapshot.general.blockNewAppInstalls)
        obj.put("hardenedOwnerName", snapshot.general.effectiveHardenedOwnerName())
        obj.put("hardenedLockScreenInfo", snapshot.general.hardenedLockScreenInfo.trim())
        obj.put("breakGlassTagUid", snapshot.general.normalizedBreakGlassTagUid().orEmpty())
        obj.put("breakGlassDurationMinutes", snapshot.general.breakGlassDurationMinutes)
        obj.put("defaultFriction", snapshot.baseProfile.defaultFriction.name)
        obj.put("quickActions", serializeQuickActions(snapshot.baseProfile.quickActions))
        obj.put("appAssignments", serializeAppAssignments(snapshot.baseProfile.appAssignments))
        obj.put(
            "baseAppRestrictions",
            RestrictionsJson.encodeBaseRestrictions(snapshot.baseProfile.appRestrictions),
        )
        obj.put("customProfiles", serializeCustomProfiles(snapshot.customProfiles))
        obj.put("savedTriggers", serializeSavedTriggers(snapshot.savedTriggers))
        obj.put("savedUrlLists", RestrictionsJson.encodeUrlLists(snapshot.savedUrlLists))
        return obj.toString()
    }

    fun deserializeStagedSnapshot(raw: String, runtimeGeneralSource: GeneralSettings): StagedSettingsSnapshot? {
        if (raw.isBlank()) return null
        return runCatching {
            val obj = JSONObject(raw)
            val defaultFriction = runCatching {
                FrictionChoice.valueOf(
                    obj.optString("defaultFriction", FrictionChoice.CARET_TRACING.name),
                )
            }.getOrDefault(FrictionChoice.CARET_TRACING)
            val savedUrlLists = RestrictionsJson.decodeUrlLists(
                raw = obj.optString("savedUrlLists", ""),
                strict = false,
            )
            val knownUrlListIds = savedUrlLists.mapTo(HashSet()) { it.id }
            val parsed = StagedSettingsSnapshot(
                general = GeneralSettings(
                    showUnlocks = obj.optBoolean("showUnlocks", false),
                    showRest = obj.optBoolean("showRest", false),
                    showDialerIcon = obj.optBoolean("showDialerIcon", true),
                    showHelpIcon = obj.optBoolean("showHelpIcon", true),
                    showSettingsIcon = obj.optBoolean("showSettingsIcon", true),
                    showAppShortcutsInSearch = obj.optBoolean("showAppShortcutsInSearch", true),
                    requireFullTypingOfGuardedApps = obj.optBoolean("requireFullTyping", false),
                    requireRebootForSettingsChange = obj.optBoolean("requireReboot", false),
                    guardedSessionGraceMinutes = obj.optInt(
                        "guardedSessionGraceMinutes",
                        GeneralSettings.DEFAULT_GUARDED_SESSION_GRACE_MINUTES,
                    ),
                    blockNewAppInstalls = obj.optBoolean("blockNewAppInstalls", false),
                    hardenedOwnerName = obj.optString(
                        "hardenedOwnerName",
                        GeneralSettings.DEFAULT_HARDENED_OWNER_NAME,
                    ),
                    hardenedLockScreenInfo = obj.optString("hardenedLockScreenInfo", ""),
                    breakGlassTagUid = obj.optString("breakGlassTagUid", ""),
                    breakGlassDurationMinutes = obj.optInt(
                        "breakGlassDurationMinutes",
                        GeneralSettings.DEFAULT_BREAK_GLASS_DURATION_MINUTES,
                    ),
                ),
                baseProfile = BaseProfileSettings(
                    defaultFriction = defaultFriction,
                    appAssignments = deserializeAppAssignments(obj.optString("appAssignments", "")),
                    quickActions = deserializeQuickActions(obj.optString("quickActions", "")),
                    appRestrictions = RestrictionsJson.decodeBaseRestrictions(
                        raw = obj.optString("baseAppRestrictions", ""),
                        knownUrlListIds = knownUrlListIds,
                        strict = false,
                    ),
                ),
                customProfiles = deserializeCustomProfiles(
                    raw = obj.optString("customProfiles", ""),
                    knownUrlListIds = knownUrlListIds,
                ),
                savedTriggers = deserializeSavedTriggers(obj.optString("savedTriggers", "")),
                savedUrlLists = savedUrlLists,
            )
            SettingsNormalizer.normalizeStagedSnapshot(
                snapshot = parsed,
                runtimeGeneralSource = runtimeGeneralSource,
            )
        }.getOrNull()
    }

    fun serializeQuickActions(quickActions: List<InstalledApp>): String {
        if (quickActions.isEmpty()) return ""
        val jsonArray = JSONArray()
        for (app in quickActions) {
            val obj = JSONObject()
            obj.put("component", app.component.flattenToString())
            obj.put("label", app.label)
            if (app.shortcutId != null) {
                obj.put("shortcutId", app.shortcutId)
                obj.put("parentAppLabel", app.parentAppLabel)
            }
            jsonArray.put(obj)
        }
        return jsonArray.toString()
    }

    fun deserializeQuickActions(raw: String): List<InstalledApp> {
        if (raw.isBlank()) return emptyList()
        val jsonArray = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val parsed = ArrayList<InstalledApp>(jsonArray.length())
        for (i in 0 until jsonArray.length()) {
            runCatching {
                val obj = jsonArray.optJSONObject(i) ?: return@runCatching
                val compStr = obj.optString("component", "")
                val label = obj.optString("label", "")
                if (compStr.isBlank() || label.isBlank()) return@runCatching
                val component = ComponentKey.fromFlatString(compStr)
                val shortcutId = obj.optString("shortcutId", "").trim().ifEmpty { null }
                val parentAppLabel = if (shortcutId != null) {
                    obj.optString("parentAppLabel", "").trim().ifEmpty { null } ?: return@runCatching
                } else {
                    null
                }
                parsed.add(
                    InstalledApp(
                        component = component,
                        label = label,
                        shortcutId = shortcutId,
                        parentAppLabel = parentAppLabel,
                    ),
                )
            }
        }
        return SettingsNormalizer.normalizeQuickActions(parsed)
    }

    fun serializeAppAssignments(assignments: Map<ComponentKey, AppAssignment>): String =
        assignments.entries.joinToString("\n") { (key, assignment) ->
            val assignmentStr = when (assignment) {
                is AppAssignment.Standard -> "S"
                is AppAssignment.Blocked -> "B"
                is AppAssignment.Guarded -> {
                    val override = assignment.frictionOverride
                    if (override != null) "G:${override.name}" else "G"
                }
            }
            "${key.flattenToString()}=$assignmentStr"
        }

    fun deserializeAppAssignments(raw: String): Map<ComponentKey, AppAssignment> {
        if (raw.isBlank()) return emptyMap()
        val map = LinkedHashMap<ComponentKey, AppAssignment>()
        raw.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isNotEmpty()) {
                val eqIndex = trimmed.indexOf('=')
                if (eqIndex > 0) {
                    val keyStr = trimmed.substring(0, eqIndex)
                    val valStr = trimmed.substring(eqIndex + 1)
                    val key = runCatching { ComponentKey.fromFlatString(keyStr) }.getOrNull()
                    if (key != null) {
                        val assignment = when {
                            valStr == "S" -> AppAssignment.Standard
                            valStr == "B" -> AppAssignment.Blocked
                            valStr == "G" -> AppAssignment.Guarded(null)
                            valStr.startsWith("G:") -> {
                                val choice = runCatching { FrictionChoice.valueOf(valStr.substring(2)) }.getOrNull()
                                AppAssignment.Guarded(choice)
                            }
                            else -> null
                        }
                        if (assignment != null) {
                            map[key] = assignment
                        }
                    }
                }
            }
        }
        return map
    }

    fun serializeSavedTriggers(triggers: List<SavedTrigger>): String {
        val jsonArray = JSONArray()
        for (saved in triggers) {
            val obj = JSONObject()
            obj.put("id", saved.id)
            obj.put("name", saved.name)
            obj.put("trigger", serializeProfileTrigger(saved.trigger))
            jsonArray.put(obj)
        }
        return jsonArray.toString()
    }

    fun deserializeSavedTriggers(raw: String): List<SavedTrigger> {
        if (raw.isBlank()) return emptyList()
        val jsonArray = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val list = ArrayList<SavedTrigger>(jsonArray.length())
        for (i in 0 until jsonArray.length()) {
            runCatching {
                val obj = jsonArray.optJSONObject(i) ?: return@runCatching
                val id = obj.optString("id", "").trim()
                val name = obj.optString("name", "").trim()
                if (id.isEmpty() || name.isEmpty()) return@runCatching
                val trigger = if (obj.has("trigger") && !obj.isNull("trigger")) {
                    deserializeProfileTrigger(obj.optJSONObject("trigger")) ?: return@runCatching
                } else {
                    ProfileTrigger.Schedule()
                }
                list.add(SavedTrigger(id = id, name = name, trigger = trigger))
            }
        }
        return SettingsNormalizer.normalizeTriggersOnly(list)
    }

    fun serializeNfcLatches(latches: Map<String, NfcLatchState>): String {
        if (latches.isEmpty()) return ""
        val jsonArray = JSONArray()
        for (latch in latches.values) {
            val obj = JSONObject()
            obj.put("triggerId", latch.triggerId)
            obj.put("latchedAtEpochMillis", latch.latchedAtEpochMillis)
            if (latch.expiresAtEpochMillis != null) {
                obj.put("expiresAtEpochMillis", latch.expiresAtEpochMillis)
            }
            if (latch.latchedByTagUid != null) {
                obj.put("latchedByTagUid", latch.latchedByTagUid)
            }
            if (latch.cycleAnchorEpochMillis != null) {
                obj.put("cycleAnchorEpochMillis", latch.cycleAnchorEpochMillis)
            }
            if (latch.autoLockCycleKey != null) {
                obj.put("autoLockCycleKey", latch.autoLockCycleKey)
            }
            if (latch.settingsLockCleared) {
                obj.put("settingsLockCleared", true)
            }
            if (!latch.isEnforcingProfile) {
                obj.put("isEnforcingProfile", false)
            }
            jsonArray.put(obj)
        }
        return jsonArray.toString()
    }

    fun deserializeNfcLatches(raw: String): Map<String, NfcLatchState> {
        if (raw.isBlank()) return emptyMap()
        val jsonArray = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyMap()
        val map = LinkedHashMap<String, NfcLatchState>()
        for (i in 0 until jsonArray.length()) {
            runCatching {
                val obj = jsonArray.optJSONObject(i) ?: return@runCatching
                val triggerId = obj.optString("triggerId", "").trim()
                if (triggerId.isEmpty()) return@runCatching
                val latchedAt = obj.optLong("latchedAtEpochMillis", 0L)
                val expiresAt = if (obj.has("expiresAtEpochMillis") && !obj.isNull("expiresAtEpochMillis")) {
                    obj.getLong("expiresAtEpochMillis")
                } else {
                    null
                }
                val latchedByTagUid = if (obj.has("latchedByTagUid") && !obj.isNull("latchedByTagUid")) {
                    NfcTagEntry.normalizeUid(obj.optString("latchedByTagUid", "")).ifBlank { null }
                } else {
                    null
                }
                val cycleAnchor = if (obj.has("cycleAnchorEpochMillis") && !obj.isNull("cycleAnchorEpochMillis")) {
                    obj.getLong("cycleAnchorEpochMillis")
                } else {
                    null
                }
                val autoLockCycleKey = if (obj.has("autoLockCycleKey") && !obj.isNull("autoLockCycleKey")) {
                    obj.optString("autoLockCycleKey", "").trim().ifEmpty { null }
                } else {
                    null
                }
                map[triggerId] = NfcLatchState(
                    triggerId = triggerId,
                    latchedAtEpochMillis = latchedAt,
                    expiresAtEpochMillis = expiresAt,
                    latchedByTagUid = latchedByTagUid,
                    cycleAnchorEpochMillis = cycleAnchor,
                    autoLockCycleKey = autoLockCycleKey,
                    settingsLockCleared = obj.optBoolean("settingsLockCleared", false),
                    isEnforcingProfile = obj.optBoolean("isEnforcingProfile", true),
                )
            }
        }
        return SettingsNormalizer.normalizeNfcLatches(map)
    }

    fun serializeNfcDailyUsage(dailyUsage: Map<String, NfcDailyUsage>): String {
        if (dailyUsage.isEmpty()) return ""
        val jsonArray = JSONArray()
        for ((triggerId, usage) in dailyUsage) {
            if (triggerId.isBlank() || usage.localDate.isBlank() || usage.tapCount <= 0) continue
            val obj = JSONObject()
            obj.put("triggerId", triggerId)
            obj.put("localDate", usage.localDate)
            obj.put("tapCount", usage.tapCount)
            jsonArray.put(obj)
        }
        return jsonArray.toString()
    }

    fun deserializeNfcDailyUsage(raw: String): Map<String, NfcDailyUsage> {
        if (raw.isBlank()) return emptyMap()
        val jsonArray = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyMap()
        val map = LinkedHashMap<String, NfcDailyUsage>()
        for (i in 0 until jsonArray.length()) {
            runCatching {
                val obj = jsonArray.optJSONObject(i) ?: return@runCatching
                val triggerId = obj.optString("triggerId", "").trim()
                val localDate = obj.optString("localDate", "")
                val tapCount = obj.optInt("tapCount", 0)
                if (triggerId.isNotEmpty() && localDate.isNotBlank() && tapCount > 0) {
                    map[triggerId] = NfcDailyUsage(localDate = localDate, tapCount = tapCount)
                }
            }
        }
        return SettingsNormalizer.normalizeNfcDailyUsage(map)
    }

    fun serializeNfcAutoLockHandledCycles(cycles: Map<String, String>): String {
        if (cycles.isEmpty()) return ""
        val jsonArray = JSONArray()
        for ((triggerId, cycleKey) in cycles) {
            if (triggerId.isBlank() || cycleKey.isBlank()) continue
            val obj = JSONObject()
            obj.put("triggerId", triggerId)
            obj.put("cycleKey", cycleKey)
            jsonArray.put(obj)
        }
        return jsonArray.toString()
    }

    fun deserializeNfcAutoLockHandledCycles(raw: String): Map<String, String> {
        if (raw.isBlank()) return emptyMap()
        val jsonArray = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyMap()
        val map = LinkedHashMap<String, String>()
        for (i in 0 until jsonArray.length()) {
            runCatching {
                val obj = jsonArray.optJSONObject(i) ?: return@runCatching
                val triggerId = obj.optString("triggerId", "").trim()
                val cycleKey = obj.optString("cycleKey", "").trim()
                if (triggerId.isNotEmpty() && cycleKey.isNotEmpty()) {
                    map[triggerId] = cycleKey
                }
            }
        }
        return SettingsNormalizer.normalizeNfcAutoLockHandledCycles(map)
    }

    fun serializeCustomProfiles(profiles: List<CustomProfile>): String {
        val jsonArray = JSONArray()
        for (profile in profiles) {
            val obj = JSONObject()
            obj.put("id", profile.id)
            obj.put("name", profile.name)
            obj.put("enabled", profile.enabled)
            obj.put("priority", profile.priority)
            obj.put("colorIndex", profile.colorIndex)
            obj.put("defaultRule", profile.defaultRule.name)
            profile.frictionOverride?.let { obj.put("frictionOverride", it.name) }
            profile.themeTintOverride?.let { obj.put("themeTintOverride", it.name) }

            val rulesArray = JSONArray()
            for (rule in profile.activationRules) {
                val ruleIdsArray = JSONArray()
                rule.triggerIds.forEach { ruleIdsArray.put(it) }
                rulesArray.put(ruleIdsArray)
            }
            obj.put("activationRules", rulesArray)
            profile.trigger?.let { obj.put("trigger", serializeProfileTrigger(it)) }
            obj.put("appAssignments", serializeAppAssignments(profile.appAssignments))
            val encodedRestrictions = RestrictionsJson.encodeProfileRestrictions(profile.appRestrictions)
            if (encodedRestrictions.isNotEmpty()) {
                obj.put("appRestrictions", encodedRestrictions)
            }
            jsonArray.put(obj)
        }
        return jsonArray.toString()
    }

    fun deserializeCustomProfiles(raw: String, knownUrlListIds: Set<String> = emptySet()): List<CustomProfile> {
        if (raw.isBlank()) return emptyList()
        val jsonArray = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val list = ArrayList<CustomProfile>(jsonArray.length())
        for (i in 0 until jsonArray.length()) {
            runCatching {
                val obj = jsonArray.optJSONObject(i) ?: return@runCatching
                val id = obj.optString("id", "").trim()
                val name = obj.optString("name", "").trim()
                if (id.isEmpty() || name.isEmpty()) return@runCatching
                val defaultRule = if (obj.has("defaultRule")) {
                    runCatching { ProfileDefaultRule.valueOf(obj.getString("defaultRule")) }
                        .getOrDefault(ProfileDefaultRule.FALLTHROUGH)
                } else {
                    ProfileDefaultRule.FALLTHROUGH
                }
                val frictionOverride = if (obj.has("frictionOverride")) {
                    runCatching { FrictionChoice.valueOf(obj.getString("frictionOverride")) }.getOrNull()
                } else {
                    null
                }
                val themeTintOverride = if (obj.has("themeTintOverride")) {
                    runCatching { ThemeTint.valueOf(obj.getString("themeTintOverride")) }.getOrNull()
                } else {
                    null
                }

                val activationRules = ArrayList<TriggerRule>()
                val rulesArray = obj.optJSONArray("activationRules")
                if (rulesArray != null) {
                    for (r in 0 until rulesArray.length()) {
                        val ruleIdsArray = rulesArray.optJSONArray(r)
                        if (ruleIdsArray != null) {
                            val triggerIds = ArrayList<String>()
                            for (t in 0 until ruleIdsArray.length()) {
                                val triggerId = ruleIdsArray.optString(t).trim()
                                if (triggerId.isNotEmpty()) {
                                    triggerIds.add(triggerId)
                                }
                            }
                            if (triggerIds.isNotEmpty()) {
                                activationRules.add(TriggerRule(triggerIds))
                            }
                        }
                    }
                }

                list.add(
                    CustomProfile(
                        id = id,
                        name = name,
                        enabled = obj.optBoolean("enabled", true),
                        priority = obj.optInt("priority", i),
                        activationRules = activationRules,
                        trigger = runCatching {
                            deserializeProfileTrigger(obj.optJSONObject("trigger"))
                        }.getOrNull(),
                        appAssignments = deserializeAppAssignments(obj.optString("appAssignments", "")),
                        appRestrictions = RestrictionsJson.decodeProfileRestrictions(
                            raw = obj.optString("appRestrictions", ""),
                            knownUrlListIds = knownUrlListIds,
                            strict = false,
                        ),
                        defaultRule = defaultRule,
                        frictionOverride = frictionOverride,
                        colorIndex = obj.optInt("colorIndex", i % CustomProfile.PALETTE_SIZE),
                        themeTintOverride = themeTintOverride,
                    ),
                )
            }
        }
        return SettingsNormalizer.normalizeProfilesOnly(list)
    }

    private fun serializeProfileTrigger(trigger: ProfileTrigger): JSONObject {
        val triggerObj = JSONObject()
        when (trigger) {
            is ProfileTrigger.Schedule -> {
                val schedule = trigger.schedule
                triggerObj.put("type", "SCHEDULE")
                triggerObj.put("sameScheduleEveryDay", schedule.sameScheduleEveryDay)
                val dailyWindowsObj = JSONObject()
                schedule.dailyWindows.forEach { (day, window) ->
                    val windowObj = JSONObject()
                    windowObj.put("startHour", window.startTime.hour)
                    windowObj.put("startMinute", window.startTime.minute)
                    windowObj.put("endHour", window.endTime.hour)
                    windowObj.put("endMinute", window.endTime.minute)
                    dailyWindowsObj.put(day.name, windowObj)
                }
                triggerObj.put("dailyWindows", dailyWindowsObj)

                val daysArray = JSONArray()
                schedule.days.forEach { daysArray.put(it.name) }
                triggerObj.put("days", daysArray)
                triggerObj.put("startHour", schedule.startTime.hour)
                triggerObj.put("startMinute", schedule.startTime.minute)
                triggerObj.put("endHour", schedule.endTime.hour)
                triggerObj.put("endMinute", schedule.endTime.minute)
            }
            is ProfileTrigger.Geo -> {
                val geo = trigger.geo
                triggerObj.put("type", "GEO")
                triggerObj.put("latitude", geo.latitude)
                triggerObj.put("longitude", geo.longitude)
                triggerObj.put("radiusMeters", geo.radiusMeters)
                triggerObj.put("mode", geo.mode.name)
            }
            is ProfileTrigger.Nfc -> {
                val nfc = trigger.nfc
                triggerObj.put("type", "NFC")
                triggerObj.put("mode", nfc.mode.name)
                triggerObj.put("durationMinutes", nfc.durationMinutes)
                if (nfc.maxDailyUses != null) {
                    triggerObj.put("maxDailyUses", nfc.maxDailyUses)
                }
                val autoLockDaysArray = JSONArray()
                nfc.autoLockDays.forEach { autoLockDaysArray.put(it.name) }
                triggerObj.put("autoLockDays", autoLockDaysArray)
                triggerObj.put("autoLockHour", nfc.autoLockTime.hour)
                triggerObj.put("autoLockMinute", nfc.autoLockTime.minute)
                if (nfc.autoLockSafetyMinutes != null) {
                    triggerObj.put("autoLockSafetyMinutes", nfc.autoLockSafetyMinutes)
                    triggerObj.put("autoLockTagOnly", false)
                } else {
                    triggerObj.put("autoLockTagOnly", true)
                }
                triggerObj.put("lockSettingsWhileActive", nfc.lockSettingsWhileActive)
                val tagsArray = JSONArray()
                for (tag in nfc.tags) {
                    val tagObj = JSONObject()
                    tagObj.put("uid", tag.normalizedUid)
                    tagObj.put("label", tag.label)
                    tagsArray.put(tagObj)
                }
                triggerObj.put("tags", tagsArray)
            }
        }
        return triggerObj
    }

    private fun deserializeProfileTrigger(triggerObj: JSONObject?): ProfileTrigger? {
        if (triggerObj == null) return null
        val parsed = when (triggerObj.optString("type")) {
            "SCHEDULE" -> {
                val sameScheduleEveryDay = triggerObj.optBoolean("sameScheduleEveryDay", true)
                val dailyWindowsObj = triggerObj.optJSONObject("dailyWindows")
                if (dailyWindowsObj != null) {
                    val dailyWindows = LinkedHashMap<DayOfWeek, TimeWindow>()
                    val keys = dailyWindowsObj.keys()
                    while (keys.hasNext()) {
                        val dayKey = keys.next()
                        val day = runCatching { DayOfWeek.valueOf(dayKey) }.getOrNull()
                        val windowObj = dailyWindowsObj.optJSONObject(dayKey)
                        if (day != null && windowObj != null) {
                            dailyWindows[day] = TimeWindow(
                                startTime = TimeOfDay(
                                    windowObj.optInt("startHour", 9),
                                    windowObj.optInt("startMinute", 0),
                                ),
                                endTime = TimeOfDay(
                                    windowObj.optInt("endHour", 17),
                                    windowObj.optInt("endMinute", 0),
                                ),
                            )
                        }
                    }
                    ProfileTrigger.Schedule(
                        ScheduleTrigger(
                            dailyWindows = dailyWindows,
                            sameScheduleEveryDay = sameScheduleEveryDay,
                        ),
                    )
                } else {
                    val daysArray = triggerObj.optJSONArray("days")
                    val days = LinkedHashSet<DayOfWeek>()
                    if (daysArray != null) {
                        for (j in 0 until daysArray.length()) {
                            runCatching { DayOfWeek.valueOf(daysArray.getString(j)) }
                                .getOrNull()
                                ?.let { days.add(it) }
                        }
                    }
                    ProfileTrigger.Schedule(
                        ScheduleTrigger(
                            days = days,
                            startTime = TimeOfDay(
                                triggerObj.optInt("startHour", 9),
                                triggerObj.optInt("startMinute", 0),
                            ),
                            endTime = TimeOfDay(
                                triggerObj.optInt("endHour", 17),
                                triggerObj.optInt("endMinute", 0),
                            ),
                            sameScheduleEveryDay = sameScheduleEveryDay,
                        ),
                    )
                }
            }
            "GEO" -> {
                val rawLat = triggerObj.optDouble("latitude", Double.NaN)
                val rawLon = triggerObj.optDouble("longitude", Double.NaN)
                require(rawLat.isFinite() && rawLon.isFinite()) {
                    "GeoTrigger coordinates must be finite"
                }
                ProfileTrigger.Geo(
                    GeoTrigger(
                        latitude = rawLat.coerceIn(-90.0, 90.0),
                        longitude = rawLon.coerceIn(-180.0, 180.0),
                        radiusMeters = triggerObj.optInt("radiusMeters", GeoTrigger.DEFAULT_RADIUS_METERS)
                            .coerceAtLeast(1),
                        mode = runCatching {
                            GeoTriggerMode.valueOf(triggerObj.optString("mode", GeoTriggerMode.INSIDE.name))
                        }.getOrDefault(GeoTriggerMode.INSIDE),
                    ),
                )
            }
            "NFC" -> {
                val mode = runCatching {
                    NfcTriggerMode.valueOf(triggerObj.optString("mode", NfcTriggerMode.TOGGLE_ON_TAP.name))
                }.getOrDefault(NfcTriggerMode.TOGGLE_ON_TAP)
                val durationMinutes = triggerObj.optInt("durationMinutes", NfcTrigger.DEFAULT_DURATION_MINUTES)
                    .coerceIn(NfcTrigger.MIN_DURATION_MINUTES, NfcTrigger.MAX_DURATION_MINUTES)
                val maxDailyUses = if (triggerObj.has("maxDailyUses") && !triggerObj.isNull("maxDailyUses")) {
                    triggerObj.optInt("maxDailyUses", 0)
                        .takeIf { it >= NfcTrigger.MIN_DAILY_USES }
                        ?.coerceIn(NfcTrigger.MIN_DAILY_USES, NfcTrigger.MAX_DAILY_USES)
                } else {
                    null
                }
                val tags = ArrayList<NfcTagEntry>()
                val tagsArray = triggerObj.optJSONArray("tags")
                if (tagsArray != null) {
                    for (t in 0 until tagsArray.length()) {
                        val tagObj = tagsArray.optJSONObject(t)
                        if (tagObj != null) {
                            val normalized = NfcTagEntry.normalizeUid(tagObj.optString("uid", ""))
                            if (normalized.isNotBlank()) {
                                tags.add(NfcTagEntry(uid = normalized, label = tagObj.optString("label", "")))
                            }
                        }
                    }
                }
                val autoLockDays = if (triggerObj.has("autoLockDays")) {
                    val arr = triggerObj.optJSONArray("autoLockDays")
                    val set = LinkedHashSet<DayOfWeek>()
                    if (arr != null) {
                        for (d in 0 until arr.length()) {
                            runCatching { DayOfWeek.valueOf(arr.getString(d)) }.getOrNull()?.let { set.add(it) }
                        }
                    }
                    set
                } else {
                    NfcTrigger.DEFAULT_AUTO_LOCK_DAYS
                }
                val autoLockTime = TimeOfDay(
                    triggerObj.optInt("autoLockHour", NfcTrigger.DEFAULT_AUTO_LOCK_TIME.hour).coerceIn(0, 23),
                    triggerObj.optInt("autoLockMinute", NfcTrigger.DEFAULT_AUTO_LOCK_TIME.minute).coerceIn(0, 59),
                )
                val autoLockSafetyMinutes = when {
                    triggerObj.optBoolean("autoLockTagOnly", false) -> null
                    triggerObj.has("autoLockSafetyMinutes") && !triggerObj.isNull("autoLockSafetyMinutes") -> {
                        triggerObj.optInt("autoLockSafetyMinutes", NfcTrigger.DEFAULT_AUTO_LOCK_SAFETY_MINUTES)
                            .coerceIn(
                                NfcTrigger.MIN_AUTO_LOCK_SAFETY_MINUTES,
                                NfcTrigger.MAX_AUTO_LOCK_SAFETY_MINUTES,
                            )
                    }
                    else -> NfcTrigger.DEFAULT_AUTO_LOCK_SAFETY_MINUTES
                }
                val lockSettingsWhileActive = if (triggerObj.has("lockSettingsWhileActive")) {
                    triggerObj.optBoolean("lockSettingsWhileActive", mode == NfcTriggerMode.AUTO_LOCK)
                } else {
                    mode == NfcTriggerMode.AUTO_LOCK
                }
                ProfileTrigger.Nfc(
                    NfcTrigger(
                        tags = tags,
                        mode = mode,
                        durationMinutes = durationMinutes,
                        maxDailyUses = maxDailyUses,
                        autoLockDays = autoLockDays,
                        autoLockTime = autoLockTime,
                        autoLockSafetyMinutes = autoLockSafetyMinutes,
                        lockSettingsWhileActive = lockSettingsWhileActive,
                    ),
                )
            }
            else -> null
        }
        return parsed?.let(SettingsNormalizer::normalizeProfileTrigger)
    }
}
