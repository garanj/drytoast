package com.garan.drytoast.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import com.garan.drytoast.R
import com.garan.drytoast.core.model.CustomProfile
import com.garan.drytoast.core.model.LocationFix
import com.garan.drytoast.core.model.NfcTagRegistrationResult
import com.garan.drytoast.core.model.ProfileCapability
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.SavedTrigger
import com.garan.drytoast.core.port.HapticEngine
import com.garan.drytoast.core.port.LocationTelemetry
import com.garan.drytoast.core.port.NoOpHapticEngine
import androidx.compose.foundation.lazy.staggeredgrid.items as gridItems
import androidx.compose.foundation.lazy.staggeredgrid.itemsIndexed as gridItemsIndexed

private enum class ProfilesTab {
    PROFILES,
    TRIGGERS,
}

/**
 * Screen displaying the user-ordered list of custom profiles and reusable triggers (`Profiles | Triggers`),
 * with `AND`/`OR` trigger activation rules via [ProfileRulesEditorSheet], reusable trigger management
 * via [TriggerEditorSheet], and app overrides.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun ProfilesScreen(
    profiles: List<CustomProfile>,
    onSaveProfile: (CustomProfile) -> Unit,
    onDeleteProfile: (String) -> Unit,
    onReorderProfiles: (List<CustomProfile>) -> Unit,
    onConfigureProfileApps: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    hapticEngine: HapticEngine = NoOpHapticEngine,
    canScheduleExactAlarms: () -> Boolean = { true },
    onRequestExactAlarmPermission: () -> Unit = {},
    currentLocation: LocationFix? = null,
    locationTelemetry: LocationTelemetry? = null,
    onUseCurrentLocation: ((onLocationResolved: (LocationFix) -> Unit) -> Unit)? = null,
    onOpenMapApp: (LocationFix?) -> Unit = {},
    onEnsureLocationPermissionForProfile: () -> Unit = {},
    savedTriggers: List<SavedTrigger> = emptyList(),
    onSaveTrigger: ((SavedTrigger) -> Unit)? = null,
    onDeleteTrigger: ((String) -> Unit)? = null,
    onRegisterNfcScanListener: (((String) -> Unit)?) -> Unit = {},
    onRegisterNfcRegistrationListener: (((NfcTagRegistrationResult) -> Unit)?) -> Unit = {},
    reservedBreakGlassTagUid: String? = null,
) {
    val hideBackArrow = LocalHideSettingsDetailBackArrow.current
    BackHandler(onBack = onBack)

    // Local fallback trigger store for standalone tests that do not supply `onSaveTrigger`
    var localTriggers by remember { mutableStateOf<List<SavedTrigger>>(emptyList()) }

    val effectiveSavedTriggers = remember(savedTriggers, localTriggers, profiles) {
        val combined = LinkedHashMap<String, SavedTrigger>()
        savedTriggers.forEach { combined[it.id] = it }
        localTriggers.forEach { combined[it.id] = it }
        profiles.forEach { profile ->
            val inlineTrigger = profile.trigger
            if (profile.activationRules.isEmpty() && inlineTrigger != null) {
                val synthId = "trigger-${profile.id}"
                if (synthId !in combined) {
                    combined[synthId] = SavedTrigger(
                        id = synthId,
                        name = profile.name,
                        trigger = inlineTrigger,
                    )
                }
            }
        }
        combined.values.toList()
    }
    val savedTriggersById = remember(effectiveSavedTriggers) {
        effectiveSavedTriggers.associateBy { it.id }
    }

    fun removeTrigger(triggerId: String) {
        if (onDeleteTrigger != null) {
            onDeleteTrigger(triggerId)
        } else {
            localTriggers = localTriggers.filterNot { it.id == triggerId }
            val updatedProfiles = profiles.map { profile ->
                if (triggerId in profile.referencedTriggerIds || "trigger-${profile.id}" == triggerId) {
                    profile.withoutTrigger(triggerId)
                } else {
                    profile
                }
            }
            onReorderProfiles(updatedProfiles)
        }
    }

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    var selectedTab by rememberSaveable { mutableStateOf(ProfilesTab.PROFILES) }
    var editingProfileId by rememberSaveable { mutableStateOf<String?>(null) }
    val editingProfile = editingProfileId?.let { id -> profiles.firstOrNull { it.id == id } }
    var isCreatingNewProfile by rememberSaveable { mutableStateOf(false) }
    var editingTriggerId by rememberSaveable { mutableStateOf<String?>(null) }
    val editingTrigger = editingTriggerId?.let { id -> savedTriggersById[id] }
    var pendingEnableAfterTriggerSaveProfileId by rememberSaveable { mutableStateOf<String?>(null) }
    var isCreatingNewStandaloneTrigger by rememberSaveable { mutableStateOf(false) }
    var showExactAlarmPermissionSheet by rememberSaveable { mutableStateOf(false) }
    var profilePendingDeletionId by rememberSaveable { mutableStateOf<String?>(null) }
    val profilePendingDeletion = profilePendingDeletionId?.let { id -> profiles.firstOrNull { it.id == id } }
    var triggerPendingDeletionId by rememberSaveable { mutableStateOf<String?>(null) }
    val triggerPendingDeletion = triggerPendingDeletionId?.let { id -> savedTriggersById[id] }

    fun checkPermissionsForTriggers(triggers: List<ProfileTrigger>) {
        if (triggers.any { ProfileCapability.EXACT_ALARM in it.requiredCapabilities } && !canScheduleExactAlarms()) {
            showExactAlarmPermissionSheet = true
        }
        if (triggers.any { it is ProfileTrigger.Geo }) {
            onEnsureLocationPermissionForProfile()
        }
    }

    fun persistTrigger(trigger: SavedTrigger) {
        if (onSaveTrigger != null) {
            onSaveTrigger(trigger)
        } else {
            val idx = localTriggers.indexOfFirst { it.id == trigger.id }
            localTriggers = if (idx >= 0) {
                localTriggers.toMutableList().apply { set(idx, trigger) }
            } else {
                localTriggers + trigger
            }
        }
        val pendingProfileId = pendingEnableAfterTriggerSaveProfileId
        if (pendingProfileId != null) {
            pendingEnableAfterTriggerSaveProfileId = null
            val pendingProfile = profiles.firstOrNull { it.id == pendingProfileId }
            val savedNfc = (trigger.trigger as? ProfileTrigger.Nfc)?.nfc
            if (pendingProfile != null && !pendingProfile.enabled && (savedNfc == null || savedNfc.hasAnyTags)) {
                onSaveProfile(pendingProfile.copy(enabled = true))
                checkPermissionsForTriggers(listOf(trigger.trigger))
            }
        }
    }

    fun moveProfile(fromIndex: Int, toIndex: Int) {
        if (fromIndex !in profiles.indices || toIndex !in profiles.indices) return
        hapticEngine.rotaryDetent()
        val list = profiles.toMutableList()
        val temp = list[fromIndex]
        list[fromIndex] = list[toIndex]
        list[toIndex] = temp
        onReorderProfiles(list)
    }

    fun toggleProfileEnabled(profile: CustomProfile, enabled: Boolean) {
        hapticEngine.rotaryDetent()
        val resolved = profile.resolvedTriggers(savedTriggersById)
        if (enabled && resolved.isNotEmpty() && resolved.all { it is ProfileTrigger.Nfc && !it.nfc.hasAnyTags }) {
            val singleTriggerId = profile.referencedTriggerIds.singleOrNull()
            if (singleTriggerId != null && savedTriggersById.containsKey(singleTriggerId)) {
                pendingEnableAfterTriggerSaveProfileId = profile.id
                editingTriggerId = singleTriggerId
            } else {
                editingProfileId = profile.id
            }
            return
        }
        onSaveProfile(profile.copy(enabled = enabled))
        if (enabled) {
            checkPermissionsForTriggers(resolved)
        }
    }

    // Precompute referencing profiles map once per profiles/triggers change instead of O(N*M) per card
    val referencingProfilesByTriggerId = remember(profiles, effectiveSavedTriggers) {
        effectiveSavedTriggers.associate { savedTrigger ->
            savedTrigger.id to profiles.filter { profile ->
                savedTrigger.id in profile.referencedTriggerIds ||
                    (profile.activationRules.isEmpty() && "trigger-${profile.id}" == savedTrigger.id)
            }
        }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .semantics { testTagsAsResourceId = true }
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = SETTINGS_GRID_MAX_WIDTH)
                        .fillMaxWidth(),
                ) {
                    TopAppBar(
                        title = {
                            Column {
                                Text(
                                    text = stringResource(R.string.profiles_title),
                                    style = MaterialTheme.typography.titleLarge,
                                )
                                Text(
                                    text = if (selectedTab == ProfilesTab.PROFILES) {
                                        stringResource(R.string.profiles_subtitle_precedence)
                                    } else {
                                        stringResource(R.string.triggers_subtitle_reusable)
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        },
                        navigationIcon = {
                            if (!hideBackArrow) {
                                IconButton(onClick = onBack) {
                                    Icon(
                                        imageVector = DryToastIcons.ArrowBack,
                                        contentDescription = stringResource(R.string.onboarding_back),
                                    )
                                }
                            }
                        },
                        actions = {
                            IconButton(
                                onClick = {
                                    hapticEngine.rotaryDetent()
                                    if (selectedTab == ProfilesTab.PROFILES) {
                                        isCreatingNewProfile = true
                                    } else {
                                        isCreatingNewStandaloneTrigger = true
                                    }
                                },
                                modifier = Modifier.testTag(ProfilesTestTags.TOP_ADD_BUTTON),
                            ) {
                                Icon(
                                    imageVector = DryToastIcons.Add,
                                    contentDescription = if (selectedTab == ProfilesTab.PROFILES) {
                                        stringResource(R.string.profiles_action_add_profile)
                                    } else {
                                        stringResource(R.string.profiles_action_add_trigger)
                                    },
                                )
                            }
                        },
                        scrollBehavior = scrollBehavior,
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                    )

                    val tabSegmentedColors = triggerEditorSegmentedButtonColors()
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .padding(bottom = 12.dp),
                    ) {
                        SegmentedButton(
                            selected = selectedTab == ProfilesTab.PROFILES,
                            onClick = {
                                if (selectedTab != ProfilesTab.PROFILES) {
                                    hapticEngine.rotaryDetent()
                                    selectedTab = ProfilesTab.PROFILES
                                }
                            },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                            colors = tabSegmentedColors,
                            modifier = Modifier.testTag(ProfilesTestTags.TAB_PROFILES),
                        ) {
                            Text(stringResource(R.string.profiles_title))
                        }
                        SegmentedButton(
                            selected = selectedTab == ProfilesTab.TRIGGERS,
                            onClick = {
                                if (selectedTab != ProfilesTab.TRIGGERS) {
                                    hapticEngine.rotaryDetent()
                                    selectedTab = ProfilesTab.TRIGGERS
                                }
                            },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                            colors = tabSegmentedColors,
                            modifier = Modifier.testTag(ProfilesTestTags.TAB_TRIGGERS),
                        ) {
                            Text(stringResource(R.string.triggers_tab_title))
                        }
                    }
                }

                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    thickness = 1.dp,
                )
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter,
        ) {
            val useTwoColumnGrid = maxWidth >= SETTINGS_GRID_BREAKPOINT
            val listContentPadding = PaddingValues(
                top = innerPadding.calculateTopPadding() + 16.dp,
                bottom = innerPadding.calculateBottomPadding() + 24.dp,
                start = 16.dp,
                end = 16.dp,
            )
            val hasGeo = profiles.any { profile ->
                profile.resolvedTriggers(savedTriggersById).any { it is ProfileTrigger.Geo }
            }

            when (selectedTab) {
                ProfilesTab.PROFILES -> {
                    val addProfileLabel = stringResource(R.string.profiles_action_add_profile)
                    if (useTwoColumnGrid) {
                        LazyVerticalStaggeredGrid(
                            columns = StaggeredGridCells.Fixed(2),
                            modifier = Modifier
                                .widthIn(max = SETTINGS_GRID_MAX_WIDTH)
                                .fillMaxSize()
                                .consumeWindowInsets(innerPadding)
                                .testTag(ProfilesTestTags.PROFILES_GRID),
                            contentPadding = listContentPadding,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalItemSpacing = 12.dp,
                        ) {
                            if (profiles.isEmpty()) {
                                item(key = "empty_state", span = StaggeredGridItemSpan.FullLine) {
                                    EmptyProfilesNotice()
                                }
                            } else {
                                gridItemsIndexed(
                                    items = profiles,
                                    key = { _, profile -> profile.id },
                                ) { index, profile ->
                                    ProfileCard(
                                        profile = profile,
                                        index = index,
                                        totalProfiles = profiles.size,
                                        savedTriggersById = savedTriggersById,
                                        currentLocation = currentLocation,
                                        onMoveUp = { moveProfile(index, index - 1) },
                                        onMoveDown = { moveProfile(index, index + 1) },
                                        onToggleEnabled = { enabled -> toggleProfileEnabled(profile, enabled) },
                                        onEditProfile = { editingProfileId = profile.id },
                                        onConfigureApps = { onConfigureProfileApps(profile.id) },
                                        onDelete = {
                                            hapticEngine.rotaryDetent()
                                            profilePendingDeletionId = profile.id
                                        },
                                    )
                                }
                            }

                            item(key = "add_profile_row", span = StaggeredGridItemSpan.FullLine) {
                                AddEntityOutlinedButton(
                                    label = addProfileLabel,
                                    testTag = ProfilesTestTags.ADD_PROFILE_BUTTON,
                                    onClick = {
                                        hapticEngine.rotaryDetent()
                                        isCreatingNewProfile = true
                                    },
                                )
                            }

                            if (locationTelemetry != null && hasGeo) {
                                item(key = "location_telemetry_footer", span = StaggeredGridItemSpan.FullLine) {
                                    LocationTelemetryFooterText(locationTelemetry)
                                }
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .widthIn(max = SETTINGS_MEDIUM_MAX_WIDTH)
                                .fillMaxSize()
                                .consumeWindowInsets(innerPadding)
                                .testTag(ProfilesTestTags.PROFILES_LIST),
                            contentPadding = listContentPadding,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            if (profiles.isEmpty()) {
                                item(key = "empty_state") {
                                    EmptyProfilesNotice()
                                }
                            } else {
                                itemsIndexed(
                                    items = profiles,
                                    key = { _, profile -> profile.id },
                                ) { index, profile ->
                                    ProfileCard(
                                        profile = profile,
                                        index = index,
                                        totalProfiles = profiles.size,
                                        savedTriggersById = savedTriggersById,
                                        currentLocation = currentLocation,
                                        onMoveUp = { moveProfile(index, index - 1) },
                                        onMoveDown = { moveProfile(index, index + 1) },
                                        onToggleEnabled = { enabled -> toggleProfileEnabled(profile, enabled) },
                                        onEditProfile = { editingProfileId = profile.id },
                                        onConfigureApps = { onConfigureProfileApps(profile.id) },
                                        onDelete = {
                                            hapticEngine.rotaryDetent()
                                            profilePendingDeletionId = profile.id
                                        },
                                    )
                                }
                            }

                            item(key = "add_profile_row") {
                                AddEntityOutlinedButton(
                                    label = addProfileLabel,
                                    testTag = ProfilesTestTags.ADD_PROFILE_BUTTON,
                                    onClick = {
                                        hapticEngine.rotaryDetent()
                                        isCreatingNewProfile = true
                                    },
                                )
                            }

                            if (locationTelemetry != null && hasGeo) {
                                item(key = "location_telemetry_footer") {
                                    LocationTelemetryFooterText(locationTelemetry)
                                }
                            }
                        }
                    }
                }

                ProfilesTab.TRIGGERS -> {
                    val addTriggerLabel = stringResource(R.string.profiles_action_add_trigger)
                    if (useTwoColumnGrid) {
                        LazyVerticalStaggeredGrid(
                            columns = StaggeredGridCells.Fixed(2),
                            modifier = Modifier
                                .widthIn(max = SETTINGS_GRID_MAX_WIDTH)
                                .fillMaxSize()
                                .consumeWindowInsets(innerPadding)
                                .testTag(ProfilesTestTags.TRIGGERS_GRID),
                            contentPadding = listContentPadding,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalItemSpacing = 12.dp,
                        ) {
                            if (effectiveSavedTriggers.isEmpty()) {
                                item(key = "empty_triggers_state", span = StaggeredGridItemSpan.FullLine) {
                                    EmptyTriggersNotice()
                                }
                            } else {
                                gridItems(
                                    items = effectiveSavedTriggers,
                                    key = { it.id },
                                ) { savedTrigger ->
                                    TriggerCard(
                                        savedTrigger = savedTrigger,
                                        referencingProfiles = referencingProfilesByTriggerId[savedTrigger.id].orEmpty(),
                                        currentLocation = currentLocation,
                                        onEdit = { editingTriggerId = savedTrigger.id },
                                        onDelete = {
                                            hapticEngine.rotaryDetent()
                                            triggerPendingDeletionId = savedTrigger.id
                                        },
                                    )
                                }
                            }

                            item(key = "add_trigger_row", span = StaggeredGridItemSpan.FullLine) {
                                AddEntityOutlinedButton(
                                    label = addTriggerLabel,
                                    testTag = ProfilesTestTags.ADD_TRIGGER_BUTTON,
                                    onClick = {
                                        hapticEngine.rotaryDetent()
                                        isCreatingNewStandaloneTrigger = true
                                    },
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .widthIn(max = SETTINGS_MEDIUM_MAX_WIDTH)
                                .fillMaxSize()
                                .consumeWindowInsets(innerPadding)
                                .testTag(ProfilesTestTags.TRIGGERS_LIST),
                            contentPadding = listContentPadding,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            if (effectiveSavedTriggers.isEmpty()) {
                                item(key = "empty_triggers_state") {
                                    EmptyTriggersNotice()
                                }
                            } else {
                                items(
                                    items = effectiveSavedTriggers,
                                    key = { it.id },
                                ) { savedTrigger ->
                                    TriggerCard(
                                        savedTrigger = savedTrigger,
                                        referencingProfiles = referencingProfilesByTriggerId[savedTrigger.id].orEmpty(),
                                        currentLocation = currentLocation,
                                        onEdit = { editingTriggerId = savedTrigger.id },
                                        onDelete = {
                                            hapticEngine.rotaryDetent()
                                            triggerPendingDeletionId = savedTrigger.id
                                        },
                                    )
                                }
                            }

                            item(key = "add_trigger_row") {
                                AddEntityOutlinedButton(
                                    label = addTriggerLabel,
                                    testTag = ProfilesTestTags.ADD_TRIGGER_BUTTON,
                                    onClick = {
                                        hapticEngine.rotaryDetent()
                                        isCreatingNewStandaloneTrigger = true
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    ProfilesDialogsAndSheets(
        profiles = profiles,
        effectiveSavedTriggers = effectiveSavedTriggers,
        editingProfile = editingProfile,
        onDismissEditProfile = { editingProfileId = null },
        isCreatingNewProfile = isCreatingNewProfile,
        onDismissCreateProfile = { isCreatingNewProfile = false },
        editingTrigger = editingTrigger,
        onDismissEditTrigger = {
            editingTriggerId = null
            pendingEnableAfterTriggerSaveProfileId = null
        },
        isCreatingNewStandaloneTrigger = isCreatingNewStandaloneTrigger,
        onDismissCreateStandaloneTrigger = { isCreatingNewStandaloneTrigger = false },
        showExactAlarmPermissionSheet = showExactAlarmPermissionSheet,
        onDismissExactAlarmPermissionSheet = { showExactAlarmPermissionSheet = false },
        onRequestExactAlarmPermission = onRequestExactAlarmPermission,
        profilePendingDeletion = profilePendingDeletion,
        onDismissDeleteProfile = { profilePendingDeletionId = null },
        onConfirmDeleteProfile = onDeleteProfile,
        triggerPendingDeletion = triggerPendingDeletion,
        onDismissDeleteTrigger = { triggerPendingDeletionId = null },
        onConfirmDeleteTrigger = ::removeTrigger,
        onSaveProfile = onSaveProfile,
        onPersistTrigger = ::persistTrigger,
        onCheckPermissionsForTriggers = ::checkPermissionsForTriggers,
        currentLocation = currentLocation,
        hapticEngine = hapticEngine,
        onUseCurrentLocation = onUseCurrentLocation,
        onOpenMapApp = onOpenMapApp,
        onRegisterNfcScanListener = onRegisterNfcScanListener,
        onRegisterNfcRegistrationListener = onRegisterNfcRegistrationListener,
        reservedBreakGlassTagUid = reservedBreakGlassTagUid,
    )
}
