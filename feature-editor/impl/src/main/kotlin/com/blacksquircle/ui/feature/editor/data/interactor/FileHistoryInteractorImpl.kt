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

package com.blacksquircle.ui.feature.editor.data.interactor

import com.blacksquircle.ui.core.database.dao.document.DocumentDao
import com.blacksquircle.ui.core.history.FileHistoryOrigin
import com.blacksquircle.ui.core.history.FileHistoryStore
import com.blacksquircle.ui.core.provider.coroutine.DispatcherProvider
import com.blacksquircle.ui.core.settings.SettingsManager
import com.blacksquircle.ui.feature.editor.api.diff.HistoryDiff
import com.blacksquircle.ui.feature.editor.api.diff.LineDiff
import com.blacksquircle.ui.feature.editor.api.interactor.EditorInteractor
import com.blacksquircle.ui.feature.editor.api.interactor.FileHistoryInteractor
import com.blacksquircle.ui.feature.editor.data.extensions.fileParamsForOpening
import com.blacksquircle.ui.feature.editor.data.extensions.fileParamsForSaving
import com.blacksquircle.ui.feature.editor.data.manager.CacheManager
import com.blacksquircle.ui.feature.editor.data.mapper.DocumentMapper
import com.blacksquircle.ui.feature.explorer.api.factory.FilesystemFactory
import com.blacksquircle.ui.filesystem.base.model.FileModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import timber.log.Timber

internal class FileHistoryInteractorImpl(
    private val dispatcherProvider: DispatcherProvider,
    private val settingsManager: SettingsManager,
    private val fileHistoryStore: FileHistoryStore,
    private val filesystemFactory: FilesystemFactory,
    private val documentDao: DocumentDao,
    private val cacheManager: CacheManager,
    private val editorInteractor: EditorInteractor,
) : FileHistoryInteractor {

    override suspend fun previewFileHistory(entryId: Long): HistoryDiff {
        return withContext(dispatcherProvider.io()) {
            val entry = fileHistoryStore.loadEntry(entryId)
                ?: throw IllegalStateException("History entry is missing")
            val snapshotText = fileHistoryStore.loadContent(entry)
                ?: throw IllegalStateException("History snapshot is missing")
            val currentText = loadFileText(
                filesystemUuid = entry.filesystemUuid,
                fileUri = entry.fileUri,
                displayName = entry.displayName,
            ).orEmpty()
            LineDiff.compute(currentText, snapshotText)
        }
    }

    override suspend fun restoreFileHistory(entryId: Long) {
        withContext(dispatcherProvider.io()) {
            try {
                val entry = fileHistoryStore.loadEntry(entryId)
                    ?: throw IllegalStateException("History entry is missing")
                val snapshotText = fileHistoryStore.loadContent(entry)
                    ?: throw IllegalStateException("History snapshot is missing")

                /** Keep the previous file content so the restore itself can be rolled back */
                val currentText = loadFileText(
                    filesystemUuid = entry.filesystemUuid,
                    fileUri = entry.fileUri,
                    displayName = entry.displayName,
                )
                if (currentText != null) {
                    fileHistoryStore.capture(
                        filesystemUuid = entry.filesystemUuid,
                        fileUri = entry.fileUri,
                        displayName = entry.displayName,
                        text = currentText,
                        origin = FileHistoryOrigin.RESTORE_BACKUP,
                    )
                }

                val filesystem = filesystemFactory.create(entry.filesystemUuid)
                val fileModel = FileModel(
                    fileUri = entry.fileUri,
                    filesystemUuid = entry.filesystemUuid,
                    name = entry.displayName,
                )
                val fileParams = settingsManager.fileParamsForSaving()
                filesystem.saveFile(fileModel, snapshotText, fileParams)

                fileHistoryStore.capture(
                    filesystemUuid = entry.filesystemUuid,
                    fileUri = entry.fileUri,
                    displayName = entry.displayName,
                    text = snapshotText,
                    origin = FileHistoryOrigin.RESTORE,
                )

                /** Keep the open editor in sync, its cached content is outdated now */
                try {
                    documentDao.load(entry.fileUri)?.let { entity ->
                        documentDao.updateProperties(
                            uuid = entity.uuid,
                            modified = false,
                            scrollX = 0,
                            scrollY = 0,
                            selectionStart = 0,
                            selectionEnd = 0,
                        )
                        cacheManager.delete(DocumentMapper.toModel(entity))
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.e(e, "Failed to sync restored file with the editor")
                }
                editorInteractor.notifyFileHistoryRestored(entry.fileUri)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Failed to restore file history entry")
                throw e
            }
        }
    }

    private suspend fun loadFileText(
        filesystemUuid: String,
        fileUri: String,
        displayName: String,
    ): String? {
        return try {
            val filesystem = filesystemFactory.create(filesystemUuid)
            val fileModel = FileModel(
                fileUri = fileUri,
                filesystemUuid = filesystemUuid,
                name = displayName,
            )
            val fileParams = settingsManager.fileParamsForOpening()
            filesystem.loadFile(fileModel, fileParams)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }
}
