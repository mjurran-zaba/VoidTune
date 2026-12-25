/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.spotify

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.google.common.collect.ImmutableList
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.PlaylistEntity
import moe.rukamori.archivetune.db.entities.PlaylistSongMap
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.spotify.SpotifyMapper
import moe.rukamori.archivetune.spotify.models.SpotifyPlaylist
import moe.rukamori.archivetune.spotify.models.SpotifyTrack
import moe.rukamori.archivetune.utils.reportException
import java.time.LocalDateTime
import javax.inject.Inject

@HiltViewModel
class SpotifyPlaylistViewModel
    @Inject
    constructor(
        savedStateHandle: SavedStateHandle,
        private val repository: SpotifyLibraryRepository,
        private val resolveSpotifyPlaylistDownloads: ResolveSpotifyPlaylistDownloadsUseCase,
        // [VoidTune Patch: local clone target database (issue #4)]
        private val database: MusicDatabase,
    ) : ViewModel() {
        private val playlistId: String = savedStateHandle.get<String>("playlistId").orEmpty()

        private val _uiState = MutableStateFlow(SpotifyPlaylistUiState(isLoading = true))
        val uiState: StateFlow<SpotifyPlaylistUiState> = _uiState.asStateFlow()

        private val eventChannel = Channel<SpotifyPlaylistEvent>(Channel.BUFFERED)
        val events = eventChannel.receiveAsFlow()

        private var reloadJob: Job? = null
        private var downloadResolutionJob: Job? = null
        private var cloneJob: Job? = null

        init {
            reload()
        }

        fun reload() {
            if (playlistId.isBlank()) {
                _uiState.value = SpotifyPlaylistUiState(errorMessage = "Missing Spotify playlist")
                return
            }
            reloadJob?.cancel()
            downloadResolutionJob?.cancel()
            downloadResolutionJob = null
            cloneJob?.cancel()
            cloneJob = null
            _uiState.update {
                it.copy(
                    isLoading = true,
                    errorMessage = null,
                    downloadItems = ImmutableList.of(),
                    isResolvingDownloads = false,
                )
            }
            reloadJob = viewModelScope.launch(Dispatchers.IO) {
                try {
                    val playlist = repository.playlist(playlistId)
                    val tracks = repository.playlistTracks(playlistId)
                    _uiState.value =
                        SpotifyPlaylistUiState(
                            playlist = playlist,
                            tracks = tracks,
                            isLoading = false,
                        )
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Throwable) {
                    reportException(error)
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = error.message,
                        )
                    }
                }
            }
        }

        fun resolveDownloads() {
            val state = _uiState.value
            if (state.downloadItems.isNotEmpty()) {
                eventChannel.trySend(SpotifyPlaylistEvent.DownloadsResolved(state.downloadItems))
                return
            }
            if (state.tracks.isEmpty() || downloadResolutionJob?.isActive == true) return

            val tracks = state.tracks
            downloadResolutionJob =
                viewModelScope.launch {
                    _uiState.update { it.copy(isResolvingDownloads = true) }
                    try {
                        val items = resolveSpotifyPlaylistDownloads(tracks)
                        if (items.isEmpty()) {
                            _uiState.update { it.copy(isResolvingDownloads = false) }
                            eventChannel.send(SpotifyPlaylistEvent.DownloadResolutionFailed)
                        } else {
                            _uiState.update {
                                it.copy(
                                    downloadItems = items,
                                    isResolvingDownloads = false,
                                )
                            }
                            eventChannel.send(SpotifyPlaylistEvent.DownloadsResolved(items))
                        }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Throwable) {
                        reportException(error)
                        _uiState.update { it.copy(isResolvingDownloads = false) }
                        eventChannel.send(SpotifyPlaylistEvent.DownloadResolutionFailed)
                    }
                }
        }

        /**
         * [VoidTune Patch: save-as-local-playlist clone (issue #4)]
         * Resolves every track through the shared resolver (bounded
         * concurrency, same pattern as download resolution), then stores
         * the songs plus a new local playlist in one transaction. The
         * Spotify playlist itself is never modified — this is a copy
         * into the local library, not a sync. Unresolvable tracks are
         * skipped; if none resolve, nothing is written.
         */
        fun cloneToLocalPlaylist() {
            val state = _uiState.value
            val playlist = state.playlist ?: return
            if (state.tracks.isEmpty() || state.isCloning || cloneJob?.isActive == true) return
            val tracks = state.tracks

            cloneJob =
                viewModelScope.launch(Dispatchers.IO) {
                    _uiState.update { it.copy(isCloning = true) }
                    try {
                        val resolved = mutableListOf<MediaMetadata>()
                        tracks.chunked(CLONE_CONCURRENCY).forEach { chunk ->
                            val resolvedChunk =
                                coroutineScope {
                                    chunk
                                        .map { track ->
                                            async {
                                                SpotifyPlaybackResolver.resolveToMetadata(track)
                                            }
                                        }.awaitAll()
                                        .filterNotNull()
                                }
                            resolved += resolvedChunk
                        }

                        if (resolved.isEmpty()) {
                            _uiState.update { it.copy(isCloning = false) }
                            eventChannel.send(SpotifyPlaylistEvent.CloneFailed)
                            return@launch
                        }

                        val playlistId = PlaylistEntity.generatePlaylistId()
                        database.withTransaction {
                            insert(
                                PlaylistEntity(
                                    id = playlistId,
                                    name = playlist.name.takeIf(String::isNotBlank) ?: "Spotify playlist",
                                    bookmarkedAt = LocalDateTime.now(),
                                    isEditable = true,
                                    thumbnailUrl = SpotifyMapper.getPlaylistThumbnail(playlist),
                                ),
                            )
                            resolved.forEachIndexed { index, metadata ->
                                insert(metadata)
                                insert(
                                    PlaylistSongMap(
                                        playlistId = playlistId,
                                        songId = metadata.id,
                                        position = index,
                                    ),
                                )
                            }
                        }

                        _uiState.update { it.copy(isCloning = false) }
                        eventChannel.send(SpotifyPlaylistEvent.CloneFinished(resolved.size))
                    } catch (error: CancellationException) {
                        _uiState.update { it.copy(isCloning = false) }
                        throw error
                    } catch (error: Throwable) {
                        reportException(error)
                        _uiState.update { it.copy(isCloning = false) }
                        eventChannel.send(SpotifyPlaylistEvent.CloneFailed)
                    }
                }
        }

        private companion object {
            const val CLONE_CONCURRENCY = 4
        }
    }

sealed interface SpotifyPlaylistEvent {
    @Immutable
    data class DownloadsResolved(
        val items: ImmutableList<SpotifyDownloadItem>,
    ) : SpotifyPlaylistEvent

    data object DownloadResolutionFailed : SpotifyPlaylistEvent

    // [VoidTune Patch: local-clone outcome events (issue #4)]
    data class CloneFinished(
        val resolvedCount: Int,
    ) : SpotifyPlaylistEvent

    data object CloneFailed : SpotifyPlaylistEvent
}

@Immutable
data class SpotifyPlaylistUiState(
    val playlist: SpotifyPlaylist? = null,
    val tracks: List<SpotifyTrack> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val downloadItems: ImmutableList<SpotifyDownloadItem> = ImmutableList.of(),
    val isResolvingDownloads: Boolean = false,
    // [VoidTune Patch: local-clone progress flag (issue #4)]
    val isCloning: Boolean = false,
)
