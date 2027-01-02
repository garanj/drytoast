package com.garan.drytoast.ui.settings

import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.NfcTagEntry

/**
 * Deterministic `Modifier.testTag(...)` identifiers for Profiles, Triggers, and editor sheets.
 */
object ProfilesTestTags {
    const val TAB_PROFILES = "profiles_tab_profiles"
    const val TAB_TRIGGERS = "profiles_tab_triggers"
    const val PROFILES_LIST = "profiles_single_column_list"
    const val TRIGGERS_LIST = "triggers_single_column_list"
    const val PROFILES_GRID = "profiles_two_column_grid"
    const val TRIGGERS_GRID = "triggers_two_column_grid"
    const val TOP_ADD_BUTTON = "profiles_top_add_button"
    const val ADD_PROFILE_BUTTON = "profiles_add_profile_button"
    const val ADD_TRIGGER_BUTTON = "profiles_add_trigger_button"

    const val PROFILE_EDITOR_NAME_INPUT = "profile_editor_name_input"
    const val PROFILE_EDITOR_ADD_FIRST_TRIGGER = "profile_editor_add_first_trigger"
    const val PROFILE_EDITOR_ADD_OR_RULE = "profile_editor_add_or_rule"
    const val PROFILE_EDITOR_SAVE_BUTTON = "profile_editor_save_button"
    const val PROFILE_EDITOR_CANCEL_BUTTON = "profile_editor_cancel_button"

    const val TRIGGER_PICKER_CREATE_NEW = "trigger_picker_create_new"
    const val TRIGGER_EDITOR_NAME_INPUT = "trigger_editor_name_input"
    const val TRIGGER_EDITOR_TYPE_SCHEDULE = "trigger_editor_type_schedule"
    const val TRIGGER_EDITOR_TYPE_GEO = "trigger_editor_type_geo"
    const val TRIGGER_EDITOR_TYPE_NFC = "trigger_editor_type_nfc"
    const val TRIGGER_EDITOR_NFC_MODE_TOGGLE = "trigger_editor_nfc_mode_toggle"
    const val TRIGGER_EDITOR_NFC_MODE_TIMED = "trigger_editor_nfc_mode_timed"
    const val TRIGGER_EDITOR_NFC_MODE_AUTO_LOCK = "trigger_editor_nfc_mode_auto_lock"
    const val TRIGGER_EDITOR_NFC_AUTO_LOCK_TIME = "trigger_editor_nfc_auto_lock_time"
    const val TRIGGER_EDITOR_NFC_AUTO_LOCK_END_TIME = "trigger_editor_nfc_auto_lock_end_time"
    const val TRIGGER_EDITOR_NFC_LOCK_SETTINGS_WHILE_ACTIVE = "trigger_editor_nfc_lock_settings_while_active"
    const val TRIGGER_EDITOR_NFC_MAX_USES_VALUE = "trigger_editor_nfc_max_uses_value"
    const val TRIGGER_EDITOR_NFC_MAX_USES_DECREMENT = "trigger_editor_nfc_max_uses_decrement"
    const val TRIGGER_EDITOR_NFC_MAX_USES_INCREMENT = "trigger_editor_nfc_max_uses_increment"
    const val TRIGGER_EDITOR_NFC_REGISTRATION_STATUS = "trigger_editor_nfc_registration_status"
    const val TRIGGER_EDITOR_SCAN_BARCODE_BUTTON = "trigger_editor_scan_barcode_button"
    const val TRIGGER_EDITOR_SAVE_BUTTON = "trigger_editor_save_button"
    const val TRIGGER_EDITOR_CANCEL_BUTTON = "trigger_editor_cancel_button"
    const val TRIGGER_EDITOR_SCHEDULE_SAME_EVERY_DAY = "trigger_editor_schedule_same_every_day"
    const val TRIGGER_EDITOR_SCHEDULE_ALL_DAY = "trigger_editor_schedule_all_day"
    const val TRIGGER_EDITOR_SCHEDULE_START_TIME = "trigger_editor_schedule_start_time"
    const val TRIGGER_EDITOR_SCHEDULE_END_TIME = "trigger_editor_schedule_end_time"
    const val TRIGGER_EDITOR_SCHEDULE_ZERO_DURATION_ERROR = "trigger_editor_schedule_zero_duration_error"

    const val DELETE_CONFIRM_BUTTON = "profiles_delete_confirm_button"
    const val DELETE_CANCEL_BUTTON = "profiles_delete_cancel_button"

    const val TIME_PICKER_DIAL = "time_picker_dial"
    const val TIME_PICKER_INPUT = "time_picker_input"
    const val TIME_PICKER_MODE_TOGGLE = "time_picker_mode_toggle"
    const val TIME_PICKER_CONFIRM_BUTTON = "time_picker_confirm_button"
    const val TIME_PICKER_CANCEL_BUTTON = "time_picker_cancel_button"

    fun profileCard(id: String): String = "profile_card_$id"
    fun profileToggle(id: String): String = "profile_toggle_$id"
    fun profileMoveUp(id: String): String = "profile_move_up_$id"
    fun profileMoveDown(id: String): String = "profile_move_down_$id"
    fun profileEditRules(id: String): String = "profile_edit_rules_$id"
    fun profileConfigureApps(id: String): String = "profile_configure_apps_$id"
    fun profileDelete(id: String): String = "profile_delete_$id"

    fun triggerCard(id: String): String = "trigger_card_$id"
    fun triggerDelete(id: String): String = "trigger_delete_$id"

    fun profileRuleCard(ruleIndex: Int): String = "profile_rule_card_$ruleIndex"
    fun profileRuleAddAnd(ruleIndex: Int): String = "profile_rule_${ruleIndex}_add_and"
    fun profileRuleTriggerRow(ruleIndex: Int, triggerId: String): String =
        "profile_rule_${ruleIndex}_trigger_$triggerId"
    fun profileRuleRemoveTrigger(ruleIndex: Int, triggerId: String): String =
        "profile_rule_${ruleIndex}_remove_$triggerId"

    fun triggerPickerItem(triggerId: String): String = "trigger_picker_item_$triggerId"

    fun triggerEditorScheduleDay(day: DayOfWeek): String = "trigger_editor_schedule_day_${day.name}"
    fun triggerEditorScheduleDayAllDay(day: DayOfWeek): String = "trigger_editor_schedule_day_all_day_${day.name}"
    fun triggerEditorScheduleDayStart(day: DayOfWeek): String = "trigger_editor_schedule_day_start_${day.name}"
    fun triggerEditorScheduleDayEnd(day: DayOfWeek): String = "trigger_editor_schedule_day_end_${day.name}"
    fun triggerEditorNfcDuration(minutes: Int): String = "trigger_editor_nfc_duration_$minutes"
    fun triggerEditorNfcAutoLockDay(day: DayOfWeek): String = "trigger_editor_nfc_auto_lock_day_${day.name}"
    fun triggerEditorNfcAutoLockSafety(minutes: Int?): String =
        "trigger_editor_nfc_auto_lock_safety_${minutes?.toString() ?: "tag_only"}"
    fun triggerEditorNfcTagLabel(uid: String): String = "trigger_editor_nfc_tag_label_${NfcTagEntry.normalizeUid(uid)}"
    fun triggerEditorNfcTagRemove(uid: String): String =
        "trigger_editor_nfc_tag_remove_${NfcTagEntry.normalizeUid(uid)}"
    fun triggerEditorBarcodeTagLabel(id: String): String = "trigger_editor_barcode_tag_label_$id"
    fun triggerEditorBarcodeTagRemove(id: String): String = "trigger_editor_barcode_tag_remove_$id"
}
