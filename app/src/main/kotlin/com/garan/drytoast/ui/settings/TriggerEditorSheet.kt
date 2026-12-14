package com.garan.drytoast.ui.settings

import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.garan.drytoast.R
import com.garan.drytoast.core.model.CoordinateParseResult
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.GeoCoordinateParser
import com.garan.drytoast.core.model.GeoTrigger
import com.garan.drytoast.core.model.GeoTriggerMode
import com.garan.drytoast.core.model.LocationFix
import com.garan.drytoast.core.model.NfcTagEntry
import com.garan.drytoast.core.model.NfcTagRegistrationResult
import com.garan.drytoast.core.model.NfcTrigger
import com.garan.drytoast.core.model.NfcTriggerMode
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.ScheduleTrigger
import com.garan.drytoast.core.model.TimeOfDay
import com.garan.drytoast.core.model.TimeWindow
import com.garan.drytoast.core.port.HapticEngine
import com.garan.drytoast.core.port.NoOpHapticEngine

internal enum class EditorTriggerKind {
    SCHEDULE,
    GEO,
    NFC,
}

internal sealed interface TimeEditTarget {
    data object UniformStart : TimeEditTarget
    data object UniformEnd : TimeEditTarget
    data class DayStart(val day: DayOfWeek) : TimeEditTarget
    data class DayEnd(val day: DayOfWeek) : TimeEditTarget
}

private val DayOfWeekSetSaver: Saver<Set<DayOfWeek>, Any> = listSaver(
    save = { days -> days.map { it.name } },
    restore = { names -> names.map { DayOfWeek.valueOf(it) }.toSet() },
)

private val TimeWindowSaver: Saver<TimeWindow, Any> = listSaver(
    save = { w -> listOf(w.startTime.hour, w.startTime.minute, w.endTime.hour, w.endTime.minute) },
    restore = { ints ->
        TimeWindow(
            startTime = TimeOfDay(ints[0], ints[1]),
            endTime = TimeOfDay(ints[2], ints[3]),
        )
    },
)

private val PerDayWindowsSaver = Saver<Map<DayOfWeek, TimeWindow>, IntArray>(
    save = { map ->
        val out = IntArray(map.size * 5)
        var i = 0
        for ((day, win) in map) {
            out[i++] = day.ordinal
            out[i++] = win.startTime.hour
            out[i++] = win.startTime.minute
            out[i++] = win.endTime.hour
            out[i++] = win.endTime.minute
        }
        out
    },
    restore = { arr ->
        val entries = DayOfWeek.entries
        buildMap {
            var i = 0
            while (i + 4 < arr.size) {
                val day = entries[arr[i]]
                put(
                    day,
                    TimeWindow(
                        startTime = TimeOfDay(arr[i + 1], arr[i + 2]),
                        endTime = TimeOfDay(arr[i + 3], arr[i + 4]),
                    ),
                )
                i += 5
            }
        }
    },
)

private val TimeEditTargetSaver = Saver<TimeEditTarget?, String>(
    save = { target ->
        when (target) {
            null -> ""
            is TimeEditTarget.UniformStart -> "US"
            is TimeEditTarget.UniformEnd -> "UE"
            is TimeEditTarget.DayStart -> "DS:${target.day.name}"
            is TimeEditTarget.DayEnd -> "DE:${target.day.name}"
        }
    },
    restore = { encoded ->
        when {
            encoded.isEmpty() -> null
            encoded == "US" -> TimeEditTarget.UniformStart
            encoded == "UE" -> TimeEditTarget.UniformEnd
            encoded.startsWith("DS:") ->
                runCatching { TimeEditTarget.DayStart(DayOfWeek.valueOf(encoded.removePrefix("DS:"))) }.getOrNull()
            encoded.startsWith("DE:") ->
                runCatching { TimeEditTarget.DayEnd(DayOfWeek.valueOf(encoded.removePrefix("DE:"))) }.getOrNull()
            else -> null
        }
    },
)

private val NfcTagEntryListSaver: Saver<List<NfcTagEntry>, Any> = listSaver(
    save = { tags -> tags.flatMap { listOf(it.uid, it.label) } },
    restore = { flat ->
        flat.chunked(2).mapNotNull { pair ->
            if (pair.size == 2) NfcTagEntry(uid = pair[0], label = pair[1]) else null
        }
    },
)

/**
 * Cohesive Material 3 [ModalBottomSheet] for creating or editing a reusable [ProfileTrigger]
 * (Schedule, Geo, or NFC) with its user-defined name.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TriggerEditorSheet(
    initialName: String,
    initialTrigger: ProfileTrigger = ProfileTrigger.Schedule(
        ScheduleTrigger(
            days = setOf(
                DayOfWeek.MONDAY,
                DayOfWeek.TUESDAY,
                DayOfWeek.WEDNESDAY,
                DayOfWeek.THURSDAY,
                DayOfWeek.FRIDAY,
            ),
            startTime = TimeOfDay(9, 0),
            endTime = TimeOfDay(17, 0),
        ),
    ),
    isNewTrigger: Boolean,
    onSaveTrigger: (name: String, trigger: ProfileTrigger) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    hapticEngine: HapticEngine = NoOpHapticEngine,
    currentLocation: LocationFix? = null,
    onUseCurrentLocation: ((onLocationResolved: (LocationFix) -> Unit) -> Unit)? = null,
    onOpenMapApp: (LocationFix?) -> Unit = {},
    onRegisterNfcScanListener: (((String) -> Unit)?) -> Unit = {},
    onRegisterNfcRegistrationListener: (((NfcTagRegistrationResult) -> Unit)?) -> Unit = {},
    allowNfcTriggerType: Boolean = true,
    reservedBreakGlassTagUid: String? = null,
) {
    ProfileEditorSheet(
        initialName = initialName,
        initialTrigger = initialTrigger,
        isNewProfile = isNewTrigger,
        onSaveTrigger = onSaveTrigger,
        onDismiss = onDismiss,
        modifier = modifier,
        hapticEngine = hapticEngine,
        currentLocation = currentLocation,
        onUseCurrentLocation = onUseCurrentLocation,
        onOpenMapApp = onOpenMapApp,
        onRegisterNfcScanListener = onRegisterNfcScanListener,
        onRegisterNfcRegistrationListener = onRegisterNfcRegistrationListener,
        allowNfcTriggerType = allowNfcTriggerType,
        reservedBreakGlassTagUid = reservedBreakGlassTagUid,
        nameFieldLabel = "Trigger name",
        newTitle = "New Trigger",
        editTitle = "Edit Trigger",
        editGeoTitle = "Edit Location Trigger",
        editNfcTitle = "Edit NFC Trigger",
        typeSectionLabel = "TRIGGER TYPE",
        scheduleDefaultName = "Schedule Trigger",
        geoDefaultName = "Geo Trigger",
        nfcDefaultName = "NFC Trigger",
    )
}

/**
 * Cohesive Material 3 [ModalBottomSheet] for creating or editing a custom profile's
 * name and either a temporal [ScheduleTrigger], spatial [GeoTrigger], or physical [NfcTrigger].
 *
 * When [isNewProfile] is `true`, a Material 3 [SingleChoiceSegmentedButtonRow] (`Schedule | Geo | NFC`)
 * lets the user choose the trigger type. When editing an existing trigger, the editor opens
 * directly to that trigger's dedicated Schedule, Location, or NFC configuration.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileEditorSheet(
    initialName: String,
    initialSchedule: ScheduleTrigger = ScheduleTrigger(
        days = setOf(
            DayOfWeek.MONDAY,
            DayOfWeek.TUESDAY,
            DayOfWeek.WEDNESDAY,
            DayOfWeek.THURSDAY,
            DayOfWeek.FRIDAY,
        ),
        startTime = TimeOfDay(9, 0),
        endTime = TimeOfDay(17, 0),
    ),
    isNewProfile: Boolean,
    onSave: (name: String, schedule: ScheduleTrigger) -> Unit = { _, _ -> },
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    hapticEngine: HapticEngine = NoOpHapticEngine,
    initialTrigger: ProfileTrigger? = ProfileTrigger.Schedule(initialSchedule),
    currentLocation: LocationFix? = null,
    onUseCurrentLocation: ((onLocationResolved: (LocationFix) -> Unit) -> Unit)? = null,
    onOpenMapApp: (LocationFix?) -> Unit = {},
    onRegisterNfcScanListener: (((String) -> Unit)?) -> Unit = {},
    onRegisterNfcRegistrationListener: (((NfcTagRegistrationResult) -> Unit)?) -> Unit = {},
    onSaveTrigger: ((name: String, trigger: ProfileTrigger) -> Unit)? = null,
    allowNfcTriggerType: Boolean = true,
    reservedBreakGlassTagUid: String? = null,
    nameFieldLabel: String = "Profile name",
    newTitle: String = "New Profile",
    editTitle: String = "Edit Profile",
    editGeoTitle: String = "Edit Location Profile",
    editNfcTitle: String = "Edit NFC Profile",
    typeSectionLabel: String = "PROFILE TYPE",
    scheduleDefaultName: String = "Custom Profile",
    geoDefaultName: String = "Geo Profile",
    nfcDefaultName: String = "NFC Profile",
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var profileName by rememberSaveable { mutableStateOf(initialName) }

    var selectedKind by rememberSaveable {
        mutableStateOf(
            when (initialTrigger) {
                is ProfileTrigger.Geo -> EditorTriggerKind.GEO
                is ProfileTrigger.Nfc -> EditorTriggerKind.NFC
                is ProfileTrigger.Schedule, null -> EditorTriggerKind.SCHEDULE
            },
        )
    }

    // Schedule state
    val seedSchedule = (initialTrigger as? ProfileTrigger.Schedule)?.schedule ?: initialSchedule
    val seedFallbackWindow = seedSchedule.dailyWindows.values.firstOrNull { !it.isAllDay }
        ?: TimeWindow(seedSchedule.startTime, seedSchedule.endTime)
            .takeUnless { it.isAllDay }
        ?: TimeWindow.DEFAULT_WORKDAY
    var selectedDays by rememberSaveable(stateSaver = DayOfWeekSetSaver) {
        mutableStateOf(seedSchedule.days)
    }
    var sameScheduleEveryDay by rememberSaveable { mutableStateOf(seedSchedule.sameScheduleEveryDay) }
    var uniformAllDay by rememberSaveable {
        mutableStateOf(
            seedSchedule.dailyWindows.isNotEmpty() &&
                seedSchedule.dailyWindows.values.all { it.isAllDay },
        )
    }
    var uniformWindow by rememberSaveable(stateSaver = TimeWindowSaver) {
        mutableStateOf(seedFallbackWindow)
    }
    var perDayAllDayDays by rememberSaveable(stateSaver = DayOfWeekSetSaver) {
        mutableStateOf(seedSchedule.dailyWindows.filterValues { it.isAllDay }.keys)
    }
    var perDayWindows by rememberSaveable(stateSaver = PerDayWindowsSaver) {
        mutableStateOf(
            DayOfWeek.entries.associateWith { day ->
                seedSchedule.dailyWindows[day]?.takeUnless { it.isAllDay } ?: seedFallbackWindow
            },
        )
    }

    var activeTimeEdit by rememberSaveable(stateSaver = TimeEditTargetSaver) {
        mutableStateOf(null)
    }

    // Geo state
    val seedGeo = (initialTrigger as? ProfileTrigger.Geo)?.geo
    var geoMode by rememberSaveable { mutableStateOf(seedGeo?.mode ?: GeoTriggerMode.INSIDE) }
    var geoRadiusMeters by rememberSaveable {
        mutableIntStateOf(seedGeo?.radiusMeters ?: GeoTrigger.DEFAULT_RADIUS_METERS)
    }
    var coordinateInput by rememberSaveable {
        mutableStateOf(
            when {
                seedGeo != null -> seedGeo.center.formattedCoordinates()
                currentLocation != null -> currentLocation.formattedCoordinates()
                else -> ""
            },
        )
    }

    val parseResult = remember(coordinateInput) {
        GeoCoordinateParser.parse(coordinateInput)
    }
    val parsedFix = (parseResult as? CoordinateParseResult.Success)?.location

    // NFC state
    val seedNfc = (initialTrigger as? ProfileTrigger.Nfc)?.nfc
    var nfcMode by rememberSaveable { mutableStateOf(seedNfc?.mode ?: NfcTriggerMode.TOGGLE_ON_TAP) }
    var nfcDurationMinutes by rememberSaveable {
        mutableIntStateOf(seedNfc?.durationMinutes ?: NfcTrigger.DEFAULT_DURATION_MINUTES)
    }
    var nfcMaxDailyUses by rememberSaveable { mutableStateOf(seedNfc?.maxDailyUses) }
    var nfcTags by rememberSaveable(stateSaver = NfcTagEntryListSaver) {
        mutableStateOf(seedNfc?.tags ?: emptyList())
    }
    var lastNfcRegistrationResult by remember { mutableStateOf<NfcTagRegistrationResult?>(null) }
    var nfcBreakGlassCollisionUid by rememberSaveable { mutableStateOf<String?>(null) }
    val normalizedReservedBreakGlassUid = remember(reservedBreakGlassTagUid) {
        reservedBreakGlassTagUid?.let(NfcTagEntry::normalizeUid)?.takeIf { it.isNotEmpty() }
    }
    val hasBreakGlassTagCollision = normalizedReservedBreakGlassUid != null &&
        nfcTags.any { it.normalizedUid == normalizedReservedBreakGlassUid }

    DisposableEffect(
        selectedKind,
        normalizedReservedBreakGlassUid,
        onRegisterNfcScanListener,
        onRegisterNfcRegistrationListener,
    ) {
        val handleResult: (NfcTagRegistrationResult) -> Unit = { result ->
            if (result is NfcTagRegistrationResult.Success) {
                val normalized = NfcTagEntry.normalizeUid(result.uid)
                if (normalized.isNotEmpty() && normalized == normalizedReservedBreakGlassUid) {
                    hapticEngine.resistanceDetent()
                    lastNfcRegistrationResult = null
                    nfcBreakGlassCollisionUid = normalized
                } else {
                    nfcBreakGlassCollisionUid = null
                    lastNfcRegistrationResult = result
                    if (normalized.isNotEmpty() && nfcTags.none { it.normalizedUid == normalized }) {
                        nfcTags = nfcTags + NfcTagEntry(uid = normalized)
                    }
                }
            } else {
                nfcBreakGlassCollisionUid = null
                lastNfcRegistrationResult = result
            }
        }
        if (selectedKind == EditorTriggerKind.NFC) {
            onRegisterNfcRegistrationListener(handleResult)
            onRegisterNfcScanListener { rawUid ->
                val normalized = NfcTagEntry.normalizeUid(rawUid)
                if (normalized.isNotEmpty()) {
                    handleResult(NfcTagRegistrationResult.Success(normalized))
                }
            }
        } else {
            onRegisterNfcRegistrationListener(null)
            onRegisterNfcScanListener(null)
        }
        onDispose {
            onRegisterNfcRegistrationListener(null)
            onRegisterNfcScanListener(null)
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        modifier = modifier.semantics { testTagsAsResourceId = true },
    ) {
        val sheetFocusManager = LocalFocusManager.current
        val sheetKeyboardController = LocalSoftwareKeyboardController.current
        val sheetView = LocalView.current
        fun dismissSheetIme() {
            sheetFocusManager.clearFocus()
            sheetKeyboardController?.hide()
            sheetView.context.getSystemService(InputMethodManager::class.java)
                ?.hideSoftInputFromWindow(sheetView.windowToken, 0)
        }
        DisposableEffect(sheetView, sheetKeyboardController) {
            onDispose {
                sheetKeyboardController?.hide()
                sheetView.context.getSystemService(InputMethodManager::class.java)
                    ?.hideSoftInputFromWindow(sheetView.windowToken, 0)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
        ) {
            Text(
                text = when {
                    isNewProfile -> newTitle
                    selectedKind == EditorTriggerKind.GEO -> editGeoTitle
                    selectedKind == EditorTriggerKind.NFC -> editNfcTitle
                    else -> editTitle
                },
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )

            Spacer(modifier = Modifier.height(16.dp))

            OutlinedTextField(
                value = profileName,
                onValueChange = { profileName = it },
                label = { Text(nameFieldLabel) },
                placeholder = {
                    Text(
                        when (selectedKind) {
                            EditorTriggerKind.GEO -> "e.g. Office, Home"
                            EditorTriggerKind.NFC -> "e.g. Bedside Tag, Desk Tag"
                            EditorTriggerKind.SCHEDULE -> "e.g. Deep Work, Bedtime"
                        },
                    )
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Words,
                    imeAction = ImeAction.Done,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(ProfilesTestTags.TRIGGER_EDITOR_NAME_INPUT),
            )

            if (isNewProfile) {
                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = typeSectionLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Spacer(modifier = Modifier.height(8.dp))

                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = selectedKind == EditorTriggerKind.SCHEDULE,
                        onClick = {
                            dismissSheetIme()
                            if (selectedKind != EditorTriggerKind.SCHEDULE) {
                                hapticEngine.rotaryDetent()
                                selectedKind = EditorTriggerKind.SCHEDULE
                            }
                        },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 3),
                        modifier = Modifier.testTag(ProfilesTestTags.TRIGGER_EDITOR_TYPE_SCHEDULE),
                        icon = {
                            Icon(
                                imageVector = DryToastIcons.Schedule,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                    ) {
                        Text("Schedule")
                    }

                    SegmentedButton(
                        selected = selectedKind == EditorTriggerKind.GEO,
                        onClick = {
                            dismissSheetIme()
                            if (selectedKind != EditorTriggerKind.GEO) {
                                hapticEngine.rotaryDetent()
                                selectedKind = EditorTriggerKind.GEO
                            }
                        },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 3),
                        modifier = Modifier.testTag(ProfilesTestTags.TRIGGER_EDITOR_TYPE_GEO),
                        icon = {
                            Icon(
                                imageVector = DryToastIcons.LocationOn,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                    ) {
                        Text("Geo")
                    }

                    SegmentedButton(
                        selected = selectedKind == EditorTriggerKind.NFC,
                        onClick = {
                            dismissSheetIme()
                            if (allowNfcTriggerType && selectedKind != EditorTriggerKind.NFC) {
                                hapticEngine.rotaryDetent()
                                selectedKind = EditorTriggerKind.NFC
                            }
                        },
                        enabled = allowNfcTriggerType,
                        shape = SegmentedButtonDefaults.itemShape(index = 2, count = 3),
                        modifier = Modifier.testTag(ProfilesTestTags.TRIGGER_EDITOR_TYPE_NFC),
                        icon = {
                            Icon(
                                imageVector = DryToastIcons.Nfc,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                    ) {
                        Text("NFC")
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            when (selectedKind) {
                EditorTriggerKind.SCHEDULE -> {
                    ScheduleEditorFields(
                        selectedDays = selectedDays,
                        onSelectedDaysChange = { selectedDays = it },
                        sameScheduleEveryDay = sameScheduleEveryDay,
                        onSameScheduleEveryDayChange = { sameScheduleEveryDay = it },
                        uniformAllDay = uniformAllDay,
                        onUniformAllDayChange = { enabled ->
                            uniformAllDay = enabled
                            if (enabled) {
                                perDayAllDayDays = DayOfWeek.entries.toSet()
                            } else {
                                perDayAllDayDays = emptySet()
                            }
                        },
                        uniformWindow = uniformWindow,
                        perDayAllDayDays = perDayAllDayDays,
                        onPerDayAllDayDaysChange = { perDayAllDayDays = it },
                        perDayWindows = perDayWindows,
                        onSelectTimeEdit = { activeTimeEdit = it },
                        hapticEngine = hapticEngine,
                    )
                }

                EditorTriggerKind.GEO -> {
                    GeoEditorFields(
                        geoMode = geoMode,
                        onGeoModeChange = {
                            hapticEngine.rotaryDetent()
                            geoMode = it
                        },
                        geoRadiusMeters = geoRadiusMeters,
                        onGeoRadiusChange = {
                            hapticEngine.rotaryDetent()
                            geoRadiusMeters = it
                        },
                        coordinateInput = coordinateInput,
                        onCoordinateInputChange = { coordinateInput = it },
                        parseResult = parseResult,
                        currentLocation = currentLocation,
                        onUseCurrentLocationClick = {
                            hapticEngine.rotaryDetent()
                            if (onUseCurrentLocation != null) {
                                onUseCurrentLocation { resolvedFix ->
                                    coordinateInput = resolvedFix.formattedCoordinates()
                                }
                            } else if (currentLocation != null) {
                                coordinateInput = currentLocation.formattedCoordinates()
                            }
                        },
                        onOpenMapAppClick = {
                            hapticEngine.rotaryDetent()
                            onOpenMapApp(parsedFix ?: currentLocation)
                        },
                    )
                }

                EditorTriggerKind.NFC -> {
                    NfcEditorFields(
                        nfcMode = nfcMode,
                        onNfcModeChange = {
                            hapticEngine.rotaryDetent()
                            nfcMode = it
                        },
                        nfcDurationMinutes = nfcDurationMinutes,
                        onNfcDurationMinutesChange = {
                            hapticEngine.rotaryDetent()
                            nfcDurationMinutes = it
                        },
                        nfcMaxDailyUses = nfcMaxDailyUses,
                        onNfcMaxDailyUsesChange = {
                            hapticEngine.rotaryDetent()
                            nfcMaxDailyUses = it
                        },
                        nfcTags = nfcTags,
                        onTagLabelChange = { uid, updatedLabel ->
                            nfcTags = nfcTags.map { entry ->
                                if (entry.uid == uid) entry.copy(label = updatedLabel) else entry
                            }
                        },
                        onRemoveTag = { uid ->
                            hapticEngine.rotaryDetent()
                            val normalizedRemoved = NfcTagEntry.normalizeUid(uid)
                            if (nfcBreakGlassCollisionUid == normalizedRemoved) {
                                nfcBreakGlassCollisionUid = null
                            }
                            nfcTags = nfcTags.filterNot { it.uid == uid }
                        },
                        lastRegistrationResult = lastNfcRegistrationResult,
                        breakGlassCollisionUid = nfcBreakGlassCollisionUid
                            ?: normalizedReservedBreakGlassUid?.takeIf { hasBreakGlassTagCollision },
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            val hasZeroDurationSchedule = if (sameScheduleEveryDay) {
                !uniformAllDay && uniformWindow.startTime == uniformWindow.endTime
            } else {
                selectedDays.any { day ->
                    day !in perDayAllDayDays &&
                        (perDayWindows[day] ?: uniformWindow).let { it.startTime == it.endTime }
                }
            }
            val canSubmit = when (selectedKind) {
                EditorTriggerKind.SCHEDULE -> selectedDays.isNotEmpty() && !hasZeroDurationSchedule
                EditorTriggerKind.GEO -> parsedFix != null
                EditorTriggerKind.NFC -> nfcTags.isNotEmpty() && !hasBreakGlassTagCollision
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag(ProfilesTestTags.TRIGGER_EDITOR_CANCEL_BUTTON),
                ) {
                    Text("Cancel")
                }
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = {
                        val defaultFallbackName = when (selectedKind) {
                            EditorTriggerKind.GEO -> geoDefaultName
                            EditorTriggerKind.NFC -> nfcDefaultName
                            EditorTriggerKind.SCHEDULE -> scheduleDefaultName
                        }
                        val resolvedName = profileName.trim().ifBlank { defaultFallbackName }

                        when (selectedKind) {
                            EditorTriggerKind.SCHEDULE -> {
                                val dailyMap = selectedDays.associateWith { day ->
                                    if (sameScheduleEveryDay) {
                                        if (uniformAllDay) TimeWindow.ALL_DAY else uniformWindow
                                    } else if (day in perDayAllDayDays) {
                                        TimeWindow.ALL_DAY
                                    } else {
                                        perDayWindows[day] ?: uniformWindow
                                    }
                                }
                                val newSchedule = ScheduleTrigger(
                                    dailyWindows = dailyMap,
                                    sameScheduleEveryDay = sameScheduleEveryDay,
                                )
                                if (onSaveTrigger != null) {
                                    onSaveTrigger(resolvedName, ProfileTrigger.Schedule(newSchedule))
                                } else {
                                    onSave(resolvedName, newSchedule)
                                }
                                onDismiss()
                            }

                            EditorTriggerKind.GEO -> {
                                val targetLocation = parsedFix ?: return@Button
                                val newGeo = GeoTrigger(
                                    latitude = targetLocation.latitude,
                                    longitude = targetLocation.longitude,
                                    radiusMeters = geoRadiusMeters,
                                    mode = geoMode,
                                )
                                onSaveTrigger?.invoke(resolvedName, ProfileTrigger.Geo(newGeo))
                                onDismiss()
                            }

                            EditorTriggerKind.NFC -> {
                                if (nfcTags.isEmpty() || hasBreakGlassTagCollision) return@Button
                                val newNfc = NfcTrigger(
                                    tags = nfcTags.map { it.copy(label = it.label.trim()) },
                                    mode = nfcMode,
                                    durationMinutes = nfcDurationMinutes,
                                    maxDailyUses = if (nfcMode == NfcTriggerMode.TIMED_SESSION) {
                                        nfcMaxDailyUses
                                    } else {
                                        null
                                    },
                                )
                                onSaveTrigger?.invoke(resolvedName, ProfileTrigger.Nfc(newNfc))
                                onDismiss()
                            }
                        }
                    },
                    enabled = canSubmit,
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier.testTag(ProfilesTestTags.TRIGGER_EDITOR_SAVE_BUTTON),
                ) {
                    Text(if (isNewProfile) "Create" else "Save", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    when (val target = activeTimeEdit) {
        is TimeEditTarget.UniformStart -> {
            DryToastTimeInputDialog(
                title = "Start time",
                initialHour = uniformWindow.startTime.hour,
                initialMinute = uniformWindow.startTime.minute,
                onConfirm = { h, m ->
                    val updated = uniformWindow.copy(startTime = TimeOfDay(h, m))
                    uniformWindow = updated
                    perDayWindows = DayOfWeek.entries.associateWith { updated }
                    activeTimeEdit = null
                },
                onDismiss = { activeTimeEdit = null },
            )
        }
        is TimeEditTarget.UniformEnd -> {
            DryToastTimeInputDialog(
                title = "End time",
                initialHour = uniformWindow.endTime.hour,
                initialMinute = uniformWindow.endTime.minute,
                onConfirm = { h, m ->
                    val updated = uniformWindow.copy(endTime = TimeOfDay(h, m))
                    uniformWindow = updated
                    perDayWindows = DayOfWeek.entries.associateWith { updated }
                    activeTimeEdit = null
                },
                onDismiss = { activeTimeEdit = null },
            )
        }
        is TimeEditTarget.DayStart -> {
            val currentWindow = perDayWindows[target.day] ?: uniformWindow
            DryToastTimeInputDialog(
                title = "${target.day.displayName()} start time",
                initialHour = currentWindow.startTime.hour,
                initialMinute = currentWindow.startTime.minute,
                onConfirm = { h, m ->
                    val updatedWindow = currentWindow.copy(startTime = TimeOfDay(h, m))
                    perDayWindows = perDayWindows + (target.day to updatedWindow)
                    activeTimeEdit = null
                },
                onDismiss = { activeTimeEdit = null },
            )
        }
        is TimeEditTarget.DayEnd -> {
            val currentWindow = perDayWindows[target.day] ?: uniformWindow
            DryToastTimeInputDialog(
                title = "${target.day.displayName()} end time",
                initialHour = currentWindow.endTime.hour,
                initialMinute = currentWindow.endTime.minute,
                onConfirm = { h, m ->
                    val updatedWindow = currentWindow.copy(endTime = TimeOfDay(h, m))
                    perDayWindows = perDayWindows + (target.day to updatedWindow)
                    activeTimeEdit = null
                },
                onDismiss = { activeTimeEdit = null },
            )
        }
        null -> Unit
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
internal fun DryToastTimeInputDialog(
    title: String,
    initialHour: Int,
    initialMinute: Int,
    onConfirm: (hour: Int, minute: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val state = rememberTimePickerState(
        initialHour = initialHour,
        initialMinute = initialMinute,
        is24Hour = true,
    )
    val isShortViewport = LocalConfiguration.current.screenHeightDp < 500
    var preferDial by rememberSaveable { mutableStateOf(true) }
    val showDial = preferDial && !isShortViewport

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.semantics { testTagsAsResourceId = true },
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                )
                if (!isShortViewport) {
                    IconButton(
                        onClick = { preferDial = !preferDial },
                        modifier = Modifier.testTag(ProfilesTestTags.TIME_PICKER_MODE_TOGGLE),
                    ) {
                        Icon(
                            imageVector = if (showDial) DryToastIcons.Keyboard else DryToastIcons.Schedule,
                            contentDescription = stringResource(
                                if (showDial) {
                                    R.string.cd_time_picker_switch_to_input
                                } else {
                                    R.string.cd_time_picker_switch_to_dial
                                },
                            ),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        text = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                contentAlignment = Alignment.Center,
            ) {
                if (showDial) {
                    Box(modifier = Modifier.testTag(ProfilesTestTags.TIME_PICKER_DIAL)) {
                        TimePicker(state = state)
                    }
                } else {
                    Box(modifier = Modifier.testTag(ProfilesTestTags.TIME_PICKER_INPUT)) {
                        TimeInput(state = state)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(state.hour, state.minute) },
                modifier = Modifier.testTag(ProfilesTestTags.TIME_PICKER_CONFIRM_BUTTON),
            ) {
                Text("OK", fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag(ProfilesTestTags.TIME_PICKER_CANCEL_BUTTON),
            ) {
                Text("Cancel")
            }
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    )
}
