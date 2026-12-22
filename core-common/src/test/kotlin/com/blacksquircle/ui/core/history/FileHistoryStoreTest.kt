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

class FileHistoryStoreTest {

    private val dispatcherProvider = object : DispatcherProvider {
        override fun io() = Dispatchers.Unconfined
        override fun default() = Dispatchers.Unconfined
        override fun main() = Dispatchers.Unconfined
    }

    private lateinit var directory: File
    private lateinit var historyDao: FakeFileHistoryDao
    private lateinit var fileHistoryStore: FileHistoryStore

    @Before
    fun setup() {
        directory = Files.createTempDirectory("file_history").toFile()
        historyDao = FakeFileHistoryDao()
        val settingsManager = mockk<SettingsManager>(relaxed = true)
        every { settingsManager.fileHistoryMaxCount } returns MAX_ENTRIES
        every { settingsManager.fileHistoryMaxTotalSizeMb } returns 100
        every { settingsManager.fileHistoryMaxFileSizeMb } returns 2
        every { settingsManager.fileHistoryAutosaveIntervalMin } returns 5
        fileHistoryStore = FileHistoryStore(
            directory = directory,
            fileHistoryDao = historyDao,
            dispatcherProvider = dispatcherProvider,
            settingsManager = settingsManager,
        )
    }

    @After
    fun tearDown() {
        directory.deleteRecursively()
    }

    @Test
    fun `When capturing same content Then keep a single entry`() = runBlocking {
        val first = fileHistoryStore.capture(
            filesystemUuid = "local",
            fileUri = "file:///storage/emulated/0/Test.kt",
            displayName = "Test.kt",
            text = "hello",
            origin = FileHistoryOrigin.SAVE,
        )
        val second = fileHistoryStore.capture(
            filesystemUuid = "local",
            fileUri = "file:///storage/emulated/0/Test.kt",
            displayName = "Test.kt",
            text = "hello",
            origin = FileHistoryOrigin.SAVE,
        )

        assertNotNull(first)
        assertNull(second)
        assertEquals(1, historyDao.entities.size)
        assertTrue(File(directory, first!!.storageName).exists())
    }

    @Test
    fun `When capturing more entries than the limit Then drop the oldest`() = runBlocking {
        repeat(MAX_ENTRIES + 1) { index ->
            fileHistoryStore.capture(
                filesystemUuid = "local",
                fileUri = "file:///storage/emulated/0/Test.kt",
                displayName = "Test.kt",
                text = "content $index",
                origin = FileHistoryOrigin.SAVE,
            )
        }

        assertEquals(MAX_ENTRIES, historyDao.entities.size)
    }

    @Test
    fun `When pinning an entry Then keep it during pruning`() = runBlocking {
        val pinned = fileHistoryStore.capture(
            filesystemUuid = "local",
            fileUri = "file:///storage/emulated/0/Test.kt",
            displayName = "Test.kt",
            text = "pinned content",
            origin = FileHistoryOrigin.SAVE,
        )
        assertNotNull(pinned)
        fileHistoryStore.setPinned(pinned!!, true)

        repeat(MAX_ENTRIES + 5) { index ->
            fileHistoryStore.capture(
                filesystemUuid = "local",
                fileUri = "file:///storage/emulated/0/Test.kt",
                displayName = "Test.kt",
                text = "other content $index",
                origin = FileHistoryOrigin.SAVE,
            )
        }

        assertEquals(MAX_ENTRIES + 1, historyDao.entities.size)
        assertTrue(historyDao.entities.any { it.id == pinned.id && it.pinned })
    }

    @Test
    fun `When clearing unchanged files Then keep files with several entries`() = runBlocking {
        fileHistoryStore.capture(
            filesystemUuid = "local",
            fileUri = "file:///storage/emulated/0/Opened.kt",
            displayName = "Opened.kt",
            text = "opened only",
            origin = FileHistoryOrigin.OPEN,
        )
        repeat(2) { index ->
            fileHistoryStore.capture(
                filesystemUuid = "local",
                fileUri = "file:///storage/emulated/0/Edited.kt",
                displayName = "Edited.kt",
                text = "edited content $index",
                origin = FileHistoryOrigin.SAVE,
            )
        }

        val removed = fileHistoryStore.deleteUnchangedGroups()

        assertEquals(1, removed)
        assertEquals(2, historyDao.entities.size)
        assertTrue(historyDao.entities.all { it.displayName == "Edited.kt" })
    }

    companion object {
        private const val MAX_ENTRIES = 20
    }
}

private class FakeFileHistoryDao : FileHistoryDao {

    val entities = mutableListOf<FileHistoryEntity>()
    private var nextId = 1L

    override suspend fun loadAll(fileKey: String): List<FileHistoryEntity> {
        return entities.filter { it.fileKey == fileKey }
            .sortedWith(compareByDescending<FileHistoryEntity> { it.createdAt }.thenByDescending { it.id })
    }

    override suspend fun loadLatest(fileKey: String): FileHistoryEntity? {
        return loadAll(fileKey).firstOrNull()
    }

    override suspend fun loadLatestAutosave(fileKey: String): FileHistoryEntity? {
        return loadAll(fileKey).firstOrNull { it.origin == FileHistoryOrigin.AUTOSAVE.name }
    }

    override suspend fun load(id: Long): FileHistoryEntity? {
        return entities.firstOrNull { it.id == id }
    }

    override suspend fun loadAllEntries(): List<FileHistoryEntity> {
        return entities.sortedWith(
            compareBy<FileHistoryEntity> { it.fileKey }
                .thenByDescending { it.createdAt }
                .thenByDescending { it.id }
        )
    }

    override suspend fun totalSize(): Long {
        return entities.sumOf { it.sizeBytes }
    }

    override suspend fun loadSingleEntryFileKeys(): List<String> {
        return entities.groupBy { it.fileKey }
            .filter { (_, entries) -> entries.size == 1 && entries.none { it.pinned } }
            .keys
            .toList()
    }

    override suspend fun insert(entity: FileHistoryEntity): Long {
        val id = nextId++
        entities.add(entity.copy(id = id))
        return id
    }

    override suspend fun update(entity: FileHistoryEntity) {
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