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

package com.blacksquircle.ui.core.versions

import com.blacksquircle.ui.core.database.dao.version.FileVersionDao
import com.blacksquircle.ui.core.database.entity.version.FileVersionEntity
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
class VersionStore(
    private val directory: File,
    private val fileVersionDao: FileVersionDao,
    private val dispatcherProvider: DispatcherProvider,
    private val settingsManager: SettingsManager,
) {

    suspend fun capture(
        filesystemUuid: String,
        fileUri: String,
        displayName: String,
        text: String,
        origin: VersionOrigin,
    ): VersionModel? = withContext(dispatcherProvider.io()) {
        try {
            val config = fetchConfig()
            val bytes = text.toByteArray(Charsets.UTF_8)
            if (bytes.size > config.maxSnapshotBytes) {
                return@withContext null
            }
            val fileKey = fileKeyOf(filesystemUuid, fileUri)
            val contentHash = sha256(bytes)
            val latest = fileVersionDao.loadLatest(fileKey)
            if (latest?.contentHash == contentHash) {
                return@withContext null
            }
            if (origin == VersionOrigin.AUTOSAVE) {
                val latestAutosave = fileVersionDao.loadLatestAutosave(fileKey)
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

            val entity = FileVersionEntity(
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
                fileVersionDao.insert(entity)
            } catch (e: Throwable) {
                /** Don't leave an unreferenced snapshot behind */
                targetFile.delete()
                throw e
            }

            pruneFile(fileKey, config.maxVersions)
            pruneTotal(config.maxTotalBytes)

            entity.copy(id = id).toModel()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e(e, "Failed to capture file version")
            null
        }
    }

    suspend fun loadVersions(filesystemUuid: String, fileUri: String): List<VersionModel> {
        return withContext(dispatcherProvider.io()) {
            fileVersionDao.loadAll(fileKeyOf(filesystemUuid, fileUri)).map { it.toModel() }
        }
    }

    suspend fun loadVersion(id: Long): VersionModel? {
        return withContext(dispatcherProvider.io()) {
            fileVersionDao.load(id)?.toModel()
        }
    }

    suspend fun loadContent(version: VersionModel): String? {
        return withContext(dispatcherProvider.io()) {
            File(directory, version.storageName)
                .takeIf { it.exists() }
                ?.readText(Charsets.UTF_8)
        }
    }

    suspend fun setPinned(version: VersionModel, pinned: Boolean) {
        withContext(dispatcherProvider.io()) {
            val entity = fileVersionDao.load(version.id) ?: return@withContext
            fileVersionDao.update(entity.copy(pinned = pinned))
        }
    }

    suspend fun delete(version: VersionModel) {
        withContext(dispatcherProvider.io()) {
            deleteInternal(version.id, version.storageName)
        }
    }

    suspend fun deleteGroup(fileKey: String) {
        withContext(dispatcherProvider.io()) {
            fileVersionDao.loadAll(fileKey).forEach { entity ->
                deleteInternal(entity.id, entity.storageName)
            }
        }
    }

    suspend fun deleteAll() {
        withContext(dispatcherProvider.io()) {
            fileVersionDao.deleteAll()
            directory.listFiles()?.forEach { it.deleteRecursively() }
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
                fileVersionDao.migrateFileKey(
                    oldFileKey = oldFileKey,
                    newFileKey = newFileKey,
                    newFileUri = newFileUri,
                    newFilesystemUuid = newFilesystemUuid,
                    newDisplayName = newDisplayName,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Failed to migrate file versions")
            }
        }
    }

    suspend fun loadGroups(): List<VersionGroupModel> {
        return withContext(dispatcherProvider.io()) {
            fileVersionDao.loadAllVersions()
                .groupBy { it.fileKey }
                .map { (fileKey, versions) ->
                    VersionGroupModel(
                        fileKey = fileKey,
                        fileUri = versions.first().fileUri,
                        filesystemUuid = versions.first().filesystemUuid,
                        displayName = versions.first().displayName,
                        versionCount = versions.size,
                        sizeBytes = versions.sumOf { it.sizeBytes },
                        lastSavedAt = versions.maxOf { it.createdAt },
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
                fileVersionDao.loadAllVersions()
                    .map { it.fileKey }
                    .distinct()
                    .forEach { fileKey -> pruneFile(fileKey, config.maxVersions) }
                pruneTotal(config.maxTotalBytes)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Failed to apply version limits")
            }
        }
    }

    private suspend fun pruneFile(fileKey: String, maxVersions: Int) {
        val versions = fileVersionDao.loadAll(fileKey)
        if (versions.size <= maxVersions) {
            return
        }
        versions.drop(maxVersions)
            .filterNot { it.pinned }
            .forEach { deleteInternal(it.id, it.storageName) }
    }

    private suspend fun pruneTotal(maxTotalBytes: Long) {
        val totalSize = fileVersionDao.totalSize()
        if (totalSize <= maxTotalBytes) {
            return
        }
        var size = totalSize
        val versions = fileVersionDao.loadAllVersions()
            .sortedBy { it.createdAt }
        for (version in versions) {
            if (size <= maxTotalBytes) {
                break
            }
            if (version.pinned) {
                continue
            }
            deleteInternal(version.id, version.storageName)
            size -= version.sizeBytes
        }
    }

    private suspend fun deleteInternal(id: Long, storageName: String) {
        File(directory, storageName).delete()
        fileVersionDao.delete(id)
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

    private fun fetchConfig(): VersionConfig {
        return VersionConfig(
            maxVersions = settingsManager.versionMaxCount.coerceAtLeast(1),
            maxTotalBytes = settingsManager.versionMaxTotalSizeMb.coerceAtLeast(1) * 1024L * 1024L,
            maxSnapshotBytes = settingsManager.versionMaxFileSizeMb.coerceAtLeast(1) * 1024L * 1024L,
            autosaveThrottleMs = settingsManager.versionAutosaveIntervalMin.coerceAtLeast(1) * 60_000L,
        )
    }

    private data class VersionConfig(
        val maxVersions: Int,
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