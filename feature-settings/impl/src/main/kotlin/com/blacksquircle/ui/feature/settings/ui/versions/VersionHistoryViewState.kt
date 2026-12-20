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

import androidx.compose.runtime.Immutable
import com.blacksquircle.ui.core.mvi.ViewState
import com.blacksquircle.ui.core.versions.VersionGroupModel
import com.blacksquircle.ui.core.versions.VersionModel

@Immutable
internal data class VersionHistoryViewState(
    val groups: List<VersionGroupModel> = emptyList(),
    val totalSize: Long = 0L,
    val versionCount: Int = 0,
    val maxCount: Int = 20,
    val maxTotalSizeMb: Int = 100,
    val maxFileSizeMb: Int = 2,
    val autosaveIntervalMin: Int = 5,
    val selectedGroup: VersionGroupModel? = null,
    val versions: List<VersionModel> = emptyList(),
    val preview: VersionPreviewState? = null,
    val restoring: Boolean = false,
) : ViewState