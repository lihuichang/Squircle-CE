/*
 * Copyright Squircle CE contributors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.blacksquircle.ui.feature.settings.ui.versions

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.blacksquircle.ui.core.extensions.daggerViewModel
import com.blacksquircle.ui.core.extensions.showToast
import com.blacksquircle.ui.core.mvi.ViewEvent
import com.blacksquircle.ui.core.versions.VersionGroupModel
import com.blacksquircle.ui.core.versions.VersionModel
import com.blacksquircle.ui.core.versions.VersionOrigin
import com.blacksquircle.ui.ds.PreviewBackground
import com.blacksquircle.ui.ds.SquircleTheme
import com.blacksquircle.ui.ds.button.IconButton
import com.blacksquircle.ui.ds.button.TextButton
import com.blacksquircle.ui.ds.dialog.AlertDialog
import com.blacksquircle.ui.ds.divider.HorizontalDivider
import com.blacksquircle.ui.ds.preference.ListPreference
import com.blacksquircle.ui.ds.preference.Preference
import com.blacksquircle.ui.ds.preference.PreferenceGroup
import com.blacksquircle.ui.ds.scaffold.ScaffoldSuite
import com.blacksquircle.ui.ds.toolbar.Toolbar
import com.blacksquircle.ui.feature.editor.api.versions.DiffRow
import com.blacksquircle.ui.feature.editor.api.versions.DiffType
import com.blacksquircle.ui.feature.settings.R
import com.blacksquircle.ui.feature.settings.internal.SettingsComponent
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.blacksquircle.ui.ds.R as UiR

@Composable
internal fun VersionHistoryScreen(
    viewModel: VersionHistoryViewModel = daggerViewModel { context ->
        val component = SettingsComponent.buildOrGet(context)
        VersionHistoryViewModel.Factory().also(component::inject)
    }
) {
    val context = LocalContext.current
    val viewState by viewModel.viewState.collectAsStateWithLifecycle()
    var showClearDialog by remember { mutableStateOf(false) }
    var pendingGroupDelete by remember { mutableStateOf<VersionGroupModel?>(null) }

    VersionHistoryScreen(
        viewState = viewState,
        onBackClicked = viewModel::onBackClicked,
        onGroupClicked = viewModel::onGroupClicked,
        onGroupBackClicked = viewModel::onGroupBackClicked,
        onDeleteGroupClicked = { fileKey ->
            pendingGroupDelete = viewState.groups.firstOrNull { it.fileKey == fileKey }
        },
        onVersionClicked = viewModel::onVersionClicked,
        onVersionDeleteClicked = viewModel::onVersionDeleteClicked,
        onVersionPinClicked = viewModel::onVersionPinClicked,
        onPreviewDismissed = viewModel::onPreviewDismissed,
        onPreviewRestoreClicked = viewModel::onPreviewRestoreClicked,
        onClearAllClicked = { showClearDialog = true },
        onMaxCountChanged = viewModel::onMaxCountChanged,
        onMaxTotalSizeChanged = viewModel::onMaxTotalSizeChanged,
        onMaxFileSizeChanged = viewModel::onMaxFileSizeChanged,
        onAutosaveIntervalChanged = viewModel::onAutosaveIntervalChanged,
    )

    LaunchedEffect(Unit) {
        viewModel.viewEvent.collect { event ->
            when (event) {
                is ViewEvent.Toast -> context.showToast(text = event.message)
            }
        }
    }

    if (showClearDialog) {
        Dialog(onDismissRequest = { showClearDialog = false }) {
            AlertDialog(
                title = stringResource(R.string.settings_versions_clear_dialog_title),
                content = {
                    Text(
                        text = stringResource(R.string.settings_versions_clear_dialog_message),
                        color = SquircleTheme.colors.colorTextAndIconSecondary,
                        style = SquircleTheme.typography.text16Regular,
                    )
                },
                confirmButton = stringResource(R.string.settings_versions_clear_all),
                dismissButton = stringResource(android.R.string.cancel),
                onConfirmClicked = {
                    showClearDialog = false
                    viewModel.onClearAllClicked()
                },
                onDismissClicked = { showClearDialog = false },
            )
        }
    }

    val groupToDelete = pendingGroupDelete
    if (groupToDelete != null) {
        Dialog(onDismissRequest = { pendingGroupDelete = null }) {
            AlertDialog(
                title = stringResource(R.string.settings_versions_delete_dialog_title),
                content = {
                    Text(
                        text = stringResource(
                            R.string.settings_versions_delete_dialog_message,
                            groupToDelete.displayName,
                        ),
                        color = SquircleTheme.colors.colorTextAndIconSecondary,
                        style = SquircleTheme.typography.text16Regular,
                    )
                },
                confirmButton = stringResource(R.string.settings_versions_delete),
                dismissButton = stringResource(android.R.string.cancel),
                onConfirmClicked = {
                    pendingGroupDelete = null
                    viewModel.onDeleteGroupClicked(groupToDelete.fileKey)
                },
                onDismissClicked = { pendingGroupDelete = null },
            )
        }
    }
}

@Composable
private fun VersionHistoryScreen(
    viewState: VersionHistoryViewState,
    onBackClicked: () -> Unit = {},
    onGroupClicked: (VersionGroupModel) -> Unit = {},
    onGroupBackClicked: () -> Unit = {},
    onDeleteGroupClicked: (String) -> Unit = {},
    onVersionClicked: (VersionModel) -> Unit = {},
    onVersionDeleteClicked: (VersionModel) -> Unit = {},
    onVersionPinClicked: (VersionModel, Boolean) -> Unit = { _, _ -> },
    onPreviewDismissed: () -> Unit = {},
    onPreviewRestoreClicked: () -> Unit = {},
    onClearAllClicked: () -> Unit = {},
    onMaxCountChanged: (String) -> Unit = {},
    onMaxTotalSizeChanged: (String) -> Unit = {},
    onMaxFileSizeChanged: (String) -> Unit = {},
    onAutosaveIntervalChanged: (String) -> Unit = {},
) {
    BackHandler(
        enabled = viewState.preview != null || viewState.selectedGroup != null,
    ) {
        if (viewState.preview != null) {
            onPreviewDismissed()
        } else {
            onGroupBackClicked()
        }
    }

    val preview = viewState.preview
    if (preview != null) {
        VersionPreviewScreen(
            preview = preview,
            restoring = viewState.restoring,
            onBackClicked = onPreviewDismissed,
            onRestoreClicked = onPreviewRestoreClicked,
        )
        return
    }

    val selectedGroup = viewState.selectedGroup
    if (selectedGroup != null) {
        VersionListScreen(
            group = selectedGroup,
            versions = viewState.versions,
            onBackClicked = onGroupBackClicked,
            onVersionClicked = onVersionClicked,
            onVersionDeleteClicked = onVersionDeleteClicked,
            onVersionPinClicked = onVersionPinClicked,
        )
        return
    }

    val countValues = listOf(5, 10, 20, 50, 100)
    val sizeValues = listOf(50, 100, 200, 500, 1024)
    val fileSizeValues = listOf(1, 2, 5, 10, 20)
    val intervalValues = listOf(1, 5, 15, 30, 60)

    ScaffoldSuite(
        topBar = {
            Toolbar(
                title = stringResource(R.string.settings_header_versions_title),
                navigationIcon = UiR.drawable.ic_back,
                onNavigationClicked = onBackClicked,
            )
        },
    ) { contentPadding ->
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(contentPadding)
        ) {
            Preference(
                title = formatSize(viewState.totalSize),
                subtitle = stringResource(
                    R.string.settings_versions_total_subtitle,
                    viewState.versionCount,
                ),
            )
            HorizontalDivider()
            if (viewState.groups.isEmpty()) {
                Text(
                    text = stringResource(R.string.settings_versions_empty),
                    color = SquircleTheme.colors.colorTextAndIconSecondary,
                    style = SquircleTheme.typography.text14Regular,
                    modifier = Modifier.padding(16.dp),
                )
            } else {
                viewState.groups.forEach { group ->
                    Preference(
                        title = group.displayName,
                        subtitle = stringResource(
                            R.string.settings_versions_group_subtitle,
                            group.versionCount,
                            formatSize(group.sizeBytes),
                        ),
                        onClick = { onGroupClicked(group) },
                        trailingContent = {
                            IconButton(
                                iconResId = UiR.drawable.ic_delete,
                                onClick = { onDeleteGroupClicked(group.fileKey) },
                                contentDescription = stringResource(R.string.settings_versions_delete),
                            )
                        },
                    )
                    HorizontalDivider()
                }
                Preference(
                    title = stringResource(R.string.settings_versions_clear_all),
                    onClick = onClearAllClicked,
                )
            }
            HorizontalDivider()
            PreferenceGroup(
                title = stringResource(R.string.settings_versions_category_limits)
            )
            ListPreference(
                title = stringResource(R.string.settings_versions_max_count_title),
                subtitle = stringResource(R.string.settings_versions_max_count_subtitle),
                entries = countValues.map { it.toString() }.toTypedArray(),
                entryValues = countValues.map { it.toString() }.toTypedArray(),
                selectedValue = viewState.maxCount.toString(),
                onValueSelected = onMaxCountChanged,
            )
            ListPreference(
                title = stringResource(R.string.settings_versions_max_total_size_title),
                subtitle = stringResource(R.string.settings_versions_max_total_size_subtitle),
                entries = sizeValues
                    .map { stringResource(R.string.settings_versions_value_mb, it) }
                    .toTypedArray(),
                entryValues = sizeValues.map { it.toString() }.toTypedArray(),
                selectedValue = viewState.maxTotalSizeMb.toString(),
                onValueSelected = onMaxTotalSizeChanged,
            )
            ListPreference(
                title = stringResource(R.string.settings_versions_max_file_size_title),
                subtitle = stringResource(R.string.settings_versions_max_file_size_subtitle),
                entries = fileSizeValues
                    .map { stringResource(R.string.settings_versions_value_mb, it) }
                    .toTypedArray(),
                entryValues = fileSizeValues.map { it.toString() }.toTypedArray(),
                selectedValue = viewState.maxFileSizeMb.toString(),
                onValueSelected = onMaxFileSizeChanged,
            )
            ListPreference(
                title = stringResource(R.string.settings_versions_autosave_interval_title),
                subtitle = stringResource(R.string.settings_versions_autosave_interval_subtitle),
                entries = intervalValues
                    .map { stringResource(R.string.settings_versions_value_min, it) }
                    .toTypedArray(),
                entryValues = intervalValues.map { it.toString() }.toTypedArray(),
                selectedValue = viewState.autosaveIntervalMin.toString(),
                onValueSelected = onAutosaveIntervalChanged,
            )
        }
    }
}

@Composable
private fun VersionListScreen(
    group: VersionGroupModel,
    versions: List<VersionModel>,
    onBackClicked: () -> Unit = {},
    onVersionClicked: (VersionModel) -> Unit = {},
    onVersionDeleteClicked: (VersionModel) -> Unit = {},
    onVersionPinClicked: (VersionModel, Boolean) -> Unit = { _, _ -> },
) {
    ScaffoldSuite(
        topBar = {
            Toolbar(
                title = group.displayName,
                subtitle = stringResource(
                    R.string.settings_versions_group_subtitle,
                    group.versionCount,
                    formatSize(group.sizeBytes),
                ),
                navigationIcon = UiR.drawable.ic_back,
                onNavigationClicked = onBackClicked,
            )
        },
    ) { contentPadding ->
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(contentPadding)
        ) {
            if (versions.isEmpty()) {
                Text(
                    text = stringResource(R.string.settings_versions_empty),
                    color = SquircleTheme.colors.colorTextAndIconSecondary,
                    style = SquircleTheme.typography.text14Regular,
                    modifier = Modifier.padding(16.dp),
                )
            } else {
                versions.forEach { version ->
                    Preference(
                        title = formatDate(version.createdAt),
                        subtitle = versionSubtitle(version),
                        onClick = { onVersionClicked(version) },
                        trailingContent = {
                            IconButton(
                                iconResId = UiR.drawable.ic_marker,
                                onClick = { onVersionPinClicked(version, !version.pinned) },
                                contentDescription = stringResource(
                                    if (version.pinned) {
                                        R.string.settings_versions_unpin
                                    } else {
                                        R.string.settings_versions_pin
                                    }
                                ),
                            )
                            IconButton(
                                iconResId = UiR.drawable.ic_delete,
                                onClick = { onVersionDeleteClicked(version) },
                                contentDescription = stringResource(R.string.settings_versions_delete),
                            )
                        },
                    )
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun VersionPreviewScreen(
    preview: VersionPreviewState,
    restoring: Boolean = false,
    onBackClicked: () -> Unit = {},
    onRestoreClicked: () -> Unit = {},
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SquircleTheme.colors.colorBackgroundPrimary)
    ) {
        Toolbar(
            title = formatDate(preview.version.createdAt),
            subtitle = "${preview.version.displayName} · ${versionSubtitle(preview.version)}",
            navigationIcon = UiR.drawable.ic_back,
            onNavigationClicked = onBackClicked,
        )
        if (preview.diff.truncated) {
            Text(
                text = stringResource(R.string.settings_versions_diff_too_large),
                color = SquircleTheme.colors.colorTextAndIconSecondary,
                style = SquircleTheme.typography.text12Regular,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        HorizontalDivider()
        LazyColumn(modifier = Modifier.weight(1f)) {
            items(preview.diff.rows) { row ->
                DiffLine(row)
            }
        }
        HorizontalDivider()
        Row(
            horizontalArrangement = Arrangement.End,
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            TextButton(
                text = stringResource(R.string.settings_versions_restore),
                enabled = !restoring,
                onClick = onRestoreClicked,
            )
        }
    }
}

@Composable
private fun DiffLine(row: DiffRow) {
    val monospace = SquircleTheme.typography.text12Regular.copy(fontFamily = FontFamily.Monospace)
    val background = when (row.type) {
        DiffType.INSERT -> SquircleTheme.colors.colorTextAndIconSuccess.copy(alpha = 0.12f)
        DiffType.DELETE -> SquircleTheme.colors.colorTextAndIconError.copy(alpha = 0.12f)
        DiffType.UNCHANGED -> Color.Transparent
    }
    val prefix = when (row.type) {
        DiffType.INSERT -> "+"
        DiffType.DELETE -> "-"
        DiffType.UNCHANGED -> " "
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(background)
            .padding(horizontal = 12.dp, vertical = 2.dp)
    ) {
        Text(
            text = prefix,
            color = SquircleTheme.colors.colorTextAndIconSecondary,
            style = monospace,
        )
        Text(
            text = row.text,
            color = SquircleTheme.colors.colorTextAndIconPrimary,
            style = monospace,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

@Composable
private fun versionSubtitle(version: VersionModel): String {
    val parts = mutableListOf(formatSize(version.sizeBytes), originLabel(version.origin))
    if (version.pinned) {
        parts.add(stringResource(R.string.settings_versions_pinned))
    }
    return parts.joinToString(separator = " · ")
}

@Composable
private fun originLabel(origin: VersionOrigin): String {
    return stringResource(
        when (origin) {
            VersionOrigin.OPEN -> R.string.settings_versions_origin_open
            VersionOrigin.SAVE -> R.string.settings_versions_origin_save
            VersionOrigin.SAVE_AS -> R.string.settings_versions_origin_save_as
            VersionOrigin.AUTOSAVE -> R.string.settings_versions_origin_autosave
            VersionOrigin.RESTORE -> R.string.settings_versions_origin_restore
            VersionOrigin.RESTORE_BACKUP -> R.string.settings_versions_origin_restore_backup
        }
    )
}

private fun formatDate(timestamp: Long): String {
    return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(timestamp))
}

private fun formatSize(bytes: Long): String {
    return when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    }
}

@PreviewLightDark
@Composable
private fun VersionHistoryScreenPreview() {
    PreviewBackground {
        VersionHistoryScreen(
            viewState = VersionHistoryViewState(
                groups = listOf(
                    VersionGroupModel(
                        fileKey = "123",
                        fileUri = "file:///storage/emulated/0/Documents/Main.kt",
                        filesystemUuid = "local",
                        displayName = "Main.kt",
                        versionCount = 8,
                        sizeBytes = 24 * 1024,
                        lastSavedAt = 0L,
                    )
                ),
                totalSize = 24 * 1024,
                versionCount = 8,
            ),
        )
    }
}