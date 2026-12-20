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

package com.blacksquircle.ui.feature.settings.ui.versions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.blacksquircle.ui.core.mvi.ViewEvent
import com.blacksquircle.ui.core.provider.resources.StringProvider
import com.blacksquircle.ui.core.settings.SettingsManager
import com.blacksquircle.ui.core.versions.VersionGroupModel
import com.blacksquircle.ui.core.versions.VersionModel
import com.blacksquircle.ui.core.versions.VersionStore
import com.blacksquircle.ui.feature.editor.api.interactor.VersionInteractor
import com.blacksquircle.ui.feature.settings.R
import com.blacksquircle.ui.navigation.api.Navigator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Provider

internal class VersionHistoryViewModel @Inject constructor(
    private val stringProvider: StringProvider,
    private val settingsManager: SettingsManager,
    private val versionStore: VersionStore,
    private val versionInteractor: VersionInteractor,
    private val navigator: Navigator,
) : ViewModel() {

    private val _viewState = MutableStateFlow(VersionHistoryViewState())
    val viewState: StateFlow<VersionHistoryViewState> = _viewState.asStateFlow()

    private val _viewEvent = Channel<ViewEvent>(Channel.BUFFERED)
    val viewEvent: Flow<ViewEvent> = _viewEvent.receiveAsFlow()

    init {
        loadVersions()
    }

    fun onBackClicked() {
        when {
            _viewState.value.preview != null -> onPreviewDismissed()
            _viewState.value.selectedGroup != null -> onGroupBackClicked()
            else -> navigator.goBack()
        }
    }

    fun onVersionClicked(version: VersionModel) {
        viewModelScope.launch {
            try {
                val diff = versionInteractor.previewVersion(version.id)
                _viewState.value = _viewState.value.copy(
                    preview = VersionPreviewState(version = version, diff = diff),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, e.message)
                _viewEvent.send(ViewEvent.Toast(e.message.orEmpty()))
            }
        }
    }

    fun onPreviewDismissed() {
        _viewState.value = _viewState.value.copy(preview = null)
    }

    fun onPreviewRestoreClicked() {
        val preview = _viewState.value.preview ?: return
        if (_viewState.value.restoring) {
            return
        }
        _viewState.value = _viewState.value.copy(restoring = true)
        viewModelScope.launch {
            try {
                versionInteractor.restoreVersion(preview.version.id)
                _viewState.value = _viewState.value.copy(preview = null)
                refresh()
                val message = stringProvider.getString(R.string.settings_versions_restored)
                _viewEvent.send(ViewEvent.Toast(message))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, e.message)
                _viewEvent.send(ViewEvent.Toast(e.message.orEmpty()))
            } finally {
                _viewState.value = _viewState.value.copy(restoring = false)
            }
        }
    }

    fun onGroupClicked(group: VersionGroupModel) {
        _viewState.value = _viewState.value.copy(
            selectedGroup = group,
            versions = emptyList(),
        )
        viewModelScope.launch {
            try {
                refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, e.message)
                _viewEvent.send(ViewEvent.Toast(e.message.orEmpty()))
            }
        }
    }

    fun onGroupBackClicked() {
        _viewState.value = _viewState.value.copy(
            selectedGroup = null,
            versions = emptyList(),
        )
    }

    fun onVersionDeleteClicked(version: VersionModel) {
        viewModelScope.launch {
            try {
                versionStore.delete(version)
                refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, e.message)
                _viewEvent.send(ViewEvent.Toast(e.message.orEmpty()))
            }
        }
    }

    fun onVersionPinClicked(version: VersionModel, pinned: Boolean) {
        viewModelScope.launch {
            try {
                versionStore.setPinned(version, pinned)
                refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, e.message)
                _viewEvent.send(ViewEvent.Toast(e.message.orEmpty()))
            }
        }
    }

    fun onDeleteGroupClicked(fileKey: String) {
        viewModelScope.launch {
            try {
                versionStore.deleteGroup(fileKey)
                loadVersions()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, e.message)
                _viewEvent.send(ViewEvent.Toast(e.message.orEmpty()))
            }
        }
    }

    fun onClearAllClicked() {
        viewModelScope.launch {
            try {
                versionStore.deleteAll()
                loadVersions()
                val message = stringProvider.getString(R.string.settings_versions_cleared)
                _viewEvent.send(ViewEvent.Toast(message))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, e.message)
                _viewEvent.send(ViewEvent.Toast(e.message.orEmpty()))
            }
        }
    }

    fun onMaxCountChanged(value: String) {
        val count = value.toIntOrNull() ?: return
        settingsManager.versionMaxCount = count
        applyLimits()
    }

    fun onMaxTotalSizeChanged(value: String) {
        val size = value.toIntOrNull() ?: return
        settingsManager.versionMaxTotalSizeMb = size
        applyLimits()
    }

    fun onMaxFileSizeChanged(value: String) {
        val size = value.toIntOrNull() ?: return
        settingsManager.versionMaxFileSizeMb = size
        _viewState.value = _viewState.value.copy(maxFileSizeMb = size)
    }

    fun onAutosaveIntervalChanged(value: String) {
        val interval = value.toIntOrNull() ?: return
        settingsManager.versionAutosaveIntervalMin = interval
        _viewState.value = _viewState.value.copy(autosaveIntervalMin = interval)
    }

    private fun applyLimits() {
        viewModelScope.launch {
            try {
                versionStore.applyLimits()
                refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, e.message)
                _viewEvent.send(ViewEvent.Toast(e.message.orEmpty()))
            }
        }
    }

    private fun loadVersions() {
        viewModelScope.launch {
            try {
                refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, e.message)
                _viewEvent.send(ViewEvent.Toast(e.message.orEmpty()))
            }
        }
    }

    private suspend fun refresh() {
        val groups = versionStore.loadGroups()
        val selectedGroup = _viewState.value.selectedGroup
            ?.let { selected -> groups.firstOrNull { it.fileKey == selected.fileKey } }
        val versions = selectedGroup?.let { group ->
            versionStore.loadVersions(group.filesystemUuid, group.fileUri)
        }.orEmpty()
        _viewState.value = VersionHistoryViewState(
            groups = groups,
            totalSize = groups.sumOf { it.sizeBytes },
            versionCount = groups.sumOf { it.versionCount },
            maxCount = settingsManager.versionMaxCount,
            maxTotalSizeMb = settingsManager.versionMaxTotalSizeMb,
            maxFileSizeMb = settingsManager.versionMaxFileSizeMb,
            autosaveIntervalMin = settingsManager.versionAutosaveIntervalMin,
            selectedGroup = selectedGroup,
            versions = versions,
            preview = _viewState.value.preview,
        )
    }

    class Factory : ViewModelProvider.Factory {

        @Inject
        lateinit var viewModelProvider: Provider<VersionHistoryViewModel>

        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return viewModelProvider.get() as T
        }
    }
}