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

package com.blacksquircle.ui.feature.settings.ui.history

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.blacksquircle.ui.core.extensions.daggerViewModel
import com.blacksquircle.ui.core.extensions.showToast
import com.blacksquircle.ui.core.history.FileHistoryEntry
import com.blacksquircle.ui.core.history.FileHistoryGroup
import com.blacksquircle.ui.core.history.FileHistoryOrigin
import com.blacksquircle.ui.core.mvi.ViewEvent
import com.blacksquircle.ui.ds.PreviewBackground
import com.blacksquircle.ui.ds.SquircleTheme
import com.blacksquircle.ui.ds.button.IconButton
import com.blacksquircle.ui.ds.button.TextButton
import com.blacksquircle.ui.ds.dialog.AlertDialog
import com.blacksquircle.ui.ds.divider.HorizontalDivider
import com.blacksquircle.ui.ds.extensions.relativeTime
import com.blacksquircle.ui.ds.preference.ListPreference
import com.blacksquircle.ui.ds.preference.ListSelection
import com.blacksquircle.ui.ds.preference.Preference
import com.blacksquircle.ui.ds.preference.PreferenceGroup
import com.blacksquircle.ui.ds.scaffold.ScaffoldSuite
import com.blacksquircle.ui.ds.toolbar.Toolbar
import com.blacksquircle.ui.feature.editor.api.diff.DiffItem
import com.blacksquircle.ui.feature.editor.api.diff.DiffRow
import com.blacksquircle.ui.feature.editor.api.diff.DiffType
import com.blacksquircle.ui.feature.editor.api.diff.HistoryDiffLayoutBuilder
import com.blacksquircle.ui.feature.settings.R
import com.blacksquircle.ui.feature.settings.internal.SettingsComponent
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.blacksquircle.ui.ds.R as UiR

@Composable
internal fun FileHistoryScreen(
    viewModel: FileHistoryViewModel = daggerViewModel { context ->
        val component = SettingsComponent.buildOrGet(context)
        FileHistoryViewModel.Factory().also(component::inject)
    }
) {
    val context = LocalContext.current
    val viewState by viewModel.viewState.collectAsStateWithLifecycle()
    var showClearDialog by remember { mutableStateOf(false) }
    var pendingGroupDelete by remember { mutableStateOf<FileHistoryGroup?>(null) }

    FileHistoryScreen(
        viewState = viewState,
        onBackClicked = viewModel::onBackClicked,
        onGroupClicked = viewModel::onGroupClicked,
        onGroupBackClicked = viewModel::onGroupBackClicked,
        onDeleteGroupClicked = { fileKey ->
            pendingGroupDelete = viewState.groups.firstOrNull { it.fileKey == fileKey }
        },
        onEntryClicked = viewModel::onEntryClicked,
        onHistoryDeleteClicked = viewModel::onHistoryDeleteClicked,
        onHistoryPinClicked = viewModel::onHistoryPinClicked,
        onPreviewDismissed = viewModel::onPreviewDismissed,
        onPreviewRestoreClicked = viewModel::onPreviewRestoreClicked,
        onClearAllClicked = { showClearDialog = true },
        onClearUnchangedClicked = viewModel::onClearUnchangedClicked,
        onMaxCountChanged = viewModel::onMaxCountChanged,
        onMaxTotalSizeChanged = viewModel::onMaxTotalSizeChanged,
        onMaxFileSizeChanged = viewModel::onMaxFileSizeChanged,
        onAutosaveIntervalChanged = viewModel::onAutosaveIntervalChanged,
        onDiffContextChanged = viewModel::onDiffContextChanged,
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
                title = stringResource(R.string.settings_history_clear_dialog_title),
                content = {
                    Text(
                        text = stringResource(R.string.settings_history_clear_dialog_message),
                        color = SquircleTheme.colors.colorTextAndIconSecondary,
                        style = SquircleTheme.typography.text16Regular,
                    )
                },
                confirmButton = stringResource(R.string.settings_history_clear_all),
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
                title = stringResource(R.string.settings_history_delete_dialog_title),
                content = {
                    Text(
                        text = stringResource(
                            R.string.settings_history_delete_dialog_message,
                            groupToDelete.displayName,
                        ),
                        color = SquircleTheme.colors.colorTextAndIconSecondary,
                        style = SquircleTheme.typography.text16Regular,
                    )
                },
                confirmButton = stringResource(R.string.settings_history_delete),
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
private fun FileHistoryScreen(
    viewState: FileHistoryViewState,
    onBackClicked: () -> Unit = {},
    onGroupClicked: (FileHistoryGroup) -> Unit = {},
    onGroupBackClicked: () -> Unit = {},
    onDeleteGroupClicked: (String) -> Unit = {},
    onEntryClicked: (FileHistoryEntry) -> Unit = {},
    onHistoryDeleteClicked: (FileHistoryEntry) -> Unit = {},
    onHistoryPinClicked: (FileHistoryEntry, Boolean) -> Unit = { _, _ -> },
    onPreviewDismissed: () -> Unit = {},
    onPreviewRestoreClicked: () -> Unit = {},
    onClearAllClicked: () -> Unit = {},
    onClearUnchangedClicked: () -> Unit = {},
    onMaxCountChanged: (String) -> Unit = {},
    onMaxTotalSizeChanged: (String) -> Unit = {},
    onMaxFileSizeChanged: (String) -> Unit = {},
    onAutosaveIntervalChanged: (String) -> Unit = {},
    onDiffContextChanged: (Int) -> Unit = {},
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
        FileHistoryPreviewScreen(
            preview = preview,
            restoring = viewState.restoring,
            diffContext = viewState.diffContext,
            now = viewState.now,
            onBackClicked = onPreviewDismissed,
            onRestoreClicked = onPreviewRestoreClicked,
            onDiffContextChanged = onDiffContextChanged,
        )
        return
    }

    val selectedGroup = viewState.selectedGroup
    if (selectedGroup != null) {
        EntryListScreen(
            group = selectedGroup,
            entries = viewState.entries,
            now = viewState.now,
            onBackClicked = onGroupBackClicked,
            onEntryClicked = onEntryClicked,
            onHistoryDeleteClicked = onHistoryDeleteClicked,
            onHistoryPinClicked = onHistoryPinClicked,
        )
        return
    }

    val countValues = listOf(5, 10, 20, 50, 100)
    val sizeValues = listOf(50, 100, 200, 500, 1024)
    val fileSizeValues = listOf(1, 2, 5, 10, 20)
    val intervalValues = listOf(1, 5, 15, 30, 60)
    val hasHistory = viewState.groups.isNotEmpty()

    ScaffoldSuite(
        topBar = {
            Toolbar(
                title = stringResource(R.string.settings_header_history_title),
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
                    R.string.settings_history_total_subtitle,
                    viewState.groups.size,
                    viewState.entryCount,
                ),
            )
            Preference(
                title = stringResource(R.string.settings_history_clear_all),
                enabled = hasHistory && !viewState.clearing,
                onClick = onClearAllClicked,
                trailingContent = {
                    TextButton(
                        text = stringResource(R.string.settings_history_clear_unchanged),
                        enabled = hasHistory && !viewState.clearing,
                        onClick = onClearUnchangedClicked,
                    )
                },
            )
            HorizontalDivider()
            if (!hasHistory) {
                Text(
                    text = stringResource(R.string.settings_history_empty),
                    color = SquircleTheme.colors.colorTextAndIconSecondary,
                    style = SquircleTheme.typography.text14Regular,
                    modifier = Modifier.padding(16.dp),
                )
            } else {
                viewState.groups.forEach { group ->
                    Preference(
                        title = group.displayName,
                        subtitle = stringResource(
                            R.string.settings_history_group_subtitle,
                            group.entryCount,
                            formatSize(group.sizeBytes),
                        ),
                        onClick = { onGroupClicked(group) },
                        trailingContent = {
                            IconButton(
                                iconResId = UiR.drawable.ic_delete,
                                onClick = { onDeleteGroupClicked(group.fileKey) },
                                contentDescription = stringResource(R.string.settings_history_delete),
                            )
                        },
                    )
                    HorizontalDivider()
                }
            }
            HorizontalDivider()
            PreferenceGroup(
                title = stringResource(R.string.settings_history_category_limits)
            )
            ListPreference(
                title = stringResource(R.string.settings_history_max_count_title),
                subtitle = stringResource(R.string.settings_history_max_count_subtitle),
                entries = countValues.map { it.toString() }.toTypedArray(),
                entryValues = countValues.map { it.toString() }.toTypedArray(),
                selectedValue = viewState.maxCount.toString(),
                onValueSelected = onMaxCountChanged,
            )
            ListPreference(
                title = stringResource(R.string.settings_history_max_total_size_title),
                subtitle = stringResource(R.string.settings_history_max_total_size_subtitle),
                entries = sizeValues
                    .map { stringResource(R.string.settings_history_value_mb, it) }
                    .toTypedArray(),
                entryValues = sizeValues.map { it.toString() }.toTypedArray(),
                selectedValue = viewState.maxTotalSizeMb.toString(),
                onValueSelected = onMaxTotalSizeChanged,
            )
            ListPreference(
                title = stringResource(R.string.settings_history_max_file_size_title),
                subtitle = stringResource(R.string.settings_history_max_file_size_subtitle),
                entries = fileSizeValues
                    .map { stringResource(R.string.settings_history_value_mb, it) }
                    .toTypedArray(),
                entryValues = fileSizeValues.map { it.toString() }.toTypedArray(),
                selectedValue = viewState.maxFileSizeMb.toString(),
                onValueSelected = onMaxFileSizeChanged,
            )
            ListPreference(
                title = stringResource(R.string.settings_history_autosave_interval_title),
                subtitle = stringResource(R.string.settings_history_autosave_interval_subtitle),
                entries = intervalValues
                    .map { stringResource(R.string.settings_history_value_min, it) }
                    .toTypedArray(),
                entryValues = intervalValues.map { it.toString() }.toTypedArray(),
                selectedValue = viewState.autosaveIntervalMin.toString(),
                onValueSelected = onAutosaveIntervalChanged,
            )
        }
    }
}

@Composable
private fun EntryListScreen(
    group: FileHistoryGroup,
    entries: List<FileHistoryEntry>,
    now: Long,
    onBackClicked: () -> Unit = {},
    onEntryClicked: (FileHistoryEntry) -> Unit = {},
    onHistoryDeleteClicked: (FileHistoryEntry) -> Unit = {},
    onHistoryPinClicked: (FileHistoryEntry, Boolean) -> Unit = { _, _ -> },
) {
    ScaffoldSuite(
        topBar = {
            Toolbar(
                title = group.displayName,
                subtitle = stringResource(
                    R.string.settings_history_group_subtitle,
                    group.entryCount,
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
            if (entries.isEmpty()) {
                Text(
                    text = stringResource(R.string.settings_history_empty),
                    color = SquircleTheme.colors.colorTextAndIconSecondary,
                    style = SquircleTheme.typography.text14Regular,
                    modifier = Modifier.padding(16.dp),
                )
            } else {
                entries.forEach { entry ->
                    Preference(
                        title = formatDateTime(entry.createdAt, now),
                        subtitle = entrySubtitle(entry),
                        onClick = { onEntryClicked(entry) },
                        trailingContent = {
                            IconButton(
                                iconResId = UiR.drawable.ic_marker,
                                onClick = { onHistoryPinClicked(entry, !entry.pinned) },
                                contentDescription = stringResource(
                                    if (entry.pinned) {
                                        R.string.settings_history_unpin
                                    } else {
                                        R.string.settings_history_pin
                                    }
                                ),
                            )
                            IconButton(
                                iconResId = UiR.drawable.ic_delete,
                                onClick = { onHistoryDeleteClicked(entry) },
                                contentDescription = stringResource(R.string.settings_history_delete),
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
private fun FileHistoryPreviewScreen(
    preview: FileHistoryPreviewState,
    restoring: Boolean = false,
    diffContext: Int = HistoryDiffLayoutBuilder.DEFAULT_CONTEXT_LINES,
    now: Long = System.currentTimeMillis(),
    onBackClicked: () -> Unit = {},
    onRestoreClicked: () -> Unit = {},
    onDiffContextChanged: (Int) -> Unit = {},
) {
    var contextDialogVisible by remember { mutableStateOf(false) }
    var expandedGaps by remember(preview) { mutableStateOf(emptySet<Int>()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SquircleTheme.colors.colorBackgroundPrimary)
    ) {
        Toolbar(
            title = formatDateTime(preview.entry.createdAt, now),
            subtitle = "${preview.entry.displayName} · ${entrySubtitle(preview.entry)}",
            navigationIcon = UiR.drawable.ic_back,
            onNavigationClicked = onBackClicked,
            navigationActions = {
                IconButton(
                    iconResId = UiR.drawable.ic_dots_vertical,
                    onClick = { contextDialogVisible = true },
                    contentDescription = stringResource(R.string.settings_history_diff_context),
                )
            },
        )
        if (contextDialogVisible) {
            Dialog(onDismissRequest = { contextDialogVisible = false }) {
                AlertDialog(
                    title = stringResource(R.string.settings_history_diff_context),
                    verticalScroll = false,
                    horizontalPadding = false,
                    content = {
                        Column {
                            HistoryDiffLayoutBuilder.CONTEXT_LINES_OPTIONS.forEach { value ->
                                ListSelection(
                                    title = value.toString(),
                                    selected = value == diffContext,
                                    onClick = {
                                        contextDialogVisible = false
                                        onDiffContextChanged(value)
                                    },
                                )
                            }
                        }
                    },
                    dismissButton = stringResource(android.R.string.cancel),
                    onDismissClicked = { contextDialogVisible = false },
                )
            }
        }
        if (preview.diff.truncated) {
            Text(
                text = stringResource(R.string.settings_history_diff_too_large),
                color = SquircleTheme.colors.colorTextAndIconSecondary,
                style = SquircleTheme.typography.text12Regular,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        HorizontalDivider()

        val layout = remember(preview, diffContext, expandedGaps) {
            HistoryDiffLayoutBuilder.build(
                diff = preview.diff,
                contextLines = diffContext,
                expandedGaps = expandedGaps,
            )
        }
        val gutterWidth = remember(layout) { (layout.lineNumberDigits * 8 + 4).dp }
        var currentChange by remember(preview) { mutableIntStateOf(-1) }
        val listState = rememberLazyListState()
        val scope = rememberCoroutineScope()
        var viewportHeight by remember { mutableIntStateOf(0) }

        /**
         * Keeps the counter, the highlight and the scroll position in sync:
         * the first change is revealed again when the preview is opened or when
         * the context size is changed.
         */
        LaunchedEffect(preview, diffContext, viewportHeight) {
            if (viewportHeight > 0 && layout.changeCount > 0) {
                currentChange = 0
                listState.scrollToItem(
                    index = layout.changePositions.first(),
                    scrollOffset = -viewportHeight / 3,
                )
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .onSizeChanged { viewportHeight = it.height },
        ) {
            items(layout.items) { item ->
                when (item) {
                    is DiffItem.Line -> DiffLine(
                        row = item.row,
                        text = preview.diff.displayTextOf(item.row),
                        lineNumber = item.lineNumber,
                        gutterWidth = gutterWidth,
                        highlighted = currentChange >= 0 && item.changeIndex == currentChange,
                    )
                    is DiffItem.Gap -> FoldRow(
                        text = stringResource(R.string.settings_history_diff_expand, item.hiddenCount),
                        onClick = { expandedGaps = expandedGaps + item.id },
                    )
                    is DiffItem.Collapse -> FoldRow(
                        text = stringResource(R.string.settings_history_diff_collapse, item.hiddenCount),
                        onClick = { expandedGaps = expandedGaps - item.id },
                    )
                }
            }
        }

        HorizontalDivider()
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            TextButton(
                text = stringResource(R.string.settings_history_diff_previous),
                enabled = currentChange > 0,
                onClick = {
                    val target = currentChange - 1
                    currentChange = target
                    scope.launch {
                        listState.scrollToItem(
                            index = layout.changePositions[target],
                            scrollOffset = -viewportHeight / 3,
                        )
                    }
                },
            )
            TextButton(
                text = stringResource(R.string.settings_history_diff_next),
                enabled = currentChange in 0 until layout.changeCount - 1,
                onClick = {
                    val target = currentChange + 1
                    currentChange = target
                    scope.launch {
                        listState.scrollToItem(
                            index = layout.changePositions[target],
                            scrollOffset = -viewportHeight / 3,
                        )
                    }
                },
            )
            Text(
                text = stringResource(
                    R.string.settings_history_diff_position,
                    if (currentChange >= 0) currentChange + 1 else 0,
                    layout.changeCount,
                ),
                color = SquircleTheme.colors.colorTextAndIconSecondary,
                style = SquircleTheme.typography.text12Regular,
                modifier = Modifier.padding(start = 4.dp),
            )
            Spacer(modifier = Modifier.weight(1f))
            TextButton(
                text = stringResource(R.string.settings_history_restore),
                enabled = !restoring,
                onClick = onRestoreClicked,
            )
        }
    }
}

@Composable
private fun FoldRow(
    text: String,
    onClick: () -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp)
    ) {
        Text(
            text = text,
            color = SquircleTheme.colors.colorTextAndIconSecondary,
            style = SquircleTheme.typography.text12Regular,
        )
    }
}

@Composable
private fun DiffLine(
    row: DiffRow,
    text: String,
    lineNumber: Int?,
    gutterWidth: Dp,
    highlighted: Boolean = false,
) {
    val monospace = SquircleTheme.typography.text12Regular.copy(fontFamily = FontFamily.Monospace)
    val tint = when (row.type) {
        DiffType.INSERT -> SquircleTheme.colors.colorTextAndIconSuccess
        DiffType.DELETE -> SquircleTheme.colors.colorTextAndIconError
        DiffType.UNCHANGED -> Color.Transparent
    }
    val background = tint.copy(alpha = if (highlighted) 0.28f else 0.12f)
    val accent = SquircleTheme.colors.colorPrimary
    val prefix = when (row.type) {
        DiffType.INSERT -> "+"
        DiffType.DELETE -> "-"
        DiffType.UNCHANGED -> " "
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(background)
            .drawBehind {
                if (highlighted) {
                    drawRect(color = accent, size = Size(3.dp.toPx(), size.height))
                }
            }
            .padding(start = 12.dp, top = 2.dp, end = 12.dp, bottom = 2.dp)
    ) {
        Text(
            text = lineNumber?.toString().orEmpty(),
            color = SquircleTheme.colors.colorTextAndIconDisabled,
            style = monospace,
            textAlign = TextAlign.End,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.width(gutterWidth),
        )
        Text(
            text = prefix,
            color = SquircleTheme.colors.colorTextAndIconSecondary,
            style = monospace,
            modifier = Modifier.padding(start = 8.dp),
        )
        Text(
            text = text,
            color = SquircleTheme.colors.colorTextAndIconPrimary,
            style = monospace,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

@Composable
private fun entrySubtitle(entry: FileHistoryEntry): String {
    val parts = mutableListOf(formatSize(entry.sizeBytes), originLabel(entry.origin))
    if (entry.pinned) {
        parts.add(stringResource(R.string.settings_history_pinned))
    }
    return parts.joinToString(separator = " · ")
}

@Composable
private fun originLabel(origin: FileHistoryOrigin): String {
    return stringResource(
        when (origin) {
            FileHistoryOrigin.OPEN -> R.string.settings_history_origin_open
            FileHistoryOrigin.SAVE -> R.string.settings_history_origin_save
            FileHistoryOrigin.SAVE_AS -> R.string.settings_history_origin_save_as
            FileHistoryOrigin.AUTOSAVE -> R.string.settings_history_origin_autosave
            FileHistoryOrigin.RESTORE -> R.string.settings_history_origin_restore
            FileHistoryOrigin.RESTORE_BACKUP -> R.string.settings_history_origin_restore_backup
        }
    )
}

@Composable
private fun formatDateTime(timestamp: Long, now: Long): String {
    return "${formatDate(timestamp)} · ${relativeTime(timestamp, now)}"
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
private fun FileHistoryScreenPreview() {
    PreviewBackground {
        FileHistoryScreen(
            viewState = FileHistoryViewState(
                groups = listOf(
                    FileHistoryGroup(
                        fileKey = "123",
                        fileUri = "file:///storage/emulated/0/Documents/Main.kt",
                        filesystemUuid = "local",
                        displayName = "Main.kt",
                        entryCount = 8,
                        sizeBytes = 24 * 1024,
                        lastSavedAt = 0L,
                    )
                ),
                totalSize = 24 * 1024,
                entryCount = 8,
            ),
        )
    }
}
