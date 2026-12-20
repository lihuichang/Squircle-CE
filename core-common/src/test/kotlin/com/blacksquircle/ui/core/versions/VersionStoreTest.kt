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
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class VersionStoreTest {

    private val dispatcherProvider = object : DispatcherProvider {
        override fun io() = Dispatchers.Unconfined
        override fun default() = Dispatchers.Unconfined
        override fun main() = Dispatchers.Unconfined
    }

    private lateinit var directory: File
    private lateinit var versionDao: FakeFileVersionDao
    private lateinit var versionStore: VersionStore

    @Before
    fun setup() {
        directory = Files.createTempDirectory("versions").toFile()
        versionDao = FakeFileVersionDao()
        val settingsManager = mockk<SettingsManager>(relaxed = true)
        every { settingsManager.versionMaxCount } returns MAX_VERSIONS
        every { settingsManager.versionMaxTotalSizeMb } returns 100
        every { settingsManager.versionMaxFileSizeMb } returns 2
        every { settingsManager.versionAutosaveIntervalMin } returns 5
        versionStore = VersionStore(
            directory = directory,
            fileVersionDao = versionDao,
            dispatcherProvider = dispatcherProvider,
            settingsManager = settingsManager,
        )
    }

    @After
    fun tearDown() {
        directory.deleteRecursively()
    }

    @Test
    fun `When capturing same content Then keep a single version`() = runBlocking {
        val first = versionStore.capture(
            filesystemUuid = "local",
            fileUri = "file:///storage/emulated/0/Test.kt",
            displayName = "Test.kt",
            text = "hello",
            origin = VersionOrigin.SAVE,
        )
        val second = versionStore.capture(
            filesystemUuid = "local",
            fileUri = "file:///storage/emulated/0/Test.kt",
            displayName = "Test.kt",
            text = "hello",
            origin = VersionOrigin.SAVE,
        )

        assertNotNull(first)
        assertNull(second)
        assertEquals(1, versionDao.entities.size)
        assertTrue(File(directory, first!!.storageName).exists())
    }

    @Test
    fun `When capturing more versions than the limit Then drop the oldest`() = runBlocking {
        repeat(MAX_VERSIONS + 1) { index ->
            versionStore.capture(
                filesystemUuid = "local",
                fileUri = "file:///storage/emulated/0/Test.kt",
                displayName = "Test.kt",
                text = "content $index",
                origin = VersionOrigin.SAVE,
            )
        }

        assertEquals(MAX_VERSIONS, versionDao.entities.size)
    }

    @Test
    fun `When pinning a version Then keep it during pruning`() = runBlocking {
        val pinned = versionStore.capture(
            filesystemUuid = "local",
            fileUri = "file:///storage/emulated/0/Test.kt",
            displayName = "Test.kt",
            text = "pinned content",
            origin = VersionOrigin.SAVE,
        )
        assertNotNull(pinned)
        versionStore.setPinned(pinned!!, true)

        repeat(MAX_VERSIONS + 5) { index ->
            versionStore.capture(
                filesystemUuid = "local",
                fileUri = "file:///storage/emulated/0/Test.kt",
                displayName = "Test.kt",
                text = "other content $index",
                origin = VersionOrigin.SAVE,
            )
        }

        assertEquals(MAX_VERSIONS + 1, versionDao.entities.size)
        assertTrue(versionDao.entities.any { it.id == pinned.id && it.pinned })
    }

    companion object {
        private const val MAX_VERSIONS = 20
    }
}

private class FakeFileVersionDao : FileVersionDao {

    val entities = mutableListOf<FileVersionEntity>()
    private var nextId = 1L

    override suspend fun loadAll(fileKey: String): List<FileVersionEntity> {
        return entities.filter { it.fileKey == fileKey }
            .sortedWith(compareByDescending<FileVersionEntity> { it.createdAt }.thenByDescending { it.id })
    }

    override suspend fun loadLatest(fileKey: String): FileVersionEntity? {
        return loadAll(fileKey).firstOrNull()
    }

    override suspend fun loadLatestAutosave(fileKey: String): FileVersionEntity? {
        return loadAll(fileKey).firstOrNull { it.origin == VersionOrigin.AUTOSAVE.name }
    }

    override suspend fun load(id: Long): FileVersionEntity? {
        return entities.firstOrNull { it.id == id }
    }

    override suspend fun loadAllVersions(): List<FileVersionEntity> {
        return entities.sortedWith(
            compareBy<FileVersionEntity> { it.fileKey }
                .thenByDescending { it.createdAt }
                .thenByDescending { it.id }
        )
    }

    override suspend fun totalSize(): Long {
        return entities.sumOf { it.sizeBytes }
    }

    override suspend fun insert(entity: FileVersionEntity): Long {
        val id = nextId++
        entities.add(entity.copy(id = id))
        return id
    }

    override suspend fun update(entity: FileVersionEntity) {
        val index = entities.indexOfFirst { it.id == entity.id }
        if (index != -1) {
            entities[index] = entity
        }
    }

    override suspend fun delete(id: Long) {
        entities.removeAll { it.id == id }
    }

    override suspend fun deleteAll() {
        entities.clear()
    }

    override suspend fun migrateFileKey(
        oldFileKey: String,
        newFileKey: String,
        newFileUri: String,
        newFilesystemUuid: String,
        newDisplayName: String,
    ) {
        entities.replaceAll { entity ->
            if (entity.fileKey == oldFileKey) {
                entity.copy(
                    fileKey = newFileKey,
                    fileUri = newFileUri,
                    filesystemUuid = newFilesystemUuid,
                    displayName = newDisplayName,
                )
            } else {
                entity
            }
        }
    }
}