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
import com.blacksquircle.ui.core.versions.VersionStore
import com.blacksquircle.ui.feature.editor.api.interactor.EditorInteractor
import com.blacksquircle.ui.feature.editor.api.interactor.VersionInteractor
import com.blacksquircle.ui.feature.editor.api.provider.FileIconProvider
import com.blacksquircle.ui.feature.editor.data.interactor.EditorInteractorImpl
import com.blacksquircle.ui.feature.editor.data.interactor.VersionInteractorImpl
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
    fun provideVersionStore(
        context: Context,
        appDatabase: AppDatabase,
        dispatcherProvider: DispatcherProvider,
        settingsManager: SettingsManager,
    ): VersionStore {
        return VersionStore(
            directory = Directories.versionsDir(context),
            fileVersionDao = appDatabase.fileVersionDao(),
            dispatcherProvider = dispatcherProvider,
            settingsManager = settingsManager,
        )
    }

    @Provides
    @Singleton
    fun provideVersionInteractor(
        context: Context,
        appDatabase: AppDatabase,
        dispatcherProvider: DispatcherProvider,
        settingsManager: SettingsManager,
        versionStore: VersionStore,
        filesystemFactory: FilesystemFactory,
        editorInteractor: EditorInteractor,
    ): VersionInteractor {
        return VersionInteractorImpl(
            dispatcherProvider = dispatcherProvider,
            settingsManager = settingsManager,
            versionStore = versionStore,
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