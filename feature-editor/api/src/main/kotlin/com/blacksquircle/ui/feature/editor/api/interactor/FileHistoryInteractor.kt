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

package com.blacksquircle.ui.feature.editor.api.interactor

import com.blacksquircle.ui.feature.editor.api.diff.HistoryDiff

/**
 * File history operations that require access to the original filesystem.
 */
interface FileHistoryInteractor {

    /** Compares the saved history entry with the current file content. */
    suspend fun previewFileHistory(entryId: Long): HistoryDiff

    /** Writes the saved history entry back to the file and keeps a backup of the current content. */
    suspend fun restoreFileHistory(entryId: Long)
}