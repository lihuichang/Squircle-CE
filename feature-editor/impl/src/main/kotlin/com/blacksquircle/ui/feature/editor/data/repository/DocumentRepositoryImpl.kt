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
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.system.Os
import androidx.core.net.toUri
import com.blacksquircle.ui.core.database.dao.document.DocumentDao
import com.blacksquircle.ui.core.database.entity.document.DocumentEntity
import com.blacksquircle.ui.core.extensions.PermissionException
import com.blacksquircle.ui.core.extensions.isStorageAccessGranted
import com.blacksquircle.ui.core.provider.coroutine.DispatcherProvider
import com.blacksquircle.ui.core.settings.SettingsManager
import com.blacksquircle.ui.core.history.FileHistoryEntry
import com.blacksquircle.ui.core.history.FileHistoryOrigin
import com.blacksquircle.ui.core.history.FileHistoryStore
import com.blacksquircle.ui.feature.editor.data.extensions.FileIdentity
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
import java.util.concurrent.ConcurrentHashMap

internal class DocumentRepositoryImpl(
    private val dispatcherProvider: DispatcherProvider,
    private val settingsManager: SettingsManager,
    private val cacheManager: CacheManager,
    private val fileHistoryStore: FileHistoryStore,
    private val documentDao: DocumentDao,
    private val filesystemFactory: FilesystemFactory,
    private val context: Context,
) : DocumentRepository {

    private val identityCache = ConcurrentHashMap<String, String>()

    /** Providers that are backed by a file on the device */
    private val LOCAL_DOCUMENT_AUTHORITIES = setOf(
        "com.android.externalstorage.documents",
        "com.android.providers.downloads.documents",
        "com.android.providers.media.documents",
        "com.android.providers.media.module.documents",
    )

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
            // Different entry points may provide different uris for the same file
            val identity = fileIdentity(fileModel.fileUri)
            val entity = documentDao.load(fileModel.fileUri)
                ?: documentDao.loadAll().firstOrNull { documentEntity ->
                    fileIdentity(documentEntity.fileUri) == identity
                }
            if (entity != null) {
                DocumentMapper.toModel(bindToDurableAccess(entity, fileModel))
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

    override suspend fun fileIdentity(fileUri: String): String {
        return withContext(dispatcherProvider.io()) {
            identityCache.getOrPut(fileUri) {
                resolveIdentity(fileUri)
            }
        }
    }

    /**
     * Providers like Downloads or MediaDocuments don't expose a file path in their
     * document ids, but the opened file descriptor points to the real file, so it
     * allows matching the same file opened through a local path.
     */
    private fun resolveIdentity(fileUri: String): String {
        val canonicalUri = FileIdentity.canonicalFileUri(fileUri)
        if (!canonicalUri.startsWith("content://")) {
            return canonicalUri
        }
        val uri = fileUri.toUri()
        if (uri.scheme != ContentResolver.SCHEME_CONTENT || !canResolveRealPath(uri)) {
            return canonicalUri
        }
        val realPath = resolveRealPath(uri) ?: return canonicalUri
        return FileIdentity.canonicalFileUri("file://$realPath")
    }

    /**
     * Cloud documents providers may download the file when it's opened, so the
     * file descriptor is requested only for providers backed by a local file.
     */
    private fun canResolveRealPath(uri: Uri): Boolean {
        val authority = uri.authority ?: return false
        return authority in LOCAL_DOCUMENT_AUTHORITIES ||
            !DocumentsContract.isDocumentUri(context, uri)
    }

    private fun resolveRealPath(uri: Uri): String? {
        return try {
            val descriptor = context.contentResolver.openFileDescriptor(uri, "r")
                ?: return null
            val fd = descriptor.detachFd()
            val path = try {
                Os.readlink("/proc/self/fd/$fd")
            } finally {
                ParcelFileDescriptor.adoptFd(fd).close()
            }
            path.removeSuffix(" (deleted)").takeIf { it.startsWith('/') }
        } catch (e: Exception) {
            null
        }
    }

    /**
     * The identity match may point to a document opened through a less durable way,
     * e.g. a temporary content uri permission. When the file is opened through a local
     * path now, rebind the record so that it doesn't keep an unusable uri.
     */
    private suspend fun bindToDurableAccess(
        entity: DocumentEntity,
        fileModel: FileModel,
    ): DocumentEntity {
        val canRebind = fileModel.filesystemUuid == LocalFilesystem.LOCAL_UUID &&
            entity.filesystemUuid != LocalFilesystem.LOCAL_UUID &&
            fileModel.fileUri != entity.fileUri &&
            context.isStorageAccessGranted()
        if (!canRebind) {
            return entity
        }
        val updated = entity.copy(
            fileUri = fileModel.fileUri,
            filesystemUuid = fileModel.filesystemUuid,
        )
        documentDao.update(updated)
        fileHistoryStore.migrate(
            oldFilesystemUuid = entity.filesystemUuid,
            oldFileUri = entity.fileUri,
            newFilesystemUuid = updated.filesystemUuid,
            newFileUri = updated.fileUri,
            newDisplayName = updated.displayName,
        )
        return updated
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
                fileHistoryStore.capture(
                    filesystemUuid = document.filesystemUuid,
                    fileUri = document.fileUri,
                    displayName = document.displayName,
                    text = text,
                    origin = FileHistoryOrigin.OPEN,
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
        origin: FileHistoryOrigin,
    ) {
        withContext(dispatcherProvider.io()) {
            val filesystem = filesystemFactory.create(document.filesystemUuid)
            val fileModel = DocumentMapper.toModel(document)
            val fileParams = settingsManager.fileParamsForSaving()
            val text = content.toString()
            filesystem.saveFile(fileModel, text, fileParams)
            fileHistoryStore.capture(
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
            val stored = documentDao.loadAll().firstOrNull { it.uuid == document.uuid }
            val documentEntity = DocumentMapper.toEntity(document)
            documentDao.update(documentEntity)
            val historyKeyChanged = stored != null && (
                stored.filesystemUuid != document.filesystemUuid ||
                    stored.fileUri != document.fileUri
            )
            if (historyKeyChanged) {
                /** Rename and save-as change the file key, so the history follows the file */
                fileHistoryStore.migrate(
                    oldFilesystemUuid = stored.filesystemUuid,
                    oldFileUri = stored.fileUri,
                    newFilesystemUuid = document.filesystemUuid,
                    newFileUri = document.fileUri,
                    newDisplayName = document.displayName,
                )
            }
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
            identityCache.remove(document.fileUri)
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
                fileHistoryStore.migrate(
                    oldFilesystemUuid = document.filesystemUuid,
                    oldFileUri = document.fileUri,
                    newFilesystemUuid = filesystemUuid,
                    newFileUri = updatedDocument.fileUri,
                    newDisplayName = updatedDocument.displayName,
                )
            }
            fileHistoryStore.capture(
                filesystemUuid = filesystemUuid,
                fileUri = updatedDocument.fileUri,
                displayName = updatedDocument.displayName,
                text = text,
                origin = FileHistoryOrigin.SAVE_AS,
            )
            documentDao.update(DocumentMapper.toEntity(updatedDocument))
            cacheDocument(updatedDocument, content)
            updatedDocument
        }
    }

    override suspend fun loadFileHistory(document: DocumentModel): List<FileHistoryEntry> {
        return fileHistoryStore.loadFileHistory(document.filesystemUuid, document.fileUri)
    }

    override suspend fun loadHistoryContent(entry: FileHistoryEntry): String? {
        return fileHistoryStore.loadContent(entry)
    }

    override suspend fun captureFileHistory(
        document: DocumentModel,
        content: Content,
        origin: FileHistoryOrigin,
    ) {
        withContext(dispatcherProvider.io()) {
            fileHistoryStore.capture(
                filesystemUuid = document.filesystemUuid,
                fileUri = document.fileUri,
                displayName = document.displayName,
                text = content.toString(),
                origin = origin,
            )
        }
    }

    override suspend fun restoreFileHistory(
        document: DocumentModel,
        content: Content,
        entry: FileHistoryEntry,
    ): String {
        return withContext(dispatcherProvider.io()) {
            val text = fileHistoryStore.loadContent(entry)
                ?: throw IllegalStateException("History snapshot is missing")

            /** Keep the current state so that the restore itself can be rolled back */
            fileHistoryStore.capture(
                filesystemUuid = document.filesystemUuid,
                fileUri = document.fileUri,
                displayName = document.displayName,
                text = content.toString(),
                origin = FileHistoryOrigin.RESTORE_BACKUP,
            )

            val filesystem = filesystemFactory.create(document.filesystemUuid)
            val fileModel = DocumentMapper.toModel(document)
            val fileParams = settingsManager.fileParamsForSaving()
            filesystem.saveFile(fileModel, text, fileParams)
            fileHistoryStore.capture(
                filesystemUuid = document.filesystemUuid,
                fileUri = document.fileUri,
                displayName = document.displayName,
                text = text,
                origin = FileHistoryOrigin.RESTORE,
            )
            text
        }
    }

    override suspend fun deleteFileHistoryEntry(entry: FileHistoryEntry) {
        fileHistoryStore.delete(entry)
    }

    override suspend fun pinFileHistoryEntry(entry: FileHistoryEntry, pinned: Boolean) {
        fileHistoryStore.setPinned(entry, pinned)
    }

    override suspend fun exportFileHistory(
        document: DocumentModel,
        entry: FileHistoryEntry,
        fileUri: Uri,
    ) {
        withContext(dispatcherProvider.io()) {
            val text = fileHistoryStore.loadContent(entry)
                ?: throw IllegalStateException("History snapshot is missing")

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