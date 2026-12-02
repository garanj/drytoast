package com.garan.drytoast.core.model

/**
 * Represents an installed launchable application component with its display label.
 *
 * @property component The unique component key (package, activity, user serial).
 * @property label The human-readable application label (e.g. "Phone", "Settings").
 */
data class InstalledApp(
    val component: ComponentKey,
    val label: String,
    val shortcutId: String? = null,
    val parentAppLabel: String? = null,
) {
    init {
        require(label.isNotBlank()) { "label must not be blank" }
        if (shortcutId != null) {
            require(shortcutId.isNotBlank()) { "shortcutId must not be blank" }
            require(!parentAppLabel.isNullOrBlank()) { "parentAppLabel must not be blank when shortcutId is set" }
        } else {
            require(parentAppLabel == null) { "parentAppLabel must be null when shortcutId is null" }
        }
    }

    val isShortcut: Boolean
        get() = shortcutId != null

    val quickActionKey: String = if (shortcutId != null) {
        "shortcut:${component.id}/$shortcutId"
    } else {
        component.id
    }
}
