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

package com.blacksquircle.ui.core.database.dao.history

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.blacksquircle.ui.core.database.entity.history.FileHistoryEntity
import com.blacksquircle.ui.core.database.utils.Tables

@Dao
interface FileHistoryDao {

    @Query(
        "SELECT * FROM `${Tables.FILE_HISTORY}` " +
            "WHERE `file_key` = :fileKey ORDER BY `created_at` DESC, `id` DESC"
    )
    suspend fun loadAll(fileKey: String): List<FileHistoryEntity>

    @Query(
        "SELECT * FROM `${Tables.FILE_HISTORY}` " +
            "WHERE `file_key` = :fileKey ORDER BY `created_at` DESC, `id` DESC LIMIT 1"
    )
    suspend fun loadLatest(fileKey: String): FileHistoryEntity?

    @Query(
        "SELECT * FROM `${Tables.FILE_HISTORY}` " +
            "WHERE `file_key` = :fileKey AND `origin` = 'AUTOSAVE' " +
            "ORDER BY `created_at` DESC, `id` DESC LIMIT 1"
    )
    suspend fun loadLatestAutosave(fileKey: String): FileHistoryEntity?

    @Query("SELECT * FROM `${Tables.FILE_HISTORY}` WHERE `id` = :id")
    suspend fun load(id: Long): FileHistoryEntity?

    @Query(
        "SELECT * FROM `${Tables.FILE_HISTORY}` " +
            "ORDER BY `file_key` ASC, `created_at` DESC, `id` DESC"
    )
    suspend fun loadAllEntries(): List<FileHistoryEntity>

    @Query("SELECT COALESCE(SUM(`size_bytes`), 0) FROM `${Tables.FILE_HISTORY}`")
    suspend fun totalSize(): Long

    /** Files that have a single snapshot and none of them is pinned. */
    @Query(
        "SELECT `file_key` FROM `${Tables.FILE_HISTORY}` " +
            "GROUP BY `file_key` " +
            "HAVING COUNT(*) = 1 AND SUM(CASE WHEN `pinned` = 1 THEN 1 ELSE 0 END) = 0"
    )
    suspend fun loadSingleEntryFileKeys(): List<String>

    @Insert
    suspend fun insert(entity: FileHistoryEntity): Long

    @Update
    suspend fun update(entity: FileHistoryEntity)

    @Query("DELETE FROM `${Tables.FILE_HISTORY}` WHERE `id` = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM `${Tables.FILE_HISTORY}`")
    suspend fun deleteAll()

    @Query(
        "UPDATE `${Tables.FILE_HISTORY}` SET " +
            "`file_key` = :newFileKey, " +
            "`file_uri` = :newFileUri, " +
            "`filesystem_uuid` = :newFilesystemUuid, " +
            "`display_name` = :newDisplayName " +
            "WHERE `file_key` = :oldFileKey"
    )
    suspend fun migrateFileKey(
        oldFileKey: String,
        newFileKey: String,
        newFileUri: String,
        newFilesystemUuid: String,
        newDisplayName: String,
    )
}