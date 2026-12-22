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

import com.blacksquircle.ui.core.database.dao.history.FileHistoryDao
import com.blacksquircle.ui.core.database.entity.history.FileHistoryEntity
import com.blacksquircle.ui.core.provider.coroutine.DispatcherProvider
import com.blacksquircle.ui.core.settings.SettingsManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID

/**
 * Keeps snapshots of the file contents in the app-private storage.
 * Every snapshot is a plain text file, while the metadata is stored in the database.
 */
class FileHistoryStore(
    private val directory: File,
    private val fileHistoryDao: FileHistoryDao,
    private val dispatcherProvider: DispatcherProvider,
    private val settingsManager: SettingsManager,
) {

    suspend fun capture(
        filesystemUuid: String,
        fileUri: String,
        displayName: String,
        text: String,
        origin: FileHistoryOrigin,
    ): FileHistoryEntry? = withContext(dispatcherProvider.io()) {
        try {
            val config = fetchConfig()
            val bytes = text.toByteArray(Charsets.UTF_8)
            if (bytes.size > config.maxSnapshotBytes) {
                return@withContext null
            }
            val fileKey = fileKeyOf(filesystemUuid, fileUri)
            val contentHash = sha256(bytes)
            val latest = fileHistoryDao.loadLatest(fileKey)
            if (latest?.contentHash == contentHash) {
                return@withContext null
            }
            if (origin == FileHistoryOrigin.AUTOSAVE) {
                val latestAutosave = fileHistoryDao.loadLatestAutosave(fileKey)
                val elapsed = System.currentTimeMillis() - (latestAutosave?.createdAt ?: 0L)
                if (latestAutosave != null && elapsed < config.autosaveThrottleMs) {
                    return@withContext null
                }
            }

            if (!directory.exists()) {
                directory.mkdirs()
            }
            val storageName = "${UUID.randomUUID()}.snap"
            val targetFile = File(directory, storageName)
            writeAtomically(targetFile, text)

            val entity = FileHistoryEntity(
                fileKey = fileKey,
                fileUri = fileUri,
                filesystemUuid = filesystemUuid,
                displayName = displayName,
                createdAt = System.currentTimeMillis(),
                sizeBytes = targetFile.length(),
                contentHash = contentHash,
                storageName = storageName,
                origin = origin.name,
            )
            val id = try {
                fileHistoryDao.insert(entity)
            } catch (e: Throwable) {
                /** Don't leave an unreferenced snapshot behind */
                targetFile.delete()
                throw e
            }

            pruneFile(fileKey, config.maxEntries)
            pruneTotal(config.maxTotalBytes)

            entity.copy(id = id).toModel()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e(e, "Failed to capture file history entry")
            null
        }
    }

    suspend fun loadFileHistory(filesystemUuid: String, fileUri: String): List<FileHistoryEntry> {
        return withContext(dispatcherProvider.io()) {
            fileHistoryDao.loadAll(fileKeyOf(filesystemUuid, fileUri)).map { it.toModel() }
        }
    }

    suspend fun loadEntry(id: Long): FileHistoryEntry? {
        return withContext(dispatcherProvider.io()) {
            fileHistoryDao.load(id)?.toModel()
        }
    }

    suspend fun loadContent(entry: FileHistoryEntry): String? {
        return withContext(dispatcherProvider.io()) {
            File(directory, entry.storageName)
                .takeIf { it.exists() }
                ?.readText(Charsets.UTF_8)
        }
    }

    suspend fun setPinned(entry: FileHistoryEntry, pinned: Boolean) {
        withContext(dispatcherProvider.io()) {
            val entity = fileHistoryDao.load(entry.id) ?: return@withContext
            fileHistoryDao.update(entity.copy(pinned = pinned))
        }
    }

    suspend fun delete(entry: FileHistoryEntry) {
        withContext(dispatcherProvider.io()) {
            deleteInternal(entry.id, entry.storageName)
        }
    }

    suspend fun deleteGroup(fileKey: String) {
        withContext(dispatcherProvider.io()) {
            deleteGroupInternal(fileKey)
        }
    }

    suspend fun deleteAll() {
        withContext(dispatcherProvider.io()) {
            fileHistoryDao.deleteAll()
            directory.listFiles()?.forEach { it.deleteRecursively() }
        }
    }

    /**
     * Removes the files that only have the snapshot taken when they were opened,
     * such entries take list space without being useful.
     * Returns the number of files that were cleaned.
     */
    suspend fun deleteUnchangedGroups(): Int {
        return withContext(dispatcherProvider.io()) {
            val fileKeys = fileHistoryDao.loadSingleEntryFileKeys()
            fileKeys.forEach { fileKey -> deleteGroupInternal(fileKey) }
            fileKeys.size
        }
    }

    suspend fun migrate(
        oldFilesystemUuid: String,
        oldFileUri: String,
        newFilesystemUuid: String,
        newFileUri: String,
        newDisplayName: String,
    ) {
        withContext(dispatcherProvider.io()) {
            try {
                val oldFileKey = fileKeyOf(oldFilesystemUuid, oldFileUri)
                val newFileKey = fileKeyOf(newFilesystemUuid, newFileUri)
                if (oldFileKey == newFileKey) {
                    return@withContext
                }
                fileHistoryDao.migrateFileKey(
                    oldFileKey = oldFileKey,
                    newFileKey = newFileKey,
                    newFileUri = newFileUri,
                    newFilesystemUuid = newFilesystemUuid,
                    newDisplayName = newDisplayName,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Failed to migrate file history entries")
            }
        }
    }

    suspend fun loadGroups(): List<FileHistoryGroup> {
        return withContext(dispatcherProvider.io()) {
            fileHistoryDao.loadAllEntries()
                .groupBy { it.fileKey }
                .map { (fileKey, entries) ->
                    FileHistoryGroup(
                        fileKey = fileKey,
                        fileUri = entries.first().fileUri,
                        filesystemUuid = entries.first().filesystemUuid,
                        displayName = entries.first().displayName,
                        entryCount = entries.size,
                        sizeBytes = entries.sumOf { it.sizeBytes },
                        lastSavedAt = entries.maxOf { it.createdAt },
                    )
                }
                .sortedByDescending { it.lastSavedAt }
        }
    }

    /** Applies the current retention limits, e.g. after the user changes them. */
    suspend fun applyLimits() {
        withContext(dispatcherProvider.io()) {
            try {
                val config = fetchConfig()
                fileHistoryDao.loadAllEntries()
                    .map { it.fileKey }
                    .distinct()
                    .forEach { fileKey -> pruneFile(fileKey, config.maxEntries) }
                pruneTotal(config.maxTotalBytes)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Failed to apply file history limits")
            }
        }
    }

    private suspend fun pruneFile(fileKey: String, maxEntries: Int) {
        val entries = fileHistoryDao.loadAll(fileKey)
        if (entries.size <= maxEntries) {
            return
        }
        entries.drop(maxEntries)
            .filterNot { it.pinned }
            .forEach { deleteInternal(it.id, it.storageName) }
    }

    private suspend fun pruneTotal(maxTotalBytes: Long) {
        val totalSize = fileHistoryDao.totalSize()
        if (totalSize <= maxTotalBytes) {
            return
        }
        var size = totalSize
        val entries = fileHistoryDao.loadAllEntries()
            .sortedBy { it.createdAt }
        for (entry in entries) {
            if (size <= maxTotalBytes) {
                break
            }
            if (entry.pinned) {
                continue
            }
            deleteInternal(entry.id, entry.storageName)
            size -= entry.sizeBytes
        }
    }

    private suspend fun deleteGroupInternal(fileKey: String) {
        fileHistoryDao.loadAll(fileKey).forEach { entity ->
            deleteInternal(entity.id, entity.storageName)
        }
    }

    private suspend fun deleteInternal(id: Long, storageName: String) {
        File(directory, storageName).delete()
        fileHistoryDao.delete(id)
    }

    private fun writeAtomically(targetFile: File, text: String) {
        val tempFile = File(targetFile.parentFile, "${targetFile.name}.tmp")
        try {
            tempFile.writeText(text, Charsets.UTF_8)
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
            }
        } finally {
            tempFile.delete()
        }
    }

    private fun fetchConfig(): HistoryConfig {
        return HistoryConfig(
            maxEntries = settingsManager.fileHistoryMaxCount.coerceAtLeast(1),
            maxTotalBytes = settingsManager.fileHistoryMaxTotalSizeMb.coerceAtLeast(1) * 1024L * 1024L,
            maxSnapshotBytes = settingsManager.fileHistoryMaxFileSizeMb.coerceAtLeast(1) * 1024L * 1024L,
            autosaveThrottleMs = settingsManager.fileHistoryAutosaveIntervalMin.coerceAtLeast(1) * 60_000L,
        )
    }

    private data class HistoryConfig(
        val maxEntries: Int,
        val maxTotalBytes: Long,
        val maxSnapshotBytes: Long,
        val autosaveThrottleMs: Long,
    )

    companion object {

        fun fileKeyOf(filesystemUuid: String, fileUri: String): String {
            return sha256("$filesystemUuid:$fileUri".toByteArray(Charsets.UTF_8)).take(16)
        }

        private fun sha256(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            return digest.joinToString(separator = "") { byte ->
                "%02x".format(Locale.US, byte.toInt() and 0xff)
            }
        }
    }
}
