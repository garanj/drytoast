package com.garan.drytoast.core.model

/**
 * Represents a static manifest shortcut declared by an installed application.
 *
 * @property parentComponent Launchable component key of the parent application owning this shortcut.
 * @property shortcutId Stable manifest shortcut identifier (`ShortcutInfo.getId()`).
 * @property label Concise user-visible action label (`ShortcutInfo.getShortLabel()`).
 * @property parentAppLabel Human-readable label of the parent application (e.g. `"Calendar"`).
 */
data class AppShortcut(
    val parentComponent: ComponentKey,
    val shortcutId: String,
    val label: String,
    val parentAppLabel: String,
) {
    init {
        require(shortcutId.isNotBlank()) { "shortcutId must not be blank" }
        require(label.isNotBlank()) { "label must not be blank" }
        require(parentAppLabel.isNotBlank()) { "parentAppLabel must not be blank" }
    }

    val key: String = "shortcut:${parentComponent.id}/$shortcutId"

    fun toQuickActionApp(): InstalledApp = InstalledApp(
        component = parentComponent,
        label = label,
        shortcutId = shortcutId,
        parentAppLabel = parentAppLabel,
    )
}
