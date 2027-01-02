package com.garan.drytoast.core.backup

import com.garan.drytoast.core.model.AppAssignment
import com.garan.drytoast.core.model.BarcodeScanButtonVisibility
import com.garan.drytoast.core.model.BarcodeSymbology
import com.garan.drytoast.core.model.BarcodeTagHasher
import com.garan.drytoast.core.model.BaseProfileSettings
import com.garan.drytoast.core.model.ComponentKey
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.FrictionChoice
import com.garan.drytoast.core.model.GeneralSettings
import com.garan.drytoast.core.model.GeoTrigger
import com.garan.drytoast.core.model.GeoTriggerMode
import com.garan.drytoast.core.model.HomeTextAlignment
import com.garan.drytoast.core.model.HomeTextScale
import com.garan.drytoast.core.model.HomeTextWeight
import com.garan.drytoast.core.model.HomeTypeface
import com.garan.drytoast.core.model.HomeVerticalAnchor
import com.garan.drytoast.core.model.InstalledApp
import com.garan.drytoast.core.model.NfcTagEntry
import com.garan.drytoast.core.model.NfcTrigger
import com.garan.drytoast.core.model.NfcTriggerMode
import com.garan.drytoast.core.model.ProfileDefaultRule
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.RegisteredTag
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.model.ScheduleTrigger
import com.garan.drytoast.core.model.StagedSettingsSnapshot
import com.garan.drytoast.core.model.ThemeMode
import com.garan.drytoast.core.model.ThemeTint
import com.garan.drytoast.core.model.TimeOfDay
import com.garan.drytoast.core.model.TimeWindow
import com.garan.drytoast.core.model.TriggerRule
import com.garan.drytoast.core.restrictions.RestrictionsJson
import com.garan.drytoast.core.settings.SettingsNormalizer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

internal class ConfigValidationException(message: String) : IllegalArgumentException(message)

@Serializable
internal data class ConfigBackupEnvelopeDto(
    val format: String? = null,
    val version: Int? = null,
    val encrypted: Boolean = false,
    val config: ConfigPayloadDto? = null,
    val crypto: CryptoEnvelopeDto? = null,
)

@Serializable
internal data class CryptoEnvelopeDto(
    val kdf: String = "",
    val iterations: Int = 0,
    val cipher: String = "",
    val salt: String = "",
    val iv: String = "",
    val ciphertext: String = "",
)

@Serializable
internal data class ConfigPayloadDto(
    val general: GeneralSettingsDto = GeneralSettingsDto(),
    val baseProfile: BaseProfileDto = BaseProfileDto(),
    val customProfiles: List<CustomProfileDto> = emptyList(),
    val savedTriggers: List<SavedTriggerDto> = emptyList(),
    val savedUrlLists: JsonElement? = null,
)

@Serializable
internal data class GeneralSettingsDto(
    val showUnlocks: Boolean = false,
    val showRest: Boolean = false,
    val showDialerIcon: Boolean = true,
    val showHelpIcon: Boolean = true,
    val showSettingsIcon: Boolean = true,
    val showAppShortcutsInSearch: Boolean = true,
    val requireFullTypingOfGuardedApps: Boolean = false,
    val requireRebootForSettingsChange: Boolean = false,
    val guardedSessionGraceMinutes: Int = GeneralSettings.DEFAULT_GUARDED_SESSION_GRACE_MINUTES,
    val blockNewAppInstalls: Boolean = false,
    val hardenedOwnerName: String = GeneralSettings.DEFAULT_HARDENED_OWNER_NAME,
    val hardenedLockScreenInfo: String = "",
    val breakGlassTagUid: String? = null,
    val breakGlassBarcodeTag: BarcodeTagDto? = null,
    val breakGlassDurationMinutes: Int = GeneralSettings.DEFAULT_BREAK_GLASS_DURATION_MINUTES,
    val barcodeScanButtonVisibility: String = BarcodeScanButtonVisibility.AUTO.name,
    val themeMode: String = ThemeMode.DARK.name,
    val themeTint: String = ThemeTint.NEUTRAL.name,
    val homeTextAlignment: String = HomeTextAlignment.START.name,
    val homeVerticalAnchor: String = HomeVerticalAnchor.TOP.name,
    val homeTextScale: String = HomeTextScale.MEDIUM.name,
    val homeTypeface: String = HomeTypeface.SANS.name,
    val homeTextWeight: String = HomeTextWeight.REGULAR.name,
    val homeTextItalic: Boolean = false,
    val showQuickActionNumbers: Boolean = true,
    val showHomeDividers: Boolean = false,
)

@Serializable
internal data class BaseProfileDto(
    val defaultFriction: String = FrictionChoice.CARET_TRACING.name,
    val appAssignments: Map<String, AppAssignmentDto> = emptyMap(),
    val quickActions: List<QuickActionDto> = emptyList(),
    val appRestrictions: JsonElement? = null,
)

@Serializable
internal data class QuickActionDto(
    val component: String,
    val label: String,
    val shortcutId: String? = null,
    val parentAppLabel: String? = null,
)

@Serializable
internal data class AppAssignmentDto(val type: String, val frictionOverride: String? = null)

@Serializable
internal data class CustomProfileDto(
    val id: String,
    val name: String,
    val enabled: Boolean = true,
    val priority: Int = 0,
    val trigger: ProfileTriggerDto? = null,
    val activationRules: List<List<String>> = emptyList(),
    val appAssignments: Map<String, AppAssignmentDto> = emptyMap(),
    val appRestrictions: JsonElement? = null,
    val defaultRule: String = ProfileDefaultRule.FALLTHROUGH.name,
    val frictionOverride: String? = null,
    val colorIndex: Int = 0,
    val themeTintOverride: String? = null,
)

@Serializable
internal data class SavedTriggerDto(val id: String, val name: String, val trigger: ProfileTriggerDto)

@Serializable
internal data class ProfileTriggerDto(
    val type: String,
    val dailyWindows: Map<String, TimeWindowDto>? = null,
    val sameScheduleEveryDay: Boolean? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val radiusMeters: Int? = null,
    val geoMode: String? = null,
    val tags: List<NfcTagDto>? = null,
    val barcodeTags: List<BarcodeTagDto>? = null,
    val nfcMode: String? = null,
    val durationMinutes: Int? = null,
    val maxDailyUses: Int? = null,
    val autoLockDays: List<String>? = null,
    val autoLockHour: Int? = null,
    val autoLockMinute: Int? = null,
    val autoLockEndHour: Int? = null,
    val autoLockEndMinute: Int? = null,
    val autoLockSafetyMinutes: Int? = null,
    val autoLockTagOnly: Boolean? = null,
    val lockSettingsWhileActive: Boolean? = null,
)

@Serializable
internal data class TimeWindowDto(val startHour: Int, val startMinute: Int, val endHour: Int, val endMinute: Int)

@Serializable
internal data class NfcTagDto(val uid: String, val label: String = "")

@Serializable
internal data class BarcodeTagDto(
    val id: String,
    val symbology: String,
    val saltBase64: String,
    val verifierHashBase64: String,
    val maskedTail: String = "",
    val label: String = "",
    val kdfIterations: Int = BarcodeTagHasher.DEFAULT_ITERATIONS,
)

private fun RegisteredTag.Barcode.toDto(): BarcodeTagDto = BarcodeTagDto(
    id = id,
    symbology = symbology.name,
    saltBase64 = saltBase64,
    verifierHashBase64 = verifierHashBase64,
    maskedTail = maskedTail,
    label = label,
    kdfIterations = kdfIterations,
)

private fun BarcodeTagDto.toDomain(field: String): RegisteredTag.Barcode {
    val parsedSymbology = parseEnum<BarcodeSymbology>(symbology, "$field.symbology")
    val tag = try {
        RegisteredTag.Barcode(
            id = id.trim(),
            symbology = parsedSymbology,
            saltBase64 = saltBase64.trim(),
            verifierHashBase64 = verifierHashBase64.trim(),
            maskedTail = maskedTail.trim(),
            label = label.trim(),
            kdfIterations = kdfIterations,
        )
    } catch (e: IllegalArgumentException) {
        throw ConfigValidationException("Invalid $field: ${e.message}")
    }
    if (!BarcodeTagHasher.isValidBase64Verifier(tag)) {
        throw ConfigValidationException("Invalid base64 salt/hash in $field.")
    }
    return tag
}

internal fun StagedSettingsSnapshot.toDto(): ConfigPayloadDto = ConfigPayloadDto(
    general = GeneralSettingsDto(
        showUnlocks = general.showUnlocks,
        showRest = general.showRest,
        showDialerIcon = general.showDialerIcon,
        showHelpIcon = general.showHelpIcon,
        showSettingsIcon = general.showSettingsIcon,
        showAppShortcutsInSearch = general.showAppShortcutsInSearch,
        requireFullTypingOfGuardedApps = general.requireFullTypingOfGuardedApps,
        requireRebootForSettingsChange = general.requireRebootForSettingsChange,
        guardedSessionGraceMinutes = general.guardedSessionGraceMinutes,
        blockNewAppInstalls = general.blockNewAppInstalls,
        hardenedOwnerName = general.effectiveHardenedOwnerName(),
        hardenedLockScreenInfo = general.hardenedLockScreenInfo.trim(),
        breakGlassTagUid = general.normalizedBreakGlassTagUid(),
        breakGlassBarcodeTag = general.normalizedBreakGlassBarcodeTag()?.toDto(),
        breakGlassDurationMinutes = general.breakGlassDurationMinutes,
        barcodeScanButtonVisibility = general.barcodeScanButtonVisibility.name,
        themeMode = general.themeMode.name,
        themeTint = general.themeTint.name,
        homeTextAlignment = general.homeTextAlignment.name,
        homeVerticalAnchor = general.homeVerticalAnchor.name,
        homeTextScale = general.homeTextScale.name,
        homeTypeface = general.homeTypeface.name,
        homeTextWeight = general.homeTextWeight.name,
        homeTextItalic = general.homeTextItalic,
        showQuickActionNumbers = general.showQuickActionNumbers,
        showHomeDividers = general.showHomeDividers,
    ),
    baseProfile = BaseProfileDto(
        defaultFriction = baseProfile.defaultFriction.name,
        appAssignments = baseProfile.appAssignments.entries.associate { (key, value) ->
            key.flattenToString() to value.toDto()
        },
        quickActions = baseProfile.quickActions.map { app ->
            QuickActionDto(
                component = app.component.flattenToString(),
                label = app.label,
                shortcutId = app.shortcutId,
                parentAppLabel = app.parentAppLabel,
            )
        },
        appRestrictions = RestrictionsJson.encodeBaseRestrictions(baseProfile.appRestrictions)
            .takeIf { it.isNotEmpty() }
            ?.let(Json::parseToJsonElement),
    ),
    customProfiles = customProfiles.map { profile ->
        CustomProfileDto(
            id = profile.id,
            name = profile.name,
            enabled = profile.enabled,
            priority = profile.priority,
            trigger = profile.trigger?.toDto(),
            activationRules = profile.activationRules.map { it.triggerIds },
            appAssignments = profile.appAssignments.entries.associate { (key, value) ->
                key.flattenToString() to value.toDto()
            },
            appRestrictions = RestrictionsJson.encodeProfileRestrictions(profile.appRestrictions)
                .takeIf { it.isNotEmpty() }
                ?.let(Json::parseToJsonElement),
            defaultRule = profile.defaultRule.name,
            frictionOverride = profile.frictionOverride?.name,
            colorIndex = profile.colorIndex,
            themeTintOverride = profile.themeTintOverride?.name,
        )
    },
    savedTriggers = savedTriggers.map { saved ->
        SavedTriggerDto(
            id = saved.id,
            name = saved.name,
            trigger = saved.trigger.toDto(),
        )
    },
    savedUrlLists = RestrictionsJson.encodeUrlLists(savedUrlLists)
        .takeIf { it.isNotEmpty() }
        ?.let(Json::parseToJsonElement),
)

private fun AppAssignment.toDto(): AppAssignmentDto = when (this) {
    is AppAssignment.Standard -> AppAssignmentDto(type = "STANDARD")
    is AppAssignment.Blocked -> AppAssignmentDto(type = "BLOCKED")
    is AppAssignment.Guarded -> AppAssignmentDto(
        type = "GUARDED",
        frictionOverride = frictionOverride?.name,
    )
}

private fun ProfileTrigger.toDto(): ProfileTriggerDto = when (this) {
    is ProfileTrigger.Schedule -> ProfileTriggerDto(
        type = "SCHEDULE",
        dailyWindows = schedule.dailyWindows.entries.associate { (day, window) ->
            day.name to TimeWindowDto(
                startHour = window.startTime.hour,
                startMinute = window.startTime.minute,
                endHour = window.endTime.hour,
                endMinute = window.endTime.minute,
            )
        },
        sameScheduleEveryDay = schedule.sameScheduleEveryDay,
    )
    is ProfileTrigger.Geo -> ProfileTriggerDto(
        type = "GEO",
        latitude = geo.latitude,
        longitude = geo.longitude,
        radiusMeters = geo.radiusMeters,
        geoMode = geo.mode.name,
    )
    is ProfileTrigger.Nfc -> ProfileTriggerDto(
        type = "NFC",
        tags = nfc.tags.map { NfcTagDto(uid = it.normalizedUid, label = it.label) },
        barcodeTags = nfc.barcodeTags.takeIf { it.isNotEmpty() }?.map { it.toDto() },
        nfcMode = nfc.mode.name,
        durationMinutes = nfc.durationMinutes,
        maxDailyUses = nfc.maxDailyUses,
        autoLockDays = nfc.autoLockDays.map { it.name },
        autoLockHour = nfc.autoLockTime.hour,
        autoLockMinute = nfc.autoLockTime.minute,
        autoLockEndHour = nfc.autoLockEndTime?.hour,
        autoLockEndMinute = nfc.autoLockEndTime?.minute,
        autoLockSafetyMinutes = nfc.autoLockNominalMinutes,
        autoLockTagOnly = (nfc.autoLockEndTime == null),
        lockSettingsWhileActive = nfc.lockSettingsWhileActive,
    )
}

internal fun ConfigPayloadDto.toDomain(): StagedSettingsSnapshot {
    val domainGeneral = general.toDomain()
    val domainUrlLists = savedUrlLists?.let { raw ->
        try {
            RestrictionsJson.decodeUrlLists(raw.toString(), strict = true)
        } catch (e: IllegalArgumentException) {
            throw ConfigValidationException(e.message ?: "Invalid savedUrlLists.")
        }
    } ?: emptyList()
    val knownUrlListIds = domainUrlLists.mapTo(HashSet()) { it.id }
    val domainBase = baseProfile.toDomain(knownUrlListIds)

    val seenTriggerIds = hashSetOf<String>()
    val domainTriggers = savedTriggers.map { dto ->
        val trimmedId = dto.id.trim()
        if (!seenTriggerIds.add(trimmedId)) {
            throw ConfigValidationException("Duplicate saved trigger ID '$trimmedId'.")
        }
        SavedTrigger(
            id = trimmedId,
            name = dto.name.trim(),
            trigger = dto.trigger.toDomain("savedTrigger '$trimmedId'"),
        )
    }
    val triggersById = domainTriggers.associateBy { it.id }

    val seenProfileIds = hashSetOf<String>()
    val domainProfiles = customProfiles.map { dto ->
        val trimmedId = dto.id.trim()
        if (!seenProfileIds.add(trimmedId)) {
            throw ConfigValidationException("Duplicate custom profile ID '$trimmedId'.")
        }
        val rules = dto.activationRules.mapIndexed { ruleIdx, triggerIds ->
            if (triggerIds.isEmpty()) {
                throw ConfigValidationException(
                    "Profile '$trimmedId' activationRules[$ruleIdx] must not be empty.",
                )
            }
            val cleanedTriggerIds = triggerIds.map { rawTriggerId ->
                val cleaned = rawTriggerId.trim()
                if (cleaned !in seenTriggerIds) {
                    throw ConfigValidationException(
                        "Profile '$trimmedId' references unknown saved trigger ID '$rawTriggerId'.",
                    )
                }
                cleaned
            }
            val nfcCountInRule = cleanedTriggerIds.distinct().count { tid ->
                triggersById[tid]?.trigger is ProfileTrigger.Nfc
            }
            if (nfcCountInRule > 1) {
                throw ConfigValidationException(
                    "Profile '$trimmedId' activationRules[$ruleIdx] cannot combine multiple Tag triggers with AND.",
                )
            }
            TriggerRule(cleanedTriggerIds)
        }
        val assignments = parseAssignments(dto.appAssignments, "profile '$trimmedId'")
        val profileRestrictions = dto.appRestrictions?.let { raw ->
            try {
                RestrictionsJson.decodeProfileRestrictions(
                    raw = raw.toString(),
                    knownUrlListIds = knownUrlListIds,
                    strict = true,
                )
            } catch (e: IllegalArgumentException) {
                throw ConfigValidationException(
                    "Invalid appRestrictions in profile '$trimmedId': ${e.message}",
                )
            }
        } ?: emptyMap()
        val defaultRule = parseEnum<ProfileDefaultRule>(
            raw = dto.defaultRule,
            field = "profile '$trimmedId'.defaultRule",
        )
        val frictionOverride = dto.frictionOverride?.let {
            parseEnum<FrictionChoice>(it, "profile '$trimmedId'.frictionOverride")
        }
        val themeTintOverride = dto.themeTintOverride?.let {
            parseEnum<ThemeTint>(it, "profile '$trimmedId'.themeTintOverride")
        }
        CustomProfile(
            id = trimmedId,
            name = dto.name.trim(),
            enabled = dto.enabled,
            priority = dto.priority,
            trigger = dto.trigger?.toDomain("profile '$trimmedId'.trigger"),
            activationRules = rules,
            appAssignments = assignments,
            appRestrictions = profileRestrictions,
            defaultRule = defaultRule,
            frictionOverride = frictionOverride,
            colorIndex = dto.colorIndex,
            themeTintOverride = themeTintOverride,
        )
    }

    val reservedBreakGlassUid = domainGeneral.normalizedBreakGlassTagUid()
    if (reservedBreakGlassUid != null) {
        for (saved in domainTriggers) {
            val nfc = (saved.trigger as? ProfileTrigger.Nfc)?.nfc ?: continue
            if (nfc.matchesTagUid(reservedBreakGlassUid)) {
                throw ConfigValidationException(
                    "general.breakGlassTagUid '$reservedBreakGlassUid' collides with NFC tag in " +
                        "savedTrigger '${saved.id}'.",
                )
            }
        }
        for (profile in domainProfiles) {
            val nfc = (profile.trigger as? ProfileTrigger.Nfc)?.nfc ?: continue
            if (nfc.matchesTagUid(reservedBreakGlassUid)) {
                throw ConfigValidationException(
                    "general.breakGlassTagUid '$reservedBreakGlassUid' collides with NFC tag in " +
                        "profile '${profile.id}'.",
                )
            }
        }
    }
    val reservedBreakGlassBarcode = domainGeneral.normalizedBreakGlassBarcodeTag()
    if (reservedBreakGlassBarcode != null) {
        for (saved in domainTriggers) {
            val nfc = (saved.trigger as? ProfileTrigger.Nfc)?.nfc ?: continue
            if (nfc.barcodeTags.any {
                    SettingsNormalizer.barcodeCollidesWithBreakGlass(it, reservedBreakGlassBarcode)
                }
            ) {
                throw ConfigValidationException(
                    "general.breakGlassBarcodeTag collides with barcode tag in savedTrigger '${saved.id}'.",
                )
            }
        }
        for (profile in domainProfiles) {
            val nfc = (profile.trigger as? ProfileTrigger.Nfc)?.nfc ?: continue
            if (nfc.barcodeTags.any {
                    SettingsNormalizer.barcodeCollidesWithBreakGlass(it, reservedBreakGlassBarcode)
                }
            ) {
                throw ConfigValidationException(
                    "general.breakGlassBarcodeTag collides with barcode tag in profile '${profile.id}'.",
                )
            }
        }
    }

    return StagedSettingsSnapshot(
        general = domainGeneral,
        baseProfile = domainBase,
        customProfiles = domainProfiles,
        savedTriggers = domainTriggers,
        savedUrlLists = domainUrlLists,
    )
}

private fun GeneralSettingsDto.toDomain(): GeneralSettings {
    if (guardedSessionGraceMinutes !in GeneralSettings.GUARDED_SESSION_GRACE_OPTIONS_MINUTES) {
        throw ConfigValidationException(
            "Invalid general.guardedSessionGraceMinutes: $guardedSessionGraceMinutes. " +
                "Allowed: ${GeneralSettings.GUARDED_SESSION_GRACE_OPTIONS_MINUTES}.",
        )
    }
    if (breakGlassDurationMinutes !in GeneralSettings.BREAK_GLASS_DURATION_OPTIONS_MINUTES) {
        throw ConfigValidationException(
            "Invalid general.breakGlassDurationMinutes: $breakGlassDurationMinutes. " +
                "Allowed: ${GeneralSettings.BREAK_GLASS_DURATION_OPTIONS_MINUTES}.",
        )
    }
    val normalizedBreakGlass = breakGlassTagUid?.let { raw ->
        NfcTagEntry.normalizeUid(raw).takeIf { it.isNotBlank() }
    }
    val parsedBreakGlassBarcode = breakGlassBarcodeTag?.toDomain("general.breakGlassBarcodeTag")
    val parsedScanVisibility = parseEnum<BarcodeScanButtonVisibility>(
        barcodeScanButtonVisibility,
        "general.barcodeScanButtonVisibility",
    )
    val parsedThemeMode = parseEnum<ThemeMode>(themeMode, "general.themeMode")
    val parsedThemeTint = parseEnum<ThemeTint>(themeTint, "general.themeTint")
    val parsedAlignment = parseEnum<HomeTextAlignment>(homeTextAlignment, "general.homeTextAlignment")
    val parsedAnchor = parseEnum<HomeVerticalAnchor>(homeVerticalAnchor, "general.homeVerticalAnchor")
    val parsedScale = parseEnum<HomeTextScale>(homeTextScale, "general.homeTextScale")
    val parsedTypeface = parseEnum<HomeTypeface>(homeTypeface, "general.homeTypeface")
    val parsedWeight = parseEnum<HomeTextWeight>(homeTextWeight, "general.homeTextWeight")
    return GeneralSettings(
        showUnlocks = showUnlocks,
        showRest = showRest,
        showDialerIcon = showDialerIcon,
        showHelpIcon = showHelpIcon,
        showSettingsIcon = showSettingsIcon,
        showAppShortcutsInSearch = showAppShortcutsInSearch,
        requireFullTypingOfGuardedApps = requireFullTypingOfGuardedApps,
        requireRebootForSettingsChange = requireRebootForSettingsChange,
        guardedSessionGraceMinutes = guardedSessionGraceMinutes,
        blockNewAppInstalls = blockNewAppInstalls,
        hardenedOwnerName = hardenedOwnerName.trim().ifEmpty { GeneralSettings.DEFAULT_HARDENED_OWNER_NAME },
        hardenedLockScreenInfo = hardenedLockScreenInfo.trim(),
        breakGlassTagUid = normalizedBreakGlass,
        breakGlassBarcodeTag = parsedBreakGlassBarcode,
        breakGlassDurationMinutes = breakGlassDurationMinutes,
        barcodeScanButtonVisibility = parsedScanVisibility,
        themeMode = parsedThemeMode,
        themeTint = parsedThemeTint,
        homeTextAlignment = parsedAlignment,
        homeVerticalAnchor = parsedAnchor,
        homeTextScale = parsedScale,
        homeTypeface = parsedTypeface,
        homeTextWeight = parsedWeight,
        homeTextItalic = homeTextItalic,
        showQuickActionNumbers = showQuickActionNumbers,
        showHomeDividers = showHomeDividers,
    )
}

private fun BaseProfileDto.toDomain(knownUrlListIds: Set<String>): BaseProfileSettings {
    val friction = parseEnum<FrictionChoice>(defaultFriction, "baseProfile.defaultFriction")
    val assignments = parseAssignments(appAssignments, "baseProfile")
    val restrictions = appRestrictions?.let { raw ->
        try {
            RestrictionsJson.decodeBaseRestrictions(
                raw = raw.toString(),
                knownUrlListIds = knownUrlListIds,
                strict = true,
            )
        } catch (e: IllegalArgumentException) {
            throw ConfigValidationException("Invalid baseProfile.appRestrictions: ${e.message}")
        }
    } ?: emptyMap()
    val actions = quickActions.mapIndexed { idx, action ->
        if (action.label.isBlank()) {
            throw ConfigValidationException("baseProfile.quickActions[$idx].label must not be blank.")
        }
        if (action.shortcutId != null) {
            if (action.shortcutId.isBlank()) {
                throw ConfigValidationException("baseProfile.quickActions[$idx].shortcutId must not be blank.")
            }
            if (action.parentAppLabel.isNullOrBlank()) {
                throw ConfigValidationException(
                    "baseProfile.quickActions[$idx].parentAppLabel must not be blank when shortcutId is set.",
                )
            }
        } else if (action.parentAppLabel != null) {
            throw ConfigValidationException(
                "baseProfile.quickActions[$idx].parentAppLabel must be null when shortcutId is omitted.",
            )
        }
        InstalledApp(
            component = ComponentKey.fromFlatString(action.component),
            label = action.label,
            shortcutId = action.shortcutId,
            parentAppLabel = action.parentAppLabel,
        )
    }
    return BaseProfileSettings(
        defaultFriction = friction,
        appAssignments = assignments,
        quickActions = actions,
        appRestrictions = restrictions,
    )
}

private fun parseAssignments(raw: Map<String, AppAssignmentDto>, context: String): Map<ComponentKey, AppAssignment> =
    raw.entries.associate { (flatKey, dto) ->
        val component = ComponentKey.fromFlatString(flatKey)
        val assignment = when (dto.type.uppercase()) {
            "STANDARD" -> AppAssignment.Standard
            "BLOCKED" -> AppAssignment.Blocked
            "GUARDED" -> {
                val override = dto.frictionOverride?.let {
                    parseEnum<FrictionChoice>(it, "$context.appAssignments['$flatKey'].frictionOverride")
                }
                AppAssignment.Guarded(frictionOverride = override)
            }
            else -> throw ConfigValidationException(
                "Unknown app assignment type '${dto.type}' for '$flatKey' in $context. " +
                    "Expected STANDARD, GUARDED, or BLOCKED.",
            )
        }
        component to assignment
    }

private fun ProfileTriggerDto.toDomain(context: String): ProfileTrigger = when (type.uppercase()) {
    "SCHEDULE" -> {
        val windows = (dailyWindows ?: emptyMap()).entries.associate { (dayName, windowDto) ->
            val day = parseEnum<DayOfWeek>(dayName, "$context.dailyWindows key")
            day to TimeWindow(
                startTime = TimeOfDay(windowDto.startHour, windowDto.startMinute),
                endTime = TimeOfDay(windowDto.endHour, windowDto.endMinute),
            )
        }
        ProfileTrigger.Schedule(
            ScheduleTrigger(
                dailyWindows = windows,
                sameScheduleEveryDay = sameScheduleEveryDay ?: true,
            ),
        )
    }
    "GEO" -> {
        val lat = latitude ?: throw ConfigValidationException("$context: GEO trigger missing 'latitude'.")
        val lon = longitude ?: throw ConfigValidationException("$context: GEO trigger missing 'longitude'.")
        val radius = radiusMeters ?: GeoTrigger.DEFAULT_RADIUS_METERS
        val mode = geoMode?.let { parseEnum<GeoTriggerMode>(it, "$context.geoMode") } ?: GeoTriggerMode.INSIDE
        ProfileTrigger.Geo(
            GeoTrigger(
                latitude = lat,
                longitude = lon,
                radiusMeters = radius,
                mode = mode,
            ),
        )
    }
    "NFC" -> {
        val parsedTags = (tags ?: emptyList()).map { NfcTagEntry(uid = it.uid, label = it.label) }
        val parsedBarcodeTags = (barcodeTags ?: emptyList()).mapIndexed { idx, dto ->
            dto.toDomain("$context.barcodeTags[$idx]")
        }
        val mode = nfcMode?.let { parseEnum<NfcTriggerMode>(it, "$context.nfcMode") }
            ?: NfcTriggerMode.TOGGLE_ON_TAP
        val duration = durationMinutes ?: NfcTrigger.DEFAULT_DURATION_MINUTES
        val parsedAutoLockDays = autoLockDays?.mapTo(linkedSetOf()) {
            parseEnum<DayOfWeek>(it, "$context.autoLockDays")
        } ?: NfcTrigger.DEFAULT_AUTO_LOCK_DAYS
        val parsedAutoLockTime = if (autoLockHour != null || autoLockMinute != null) {
            TimeOfDay(
                hour = autoLockHour ?: NfcTrigger.DEFAULT_AUTO_LOCK_TIME.hour,
                minute = autoLockMinute ?: NfcTrigger.DEFAULT_AUTO_LOCK_TIME.minute,
            )
        } else {
            NfcTrigger.DEFAULT_AUTO_LOCK_TIME
        }
        val parsedAutoLockEndTime: TimeOfDay? = when {
            autoLockTagOnly == true -> null
            autoLockEndHour != null || autoLockEndMinute != null -> {
                val endTime = TimeOfDay(
                    hour = autoLockEndHour ?: NfcTrigger.defaultAutoLockEndTime(parsedAutoLockTime).hour,
                    minute = autoLockEndMinute ?: 0,
                )
                if (endTime == parsedAutoLockTime) {
                    throw ConfigValidationException(
                        "$context: autoLockEndTime must not equal autoLockTime (${parsedAutoLockTime.formatted()}).",
                    )
                }
                endTime
            }
            autoLockSafetyMinutes != null -> {
                if (autoLockSafetyMinutes !in
                    NfcTrigger.MIN_AUTO_LOCK_SAFETY_MINUTES..NfcTrigger.MAX_AUTO_LOCK_SAFETY_MINUTES
                ) {
                    throw ConfigValidationException(
                        "$context: autoLockSafetyMinutes must be in " +
                            "${NfcTrigger.MIN_AUTO_LOCK_SAFETY_MINUTES}..${NfcTrigger.MAX_AUTO_LOCK_SAFETY_MINUTES}, " +
                            "was $autoLockSafetyMinutes.",
                    )
                }
                NfcTrigger.endTimeFromLegacySafetyMinutes(parsedAutoLockTime, autoLockSafetyMinutes)
            }
            else -> NfcTrigger.defaultAutoLockEndTime(parsedAutoLockTime)
        }
        val parsedLockSettings = lockSettingsWhileActive ?: (mode == NfcTriggerMode.AUTO_LOCK)
        ProfileTrigger.Nfc(
            NfcTrigger(
                tags = parsedTags,
                barcodeTags = parsedBarcodeTags,
                mode = mode,
                durationMinutes = duration,
                maxDailyUses = maxDailyUses,
                autoLockDays = parsedAutoLockDays,
                autoLockTime = parsedAutoLockTime,
                autoLockEndTime = parsedAutoLockEndTime,
                lockSettingsWhileActive = parsedLockSettings,
            ),
        )
    }
    else -> throw ConfigValidationException(
        "Unknown trigger type '$type' in $context. Expected SCHEDULE, GEO, or NFC.",
    )
}

private inline fun <reified T : Enum<T>> parseEnum(raw: String, field: String): T =
    enumValues<T>().firstOrNull { it.name.equals(raw, ignoreCase = true) }
        ?: throw ConfigValidationException(
            "Invalid value '$raw' for $field. Allowed: ${enumValues<T>().joinToString { it.name }}.",
        )
