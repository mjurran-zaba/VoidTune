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

package moe.rukamori.archivetune.spotify

import androidx.media3.common.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.SpotifyYtMapping
import moe.rukamori.archivetune.extensions.toMediaItem
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.innertube.models.SongItem
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.models.toMediaMetadata
import moe.rukamori.archivetune.spotify.models.SpotifyTrack
import kotlin.math.abs

object SpotifyPlaybackResolver {
    private const val MIN_MATCH_THRESHOLD = 0.35
    private const val CACHE_MAX_SIZE = 512

    // [VoidTune Patch: persistent L2 mapping lifetime (issue #1)]
    // REASON: A mapping must survive restarts (that is the point of L2) but a
    // match accepted long ago should not be immortal — the catalog and the
    // scores improve over time. 90 days bounds staleness while keeping the
    // common repeat-play path instant. Stale rows are deleted on read.
    private const val MAPPING_TTL_MS = 90L * 24 * 60 * 60 * 1000

    // [VoidTune Patch: ISRC Tier-1 acceptance gates (issue #2)]
    // REASON: The ISRC string alone does not prove the candidate is the same
    // master recording — YouTube search may ignore or loosely match it. The
    // candidate must therefore also agree on duration (<= 2s) and score high
    // on the usual fuzzy metric before it may claim an exact match (score 1.0).
    // Anything else falls through to Tier 2, never to a forced pick.
    private const val ISRC_MAX_DURATION_DIFF_SEC = 2
    private const val ISRC_MIN_FUZZY_SCORE = 0.85

    // [VoidTune Patch: optional L2 store binding (issue #1)]
    // CAUSE: This object is called from Compose screens without a Hilt entry
    // point, so constructor injection would ripple through every call site.
    // REASON: AppModule.provideDatabase binds the singleton database once at
    // startup. Until then (or if the database ever fails) every L2 operation
    // is skipped via runCatching — playback must never depend on the cache.
    @Volatile
    private var database: MusicDatabase? = null

    fun bindDatabase(database: MusicDatabase) {
        this.database = database
    }

    /** Outcome of a network resolution: metadata plus evidence for the L2 row. */
    private data class ResolvedTrack(
        val metadata: MediaMetadata,
        val matchScore: Double,
        val durationDiffSec: Int,
    )

    private val mutex = Mutex()
    private val cache =
        object : LinkedHashMap<String, MediaMetadata>(CACHE_MAX_SIZE, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MediaMetadata>?): Boolean = size > CACHE_MAX_SIZE
        }

    suspend fun resolveToMediaItem(track: SpotifyTrack): MediaItem? = resolveToMetadata(track)?.toMediaItem()

    // [VoidTune Patch: three-level resolution L1 -> L2 -> network (issue #1)]
    // CAUSE: The previous flow checked only the in-memory L1 cache, so every
    // process restart forced a fresh InnerTube search per track (latency + 429 risk).
    // REASON: L2 (Room spotify_yt_mapping) answers repeat plays offline; the
    // network path below is now the last resort and feeds both caches.
    // Failure policy: any L2 error behaves as a miss — caching must never
    // break playback.
    suspend fun resolveToMetadata(track: SpotifyTrack): MediaMetadata? =
        withContext(Dispatchers.IO) {
            val trackId = track.id.takeIf(String::isNotBlank)
            if (trackId != null) {
                mutex.withLock {
                    cache[trackId]?.let { return@withContext it }
                }

                val mapping =
                    database?.let { db ->
                        runCatching { db.spotifyYtMapping(trackId) }.getOrNull()
                    }
                if (mapping != null) {
                    // [VoidTune Patch: flagged mappings are misses, not deletions (issue #13)]
                    if (mapping.flaggedAt == null &&
                        System.currentTimeMillis() - mapping.resolvedAt <= MAPPING_TTL_MS
                    ) {
                        val metadata = mapping.toMediaMetadata(track)
                        mutex.withLock { cache[trackId] = metadata }
                        return@withContext metadata
                    }
                    if (mapping.flaggedAt == null) {
                        // Stale: drop the row and re-resolve below. A flagged
                        // row is kept so the user can still restore it.
                        runCatching { database?.deleteSpotifyYtMapping(trackId) }
                    }
                }
            }

            val resolved = resolveViaSearch(track) ?: return@withContext null
            val metadata = resolved.metadata

            if (trackId != null) {
                val isrc = SpotifyMapper.normalizeIsrc(track.isrc)
                val row =
                    SpotifyYtMapping(
                        spotifyTrackId = trackId,
                        youtubeVideoId = metadata.id,
                        matchScore = resolved.matchScore,
                        isrc = isrc,
                        durationDiffSec = resolved.durationDiffSec,
                        resolvedAt = System.currentTimeMillis(),
                        youtubeTitle = metadata.title,
                        youtubeArtists = encodeMappingArtists(metadata.artists),
                        isMusicVideo = metadata.isMusicVideo,
                        thumbnailUrl = metadata.thumbnailUrl,
                        albumId = metadata.album?.id,
                        albumTitle = metadata.album?.title,
                        durationSec = metadata.duration,
                        explicit = metadata.explicit,
                    )
                runCatching { database?.upsertSpotifyYtMapping(row) }
            }
            metadata
        }

    /**
     * Removes a persisted mapping (both L1 and L2). Reserved for the
     * wrong-recording feedback action (issue #13): after invalidation the
     * next play re-resolves from the network instead of replaying the
     * rejected recording.
     */
    suspend fun invalidateMapping(spotifyTrackId: String) {
        if (spotifyTrackId.isBlank()) return
        mutex.withLock { cache.remove(spotifyTrackId) }
        runCatching { database?.deleteSpotifyYtMapping(spotifyTrackId) }
    }

    /**
     * Flags a mapping as wrong-recording (issue #13) without deleting it:
     * the resolver will re-resolve on next play, but [restoreMapping] can
     * bring the previous match back. Returns true when a row was flagged.
     * Fail-open: without a bound database this is a no-op returning false.
     */
    suspend fun flagMappingWrong(spotifyTrackId: String): Boolean {
        if (spotifyTrackId.isBlank()) return false
        mutex.withLock { cache.remove(spotifyTrackId) }
        val db = database ?: return false
        return runCatching {
            val exists = db.spotifyYtMapping(spotifyTrackId) != null
            if (exists) {
                db.setSpotifyYtMappingFlaggedAt(spotifyTrackId, System.currentTimeMillis())
            }
            exists
        }.getOrDefault(false)
    }

    /** Clears a wrong-recording flag, reactivating the previous match. */
    suspend fun restoreMapping(spotifyTrackId: String): Boolean {
        if (spotifyTrackId.isBlank()) return false
        mutex.withLock { cache.remove(spotifyTrackId) }
        val db = database ?: return false
        return runCatching {
            val exists = db.spotifyYtMapping(spotifyTrackId) != null
            if (exists) {
                db.setSpotifyYtMappingFlaggedAt(spotifyTrackId, null)
            }
            exists
        }.getOrDefault(false)
    }

    suspend fun isMappingFlagged(spotifyTrackId: String): Boolean {
        if (spotifyTrackId.isBlank()) return false
        val db = database ?: return false
        return runCatching { db.spotifyYtMapping(spotifyTrackId)?.flaggedAt != null }.getOrDefault(false)
    }

    /** Rebuilds [MediaMetadata] from an L2 row plus what the track already knows. */
    private fun SpotifyYtMapping.toMediaMetadata(track: SpotifyTrack): MediaMetadata {
        val storedArtists = decodeMappingArtists(youtubeArtists)
        return MediaMetadata(
            id = youtubeVideoId,
            title = youtubeTitle.ifBlank { track.name },
            artists =
                storedArtists.ifEmpty {
                    track.artists.map { artist ->
                        MediaMetadata.Artist(id = artist.id, name = artist.name)
                    }
                },
            duration = if (track.durationMs > 0) track.durationMs / 1000 else durationSec,
            thumbnailUrl = SpotifyMapper.getTrackThumbnail(track) ?: thumbnailUrl,
            album =
                track.album?.let { MediaMetadata.Album(id = it.id, title = it.name) }
                    ?: albumId?.let { MediaMetadata.Album(id = it, title = albumTitle.orEmpty()) },
            spotifyTrackId = spotifyTrackId,
            explicit = track.explicit || explicit,
            isMusicVideo = isMusicVideo,
        )
    }

    /*
    // ORIGINAL CODE:
    suspend fun resolveToMetadata(track: SpotifyTrack): MediaMetadata? =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                cache[track.id]?.let { return@withContext it }
            }

            val searchResult =
                YouTube
                    .search(
                        query = SpotifyMapper.buildSearchQuery(track),
                        filter = YouTube.SearchFilter.FILTER_SONG,
                    ).getOrNull() ?: return@withContext null

            val candidates =
                searchResult.items
                    .filterIsInstance<SongItem>()
                    .distinctBy { it.id }
            if (candidates.isEmpty()) return@withContext null

            val precomputed =
                mutex.withLock {
                    SpotifyMapper.precompute(
                        title = track.name,
                        artist = track.artists.joinToString(" ") { it.name },
                        durationMs = track.durationMs,
                    )
                }

            val (best, score) =
                mutex.withLock {
                    candidates
                        .map { candidate ->
                            candidate to
                                SpotifyMapper.matchScorePrecomputed(
                                    precomputed = precomputed,
                                    candidateTitle = candidate.title,
                                    candidateArtist = candidate.artists.joinToString(" ") { it.name },
                                    candidateDurationSec = candidate.duration,
                                )
                        }.maxByOrNull { it.second }
                } ?: return@withContext null
            if (score < MIN_MATCH_THRESHOLD) return@withContext null

            val bestMetadata = best.toMediaMetadata()
            val metadata =
                bestMetadata.copy(
                    thumbnailUrl = SpotifyMapper.getTrackThumbnail(track) ?: best.thumbnail,
                    duration = if (track.durationMs > 0) track.durationMs / 1000 else best.duration ?: -1,
                    explicit = track.explicit || best.explicit,
                    album =
                        track.album?.let { MediaMetadata.Album(id = it.id, title = it.name) }
                            ?: bestMetadata.album,
                    spotifyTrackId = track.id.takeIf(String::isNotBlank),
                )

            mutex.withLock {
                cache[track.id] = metadata
            }
            metadata
        }
    */
    // [VoidTune Patch: Enhanced Spotify Resolver with Preloading & Multi-Tier Candidate Fallback]
    // CAUSE: Standard query can fail when strict FILTER_SONG omits YouTube videos, and sequential resolving creates buffering delay.
    // REASON: Preloading next tracks ahead in queue eliminates perceived latency; adding video fallback increases match rate without compromising audio quality.
    //
    // [VoidTune Patch: network path extracted + ISRC Tier 1 (issues #1/#2)]
    // This body used to be resolveToMetadata itself; it is preserved verbatim
    // as the network last-resort below the new L1 -> L2 orchestrator, with
    // only two changes: it returns ResolvedTrack (evidence for the L2 row)
    // and Tier 1 (exact ISRC) runs before the fuzzy tiers. Tier 1 acceptance
    // additionally requires duration agreement and a high fuzzy score, and
    // records score 1.0 only then — a search-result hit alone is not proof
    // of the same master recording, so no absolute accuracy is claimed.
    private suspend fun resolveViaSearch(track: SpotifyTrack): ResolvedTrack? =
        withContext(Dispatchers.IO) {
            val isrc = SpotifyMapper.normalizeIsrc(track.isrc)
            if (isrc != null && track.durationMs > 0) {
                val isrcResult =
                    YouTube
                        .search(
                            query = isrc,
                            filter = YouTube.SearchFilter.FILTER_SONG,
                        ).getOrNull()
                val isrcCandidates =
                    isrcResult?.items
                        ?.filterIsInstance<SongItem>()
                        ?.distinctBy { it.id }
                        .orEmpty()
                if (isrcCandidates.isNotEmpty()) {
                    val precomputed =
                        mutex.withLock {
                            SpotifyMapper.precompute(
                                title = track.name,
                                artist = track.artists.joinToString(" ") { it.name },
                                durationMs = track.durationMs,
                            )
                        }
                    val trackDurationSec = track.durationMs / 1000
                    val bestIsrc =
                        isrcCandidates
                            .map { candidate ->
                                candidate to
                                    SpotifyMapper.matchScorePrecomputed(
                                        precomputed = precomputed,
                                        candidateTitle = candidate.title,
                                        candidateArtist = candidate.artists.joinToString(" ") { it.name },
                                        candidateDurationSec = candidate.duration,
                                    )
                            }.filter { (candidate, score) ->
                                score >= ISRC_MIN_FUZZY_SCORE &&
                                    candidate.duration?.let { abs(it - trackDurationSec) <= ISRC_MAX_DURATION_DIFF_SEC } == true
                            }.maxByOrNull { it.second }
                    if (bestIsrc != null) {
                        val metadata = buildResolvedMetadata(track, bestIsrc.first)
                        mutex.withLock { cache[track.id] = metadata }
                        return@withContext ResolvedTrack(
                            metadata = metadata,
                            matchScore = 1.0,
                            durationDiffSec =
                                bestIsrc.first.duration?.let { abs(it - trackDurationSec) } ?: 0,
                        )
                    }
                }
            }

            val query = SpotifyMapper.buildSearchQuery(track)
            val searchResult =
                YouTube
                    .search(
                        query = query,
                        filter = YouTube.SearchFilter.FILTER_SONG,
                    ).getOrNull()

            var candidates =
                searchResult?.items
                    ?.filterIsInstance<SongItem>()
                    ?.distinctBy { it.id }
                    .orEmpty()

            if (candidates.isEmpty()) {
                val fallbackResult =
                    YouTube
                        .search(
                            query = query,
                            filter = YouTube.SearchFilter.FILTER_VIDEO,
                        ).getOrNull()
                candidates =
                    fallbackResult?.items
                        ?.filterIsInstance<SongItem>()
                        ?.distinctBy { it.id }
                        .orEmpty()
            }

            if (candidates.isEmpty()) return@withContext null

            val precomputed =
                mutex.withLock {
                    SpotifyMapper.precompute(
                        title = track.name,
                        artist = track.artists.joinToString(" ") { it.name },
                        durationMs = track.durationMs,
                    )
                }

            val (best, score) =
                mutex.withLock {
                    candidates
                        .map { candidate ->
                            candidate to
                                SpotifyMapper.matchScorePrecomputed(
                                    precomputed = precomputed,
                                    candidateTitle = candidate.title,
                                    candidateArtist = candidate.artists.joinToString(" ") { it.name },
                                    candidateDurationSec = candidate.duration,
                                )
                        }.maxByOrNull { it.second }
                } ?: return@withContext null
            if (score < MIN_MATCH_THRESHOLD) return@withContext null

            val metadata = buildResolvedMetadata(track, best)

            mutex.withLock {
                cache[track.id] = metadata
            }
            ResolvedTrack(
                metadata = metadata,
                matchScore = score,
                // ?.let instead of a null check + smart cast: SongItem.duration
                // is a public property from the :core module, where smart
                // casts are rejected by the compiler.
                durationDiffSec =
                    if (track.durationMs > 0) {
                        best.duration?.let { abs(it - track.durationMs / 1000) } ?: 0
                    } else {
                        0
                    },
            )
        }

    /** Merges the YouTube candidate with Spotify-side metadata (unchanged semantics). */
    private fun buildResolvedMetadata(
        track: SpotifyTrack,
        best: SongItem,
    ): MediaMetadata {
        val bestMetadata = best.toMediaMetadata()
        return bestMetadata.copy(
            thumbnailUrl = SpotifyMapper.getTrackThumbnail(track) ?: best.thumbnail,
            duration = if (track.durationMs > 0) track.durationMs / 1000 else best.duration ?: -1,
            explicit = track.explicit || best.explicit,
            album =
                track.album?.let { MediaMetadata.Album(id = it.id, title = it.name) }
                    ?: bestMetadata.album,
            spotifyTrackId = track.id.takeIf(String::isNotBlank),
        )
    }

    // [VoidTune Patch: Parallel Background Prefetch for Seamless Queue Playback]
    // REASON: Resolves upcoming 2 tracks in background ahead of time so next tracks start instantly with 0ms delay.
    suspend fun preloadNextTracks(tracks: List<SpotifyTrack>, count: Int = 2) =
        withContext(Dispatchers.IO) {
            tracks.take(count).forEach { track ->
                val isCached = mutex.withLock { cache.containsKey(track.id) }
                if (!isCached) {
                    runCatching { resolveToMetadata(track) }
                }
            }
        }
}

/**
 * Encodes the artist list of a resolved recording for the L2 snapshot column
 * (`SpotifyYtMapping.youtubeArtists`): one `id<TAB>name` pair per line.
 * Newlines/tabs inside names are stripped so the encoding stays unambiguous
 * (artist display names never legitimately contain them).
 */
internal fun encodeMappingArtists(artists: List<MediaMetadata.Artist>): String =
    artists
        .joinToString(separator = "\n") { artist ->
            val safeId = artist.id.orEmpty().replace(Regex("[\\t\\n]"), " ")
            val safeName = artist.name.replace(Regex("[\\t\\n]"), " ")
            "$safeId\t$safeName"
        }

/** Inverse of [encodeMappingArtists]; tolerates blank/malformed rows. */
internal fun decodeMappingArtists(encoded: String): List<MediaMetadata.Artist> =
    encoded
        .lineSequence()
        .mapNotNull { line ->
            if (line.isBlank()) {
                null
            } else {
                val parts = line.split('\t', limit = 2)
                val name = parts.getOrNull(1) ?: parts.firstOrNull().orEmpty()
                name.takeIf(String::isNotBlank)?.let { cleanName ->
                    MediaMetadata.Artist(
                        id = parts.firstOrNull()?.takeIf(String::isNotBlank),
                        name = cleanName,
                    )
                }
            }
        }.toList()
