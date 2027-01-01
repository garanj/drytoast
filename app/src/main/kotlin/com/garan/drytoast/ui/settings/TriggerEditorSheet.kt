package com.garan.drytoast.ui.settings

import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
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

/**
 * Cohesive Material 3 [ModalBottomSheet] for creating or editing a reusable [ProfileTrigger]
 * (Schedule, Geo, or NFC) with its user-defined name.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun TriggerEditorSheet(
    initialName: String,
    initialTrigger: ProfileTrigger = ProfileTrigger.Schedule(),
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
    allowNfcTriggerType: Boolean = LocalBarcodeTriggerEditorBridge.current.let {
        it.allowNfcHardware || it.allowCameraHardware
    },
    reservedBreakGlassTagUid: String? = null,
) {
    val sheetState = rememberRestorableModalBottomSheetState()
    var triggerName by rememberSaveable { mutableStateOf(initialName) }

    var selectedKind by rememberSaveable {
        mutableStateOf(
            when (initialTrigger) {
                is ProfileTrigger.Geo -> EditorTriggerKind.GEO
                is ProfileTrigger.Nfc -> EditorTriggerKind.NFC
                is ProfileTrigger.Schedule -> EditorTriggerKind.SCHEDULE
            },
        )
    }

    // Schedule state
    val seedSchedule = (initialTrigger as? ProfileTrigger.Schedule)?.schedule ?: ScheduleTrigger(
        days = setOf(
            DayOfWeek.MONDAY,
            DayOfWeek.TUESDAY,
            DayOfWeek.WEDNESDAY,
            DayOfWeek.THURSDAY,
            DayOfWeek.FRIDAY,
        ),
        startTime = TimeOfDay(9, 0),
        endTime = TimeOfDay(17, 0),
    )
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
    var nfcAutoLockDays by rememberSaveable(stateSaver = DayOfWeekSetSaver) {
        mutableStateOf(seedNfc?.autoLockDays ?: NfcTrigger.DEFAULT_AUTO_LOCK_DAYS)
    }
    var nfcAutoLockTime by rememberSaveable(stateSaver = TimeOfDaySaver) {
        mutableStateOf(seedNfc?.autoLockTime ?: NfcTrigger.DEFAULT_AUTO_LOCK_TIME)
    }
    var nfcAutoLockSafetyMinutes by rememberSaveable {
        mutableStateOf(
            if (seedNfc != null) seedNfc.autoLockSafetyMinutes else NfcTrigger.DEFAULT_AUTO_LOCK_SAFETY_MINUTES,
        )
    }
    var nfcLockSettingsWhileActive by rememberSaveable {
        mutableStateOf(seedNfc?.lockSettingsWhileActive ?: false)
    }
    var nfcTags by rememberSaveable(stateSaver = NfcTagEntryListSaver) {
        mutableStateOf(seedNfc?.tags ?: emptyList())
    }
    var barcodeTags by rememberSaveable(stateSaver = BarcodeTagEntryListSaver) {
        mutableStateOf(seedNfc?.barcodeTags ?: emptyList())
    }
    val draftSessionId = rememberSaveable { java.util.UUID.randomUUID().toString() }
    var newlyAddedBarcodeTagId by rememberSaveable { mutableStateOf<String?>(null) }
    val barcodeBridge = LocalBarcodeTriggerEditorBridge.current
    LaunchedEffect(barcodeBridge.pendingRegistration, draftSessionId) {
        val incoming = barcodeBridge.pendingRegistration ?: return@LaunchedEffect
        if (incoming.targetDraftSessionId == draftSessionId && barcodeTags.none { it.id == incoming.tag.id }) {
            barcodeTags = barcodeTags + incoming.tag
            newlyAddedBarcodeTagId = incoming.tag.id
        }
        barcodeBridge.onConsumePendingRegistration()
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

    val geoDefaultName = stringResource(R.string.trigger_default_name_geo)
    val nfcDefaultName = stringResource(R.string.trigger_default_name_nfc)
    val scheduleDefaultName = stringResource(R.string.trigger_default_name_schedule)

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
                text = stringResource(
                    when {
                        isNewTrigger -> R.string.trigger_editor_new_title
                        selectedKind == EditorTriggerKind.GEO -> R.string.trigger_editor_edit_geo_title
                        selectedKind == EditorTriggerKind.NFC -> R.string.trigger_editor_edit_nfc_title
                        else -> R.string.trigger_editor_edit_title
                    },
                ),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )

            Spacer(modifier = Modifier.height(16.dp))

            OutlinedTextField(
                value = triggerName,
                onValueChange = { triggerName = it },
                label = { Text(stringResource(R.string.trigger_editor_name_label)) },
                placeholder = {
                    Text(
                        stringResource(
                            when (selectedKind) {
                                EditorTriggerKind.GEO -> R.string.trigger_editor_placeholder_geo
                                EditorTriggerKind.NFC -> R.string.trigger_editor_placeholder_nfc
                                EditorTriggerKind.SCHEDULE -> R.string.profile_editor_name_placeholder
                            },
                        ),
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

            if (isNewTrigger) {
                TriggerKindSelectorSection(
                    selectedKind = selectedKind,
                    allowNfcTriggerType = allowNfcTriggerType,
                    onSelectKind = { nextKind ->
                        if (selectedKind != nextKind) {
                            hapticEngine.rotaryDetent()
                            selectedKind = nextKind
                        }
                    },
                    onBeforeInteract = ::dismissSheetIme,
                )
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
                            perDayAllDayDays = if (enabled) DayOfWeek.entries.toSet() else emptySet()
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
                        onNfcModeChange = { nextMode ->
                            if (nfcMode != nextMode) {
                                hapticEngine.rotaryDetent()
                                nfcMode = nextMode
                                nfcLockSettingsWhileActive = (nextMode == NfcTriggerMode.AUTO_LOCK)
                            }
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
                        nfcAutoLockDays = nfcAutoLockDays,
                        onNfcAutoLockDaysChange = {
                            hapticEngine.rotaryDetent()
                            nfcAutoLockDays = it
                        },
                        nfcAutoLockTime = nfcAutoLockTime,
                        onEditNfcAutoLockTimeClick = {
                            dismissSheetIme()
                            activeTimeEdit = TimeEditTarget.NfcAutoLock
                        },
                        nfcAutoLockSafetyMinutes = nfcAutoLockSafetyMinutes,
                        onNfcAutoLockSafetyMinutesChange = {
                            hapticEngine.rotaryDetent()
                            nfcAutoLockSafetyMinutes = it
                        },
                        nfcLockSettingsWhileActive = nfcLockSettingsWhileActive,
                        onNfcLockSettingsWhileActiveChange = {
                            hapticEngine.rotaryDetent()
                            nfcLockSettingsWhileActive = it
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
                        allowNfcHardware = barcodeBridge.allowNfcHardware,
                        allowCameraHardware = barcodeBridge.allowCameraHardware,
                        onOpenBarcodeScanner = {
                            dismissSheetIme()
                            barcodeBridge.onOpenBarcodeScanner(
                                draftSessionId,
                                seedNfc?.barcodeTags.orEmpty().mapTo(HashSet()) { it.id },
                                barcodeTags,
                            )
                        },
                        barcodeTags = barcodeTags,
                        newlyAddedBarcodeTagId = newlyAddedBarcodeTagId,
                        onClearAutoFocusBarcodeTagId = { newlyAddedBarcodeTagId = null },
                        onBarcodeLabelChange = { id, updatedLabel ->
                            barcodeTags = barcodeTags.map { bc ->
                                if (bc.id == id) bc.copy(label = updatedLabel) else bc
                            }
                        },
                        onRemoveBarcodeTag = { id ->
                            hapticEngine.rotaryDetent()
                            barcodeTags = barcodeTags.filterNot { it.id == id }
                        },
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
                EditorTriggerKind.NFC -> (nfcTags.isNotEmpty() || barcodeTags.isNotEmpty()) &&
                    !hasBreakGlassTagCollision &&
                    (nfcMode != NfcTriggerMode.AUTO_LOCK || nfcAutoLockDays.isNotEmpty())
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
                    Text(stringResource(R.string.action_cancel))
                }
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = {
                        val defaultFallbackName = when (selectedKind) {
                            EditorTriggerKind.GEO -> geoDefaultName
                            EditorTriggerKind.NFC -> nfcDefaultName
                            EditorTriggerKind.SCHEDULE -> scheduleDefaultName
                        }
                        val resolvedName = triggerName.trim().ifBlank { defaultFallbackName }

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
                                onSaveTrigger(resolvedName, ProfileTrigger.Schedule(newSchedule))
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
                                onSaveTrigger(resolvedName, ProfileTrigger.Geo(newGeo))
                                onDismiss()
                            }

                            EditorTriggerKind.NFC -> {
                                if ((nfcTags.isEmpty() && barcodeTags.isEmpty()) ||
                                    hasBreakGlassTagCollision ||
                                    (nfcMode == NfcTriggerMode.AUTO_LOCK && nfcAutoLockDays.isEmpty())
                                ) {
                                    return@Button
                                }
                                val newNfc = NfcTrigger(
                                    tags = nfcTags.map { it.copy(label = it.label.trim()) },
                                    barcodeTags = barcodeTags.map { it.copy(label = it.label.trim()) },
                                    mode = nfcMode,
                                    durationMinutes = nfcDurationMinutes,
                                    maxDailyUses = if (nfcMode == NfcTriggerMode.TIMED_SESSION) {
                                        nfcMaxDailyUses
                                    } else {
                                        null
                                    },
                                    autoLockDays = nfcAutoLockDays,
                                    autoLockTime = nfcAutoLockTime,
                                    autoLockSafetyMinutes = nfcAutoLockSafetyMinutes,
                                    lockSettingsWhileActive = nfcLockSettingsWhileActive,
                                )
                                onSaveTrigger(resolvedName, ProfileTrigger.Nfc(newNfc))
                                onDismiss()
                            }
                        }
                    },
                    enabled = canSubmit,
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier.testTag(ProfilesTestTags.TRIGGER_EDITOR_SAVE_BUTTON),
                ) {
                    Text(
                        text = stringResource(if (isNewTrigger) R.string.action_create else R.string.action_save),
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }

    ScheduleTimeEditDialogHost(
        activeTimeEdit = activeTimeEdit,
        uniformWindow = uniformWindow,
        perDayWindows = perDayWindows,
        onCommitUniformWindow = { updated ->
            uniformWindow = updated
            perDayWindows = DayOfWeek.entries.associateWith { updated }
            activeTimeEdit = null
        },
        onCommitDayWindow = { day, updatedWindow ->
            perDayWindows = perDayWindows + (day to updatedWindow)
            activeTimeEdit = null
        },
        onDismiss = { activeTimeEdit = null },
        nfcAutoLockTime = nfcAutoLockTime,
        onCommitNfcAutoLockTime = { updated ->
            nfcAutoLockTime = updated
            activeTimeEdit = null
        },
    )
}
