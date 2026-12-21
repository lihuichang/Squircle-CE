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

package com.blacksquircle.ui.feature.editor.data.extensions

import android.os.Environment
import androidx.annotation.VisibleForTesting
import java.io.File
import java.net.URLDecoder

/**
 * Resolves the identity of a file regardless of the way it was opened.
 *
 * The same file can be represented by different uris: local paths with symlinks
 * or relative segments, SAF document uris with or without a tree segment, and
 * external storage document ids. Documents are matched by this identity so they
 * aren't duplicated when opened through different entry points.
 */
internal object FileIdentity {

    private const val FILE_SCHEME = "file://"
    private const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"
    private const val PRIMARY_VOLUME = "primary"
    private const val RAW_DOCUMENT_PREFIX = "raw:"
    private const val VOLUMES_ROOT = "/storage/"
    private const val EMULATED_ROOT = "/storage/emulated/"
    private const val HEX_DIGITS = "0123456789ABCDEF"
    private val USER_VOLUME_PATTERN = Regex(
        "^/(?:mnt/user/(\\d+)/primary|mnt/runtime/(?:default|read|write)/emulated/(\\d+)|data/media/(\\d+))/"
    )

    /** [Environment] isn't available in unit tests, so they override the root. */
    @VisibleForTesting
    internal var externalStorageRootOverride: String? = null

    fun canonicalFileUri(fileUri: String): String {
        return when (fileUri.substringBefore("://", missingDelimiterValue = "")) {
            "file" -> canonicalFilePath(fileUri.substringAfter("://"))
            "content" -> canonicalContentUri(fileUri)
            else -> fileUri
        }
    }

    /**
     * Replaces the last name of the file while keeping the uri form intact,
     * so that the result stays a valid uri for the same file system.
     */
    fun renamedFileUri(fileUri: String, newName: String): String {
        return when (fileUri.substringBefore("://", missingDelimiterValue = "")) {
            "file" -> {
                val parent = File(fileUri.substringAfter("://")).parent ?: return fileUri
                FILE_SCHEME + File(parent, newName).path
            }
            "content" -> renamedContentUri(fileUri, newName)
            else -> fileUri
        }
    }

    private fun canonicalFilePath(path: String): String {
        // External apps may send percent-encoded paths, so prefer the decoded one
        val decodedPath = percentDecode(path)
        return if (decodedPath != path && File(decodedPath).exists()) {
            canonicalPathOf(decodedPath)
        } else {
            canonicalPathOf(path)
        }
    }

    private fun canonicalPathOf(path: String): String {
        val normalizedPath = normalizeStoragePath(path)
        val canonicalPath = try {
            File(normalizedPath).canonicalPath
        } catch (e: Exception) {
            normalizedPath
        }
        return FILE_SCHEME + canonicalPath
    }

    /**
     * Android exposes the same storage through different roots, e.g. `/sdcard`,
     * `/mnt/user/0/primary` or the FUSE backing store `/data/media/0`.
     */
    private fun normalizeStoragePath(path: String): String {
        val externalStorageRoot = externalStorageRoot()
        val aliasedPath = when {
            path.startsWith("/sdcard/") ->
                externalStorageRoot + "/" + path.removePrefix("/sdcard/")
            path.startsWith("/mnt/sdcard/") ->
                externalStorageRoot + "/" + path.removePrefix("/mnt/sdcard/")
            path.startsWith("/storage/self/primary/") ->
                externalStorageRoot + "/" + path.removePrefix("/storage/self/primary/")
            path.startsWith("/mnt/media_rw/") ->
                VOLUMES_ROOT + path.removePrefix("/mnt/media_rw/")
            else -> path
        }
        val match = USER_VOLUME_PATTERN.find(aliasedPath) ?: return aliasedPath
        val userId = match.groupValues.drop(1).firstOrNull { it.isNotEmpty() } ?: return aliasedPath
        return EMULATED_ROOT + userId + "/" + aliasedPath.removePrefix(match.value)
    }

    private fun externalStorageRoot(): String {
        return externalStorageRootOverride ?: Environment.getExternalStorageDirectory().absolutePath
    }

    private fun canonicalContentUri(fileUri: String): String {
        val authority = fileUri.substringAfter("://").substringBefore('/')
        val documentId = extractDocumentId(fileUri) ?: return fileUri
        val localPath = documentIdToLocalPath(authority, documentId)
        return if (localPath != null) {
            canonicalPathOf(localPath)
        } else {
            "content://$authority/document/$documentId"
        }
    }

    private fun renamedContentUri(fileUri: String, newName: String): String {
        val authority = fileUri.substringAfter("://").substringBefore('/')
        val documentId = extractDocumentId(fileUri) ?: return fileUri
        val isRebuildable = authority == EXTERNAL_STORAGE_AUTHORITY ||
            documentId.startsWith(RAW_DOCUMENT_PREFIX)
        if (!isRebuildable) {
            /** Opaque ids like `msf:123` can't be derived from a file name */
            return fileUri
        }
        val documentPart = "document/" + percentEncode(replaceFileName(documentId, newName))
        val treeId = extractTreeId(fileUri)
        return if (treeId != null) {
            "content://$authority/tree/${percentEncode(treeId)}/$documentPart"
        } else {
            "content://$authority/$documentPart"
        }
    }

    private fun replaceFileName(documentId: String, newName: String): String {
        val slashIndex = documentId.lastIndexOf('/')
        if (slashIndex >= 0) {
            return documentId.substring(0, slashIndex + 1) + newName
        }
        // Keep the volume prefix of ids like `primary:a.txt`
        val volumeIndex = documentId.indexOf(':')
        if (volumeIndex >= 0) {
            return documentId.substring(0, volumeIndex + 1) + newName
        }
        return newName
    }

    /**
     * Retrieves the document id from both `content://authority/document/<id>`
     * and `content://authority/tree/<id>/document/<id>` uris.
     */
    private fun extractDocumentId(fileUri: String): String? {
        val path = contentPath(fileUri)
        return when {
            path.startsWith("document/") -> percentDecode(path.removePrefix("document/"))
            path.contains("/document/") -> percentDecode(path.substringAfter("/document/"))
            else -> null
        }
    }

    private fun extractTreeId(fileUri: String): String? {
        val path = contentPath(fileUri)
        if (!path.startsWith("tree/")) {
            return null
        }
        return percentDecode(path.removePrefix("tree/").substringBefore("/document/"))
    }

    private fun contentPath(fileUri: String): String {
        return fileUri
            .substringAfter("://", missingDelimiterValue = "")
            .substringAfter('/', missingDelimiterValue = "")
            .substringBefore('?')
            .substringBefore('#')
    }

    private fun documentIdToLocalPath(authority: String, documentId: String): String? {
        if (documentId.startsWith(RAW_DOCUMENT_PREFIX)) {
            return documentId.removePrefix(RAW_DOCUMENT_PREFIX)
        }
        if (authority != EXTERNAL_STORAGE_AUTHORITY) {
            return null
        }
        val volumeId = documentId.substringBefore(':', missingDelimiterValue = "")
        val relativePath = documentId.substringAfter(':', missingDelimiterValue = "")
        if (volumeId.isEmpty() || relativePath.isEmpty()) {
            return null
        }
        val volumeRoot = if (volumeId == PRIMARY_VOLUME) {
            externalStorageRoot()
        } else {
            VOLUMES_ROOT + volumeId
        }
        return File(volumeRoot, relativePath).path
    }

    /** [URLDecoder] treats "+" as a space, while uris keep it as is. */
    private fun percentDecode(value: String): String {
        return try {
            URLDecoder.decode(value.replace("+", "%2B"), Charsets.UTF_8.name())
        } catch (e: IllegalArgumentException) {
            value
        }
    }

    private fun percentEncode(value: String): String {
        val builder = StringBuilder(value.length)
        for (byte in value.toByteArray(Charsets.UTF_8)) {
            val code = byte.toInt() and 0xff
            val char = code.toChar()
            val isUnreserved = char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9' ||
                char == '-' || char == '.' || char == '_' || char == '~'
            if (isUnreserved) {
                builder.append(char)
            } else {
                builder.append('%')
                builder.append(HEX_DIGITS[code shr 4])
                builder.append(HEX_DIGITS[code and 0x0f])
            }
        }
        return builder.toString()
    }
}