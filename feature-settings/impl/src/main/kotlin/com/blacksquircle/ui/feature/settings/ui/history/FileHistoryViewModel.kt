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

package com.blacksquircle.ui.feature.settings.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.blacksquircle.ui.core.history.FileHistoryEntry
import com.blacksquircle.ui.core.history.FileHistoryGroup
import com.blacksquircle.ui.core.history.FileHistoryStore
import com.blacksquircle.ui.core.mvi.ViewEvent
import com.blacksquircle.ui.core.provider.resources.StringProvider
import com.blacksquircle.ui.core.settings.SettingsManager
import com.blacksquircle.ui.feature.editor.api.interactor.FileHistoryInteractor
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

internal class FileHistoryViewModel @Inject constructor(
    private val stringProvider: StringProvider,
    private val settingsManager: SettingsManager,
    private val fileHistoryStore: FileHistoryStore,
    private val fileHistoryInteractor: FileHistoryInteractor,
    private val navigator: Navigator,
) : ViewModel() {

    private val _viewState = MutableStateFlow(FileHistoryViewState())
    val viewState: StateFlow<FileHistoryViewState> = _viewState.asStateFlow()

    private val _viewEvent = Channel<ViewEvent>(Channel.BUFFERED)
    val viewEvent: Flow<ViewEvent> = _viewEvent.receiveAsFlow()

    init {
        loadFileHistory()
    }

    fun onBackClicked() {
        when {
            _viewState.value.preview != null -> onPreviewDismissed()
            _viewState.value.selectedGroup != null -> onGroupBackClicked()
            else -> navigator.goBack()
        }
    }

    fun onEntryClicked(entry: FileHistoryEntry) {
        viewModelScope.launch {
            try {
                val diff = fileHistoryInteractor.previewFileHistory(entry.id)
                _viewState.value = _viewState.value.copy(
                    preview = FileHistoryPreviewState(entry = entry, diff = diff),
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
                fileHistoryInteractor.restoreFileHistory(preview.entry.id)
                _viewState.value = _viewState.value.copy(preview = null)
                refresh()
                val message = stringProvider.getString(R.string.settings_history_restored)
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

    fun onGroupClicked(group: FileHistoryGroup) {
        _viewState.value = _viewState.value.copy(
            selectedGroup = group,
            entries = emptyList(),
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
            entries = emptyList(),
        )
    }

    fun onHistoryDeleteClicked(entry: FileHistoryEntry) {
        viewModelScope.launch {
            try {
                fileHistoryStore.delete(entry)
                refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, e.message)
                _viewEvent.send(ViewEvent.Toast(e.message.orEmpty()))
            }
        }
    }

    fun onHistoryPinClicked(entry: FileHistoryEntry, pinned: Boolean) {
        viewModelScope.launch {
            try {
                fileHistoryStore.setPinned(entry, pinned)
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
                fileHistoryStore.deleteGroup(fileKey)
                loadFileHistory()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, e.message)
                _viewEvent.send(ViewEvent.Toast(e.message.orEmpty()))
            }
        }
    }

    fun onClearAllClicked() {
        if (_viewState.value.clearing) {
            return
        }
        _viewState.value = _viewState.value.copy(clearing = true)
        viewModelScope.launch {
            try {
                fileHistoryStore.deleteAll()
                refresh()
                val message = stringProvider.getString(R.string.settings_history_cleared)
                _viewEvent.send(ViewEvent.Toast(message))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, e.message)
                _viewEvent.send(ViewEvent.Toast(e.message.orEmpty()))
            } finally {
                _viewState.value = _viewState.value.copy(clearing = false)
            }
        }
    }

    fun onClearUnchangedClicked() {
        if (_viewState.value.clearing) {
            return
        }
        _viewState.value = _viewState.value.copy(clearing = true)
        viewModelScope.launch {
            try {
                val count = fileHistoryStore.deleteUnchangedGroups()
                refresh()
                val message = stringProvider.getString(
                    R.string.settings_history_cleared_unchanged,
                    count,
                )
                _viewEvent.send(ViewEvent.Toast(message))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, e.message)
                _viewEvent.send(ViewEvent.Toast(e.message.orEmpty()))
            } finally {
                _viewState.value = _viewState.value.copy(clearing = false)
            }
        }
    }

    fun onMaxCountChanged(value: String) {
        val count = value.toIntOrNull() ?: return
        settingsManager.fileHistoryMaxCount = count
        applyLimits()
    }

    fun onMaxTotalSizeChanged(value: String) {
        val size = value.toIntOrNull() ?: return
        settingsManager.fileHistoryMaxTotalSizeMb = size
        applyLimits()
    }

    fun onMaxFileSizeChanged(value: String) {
        val size = value.toIntOrNull() ?: return
        settingsManager.fileHistoryMaxFileSizeMb = size
        _viewState.value = _viewState.value.copy(maxFileSizeMb = size)
    }

    fun onAutosaveIntervalChanged(value: String) {
        val interval = value.toIntOrNull() ?: return
        settingsManager.fileHistoryAutosaveIntervalMin = interval
        _viewState.value = _viewState.value.copy(autosaveIntervalMin = interval)
    }

    fun onDiffContextChanged(value: Int) {
        settingsManager.fileHistoryDiffContext = value
        _viewState.value = _viewState.value.copy(diffContext = value)
    }

    private fun applyLimits() {
        viewModelScope.launch {
            try {
                fileHistoryStore.applyLimits()
                refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, e.message)
                _viewEvent.send(ViewEvent.Toast(e.message.orEmpty()))
            }
        }
    }

    private fun loadFileHistory() {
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
        val groups = fileHistoryStore.loadGroups()
        val selectedGroup = _viewState.value.selectedGroup
            ?.let { selected -> groups.firstOrNull { it.fileKey == selected.fileKey } }
        val entries = selectedGroup?.let { group ->
            fileHistoryStore.loadFileHistory(group.filesystemUuid, group.fileUri)
        }.orEmpty()
        _viewState.value = FileHistoryViewState(
            groups = groups,
            totalSize = groups.sumOf { it.sizeBytes },
            entryCount = groups.sumOf { it.entryCount },
            maxCount = settingsManager.fileHistoryMaxCount,
            maxTotalSizeMb = settingsManager.fileHistoryMaxTotalSizeMb,
            maxFileSizeMb = settingsManager.fileHistoryMaxFileSizeMb,
            autosaveIntervalMin = settingsManager.fileHistoryAutosaveIntervalMin,
            selectedGroup = selectedGroup,
            entries = entries,
            preview = _viewState.value.preview,
            diffContext = settingsManager.fileHistoryDiffContext,
            now = System.currentTimeMillis(),
            clearing = _viewState.value.clearing,
        )
    }

    class Factory : ViewModelProvider.Factory {

        @Inject
        lateinit var viewModelProvider: Provider<FileHistoryViewModel>

        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return viewModelProvider.get() as T
        }
    }
}
