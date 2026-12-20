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
import com.blacksquircle.ui.core.provider.coroutine.DispatcherProvider
import com.blacksquircle.ui.core.settings.SettingsManager
import com.blacksquircle.ui.core.versions.VersionOrigin
import com.blacksquircle.ui.core.versions.VersionStore
import com.blacksquircle.ui.feature.editor.api.interactor.EditorInteractor
import com.blacksquircle.ui.feature.editor.api.interactor.VersionInteractor
import com.blacksquircle.ui.feature.editor.api.versions.LineDiff
import com.blacksquircle.ui.feature.editor.api.versions.VersionDiff
import com.blacksquircle.ui.feature.editor.data.extensions.fileParamsForOpening
import com.blacksquircle.ui.feature.editor.data.extensions.fileParamsForSaving
import com.blacksquircle.ui.feature.editor.data.manager.CacheManager
import com.blacksquircle.ui.feature.editor.data.mapper.DocumentMapper
import com.blacksquircle.ui.feature.explorer.api.factory.FilesystemFactory
import com.blacksquircle.ui.filesystem.base.model.FileModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import timber.log.Timber

internal class VersionInteractorImpl(
    private val dispatcherProvider: DispatcherProvider,
    private val settingsManager: SettingsManager,
    private val versionStore: VersionStore,
    private val filesystemFactory: FilesystemFactory,
    private val documentDao: DocumentDao,
    private val cacheManager: CacheManager,
    private val editorInteractor: EditorInteractor,
) : VersionInteractor {

    override suspend fun previewVersion(versionId: Long): VersionDiff {
        return withContext(dispatcherProvider.io()) {
            val version = versionStore.loadVersion(versionId)
                ?: throw IllegalStateException("Version is missing")
            val versionText = versionStore.loadContent(version)
                ?: throw IllegalStateException("Version content is missing")
            val currentText = loadFileText(
                filesystemUuid = version.filesystemUuid,
                fileUri = version.fileUri,
                displayName = version.displayName,
            ).orEmpty()
            LineDiff.compute(currentText, versionText)
        }
    }

    override suspend fun restoreVersion(versionId: Long) {
        withContext(dispatcherProvider.io()) {
            try {
                val version = versionStore.loadVersion(versionId)
                    ?: throw IllegalStateException("Version is missing")
                val versionText = versionStore.loadContent(version)
                    ?: throw IllegalStateException("Version content is missing")

                /** Keep the previous file content so the restore itself can be rolled back */
                val currentText = loadFileText(
                    filesystemUuid = version.filesystemUuid,
                    fileUri = version.fileUri,
                    displayName = version.displayName,
                )
                if (currentText != null) {
                    versionStore.capture(
                        filesystemUuid = version.filesystemUuid,
                        fileUri = version.fileUri,
                        displayName = version.displayName,
                        text = currentText,
                        origin = VersionOrigin.RESTORE_BACKUP,
                    )
                }

                val filesystem = filesystemFactory.create(version.filesystemUuid)
                val fileModel = FileModel(
                    fileUri = version.fileUri,
                    filesystemUuid = version.filesystemUuid,
                    name = version.displayName,
                )
                val fileParams = settingsManager.fileParamsForSaving()
                filesystem.saveFile(fileModel, versionText, fileParams)

                versionStore.capture(
                    filesystemUuid = version.filesystemUuid,
                    fileUri = version.fileUri,
                    displayName = version.displayName,
                    text = versionText,
                    origin = VersionOrigin.RESTORE,
                )

                /** Keep the open editor in sync, its cached content is outdated now */
                try {
                    documentDao.load(version.fileUri)?.let { entity ->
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
                editorInteractor.notifyVersionRestored(version.fileUri)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Failed to restore file version")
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