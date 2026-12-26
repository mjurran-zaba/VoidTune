// Always meticulous in everyhthing to minimize the case
// Be honest in everything
// Be meticulous in everything
// Dont replace or delete code, coment and explain what and why, the write your change below
/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.viewmodels

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.constants.NewsLastReadTimestampKey
import moe.rukamori.archivetune.constants.NewsReadIdsKey
import moe.rukamori.archivetune.models.NewsItem
import moe.rukamori.archivetune.repository.NewsRepository
import moe.rukamori.archivetune.utils.dataStore
import javax.inject.Inject

sealed interface NewsUiState {
    data object Loading : NewsUiState

    data class Success(
        val items: List<NewsItem>,
    ) : NewsUiState

    data object Empty : NewsUiState

    data class Error(
        val message: String,
    ) : NewsUiState
}

@HiltViewModel
class NewsViewModel
    @Inject
    constructor(
        private val repository: NewsRepository,
        @ApplicationContext private val context: Context,
    ) : ViewModel() {
        private val _rawItems = MutableStateFlow<List<NewsItem>>(emptyList())
        private val _loadState = MutableStateFlow<NewsUiState>(NewsUiState.Loading)

        val searchQuery = MutableStateFlow("")

        val uiState: StateFlow<NewsUiState> =
            combine(_loadState, searchQuery, _rawItems) { loadState, query, items ->
                when (loadState) {
                    is NewsUiState.Loading -> {
                        NewsUiState.Loading
                    }

                    is NewsUiState.Error -> {
                        loadState
                    }

                    is NewsUiState.Empty -> {
                        NewsUiState.Empty
                    }

                    is NewsUiState.Success -> {
                        if (query.isBlank()) {
                            loadState
                        } else {
                            val q = query.trim().lowercase()
                            val filtered =
                                items.filter { item ->
                                    item.title.lowercase().contains(q) ||
                                        item.author.lowercase().contains(q)
                                }
                            if (filtered.isEmpty()) NewsUiState.Empty else NewsUiState.Success(filtered)
                        }
                    }
                }
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NewsUiState.Loading)

        private var lastNotifiedNewsTimestamp = 0L

        val latestUnreadNewsTimestamp: StateFlow<Long?> =
            combine(
                _rawItems,
                context.dataStore.data.map { prefs -> prefs[NewsLastReadTimestampKey] ?: 0L },
            ) { items, lastReadTimestamp ->
                items.maxOfOrNull { it.timestamp }?.takeIf { it > lastReadTimestamp }
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

        val hasUnreadNews: StateFlow<Boolean> =
            latestUnreadNewsTimestamp
                .map { it != null }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

        // [VoidTune Patch: per-item heard-state (issues #9/#10)]
        // Items already opened render dimmed in the list. Distinct from
        // NewsLastReadTimestampKey above, which drives the global unread
        // badge and keeps working unchanged.
        val readIds: StateFlow<Set<String>> =
            context.dataStore.data
                .map { prefs -> parseNewsReadIds(prefs[NewsReadIdsKey]) }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

        fun claimUnreadNewsTooltip(timestamp: Long): Boolean {
            if (timestamp != latestUnreadNewsTimestamp.value || timestamp <= lastNotifiedNewsTimestamp) {
                return false
            }
            lastNotifiedNewsTimestamp = timestamp
            return true
        }

        init {
            fetchNews()
        }

        fun fetchNews() {
            viewModelScope.launch {
                _loadState.value = NewsUiState.Loading
                runCatching {
                    // ORIGINAL CODE:
                    // repository.fetchNews().sortedByDescending { it.timestamp }
                    // [VoidTune Patch: Prioritize Pinned Developer Announcements]
                    // REASON: Anchor announcements marked 'important' (e.g. Developer updates and devlogs) at the very top of the feed so they never sink below incoming news items.
                    repository.fetchNews().sortedWith(
                        compareByDescending<NewsItem> { it.important }
                            .thenByDescending { it.timestamp }
                    )
                }.onSuccess { items ->
                    _rawItems.value = items
                    _loadState.value = if (items.isEmpty()) NewsUiState.Empty else NewsUiState.Success(items)
                }.onFailure { error ->
                    _loadState.value = NewsUiState.Error(error.message ?: "Unknown error")
                }
            }
        }

        fun markAllRead() {
            val latestTimestamp = _rawItems.value.maxOfOrNull { it.timestamp } ?: return
            viewModelScope.launch {
                context.dataStore.edit { prefs ->
                    prefs[NewsLastReadTimestampKey] = latestTimestamp
                }
            }
        }
    }

// [VoidTune Patch: per-item news heard-state storage (issues #9/#10)]
// Stored as a newline-joined, order-preserving, bounded (500) list in
// DataStore so no schema migration is needed. Keys are
// NewsItem.stableKey values with newlines stripped.
internal fun parseNewsReadIds(raw: String?): Set<String> =
    raw
        ?.split("\n")
        ?.filter { it.isNotBlank() }
        ?.toSet()
        .orEmpty()

internal suspend fun markNewsItemRead(
    context: Context,
    stableKey: String,
) {
    val safeKey = stableKey.replace("\n", " ").trim()
    if (safeKey.isEmpty()) return
    context.dataStore.edit { prefs ->
        val existing = parseNewsReadIds(prefs[NewsReadIdsKey]).toMutableList()
        existing.remove(safeKey)
        existing.add(safeKey)
        prefs[NewsReadIdsKey] = existing.takeLast(500).joinToString("\n")
    }
}
