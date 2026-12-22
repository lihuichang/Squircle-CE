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

import androidx.compose.runtime.Immutable
import com.blacksquircle.ui.core.history.FileHistoryEntry
import com.blacksquircle.ui.core.history.FileHistoryGroup
import com.blacksquircle.ui.core.mvi.ViewState
import com.blacksquircle.ui.feature.editor.api.diff.HistoryDiffLayoutBuilder

@Immutable
internal data class FileHistoryViewState(
    val groups: List<FileHistoryGroup> = emptyList(),
    val totalSize: Long = 0L,
    val entryCount: Int = 0,
    val maxCount: Int = 20,
    val maxTotalSizeMb: Int = 100,
    val maxFileSizeMb: Int = 2,
    val autosaveIntervalMin: Int = 5,
    val selectedGroup: FileHistoryGroup? = null,
    val entries: List<FileHistoryEntry> = emptyList(),
    val preview: FileHistoryPreviewState? = null,
    val restoring: Boolean = false,
    val clearing: Boolean = false,
    val diffContext: Int = HistoryDiffLayoutBuilder.DEFAULT_CONTEXT_LINES,
    val now: Long = System.currentTimeMillis(),
) : ViewState
