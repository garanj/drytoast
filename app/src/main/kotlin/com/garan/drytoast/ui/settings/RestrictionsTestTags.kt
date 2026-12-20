package com.garan.drytoast.ui.settings

/**
 * Deterministic `Modifier.testTag(...)` constants for Managed App Restrictions, URL Lists,
 * and v1 backup import confirmation dialogs.
 */
object RestrictionsTestTags {
    const val MANAGED_APPS_LIST = "managed_apps_list"
    const val MANAGED_APPS_LOADING = "managed_apps_loading"
    const val MANAGED_APPS_EMPTY = "managed_apps_empty"
    const val MANAGED_APPS_MANAGE_URL_LISTS = "managed_apps_manage_url_lists"
    const val PROFILE_MANAGED_RESTRICTIONS_ROW = "profile_managed_restrictions_row"

    const val URL_LISTS_LIST = "url_lists_list"
    const val URL_LISTS_EMPTY = "url_lists_empty"
    const val URL_LISTS_ADD_BUTTON = "url_lists_add_button"
    const val URL_LIST_EDITOR_SHEET = "url_list_editor_sheet"
    const val URL_LIST_EDITOR_NAME_INPUT = "url_list_editor_name_input"
    const val URL_LIST_EDITOR_ENTRIES_INPUT = "url_list_editor_entries_input"
    const val URL_LIST_EDITOR_PREVIEW_COUNT = "url_list_editor_preview_count"
    const val URL_LIST_EDITOR_DROPPED_DENYLISTED = "url_list_editor_dropped_denylisted"
    const val URL_LIST_EDITOR_DROPPED_OVER_LIMIT = "url_list_editor_dropped_over_limit"
    const val URL_LIST_EDITOR_FULL_URL_TIP = "url_list_editor_full_url_tip"
    const val URL_LIST_EDITOR_SAVE_BUTTON = "url_list_editor_save_button"
    const val URL_LIST_EDITOR_CANCEL_BUTTON = "url_list_editor_cancel_button"
    const val URL_LIST_DELETE_DIALOG = "url_list_delete_dialog"
    const val URL_LIST_DELETE_CONFIRM = "url_list_delete_confirm"
    const val URL_LIST_DELETE_CANCEL = "url_list_delete_cancel"

    const val EDITOR_LIST = "restriction_editor_list"
    const val EDITOR_LOADING = "restriction_editor_loading"
    const val EDITOR_EMPTY = "restriction_editor_empty"
    const val EDITOR_ALLOW_ALL_NOTICE = "restriction_editor_allow_all_notice"
    const val EDITOR_FILTER_COMMON = "restriction_editor_filter_common"
    const val EDITOR_FILTER_SET = "restriction_editor_filter_set"
    const val EDITOR_FILTER_ALL = "restriction_editor_filter_all"
    const val EDITOR_SHEET = "restriction_editor_sheet"
    const val EDITOR_DESCRIPTION_TEXT = "restriction_editor_description_text"
    const val EDITOR_DESCRIPTION_TOGGLE = "restriction_editor_description_toggle"
    const val EDITOR_CHOICE_SHEET = "restriction_editor_choice_sheet"
    const val EDITOR_MULTI_SELECT_SHEET = "restriction_editor_multi_select_sheet"

    const val IMPORT_V1_WARNING_DIALOG = "settings_import_v1_warning_dialog"
    const val IMPORT_V1_WARNING_CONFIRM = "settings_import_v1_warning_confirm"
    const val IMPORT_V1_WARNING_CANCEL = "settings_import_v1_warning_cancel"

    fun managedAppRow(packageName: String): String = "managed_app_row_$packageName"
    fun urlListCard(listId: String): String = "url_list_card_$listId"
    fun urlListDelete(listId: String): String = "url_list_delete_$listId"
    fun restrictionRow(key: String): String = "restriction_row_$key"
    fun restrictionModeOption(key: String, mode: String): String = "restriction_mode_${key}_$mode"
    fun restrictionBoolSwitch(key: String): String = "restriction_bool_$key"
    fun restrictionTextInput(key: String): String = "restriction_text_$key"
    fun restrictionPickerTrigger(key: String): String = "restriction_picker_$key"
    fun restrictionPickerOption(value: String): String = "restriction_picker_option_$value"
    fun urlBlockAllSwitch(key: String): String = "restriction_url_block_all_$key"
    fun urlListAttachChip(key: String, listId: String): String = "restriction_url_chip_${key}_$listId"
    fun urlOverflowWarning(key: String): String = "restriction_url_overflow_$key"
    fun urlManageListsButton(key: String): String = "restriction_url_manage_lists_$key"
}
