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

package com.blacksquircle.ui.feature.editor.internal.api

import android.content.Context
import com.blacksquircle.ui.core.database.AppDatabase
import com.blacksquircle.ui.core.files.Directories
import com.blacksquircle.ui.core.provider.coroutine.DispatcherProvider
import com.blacksquircle.ui.core.settings.SettingsManager
import com.blacksquircle.ui.core.history.FileHistoryStore
import com.blacksquircle.ui.feature.editor.api.interactor.EditorInteractor
import com.blacksquircle.ui.feature.editor.api.interactor.FileHistoryInteractor
import com.blacksquircle.ui.feature.editor.api.provider.FileIconProvider
import com.blacksquircle.ui.feature.editor.data.interactor.EditorInteractorImpl
import com.blacksquircle.ui.feature.editor.data.interactor.FileHistoryInteractorImpl
import com.blacksquircle.ui.feature.editor.data.manager.CacheManager
import com.blacksquircle.ui.feature.editor.data.provider.FileIconProviderImpl
import com.blacksquircle.ui.feature.editor.ui.EditorEntryProvider
import com.blacksquircle.ui.feature.explorer.api.factory.FilesystemFactory
import com.blacksquircle.ui.navigation.api.provider.EntryProvider
import dagger.Module
import dagger.Provides
import dagger.multibindings.IntoSet
import javax.inject.Singleton

@Module
object EditorApiModule {

    @Provides
    @Singleton
    fun provideEditorInteractor(): EditorInteractor {
        return EditorInteractorImpl()
    }

    @Provides
    @Singleton
    fun provideFileHistoryStore(
        context: Context,
        appDatabase: AppDatabase,
        dispatcherProvider: DispatcherProvider,
        settingsManager: SettingsManager,
    ): FileHistoryStore {
        return FileHistoryStore(
            directory = Directories.fileHistoryDir(context),
            fileHistoryDao = appDatabase.fileHistoryDao(),
            dispatcherProvider = dispatcherProvider,
            settingsManager = settingsManager,
        )
    }

    @Provides
    @Singleton
    fun provideFileHistoryInteractor(
        context: Context,
        appDatabase: AppDatabase,
        dispatcherProvider: DispatcherProvider,
        settingsManager: SettingsManager,
        fileHistoryStore: FileHistoryStore,
        filesystemFactory: FilesystemFactory,
        editorInteractor: EditorInteractor,
    ): FileHistoryInteractor {
        return FileHistoryInteractorImpl(
            dispatcherProvider = dispatcherProvider,
            settingsManager = settingsManager,
            fileHistoryStore = fileHistoryStore,
            filesystemFactory = filesystemFactory,
            documentDao = appDatabase.documentDao(),
            cacheManager = CacheManager(Directories.documentsDir(context)),
            editorInteractor = editorInteractor,
        )
    }

    @Provides
    @Singleton
    fun provideFileIconProvider(): FileIconProvider {
        return FileIconProviderImpl()
    }

    @IntoSet
    @Provides
    fun provideEditorEntryProvider(): EntryProvider {
        return EditorEntryProvider()
    }
}