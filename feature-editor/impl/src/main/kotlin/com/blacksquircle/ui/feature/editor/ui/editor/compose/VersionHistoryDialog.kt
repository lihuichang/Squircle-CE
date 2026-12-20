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

package com.blacksquircle.ui.feature.editor.ui.editor.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.blacksquircle.ui.core.versions.VersionModel
import com.blacksquircle.ui.core.versions.VersionOrigin
import com.blacksquircle.ui.ds.SquircleTheme
import com.blacksquircle.ui.ds.button.IconButton
import com.blacksquircle.ui.ds.button.TextButton
import com.blacksquircle.ui.ds.divider.HorizontalDivider
import com.blacksquircle.ui.ds.preference.Preference
import com.blacksquircle.ui.ds.toolbar.Toolbar
import com.blacksquircle.ui.feature.editor.R
import com.blacksquircle.ui.feature.editor.api.versions.DiffRow
import com.blacksquircle.ui.feature.editor.api.versions.DiffType
import com.blacksquircle.ui.feature.editor.ui.editor.model.VersionPreviewState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.blacksquircle.ui.ds.R as UiR

@Composable
internal fun VersionHistoryDialog(
    documentName: String,
    versions: List<VersionModel>,
    preview: VersionPreviewState?,
    onDismiss: () -> Unit = {},
    onVersionClicked: (VersionModel) -> Unit = {},
    onPreviewDismissed: () -> Unit = {},
    onRestoreClicked: (VersionModel) -> Unit = {},
    onDeleteClicked: (VersionModel) -> Unit = {},
    onPinClicked: (VersionModel, Boolean) -> Unit = { _, _ -> },
    onExportClicked: (VersionModel) -> Unit = {},
) {
    Dialog(
        onDismissRequest = if (preview != null) onPreviewDismissed else onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(SquircleTheme.colors.colorBackgroundPrimary)
        ) {
            if (preview != null) {
                VersionPreview(
                    preview = preview,
                    onBackClicked = onPreviewDismissed,
                    onRestoreClicked = { onRestoreClicked(preview.version) },
                    onExportClicked = { onExportClicked(preview.version) },
                )
            } else {
                VersionList(
                    documentName = documentName,
                    versions = versions,
                    onDismiss = onDismiss,
                    onVersionClicked = onVersionClicked,
                    onDeleteClicked = onDeleteClicked,
                    onPinClicked = onPinClicked,
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.VersionList(
    documentName: String,
    versions: List<VersionModel>,
    onDismiss: () -> Unit = {},
    onVersionClicked: (VersionModel) -> Unit = {},
    onDeleteClicked: (VersionModel) -> Unit = {},
    onPinClicked: (VersionModel, Boolean) -> Unit = { _, _ -> },
) {
    Toolbar(
        title = stringResource(R.string.editor_versions_title),
        subtitle = documentName,
        navigationIcon = UiR.drawable.ic_close,
        onNavigationClicked = onDismiss,
    )
    HorizontalDivider()
    if (versions.isEmpty()) {
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            Text(
                text = stringResource(R.string.editor_versions_empty),
                color = SquircleTheme.colors.colorTextAndIconSecondary,
                style = SquircleTheme.typography.text14Regular,
                modifier = Modifier.align(Alignment.Center),
            )
        }
    } else {
        LazyColumn(modifier = Modifier.weight(1f)) {
            items(versions, key = { version -> version.id }) { version ->
                Preference(
                    title = formatDate(version.createdAt),
                    subtitle = subtitleFor(version),
                    onClick = { onVersionClicked(version) },
                    leadingContent = {
                        Icon(
                            painter = painterResource(UiR.drawable.ic_file_clock),
                            contentDescription = null,
                            tint = SquircleTheme.colors.colorTextAndIconSecondary,
                        )
                    },
                    trailingContent = {
                        IconButton(
                            iconResId = UiR.drawable.ic_marker,
                            onClick = { onPinClicked(version, !version.pinned) },
                            contentDescription = stringResource(
                                if (version.pinned) {
                                    R.string.editor_versions_unpin
                                } else {
                                    R.string.editor_versions_pin
                                }
                            ),
                        )
                        IconButton(
                            iconResId = UiR.drawable.ic_delete,
                            onClick = { onDeleteClicked(version) },
                            contentDescription = stringResource(R.string.editor_versions_delete),
                        )
                    },
                )
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun ColumnScope.VersionPreview(
    preview: VersionPreviewState,
    onBackClicked: () -> Unit = {},
    onRestoreClicked: () -> Unit = {},
    onExportClicked: () -> Unit = {},
) {
    Toolbar(
        title = formatDate(preview.version.createdAt),
        subtitle = "${preview.version.displayName} · ${subtitleFor(preview.version)}",
        navigationIcon = UiR.drawable.ic_back,
        onNavigationClicked = onBackClicked,
        navigationActions = {
            IconButton(
                iconResId = UiR.drawable.ic_save_as,
                onClick = onExportClicked,
                contentDescription = stringResource(R.string.editor_versions_export),
            )
        },
    )
    if (preview.truncated) {
        Text(
            text = stringResource(R.string.editor_versions_diff_too_large),
            color = SquircleTheme.colors.colorTextAndIconSecondary,
            style = SquircleTheme.typography.text12Regular,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }
    HorizontalDivider()
    LazyColumn(modifier = Modifier.weight(1f)) {
        items(preview.rows) { row ->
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
            text = stringResource(R.string.editor_versions_restore),
            onClick = onRestoreClicked,
        )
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
private fun subtitleFor(version: VersionModel): String {
    val parts = mutableListOf(formatSize(version.sizeBytes), originLabel(version.origin))
    if (version.pinned) {
        parts.add(stringResource(R.string.editor_versions_pinned))
    }
    return parts.joinToString(separator = " · ")
}

@Composable
private fun originLabel(origin: VersionOrigin): String {
    return stringResource(
        when (origin) {
            VersionOrigin.OPEN -> R.string.editor_versions_origin_open
            VersionOrigin.SAVE -> R.string.editor_versions_origin_save
            VersionOrigin.SAVE_AS -> R.string.editor_versions_origin_save_as
            VersionOrigin.AUTOSAVE -> R.string.editor_versions_origin_autosave
            VersionOrigin.RESTORE -> R.string.editor_versions_origin_restore
            VersionOrigin.RESTORE_BACKUP -> R.string.editor_versions_origin_restore_backup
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