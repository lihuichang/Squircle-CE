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

package com.blacksquircle.ui.filesystem.saf

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.webkit.MimeTypeMap
import androidx.core.net.toUri
import com.blacksquircle.ui.filesystem.base.Filesystem
import com.blacksquircle.ui.filesystem.base.model.FileModel
import com.blacksquircle.ui.filesystem.base.model.FileParams
import com.blacksquircle.ui.filesystem.base.model.Permission
import com.ibm.icu.text.CharsetDetector
import kotlinx.coroutines.flow.Flow
import java.io.BufferedReader
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.OutputStream
import java.nio.charset.Charset

class SAFFilesystem(private val context: Context) : Filesystem {

    override fun ping() = Unit

    override fun listFiles(parent: FileModel): List<FileModel> {
        val parentUri = parent.fileUri.toUri()
        val treeUri = toTreeUri(parentUri)
            ?: throw IOException("Not a document tree: ${parent.fileUri}")
        val parentDocumentUri = toDocumentUri(parentUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
            treeUri, DocumentsContract.getDocumentId(parentDocumentUri)
        )
        return try {
            context.contentResolver.query(
                /* uri = */ childrenUri,
                /* projection = */ CHILDREN_PROJECTION,
                /* selection = */ null,
                /* selectionArgs = */ null,
                /* sortOrder = */ null,
            )?.use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        val documentId = cursor.getString(0)
                        val displayName = cursor.getString(1)
                        val mimeType = cursor.getString(2)
                        val size = cursor.getLong(3)
                        val lastModified = cursor.getLong(4)
                        val flags = cursor.getInt(5)
                        add(
                            FileModel(
                                fileUri = DocumentsContract.buildDocumentUriUsingTree(
                                    treeUri, documentId
                                ).toString(),
                                filesystemUuid = SAF_UUID,
                                name = displayName,
                                size = size,
                                lastModified = lastModified,
                                isDirectory = mimeType == Document.MIME_TYPE_DIR,
                                permission = flagsToPermission(flags),
                            )
                        )
                    }
                }
            }.orEmpty()
        } catch (e: SecurityException) {
            throw IOException("No read permission for ${parent.fileUri}", e)
        }
    }

    override fun createFile(fileModel: FileModel) {
        val uri = fileModel.fileUri.toUri()
        val parentUri = Uri.parse(uri.toString().substringBeforeLast(File.separatorChar))
        createDocument(parentUri, fileModel.name, fileModel.isDirectory)
    }

    override fun createFile(parent: FileModel, fileName: String, isDirectory: Boolean) {
        createDocument(parent.fileUri.toUri(), fileName, isDirectory)
    }

    private fun createDocument(parentUri: Uri, fileName: String, isDirectory: Boolean) {
        val parentDocumentUri = toDocumentUri(parentUri)
        val mimeType = if (isDirectory) {
            Document.MIME_TYPE_DIR
        } else {
            guessMimeType(fileName)
        }
        try {
            DocumentsContract.createDocument(
                /* contentResolver = */ context.contentResolver,
                /* parentDocumentUri = */ parentDocumentUri,
                /* mimeType = */ mimeType,
                /* displayName = */ fileName,
            ) ?: throw IOException("Unable to create file: $fileName")
        } catch (e: SecurityException) {
            throw IOException("No write permission for $parentUri", e)
        }
    }

    override fun renameFile(source: FileModel, name: String) {
        val documentUri = toDocumentUri(source.fileUri.toUri())
        try {
            DocumentsContract.renameDocument(
                /* contentResolver = */ context.contentResolver,
                /* documentUri = */ documentUri,
                /* displayName = */ name,
            ) ?: throw IOException("Unable to rename file: ${source.fileUri}")
        } catch (e: SecurityException) {
            throw IOException("No write permission for ${source.fileUri}", e)
        }
    }

    override fun deleteFile(fileModel: FileModel) {
        val documentUri = toDocumentUri(fileModel.fileUri.toUri())
        try {
            if (!DocumentsContract.deleteDocument(context.contentResolver, documentUri)) {
                throw IOException("Unable to delete file: ${fileModel.fileUri}")
            }
        } catch (e: SecurityException) {
            throw IOException("No write permission for ${fileModel.fileUri}", e)
        }
    }

    override fun copyFile(source: FileModel, dest: FileModel) {
        if (source.isDirectory) {
            throw IOException("Copying directories is not supported: ${source.fileUri}")
        }
        val sourceUri = toDocumentUri(source.fileUri.toUri())
        val destDocumentUri = toDocumentUri(dest.fileUri.toUri())
        val mimeType = queryDocumentMimeType(sourceUri) ?: guessMimeType(source.name)
        val newDocumentUri = try {
            DocumentsContract.createDocument(
                /* contentResolver = */ context.contentResolver,
                /* parentDocumentUri = */ destDocumentUri,
                /* mimeType = */ mimeType,
                /* displayName = */ source.name,
            ) ?: throw IOException("Unable to copy file: ${source.fileUri}")
        } catch (e: SecurityException) {
            throw IOException("No write permission for ${dest.fileUri}", e)
        }
        try {
            val inputStream = context.contentResolver.openInputStream(sourceUri)
                ?: throw IOException("Unable to open file: ${source.fileUri}")
            inputStream.use { input ->
                val outputStream = openTruncatingOutputStream(newDocumentUri)
                    ?: throw IOException("Unable to copy file: ${source.fileUri}")
                outputStream.use { output ->
                    input.copyTo(output)
                }
            }
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(context.contentResolver, newDocumentUri) }
            throw e
        }
    }

    override fun compressFiles(source: List<FileModel>, dest: FileModel): Flow<FileModel> {
        throw UnsupportedOperationException()
    }

    override fun extractFiles(source: FileModel, dest: FileModel): Flow<FileModel> {
        throw UnsupportedOperationException()
    }

    override fun loadFile(fileModel: FileModel, fileParams: FileParams): String {
        val fileUri = fileModel.fileUri.toUri()
        val charset = if (fileParams.chardet) {
            detectCharset(fileUri) ?: fileParams.charset
        } else {
            fileParams.charset
        }
        try {
            context.contentResolver.openInputStream(fileUri)?.use { inputStream ->
                return inputStream.bufferedReader(charset)
                    .use(BufferedReader::readText)
            }
        } catch (e: SecurityException) {
            throw IOException("No read permission for ${fileModel.fileUri}", e)
        }
        throw IOException("Unable to open file: ${fileModel.fileUri}")
    }

    override fun saveFile(fileModel: FileModel, text: String, fileParams: FileParams) {
        val fileUri = fileModel.fileUri.toUri()
        val fileText = text.replace(fileParams.linebreak.regex, fileParams.linebreak.replacement)
        val bytes = fileText.toByteArray(fileParams.charset)

        checkDocumentWritable(fileUri)
        val output = openTruncatingOutputStream(fileUri)
            ?: throw IOException("Unable to save file: ${fileModel.fileUri}")
        try {
            output.use { it.write(bytes) }
        } catch (e: SecurityException) {
            throw IOException("No write permission for ${fileModel.fileUri}", e)
        }
        verifyFileSize(fileUri, bytes.size.toLong())
    }

    private fun toDocumentUri(uri: Uri): Uri {
        return try {
            DocumentsContract.getDocumentId(uri)
            uri
        } catch (e: IllegalArgumentException) {
            if (DocumentsContract.isTreeUri(uri)) {
                DocumentsContract.buildDocumentUriUsingTree(
                    uri, DocumentsContract.getTreeDocumentId(uri)
                )
            } else {
                throw IOException("Not a document uri: $uri")
            }
        }
    }

    private fun toTreeUri(uri: Uri): Uri? {
        return try {
            val treeDocumentId = DocumentsContract.getTreeDocumentId(uri)
            DocumentsContract.buildTreeDocumentUri(uri.authority, treeDocumentId)
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    private fun queryDocumentMimeType(uri: Uri): String? {
        return try {
            context.contentResolver.query(
                /* uri = */ uri,
                /* projection = */ arrayOf(Document.COLUMN_MIME_TYPE),
                /* selection = */ null,
                /* selectionArgs = */ null,
                /* sortOrder = */ null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun guessMimeType(fileName: String): String {
        val extension = fileName.substringAfterLast('.', "")
        return MimeTypeMap.getSingleton()
            .getMimeTypeFromExtension(extension.lowercase())
            ?: "application/octet-stream"
    }

    private fun flagsToPermission(flags: Int): Int {
        var permission = Permission.OWNER_READ
        if (flags and Document.FLAG_SUPPORTS_WRITE != 0) {
            permission = permission or Permission.OWNER_WRITE
        }
        return permission
    }

    private fun detectCharset(fileUri: Uri): Charset? {
        return try {
            context.contentResolver.openInputStream(fileUri)?.use { inputStream ->
                val charsetMatch = CharsetDetector().setText(inputStream).detect()
                Charset.forName(charsetMatch.name)
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun checkDocumentWritable(fileUri: Uri) {
        if (!DocumentsContract.isDocumentUri(context, fileUri)) {
            return
        }
        val flags = queryDocumentFlags(fileUri) ?: return
        if (flags and Document.FLAG_VIRTUAL_DOCUMENT != 0) {
            throw IOException("Document is virtual and cannot be modified: $fileUri")
        }
    }

    private fun queryDocumentFlags(fileUri: Uri): Int? {
        return try {
            context.contentResolver.query(
                /* uri = */ fileUri,
                /* projection = */ arrayOf(Document.COLUMN_FLAGS),
                /* selection = */ null,
                /* selectionArgs = */ null,
                /* sortOrder = */ null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getInt(0) else null
            }
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Opens an output stream which is guaranteed to truncate the file.
     * The default "w" mode only truncates depending on the ContentProvider implementation,
     * which may leave stale content at the end of the file.
     */
    private fun openTruncatingOutputStream(fileUri: Uri): OutputStream? {
        try {
            context.contentResolver.openOutputStream(fileUri, WRITE_TRUNCATE)?.let { output ->
                return output
            }
        } catch (e: FileNotFoundException) {
            // Provider does not support the "wt" mode, try "rwt" below
        } catch (e: IllegalArgumentException) {
            // Provider rejected the "wt" mode, try "rwt" below
        } catch (e: SecurityException) {
            throw IOException("No write permission for $fileUri", e)
        }
        try {
            val pfd = context.contentResolver.openFileDescriptor(fileUri, "rwt")
            if (pfd != null) {
                val output = ParcelFileDescriptor.AutoCloseOutputStream(pfd)
                output.channel.truncate(0)
                return output
            }
        } catch (e: Exception) {
            // Fall back to the "w" mode, the size is verified after writing
        }
        return try {
            context.contentResolver.openOutputStream(fileUri, "w")
        } catch (e: SecurityException) {
            throw IOException("No write permission for $fileUri", e)
        }
    }

    private fun verifyFileSize(fileUri: Uri, expectedSize: Long) {
        val actualSize = try {
            context.contentResolver.openFileDescriptor(fileUri, "r")?.use { it.statSize }
        } catch (e: Exception) {
            return
        } ?: return
        if (actualSize >= 0 && actualSize != expectedSize) {
            throw IOException(
                "Failed to save file: expected $expectedSize bytes, but $actualSize bytes found"
            )
        }
    }

    companion object {
        const val SAF_UUID = "saf"
        private const val WRITE_TRUNCATE = "wt"
        private val CHILDREN_PROJECTION = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE,
            Document.COLUMN_LAST_MODIFIED,
            Document.COLUMN_FLAGS,
        )
    }
}