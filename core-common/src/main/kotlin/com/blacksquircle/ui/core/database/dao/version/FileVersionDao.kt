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

package com.blacksquircle.ui.core.database.dao.version

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.blacksquircle.ui.core.database.entity.version.FileVersionEntity
import com.blacksquircle.ui.core.database.utils.Tables

@Dao
interface FileVersionDao {

    @Query(
        "SELECT * FROM `${Tables.FILE_VERSIONS}` " +
            "WHERE `file_key` = :fileKey ORDER BY `created_at` DESC, `id` DESC"
    )
    suspend fun loadAll(fileKey: String): List<FileVersionEntity>

    @Query(
        "SELECT * FROM `${Tables.FILE_VERSIONS}` " +
            "WHERE `file_key` = :fileKey ORDER BY `created_at` DESC, `id` DESC LIMIT 1"
    )
    suspend fun loadLatest(fileKey: String): FileVersionEntity?

    @Query(
        "SELECT * FROM `${Tables.FILE_VERSIONS}` " +
            "WHERE `file_key` = :fileKey AND `origin` = 'AUTOSAVE' " +
            "ORDER BY `created_at` DESC, `id` DESC LIMIT 1"
    )
    suspend fun loadLatestAutosave(fileKey: String): FileVersionEntity?

    @Query("SELECT * FROM `${Tables.FILE_VERSIONS}` WHERE `id` = :id")
    suspend fun load(id: Long): FileVersionEntity?

    @Query(
        "SELECT * FROM `${Tables.FILE_VERSIONS}` " +
            "ORDER BY `file_key` ASC, `created_at` DESC, `id` DESC"
    )
    suspend fun loadAllVersions(): List<FileVersionEntity>

    @Query("SELECT COALESCE(SUM(`size_bytes`), 0) FROM `${Tables.FILE_VERSIONS}`")
    suspend fun totalSize(): Long

    @Insert
    suspend fun insert(entity: FileVersionEntity): Long

    @Update
    suspend fun update(entity: FileVersionEntity)

    @Query("DELETE FROM `${Tables.FILE_VERSIONS}` WHERE `id` = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM `${Tables.FILE_VERSIONS}`")
    suspend fun deleteAll()

    @Query(
        "UPDATE `${Tables.FILE_VERSIONS}` SET " +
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