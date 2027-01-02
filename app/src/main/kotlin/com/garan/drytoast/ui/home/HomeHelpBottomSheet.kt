package com.garan.drytoast.ui.home

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import com.garan.drytoast.R
import com.garan.drytoast.ui.settings.DryToastIcons
import com.garan.drytoast.ui.settings.rememberRestorableModalBottomSheetState

const val HOME_HELP_SHEET_TEST_TAG = "home_help_sheet"
const val HOME_HELP_DOCS_BUTTON_TEST_TAG = "home_help_docs_button"
const val HOME_HELP_SETTINGS_BUTTON_TEST_TAG = "home_help_settings_button"
const val HOME_HELP_CLOSE_BUTTON_TEST_TAG = "home_help_close_button"

/**
 * Offline quick-reference bottom sheet accessible from the ambient Home canvas.
 * Summarizes essential launcher gestures, `:commands`, and profile/permission status badges,
 * with direct actions for the full configuration guide and Dry Toast Settings.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun HomeHelpBottomSheet(
    onDismiss: () -> Unit,
    onOpenDocumentation: ((String) -> Unit)? = null,
    onOpenSettings: () -> Unit = {},
    showSettingsAction: Boolean = true,
) {
    val context = LocalContext.current
    val docsUrl = stringResource(R.string.docs_website_url)
    val sheetState = rememberRestorableModalBottomSheetState()
    val openDocsHandler: () -> Unit = {
        if (onOpenDocumentation != null) {
            onOpenDocumentation(docsUrl)
        } else {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(docsUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(intent) }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        sheetMaxWidth = 560.dp,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        modifier = Modifier
            .testTag(HOME_HELP_SHEET_TEST_TAG)
            .semantics { testTagsAsResourceId = true },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp),
        ) {
            Text(
                text = stringResource(R.string.home_help_sheet_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.home_help_sheet_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            Spacer(modifier = Modifier.height(4.dp))

            HelpReferenceItem(
                title = stringResource(R.string.home_help_item_search_title),
                body = stringResource(R.string.home_help_item_search_body),
            )
            HelpReferenceItem(
                title = stringResource(R.string.home_help_item_settings_title),
                body = stringResource(R.string.home_help_item_settings_body),
            )
            HelpReferenceItem(
                title = stringResource(R.string.home_help_item_commands_title),
                body = stringResource(R.string.home_help_item_commands_body),
            )
            HelpReferenceItem(
                title = stringResource(R.string.home_help_item_badges_title),
                body = stringResource(R.string.home_help_item_badges_body),
            )

            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider(
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            Spacer(modifier = Modifier.height(16.dp))

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag(HOME_HELP_CLOSE_BUTTON_TEST_TAG),
                ) {
                    Text(text = stringResource(R.string.action_close))
                }
                OutlinedButton(
                    onClick = openDocsHandler,
                    modifier = Modifier.testTag(HOME_HELP_DOCS_BUTTON_TEST_TAG),
                ) {
                    Icon(
                        imageVector = DryToastIcons.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = stringResource(R.string.home_help_open_docs))
                }
                if (showSettingsAction) {
                    Button(
                        onClick = onOpenSettings,
                        modifier = Modifier.testTag(HOME_HELP_SETTINGS_BUTTON_TEST_TAG),
                    ) {
                        Text(text = stringResource(R.string.settings_title))
                    }
                }
            }
        }
    }
}

@Composable
private fun HelpReferenceItem(title: String, body: String) {
    ListItem(
        headlineContent = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        },
        supportingContent = {
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}
