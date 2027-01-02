package com.garan.drytoast.ui.settings

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.garan.drytoast.R
import com.garan.drytoast.core.model.BarcodeSymbology
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.NfcTagEntry
import com.garan.drytoast.core.model.NfcTrigger
import com.garan.drytoast.core.model.RegisteredTag
import com.garan.drytoast.core.model.TimeOfDay
import com.garan.drytoast.core.model.TimeWindow

internal enum class EditorTriggerKind {
    SCHEDULE,
    GEO,
    NFC,
}

/**
 * Remembers a Material 3 `ModalBottomSheet` [SheetState] (`skipPartiallyExpanded = true`) that
 * slides up from [SheetValue.Hidden] on initial presentation, while always persisting and restoring
 * [SheetValue.Expanded] across configuration changes and multi-stage foldable size/density
 * recreations.
 *
 * Standard `rememberModalBottomSheetState` snapshots `sheetState.currentValue`; during back-to-back
 * multi-stage foldable configuration changes (`wm size` followed by `wm density`), an intermediate
 * recreated dialog sub-window can be saved before finishing its entrance animation (capturing
 * [SheetValue.Hidden]) and leave the sheet off-screen on the final window. Restoring directly to
 * [SheetValue.Expanded] lets `DraggableAnchorsNode` snap the sheet open synchronously during the
 * first layout pass.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun rememberRestorableModalBottomSheetState(): SheetState {
    val density = LocalDensity.current
    val positionalThreshold = remember(density) { { with(density) { 56.dp.toPx() } } }
    val velocityThreshold = remember(density) { { with(density) { 125.dp.toPx() } } }
    var dismissConfirmed by remember { mutableStateOf(false) }
    val confirmValueChange: (SheetValue) -> Boolean = remember {
        { target ->
            dismissConfirmed = (target == SheetValue.Hidden)
            true
        }
    }
    val sheetState = rememberSaveable(
        saver = Saver(
            save = { SheetValue.Expanded },
            restore = {
                SheetState(
                    skipPartiallyExpanded = true,
                    positionalThreshold = positionalThreshold,
                    velocityThreshold = velocityThreshold,
                    initialValue = SheetValue.Expanded,
                    confirmValueChange = confirmValueChange,
                    skipHiddenState = false,
                )
            },
        ),
    ) {
        SheetState(
            skipPartiallyExpanded = true,
            positionalThreshold = positionalThreshold,
            velocityThreshold = velocityThreshold,
            initialValue = SheetValue.Hidden,
            confirmValueChange = confirmValueChange,
            skipHiddenState = false,
        )
    }
    // Recover if two synchronous Dialog ViewRootImpl measure passes (a transient 0-height relayout
    // followed by full window bounds during multi-stage foldable size + density transitions) snap
    // AnchoredDraggableState to Hidden via updateAnchors() within a single host Choreographer frame
    // without re-triggering ModalBottomSheet's one-shot LaunchedEffect(sheetState). Legitimate
    // user/programmatic dismissals always invoke confirmValueChange(SheetValue.Hidden) first.
    LaunchedEffect(sheetState) {
        snapshotFlow {
            !dismissConfirmed &&
                sheetState.hasExpandedState &&
                sheetState.currentValue == SheetValue.Hidden &&
                sheetState.targetValue == SheetValue.Hidden
        }.collect { strandedHidden ->
            if (strandedHidden) {
                sheetState.show()
            }
        }
    }
    return sheetState
}

internal sealed interface TimeEditTarget {
    data object UniformStart : TimeEditTarget
    data object UniformEnd : TimeEditTarget
    data class DayStart(val day: DayOfWeek) : TimeEditTarget
    data class DayEnd(val day: DayOfWeek) : TimeEditTarget
    data object NfcAutoLock : TimeEditTarget
    data object NfcAutoLockEnd : TimeEditTarget
}

internal val TimeOfDaySaver: Saver<TimeOfDay, Any> = listSaver(
    save = { t -> listOf(t.hour, t.minute) },
    restore = { ints -> TimeOfDay(ints[0], ints[1]) },
)

internal val DayOfWeekSetSaver: Saver<Set<DayOfWeek>, Any> = listSaver(
    save = { days -> days.map { it.name } },
    restore = { names -> names.map { DayOfWeek.valueOf(it) }.toSet() },
)

internal val TimeWindowSaver: Saver<TimeWindow, Any> = listSaver(
    save = { w -> listOf(w.startTime.hour, w.startTime.minute, w.endTime.hour, w.endTime.minute) },
    restore = { ints ->
        TimeWindow(
            startTime = TimeOfDay(ints[0], ints[1]),
            endTime = TimeOfDay(ints[2], ints[3]),
        )
    },
)

internal val PerDayWindowsSaver = Saver<Map<DayOfWeek, TimeWindow>, IntArray>(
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

internal val TimeEditTargetSaver = Saver<TimeEditTarget?, String>(
    save = { target ->
        when (target) {
            null -> ""
            is TimeEditTarget.UniformStart -> "US"
            is TimeEditTarget.UniformEnd -> "UE"
            is TimeEditTarget.DayStart -> "DS:${target.day.name}"
            is TimeEditTarget.DayEnd -> "DE:${target.day.name}"
            is TimeEditTarget.NfcAutoLock -> "NAL"
            is TimeEditTarget.NfcAutoLockEnd -> "NALE"
        }
    },
    restore = { encoded ->
        when {
            encoded.isEmpty() -> null
            encoded == "US" -> TimeEditTarget.UniformStart
            encoded == "UE" -> TimeEditTarget.UniformEnd
            encoded == "NAL" -> TimeEditTarget.NfcAutoLock
            encoded == "NALE" -> TimeEditTarget.NfcAutoLockEnd
            encoded.startsWith("DS:") ->
                runCatching { TimeEditTarget.DayStart(DayOfWeek.valueOf(encoded.removePrefix("DS:"))) }.getOrNull()
            encoded.startsWith("DE:") ->
                runCatching { TimeEditTarget.DayEnd(DayOfWeek.valueOf(encoded.removePrefix("DE:"))) }.getOrNull()
            else -> null
        }
    },
)

internal val NfcTagEntryListSaver: Saver<List<NfcTagEntry>, Any> = listSaver(
    save = { tags -> tags.flatMap { listOf(it.uid, it.label) } },
    restore = { flat ->
        flat.chunked(2).mapNotNull { pair ->
            if (pair.size == 2) NfcTagEntry(uid = pair[0], label = pair[1]) else null
        }
    },
)

internal val BarcodeTagEntryListSaver: Saver<List<RegisteredTag.Barcode>, Any> = listSaver(
    save = { tags ->
        tags.flatMap {
            listOf(
                it.id,
                it.symbology.name,
                it.saltBase64,
                it.verifierHashBase64,
                it.maskedTail,
                it.label,
                it.kdfIterations.toString(),
            )
        }
    },
    restore = { flat ->
        flat.chunked(7).mapNotNull { chunk ->
            if (chunk.size != 7) return@mapNotNull null
            val symbology = runCatching { BarcodeSymbology.valueOf(chunk[1]) }.getOrNull() ?: return@mapNotNull null
            val kdfIterations = chunk[6].toIntOrNull()
                ?: com.garan.drytoast.core.model.BarcodeTagHasher.DEFAULT_ITERATIONS
            runCatching {
                RegisteredTag.Barcode(
                    id = chunk[0],
                    symbology = symbology,
                    saltBase64 = chunk[2],
                    verifierHashBase64 = chunk[3],
                    maskedTail = chunk[4],
                    label = chunk[5],
                    kdfIterations = kdfIterations,
                )
            }.getOrNull()
        }
    },
)

internal data class PendingDraftBarcodeRegistration(val targetDraftSessionId: String, val tag: RegisteredTag.Barcode)

internal val PendingDraftBarcodeRegistrationSaver: Saver<PendingDraftBarcodeRegistration?, Any> = listSaver(
    save = { pending ->
        if (pending == null) {
            emptyList()
        } else {
            val t = pending.tag
            listOf(
                pending.targetDraftSessionId,
                t.id,
                t.symbology.name,
                t.saltBase64,
                t.verifierHashBase64,
                t.maskedTail,
                t.label,
                t.kdfIterations.toString(),
            )
        }
    },
    restore = { flat ->
        if (flat.size != 8) {
            null
        } else {
            val symbology = runCatching { BarcodeSymbology.valueOf(flat[2]) }.getOrNull()
            val kdfIterations = flat[7].toIntOrNull()
                ?: com.garan.drytoast.core.model.BarcodeTagHasher.DEFAULT_ITERATIONS
            if (symbology == null) {
                null
            } else {
                runCatching {
                    PendingDraftBarcodeRegistration(
                        targetDraftSessionId = flat[0],
                        tag = RegisteredTag.Barcode(
                            id = flat[1],
                            symbology = symbology,
                            saltBase64 = flat[3],
                            verifierHashBase64 = flat[4],
                            maskedTail = flat[5],
                            label = flat[6],
                            kdfIterations = kdfIterations,
                        ),
                    )
                }.getOrNull()
            }
        }
    },
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
internal fun DryToastTimeInputDialog(
    title: String,
    initialHour: Int,
    initialMinute: Int,
    onConfirm: (hour: Int, minute: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val is24Hour = runCatching { DateFormat.is24HourFormat(context) }.getOrDefault(true)
    val state = rememberTimePickerState(
        initialHour = initialHour,
        initialMinute = initialMinute,
        is24Hour = is24Hour,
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
                Text(stringResource(R.string.action_ok), fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag(ProfilesTestTags.TIME_PICKER_CANCEL_BUTTON),
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    )
}

@Composable
internal fun TriggerKindSelectorSection(
    selectedKind: EditorTriggerKind,
    allowNfcTriggerType: Boolean,
    onSelectKind: (EditorTriggerKind) -> Unit,
    onBeforeInteract: () -> Unit,
) {
    Spacer(modifier = Modifier.height(16.dp))

    Text(
        text = stringResource(R.string.trigger_editor_section_type),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    Spacer(modifier = Modifier.height(8.dp))

    val kindSegmentedColors = triggerEditorSegmentedButtonColors()
    val showKindIcons = androidx.compose.ui.platform.LocalDensity.current.fontScale < 1.2f
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        SegmentedButton(
            selected = selectedKind == EditorTriggerKind.SCHEDULE,
            onClick = {
                onBeforeInteract()
                onSelectKind(EditorTriggerKind.SCHEDULE)
            },
            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 3),
            colors = kindSegmentedColors,
            modifier = Modifier.testTag(ProfilesTestTags.TRIGGER_EDITOR_TYPE_SCHEDULE),
            icon = {
                if (showKindIcons) {
                    Icon(
                        imageVector = DryToastIcons.Schedule,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                }
            },
        ) {
            Text(
                text = stringResource(R.string.trigger_type_schedule),
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }

        SegmentedButton(
            selected = selectedKind == EditorTriggerKind.GEO,
            onClick = {
                onBeforeInteract()
                onSelectKind(EditorTriggerKind.GEO)
            },
            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 3),
            colors = kindSegmentedColors,
            modifier = Modifier.testTag(ProfilesTestTags.TRIGGER_EDITOR_TYPE_GEO),
            icon = {
                if (showKindIcons) {
                    Icon(
                        imageVector = DryToastIcons.LocationOn,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                }
            },
        ) {
            Text(
                text = stringResource(R.string.trigger_type_geo),
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }

        SegmentedButton(
            selected = selectedKind == EditorTriggerKind.NFC,
            onClick = {
                onBeforeInteract()
                if (allowNfcTriggerType) {
                    onSelectKind(EditorTriggerKind.NFC)
                }
            },
            enabled = allowNfcTriggerType,
            shape = SegmentedButtonDefaults.itemShape(index = 2, count = 3),
            colors = kindSegmentedColors,
            modifier = Modifier.testTag(ProfilesTestTags.TRIGGER_EDITOR_TYPE_NFC),
            icon = {
                if (showKindIcons) {
                    Icon(
                        imageVector = DryToastIcons.Nfc,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                }
            },
        ) {
            Text(
                text = stringResource(R.string.trigger_type_nfc),
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun ScheduleTimeEditDialogHost(
    activeTimeEdit: TimeEditTarget?,
    uniformWindow: TimeWindow,
    perDayWindows: Map<DayOfWeek, TimeWindow>,
    onCommitUniformWindow: (TimeWindow) -> Unit,
    onCommitDayWindow: (DayOfWeek, TimeWindow) -> Unit,
    onDismiss: () -> Unit,
    nfcAutoLockTime: TimeOfDay = NfcTrigger.DEFAULT_AUTO_LOCK_TIME,
    onCommitNfcAutoLockTime: (TimeOfDay) -> Unit = {},
    nfcAutoLockEndTime: TimeOfDay = TimeOfDay(17, 0),
    onCommitNfcAutoLockEndTime: (TimeOfDay) -> Unit = {},
) {
    val currentLocale = LocalLocale.current.platformLocale
    when (activeTimeEdit) {
        is TimeEditTarget.UniformStart -> {
            DryToastTimeInputDialog(
                title = stringResource(R.string.trigger_schedule_start_time),
                initialHour = uniformWindow.startTime.hour,
                initialMinute = uniformWindow.startTime.minute,
                onConfirm = { h, m ->
                    onCommitUniformWindow(uniformWindow.copy(startTime = TimeOfDay(h, m)))
                },
                onDismiss = onDismiss,
            )
        }
        is TimeEditTarget.UniformEnd -> {
            DryToastTimeInputDialog(
                title = stringResource(R.string.trigger_schedule_end_time),
                initialHour = uniformWindow.endTime.hour,
                initialMinute = uniformWindow.endTime.minute,
                onConfirm = { h, m ->
                    onCommitUniformWindow(uniformWindow.copy(endTime = TimeOfDay(h, m)))
                },
                onDismiss = onDismiss,
            )
        }
        is TimeEditTarget.DayStart -> {
            val currentWindow = perDayWindows[activeTimeEdit.day] ?: uniformWindow
            DryToastTimeInputDialog(
                title = stringResource(
                    R.string.trigger_schedule_day_start_time_format,
                    activeTimeEdit.day.displayName(currentLocale),
                ),
                initialHour = currentWindow.startTime.hour,
                initialMinute = currentWindow.startTime.minute,
                onConfirm = { h, m ->
                    onCommitDayWindow(activeTimeEdit.day, currentWindow.copy(startTime = TimeOfDay(h, m)))
                },
                onDismiss = onDismiss,
            )
        }
        is TimeEditTarget.DayEnd -> {
            val currentWindow = perDayWindows[activeTimeEdit.day] ?: uniformWindow
            DryToastTimeInputDialog(
                title = stringResource(
                    R.string.trigger_schedule_day_end_time_format,
                    activeTimeEdit.day.displayName(currentLocale),
                ),
                initialHour = currentWindow.endTime.hour,
                initialMinute = currentWindow.endTime.minute,
                onConfirm = { h, m ->
                    onCommitDayWindow(activeTimeEdit.day, currentWindow.copy(endTime = TimeOfDay(h, m)))
                },
                onDismiss = onDismiss,
            )
        }
        is TimeEditTarget.NfcAutoLock -> {
            DryToastTimeInputDialog(
                title = stringResource(R.string.trigger_nfc_auto_lock_time),
                initialHour = nfcAutoLockTime.hour,
                initialMinute = nfcAutoLockTime.minute,
                onConfirm = { h, m -> onCommitNfcAutoLockTime(TimeOfDay(h, m)) },
                onDismiss = onDismiss,
            )
        }
        is TimeEditTarget.NfcAutoLockEnd -> {
            DryToastTimeInputDialog(
                title = stringResource(R.string.trigger_nfc_auto_lock_end_time),
                initialHour = nfcAutoLockEndTime.hour,
                initialMinute = nfcAutoLockEndTime.minute,
                onConfirm = { h, m -> onCommitNfcAutoLockEndTime(TimeOfDay(h, m)) },
                onDismiss = onDismiss,
            )
        }
        null -> Unit
    }
}
