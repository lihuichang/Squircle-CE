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

package com.blacksquircle.ui.feature.editor.extensions

import com.blacksquircle.ui.feature.editor.data.extensions.FileIdentity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test
import java.io.File

class FileIdentityTest {

    @Before
    fun setup() {
        FileIdentity.externalStorageRootOverride = "/storage/emulated/0"
    }

    @After
    fun tearDown() {
        FileIdentity.externalStorageRootOverride = null
    }

    @Test
    fun `When local path contains relative segments Then resolve it`() {
        val expected = FileIdentity.canonicalFileUri("file:///storage/emulated/0/Documents/a.txt")
        val actual = FileIdentity.canonicalFileUri(
            "file:///storage/emulated/0/Documents/../Documents/./a.txt"
        )
        assertEquals(expected, actual)
    }

    @Test
    fun `When saf uri has a tree segment Then drop it`() {
        val treeUri = "content://com.android.externalstorage.documents" +
            "/tree/primary%3ADocuments/document/primary%3ADocuments%2Fa.txt"
        val documentUri = "content://com.android.externalstorage.documents" +
            "/document/primary%3ADocuments%2Fa.txt"
        assertEquals(
            FileIdentity.canonicalFileUri(documentUri),
            FileIdentity.canonicalFileUri(treeUri),
        )
    }

    @Test
    fun `When file is opened through saf Then match its local uri`() {
        val safUri = "content://com.android.externalstorage.documents" +
            "/document/primary%3ADocuments%2Fa.txt"
        val localUri = "file:///storage/emulated/0/Documents/a.txt"
        assertEquals(
            FileIdentity.canonicalFileUri(localUri),
            FileIdentity.canonicalFileUri(safUri),
        )
    }

    @Test
    fun `When file is on a removable volume Then match its local uri`() {
        val safUri = "content://com.android.externalstorage.documents" +
            "/document/1234-5678%3Anotes%2Fa.txt"
        val localUri = "file:///storage/1234-5678/notes/a.txt"
        assertEquals(
            FileIdentity.canonicalFileUri(localUri),
            FileIdentity.canonicalFileUri(safUri),
        )
    }

    @Test
    fun `When document id is a raw path Then match its local uri`() {
        val rawUri = "content://com.android.providers.downloads.documents" +
            "/document/raw%3A%2Fstorage%2Femulated%2F0%2FDownload%2Fa.txt"
        val localUri = "file:///storage/emulated/0/Download/a.txt"
        assertEquals(
            FileIdentity.canonicalFileUri(localUri),
            FileIdentity.canonicalFileUri(rawUri),
        )
    }

    @Test
    fun `When provider has no file path Then keep the document identity`() {
        val encoded = "content://com.google.android.gm.attachment/document/abc%2Fdef"
        val decoded = "content://com.google.android.gm.attachment/document/abc/def"
        assertEquals(
            FileIdentity.canonicalFileUri(decoded),
            FileIdentity.canonicalFileUri(encoded),
        )
    }

    @Test
    fun `When document id contains plus sign Then keep it as is`() {
        val plain = "content://com.google.android.gm.attachment/document/a+b"
        val encoded = "content://com.google.android.gm.attachment/document/a%2Bb"
        assertEquals(
            FileIdentity.canonicalFileUri(plain),
            FileIdentity.canonicalFileUri(encoded),
        )
    }

    @Test
    fun `When uri is not a document uri Then keep it as is`() {
        val contentUri = "content://media/external/file/42"
        assertEquals(contentUri, FileIdentity.canonicalFileUri(contentUri))
        assertEquals(
            "squircle://untitled/123",
            FileIdentity.canonicalFileUri("squircle://untitled/123"),
        )
    }

    @Test
    fun `When files are different Then identities differ`() {
        assertNotEquals(
            FileIdentity.canonicalFileUri("file:///storage/emulated/0/Documents/a.txt"),
            FileIdentity.canonicalFileUri("file:///storage/emulated/0/Documents/b.txt"),
        )
    }

    @Test
    fun `When file uri is percent encoded Then match the decoded path`() {
        val file = File.createTempFile("squircle test ", ".txt")
        try {
            val localUri = "file://" + file.absolutePath
            val encodedUri = "file://" + file.absolutePath.replace(" ", "%20")
            assertEquals(
                FileIdentity.canonicalFileUri(localUri),
                FileIdentity.canonicalFileUri(encodedUri),
            )
        } finally {
            file.delete()
        }
    }

    @Test
    fun `When local path uses a storage alias Then match the emulated path`() {
        val emulated = FileIdentity.canonicalFileUri("file:///storage/emulated/0/Documents/a.txt")
        val sdcard = FileIdentity.canonicalFileUri("file:///sdcard/Documents/a.txt")
        val userPrimary = FileIdentity.canonicalFileUri(
            "file:///mnt/user/0/primary/Documents/a.txt"
        )
        val backingStore = FileIdentity.canonicalFileUri("file:///data/media/0/Documents/a.txt")
        val runtimePath = FileIdentity.canonicalFileUri(
            "file:///mnt/runtime/default/emulated/0/Documents/a.txt"
        )
        assertEquals(emulated, sdcard)
        assertEquals(emulated, userPrimary)
        assertEquals(emulated, backingStore)
        assertEquals(emulated, runtimePath)
    }

    @Test
    fun `When removable volume uses the backing store path Then match the visible path`() {
        assertEquals(
            FileIdentity.canonicalFileUri("file:///storage/1234-5678/Documents/a.txt"),
            FileIdentity.canonicalFileUri("file:///mnt/media_rw/1234-5678/Documents/a.txt"),
        )
    }

    @Test
    fun `When document id is opaque Then keep the original uri on rename`() {
        val downloadsUri = "content://com.android.providers.downloads.documents" +
            "/document/msf%3A1000000123"
        assertEquals(downloadsUri, FileIdentity.renamedFileUri(downloadsUri, "b.txt"))
    }

    @Test
    fun `When secondary user storage is used Then keep the user id`() {
        assertEquals(
            FileIdentity.canonicalFileUri("file:///storage/emulated/10/Documents/a.txt"),
            FileIdentity.canonicalFileUri("file:///mnt/user/10/primary/Documents/a.txt"),
        )
    }

    @Test
    fun `When local file is renamed Then keep the local uri form`() {
        val renamedUri = FileIdentity.renamedFileUri(
            "file:///storage/emulated/0/Documents/a.txt",
            "b.txt",
        )
        assertEquals(
            FileIdentity.canonicalFileUri("file:///storage/emulated/0/Documents/b.txt"),
            FileIdentity.canonicalFileUri(renamedUri),
        )
    }

    @Test
    fun `When saf file is renamed Then keep the document id prefix`() {
        val renamedUri = FileIdentity.renamedFileUri(
            "content://com.android.externalstorage.documents/document/primary%3ADocuments%2Fa.txt",
            "b.txt",
        )
        assertEquals(
            "content://com.android.externalstorage.documents/document/primary%3ADocuments%2Fb.txt",
            renamedUri,
        )
    }

    @Test
    fun `When saf file in the volume root is renamed Then keep the volume prefix`() {
        val renamedUri = FileIdentity.renamedFileUri(
            "content://com.android.externalstorage.documents/document/primary%3Aa.txt",
            "b.txt",
        )
        assertEquals(
            "content://com.android.externalstorage.documents/document/primary%3Ab.txt",
            renamedUri,
        )
    }

    @Test
    fun `When saf tree file is renamed Then keep the tree segment`() {
        val renamedUri = FileIdentity.renamedFileUri(
            "content://com.android.externalstorage.documents" +
                "/tree/primary%3ADocuments/document/primary%3ADocuments%2Fa.txt",
            "b.txt",
        )
        assertEquals(
            "content://com.android.externalstorage.documents" +
                "/tree/primary%3ADocuments/document/primary%3ADocuments%2Fb.txt",
            renamedUri,
        )
    }
}