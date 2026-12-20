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

package com.blacksquircle.ui.feature.editor.data.repository

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.blacksquircle.ui.core.database.dao.document.DocumentDao
import com.blacksquircle.ui.core.extensions.PermissionException
import com.blacksquircle.ui.core.extensions.isStorageAccessGranted
import com.blacksquircle.ui.core.provider.coroutine.DispatcherProvider
import com.blacksquircle.ui.core.settings.SettingsManager
import com.blacksquircle.ui.core.versions.VersionModel
import com.blacksquircle.ui.core.versions.VersionOrigin
import com.blacksquircle.ui.core.versions.VersionStore
import com.blacksquircle.ui.feature.editor.data.extensions.fileParamsForOpening
import com.blacksquircle.ui.feature.editor.data.extensions.fileParamsForSaving
import com.blacksquircle.ui.feature.editor.data.extensions.openUriAsContent
import com.blacksquircle.ui.feature.editor.data.extensions.openUriAsDocument
import com.blacksquircle.ui.feature.editor.data.extensions.openUriAsFile
import com.blacksquircle.ui.feature.editor.data.extensions.queryDisplayName
import com.blacksquircle.ui.feature.editor.data.manager.CacheManager
import com.blacksquircle.ui.feature.editor.data.mapper.DocumentMapper
import com.blacksquircle.ui.feature.editor.data.model.FileAssociation
import com.blacksquircle.ui.feature.editor.data.model.LanguageScope
import com.blacksquircle.ui.feature.editor.domain.model.DocumentModel
import com.blacksquircle.ui.feature.editor.domain.repository.DocumentRepository
import com.blacksquircle.ui.feature.editor.ui.editor.view.selectionEnd
import com.blacksquircle.ui.feature.editor.ui.editor.view.selectionStart
import com.blacksquircle.ui.feature.explorer.api.factory.FilesystemFactory
import com.blacksquircle.ui.feature.git.api.extensions.findGitRepository
import com.blacksquircle.ui.filesystem.base.model.FileModel
import com.blacksquircle.ui.filesystem.local.LocalFilesystem
import com.blacksquircle.ui.filesystem.saf.SAFFilesystem
import io.github.rosemoe.sora.text.Content
import kotlinx.coroutines.withContext
import java.util.UUID

internal class DocumentRepositoryImpl(
    private val dispatcherProvider: DispatcherProvider,
    private val settingsManager: SettingsManager,
    private val cacheManager: CacheManager,
    private val versionStore: VersionStore,
    private val documentDao: DocumentDao,
    private val filesystemFactory: FilesystemFactory,
    private val context: Context,
) : DocumentRepository {

    override suspend fun loadDocuments(): List<DocumentModel> {
        return withContext(dispatcherProvider.io()) {
            documentDao.loadAll().map(DocumentMapper::toModel)
        }
    }

    override suspend fun createDocument(position: Int): DocumentModel {
        return withContext(dispatcherProvider.io()) {
            val uuid = UUID.randomUUID().toString()
            val document = DocumentModel(
                uuid = uuid,
                fileUri = "squircle://untitled/$uuid",
                filesystemUuid = LocalFilesystem.LOCAL_UUID,
                displayName = "",
                language = LanguageScope.TEXT,
                modified = true,
                position = position,
                scrollX = 0,
                scrollY = 0,
                selectionStart = 0,
                selectionEnd = 0,
                gitRepository = null,
                isNew = true,
            )
            documentDao.insert(DocumentMapper.toEntity(document))
            document
        }
    }

    override suspend fun openDocument(fileModel: FileModel, position: Int): DocumentModel {
        return withContext(dispatcherProvider.io()) {
            val entity = documentDao.load(fileModel.fileUri)
            if (entity != null) {
                DocumentMapper.toModel(entity)
            } else {
                val document = DocumentModel(
                    uuid = UUID.randomUUID().toString(),
                    fileUri = fileModel.fileUri,
                    filesystemUuid = fileModel.filesystemUuid,
                    displayName = fileModel.name,
                    language = FileAssociation.guessLanguage(fileModel.extension)
                        ?: LanguageScope.TEXT,
                    modified = false,
                    position = position,
                    scrollX = 0,
                    scrollY = 0,
                    selectionStart = 0,
                    selectionEnd = 0,
                    gitRepository = if (fileModel.filesystemUuid == LocalFilesystem.LOCAL_UUID) {
                        fileModel.findGitRepository()
                    } else {
                        null
                    },
                )
                val documentEntity = DocumentMapper.toEntity(document)
                documentDao.insert(documentEntity)
                document
            }
        }
    }

    override suspend fun loadDocument(document: DocumentModel): Content {
        return withContext(dispatcherProvider.io()) {
            settingsManager.selectedUuid = document.uuid

            if (cacheManager.isCached(document)) {
                cacheManager.loadContent(document)
            } else if (document.isNew) {
                Content().also { content ->
                    cacheDocument(document, content)
                }
            } else {
                if (document.filesystemUuid != SAFFilesystem.SAF_UUID &&
                    !context.isStorageAccessGranted()
                ) {
                    throw PermissionException()
                }
                val filesystem = filesystemFactory.create(document.filesystemUuid)
                val fileModel = DocumentMapper.toModel(document)
                val fileParams = settingsManager.fileParamsForOpening()
                val text = filesystem.loadFile(fileModel, fileParams)
                versionStore.capture(
                    filesystemUuid = document.filesystemUuid,
                    fileUri = document.fileUri,
                    displayName = document.displayName,
                    text = text,
                    origin = VersionOrigin.OPEN,
                )
                Content(text).also { content ->
                    cacheDocument(document, content)
                }
            }
        }
    }

    override suspend fun saveDocument(
        document: DocumentModel,
        content: Content,
        origin: VersionOrigin,
    ) {
        withContext(dispatcherProvider.io()) {
            val filesystem = filesystemFactory.create(document.filesystemUuid)
            val fileModel = DocumentMapper.toModel(document)
            val fileParams = settingsManager.fileParamsForSaving()
            val text = content.toString()
            filesystem.saveFile(fileModel, text, fileParams)
            versionStore.capture(
                filesystemUuid = document.filesystemUuid,
                fileUri = document.fileUri,
                displayName = document.displayName,
                text = text,
                origin = origin,
            )
            cacheDocument(document, content)
        }
    }

    override suspend fun cacheDocument(document: DocumentModel, content: Content) {
        withContext(dispatcherProvider.io()) {
            cacheManager.create(document)
            cacheManager.saveContent(document, content)

            documentDao.updateProperties(
                uuid = document.uuid,
                modified = document.modified,
                scrollX = content.scrollX,
                scrollY = content.scrollY,
                selectionStart = content.selectionStart,
                selectionEnd = content.selectionEnd
            )
        }
    }

    override suspend fun updateDocument(document: DocumentModel) {
        withContext(dispatcherProvider.io()) {
            val documentEntity = DocumentMapper.toEntity(document)
            documentDao.update(documentEntity)
        }
    }

    override suspend fun refreshDocument(document: DocumentModel) {
        withContext(dispatcherProvider.io()) {
            cacheManager.delete(document)
            documentDao.updateProperties(
                uuid = document.uuid,
                modified = false,
                scrollX = 0,
                scrollY = 0,
                selectionStart = 0,
                selectionEnd = 0,
            )
        }
    }

    override suspend fun reorderDocuments(from: DocumentModel, to: DocumentModel) {
        withContext(dispatcherProvider.io()) {
            documentDao.reorderDocuments(
                fromUuid = from.uuid,
                toUuid = to.uuid,
                fromIndex = from.position,
                toIndex = to.position,
            )
        }
    }

    override suspend fun closeDocument(document: DocumentModel) {
        withContext(dispatcherProvider.io()) {
            documentDao.closeDocument(document.uuid, document.position)
            cacheManager.delete(document)
        }
    }

    override suspend fun closeOtherDocuments(document: DocumentModel) {
        withContext(dispatcherProvider.io()) {
            documentDao.closeOtherDocuments(document.uuid)
            settingsManager.selectedUuid = document.uuid
            cacheManager.deleteAll { file ->
                !file.name.startsWith(document.uuid, ignoreCase = true)
            }
        }
    }

    override suspend fun closeAllDocuments() {
        withContext(dispatcherProvider.io()) {
            documentDao.deleteAll()
            cacheManager.deleteAll()
            settingsManager.selectedUuid = ""
        }
    }

    override suspend fun changeModified(document: DocumentModel, modified: Boolean) {
        withContext(dispatcherProvider.io()) {
            documentDao.updateModified(document.uuid, modified)
        }
    }

    override suspend fun changeLanguage(document: DocumentModel, language: String) {
        withContext(dispatcherProvider.io()) {
            documentDao.updateLanguage(document.uuid, language)
        }
    }

    override suspend fun openExternal(fileUri: Uri, position: Int, grantFlags: Int): DocumentModel {
        return withContext(dispatcherProvider.io()) {
            val fileModel = when {
                DocumentsContract.isDocumentUri(context, fileUri) -> {
                    context.openUriAsDocument(fileUri, grantFlags)
                }

                fileUri.scheme == ContentResolver.SCHEME_CONTENT -> {
                    context.openUriAsContent(fileUri, grantFlags)
                }

                fileUri.scheme == ContentResolver.SCHEME_FILE -> {
                    openUriAsFile(fileUri)
                }

                else -> throw IllegalArgumentException("File $fileUri not found")
            }
            openDocument(fileModel, position)
        }
    }

    override suspend fun attachDestination(document: DocumentModel, fileUri: Uri): DocumentModel {
        return withContext(dispatcherProvider.io()) {
            val displayName = context.queryDisplayName(fileUri)
                ?.takeIf { it.isNotEmpty() }
                ?: fileUri.lastPathSegment.orEmpty().ifEmpty { document.displayName }
            val language = FileAssociation.guessLanguage(
                "." + displayName.substringAfterLast('.')
            ) ?: document.language

            val destination = document.copy(
                fileUri = fileUri.toString(),
                filesystemUuid = SAFFilesystem.SAF_UUID,
                displayName = displayName,
                language = language,
                modified = false,
                isNew = false,
            )
            documentDao.update(DocumentMapper.toEntity(destination))
            destination
        }
    }

    override suspend fun saveExternal(
        document: DocumentModel,
        content: Content,
        fileUri: Uri,
    ): DocumentModel {
        return withContext(dispatcherProvider.io()) {
            val filesystemUuid = SAFFilesystem.SAF_UUID
            val filesystem = filesystemFactory.create(filesystemUuid)
            val fileModel = DocumentMapper.toModel(
                document.copy(
                    fileUri = fileUri.toString(),
                    filesystemUuid = filesystemUuid,
                )
            )
            val fileParams = settingsManager.fileParamsForSaving()
            val text = content.toString()
            filesystem.saveFile(fileModel, text, fileParams)

            // Rebind the document to the new location so that the further saves
            // don't silently write to the previous file.
            val updatedDocument = document.copy(
                fileUri = fileUri.toString(),
                filesystemUuid = filesystemUuid,
                displayName = context.queryDisplayName(fileUri) ?: document.displayName,
                modified = false,
                gitRepository = null,
            )
            if (!document.isNew) {
                /** Keep the history attached to the logical file instead of its previous uri */
                versionStore.migrate(
                    oldFilesystemUuid = document.filesystemUuid,
                    oldFileUri = document.fileUri,
                    newFilesystemUuid = filesystemUuid,
                    newFileUri = updatedDocument.fileUri,
                    newDisplayName = updatedDocument.displayName,
                )
            }
            versionStore.capture(
                filesystemUuid = filesystemUuid,
                fileUri = updatedDocument.fileUri,
                displayName = updatedDocument.displayName,
                text = text,
                origin = VersionOrigin.SAVE_AS,
            )
            documentDao.update(DocumentMapper.toEntity(updatedDocument))
            cacheDocument(updatedDocument, content)
            updatedDocument
        }
    }

    override suspend fun loadVersions(document: DocumentModel): List<VersionModel> {
        return versionStore.loadVersions(document.filesystemUuid, document.fileUri)
    }

    override suspend fun loadVersionContent(version: VersionModel): String? {
        return versionStore.loadContent(version)
    }

    override suspend fun captureVersion(
        document: DocumentModel,
        content: Content,
        origin: VersionOrigin,
    ) {
        withContext(dispatcherProvider.io()) {
            versionStore.capture(
                filesystemUuid = document.filesystemUuid,
                fileUri = document.fileUri,
                displayName = document.displayName,
                text = content.toString(),
                origin = origin,
            )
        }
    }

    override suspend fun restoreVersion(
        document: DocumentModel,
        content: Content,
        version: VersionModel,
    ): String {
        return withContext(dispatcherProvider.io()) {
            val text = versionStore.loadContent(version)
                ?: throw IllegalStateException("Version content is missing")

            /** Keep the current state so that the restore itself can be rolled back */
            versionStore.capture(
                filesystemUuid = document.filesystemUuid,
                fileUri = document.fileUri,
                displayName = document.displayName,
                text = content.toString(),
                origin = VersionOrigin.RESTORE_BACKUP,
            )

            val filesystem = filesystemFactory.create(document.filesystemUuid)
            val fileModel = DocumentMapper.toModel(document)
            val fileParams = settingsManager.fileParamsForSaving()
            filesystem.saveFile(fileModel, text, fileParams)
            versionStore.capture(
                filesystemUuid = document.filesystemUuid,
                fileUri = document.fileUri,
                displayName = document.displayName,
                text = text,
                origin = VersionOrigin.RESTORE,
            )
            text
        }
    }

    override suspend fun deleteVersion(version: VersionModel) {
        versionStore.delete(version)
    }

    override suspend fun pinVersion(version: VersionModel, pinned: Boolean) {
        versionStore.setPinned(version, pinned)
    }

    override suspend fun exportVersion(
        document: DocumentModel,
        version: VersionModel,
        fileUri: Uri,
    ) {
        withContext(dispatcherProvider.io()) {
            val text = versionStore.loadContent(version)
                ?: throw IllegalStateException("Version content is missing")

            val filesystemUuid = SAFFilesystem.SAF_UUID
            val filesystem = filesystemFactory.create(filesystemUuid)
            val fileModel = DocumentMapper.toModel(
                document.copy(
                    fileUri = fileUri.toString(),
                    filesystemUuid = filesystemUuid,
                )
            )
            val fileParams = settingsManager.fileParamsForSaving()
            filesystem.saveFile(fileModel, text, fileParams)
        }
    }
}