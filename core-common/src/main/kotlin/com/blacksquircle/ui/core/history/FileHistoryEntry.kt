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

package com.blacksquircle.ui.core.history

import com.blacksquircle.ui.core.database.entity.history.FileHistoryEntity

data class FileHistoryEntry(
    val id: Long,
    val fileKey: String,
    val fileUri: String,
    val filesystemUuid: String,
    val displayName: String,
    val createdAt: Long,
    val sizeBytes: Long,
    val contentHash: String,
    val storageName: String,
    val origin: FileHistoryOrigin,
    val pinned: Boolean,
    val label: String?,
)

data class FileHistoryGroup(
    val fileKey: String,
    val fileUri: String,
    val filesystemUuid: String,
    val displayName: String,
    val entryCount: Int,
    val sizeBytes: Long,
    val lastSavedAt: Long,
)

enum class FileHistoryOrigin {
    OPEN,
    SAVE,
    SAVE_AS,
    AUTOSAVE,
    RESTORE,
    RESTORE_BACKUP,
}

internal fun FileHistoryEntity.toModel(): FileHistoryEntry {
    return FileHistoryEntry(
        id = id,
        fileKey = fileKey,
        fileUri = fileUri,
        filesystemUuid = filesystemUuid,
        displayName = displayName,
        createdAt = createdAt,
        sizeBytes = sizeBytes,
        contentHash = contentHash,
        storageName = storageName,
        origin = FileHistoryOrigin.entries.firstOrNull { it.name == origin } ?: FileHistoryOrigin.SAVE,
        pinned = pinned,
        label = label,
    )
}