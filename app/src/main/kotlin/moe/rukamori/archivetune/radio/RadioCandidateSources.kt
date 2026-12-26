/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.radio

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.innertube.models.WatchEndpoint
import moe.rukamori.archivetune.models.toMediaMetadata
import moe.rukamori.archivetune.spotify.Spotify
import moe.rukamori.archivetune.spotify.SpotifyPlaybackResolver
import timber.log.Timber
import kotlin.system.measureTimeMillis

/**
 * YouTube-related candidates — the exact pattern already proven in
 * production by MusicService's related-song cache and Home's similar
 * recommendations, formalized here as a bounded [RadioCandidateSource].
 */
class YouTubeRelatedCandidateSource : RadioCandidateSource {
    override val sourceId = "youtube-related"

    override suspend fun fetch(
        seed: RadioSeed,
        limit: Int,
    ): RadioFetchResult =
        withContext(Dispatchers.IO) {
            var outcome = RadioFetchOutcome.UNAVAILABLE
            var candidates = emptyList<RadioCandidate>()
            val latencyMs =
                measureTimeMillis {
                    val relatedEndpoint =
                        YouTube
                            .next(WatchEndpoint(videoId = seed.youtubeVideoId))
                            .getOrNull()
                            ?.relatedEndpoint
                    if (relatedEndpoint == null) {
                        outcome = RadioFetchOutcome.EMPTY
                    } else {
                        val page = YouTube.related(relatedEndpoint).getOrNull()
                        if (page == null) {
                            outcome = RadioFetchOutcome.UNAVAILABLE
                        } else {
                            candidates =
                                page.songs
                                    .take(limit)
                                    .map { song ->
                                        RadioCandidate(
                                            metadata = song.toMediaMetadata(),
                                            sourceId = sourceId,
                                            reasonCode = RadioReasonCode.RELATED_TO_PREVIOUS,
                                        )
                                    }
                            outcome =
                                if (candidates.isEmpty()) {
                                    RadioFetchOutcome.EMPTY
                                } else {
                                    RadioFetchOutcome.SUCCESS
                                }
                        }
                    }
                }
            logOutcome(outcome, latencyMs, candidates.size)
            RadioFetchResult(candidates, outcome, latencyMs)
        }
}

/**
 * Spotify-recommendations candidates (issue #6 verification target).
 *
 * `Spotify.recommendations()` existed with no caller; this is its first.
 * Verification is built in: every attempt is classified (success, empty,
 * 401, 429, other) with latency and logged as counts only — no track ids,
 * no tokens. A classified auth/rate failure suppresses further Spotify
 * attempts for [FAILURE_COOLDOWN_MS] so a dead or throttled endpoint
 * cannot hammer the network; the composite's YouTube source takes over.
 * Returned Spotify tracks are resolved lazily through
 * [SpotifyPlaybackResolver] (issues #1/#2 caches), never the whole catalog.
 */
class SpotifyRecommendationsCandidateSource : RadioCandidateSource {
    override val sourceId = "spotify-recommendations"

    private val mutex = Mutex()

    @Volatile
    private var lastFailureAtMs = 0L

    @Volatile
    private var lastFailureOutcome = RadioFetchOutcome.UNAVAILABLE

    override suspend fun fetch(
        seed: RadioSeed,
        limit: Int,
    ): RadioFetchResult {
        val spotifyTrackId = seed.spotifyTrackId
        if (spotifyTrackId.isNullOrBlank()) {
            return RadioFetchResult(outcome = RadioFetchOutcome.NO_SEED)
        }
        if (!Spotify.isAuthenticated()) {
            logOutcome(RadioFetchOutcome.UNAUTHENTICATED, 0L, 0)
            return RadioFetchResult(outcome = RadioFetchOutcome.UNAUTHENTICATED)
        }
        val cooledDown =
            mutex.withLock {
                lastFailureAtMs > 0 &&
                    System.currentTimeMillis() - lastFailureAtMs < FAILURE_COOLDOWN_MS &&
                    lastFailureOutcome in
                    setOf(
                        RadioFetchOutcome.UNAUTHENTICATED,
                        RadioFetchOutcome.RATE_LIMITED,
                        RadioFetchOutcome.UNAVAILABLE,
                    )
            }
        if (cooledDown) {
            logOutcome(RadioFetchOutcome.SKIPPED_RECENT_FAILURE, 0L, 0)
            return RadioFetchResult(outcome = RadioFetchOutcome.SKIPPED_RECENT_FAILURE)
        }

        var outcome = RadioFetchOutcome.UNAVAILABLE
        var candidates = emptyList<RadioCandidate>()
        val latencyMs =
            measureTimeMillis {
                val result =
                    Spotify.recommendations(
                        seedTrackIds = listOf(spotifyTrackId),
                        limit = (limit * OVERFETCH_FACTOR).coerceAtMost(MAX_RECOMMENDATION_LIMIT),
                    )
                val tracks = result.getOrNull()?.tracks
                if (tracks == null) {
                    outcome = classify(result.exceptionOrNull())
                } else if (tracks.isEmpty()) {
                    outcome = RadioFetchOutcome.EMPTY
                } else {
                    val resolved =
                        withContext(Dispatchers.IO) {
                            tracks.chunked(MAX_CONCURRENT_RESOLUTIONS).flatMap { chunk ->
                                coroutineScope {
                                    chunk
                                        .map { track -> async { SpotifyPlaybackResolver.resolveToMetadata(track) } }
                                        .awaitAll()
                                }
                            }
                        }.filterNotNull()
                    candidates =
                        resolved.take(limit).map { metadata ->
                            RadioCandidate(
                                metadata = metadata,
                                sourceId = sourceId,
                                reasonCode = RadioReasonCode.SPOTIFY_RECOMMENDATION,
                            )
                        }
                    outcome =
                        if (candidates.isEmpty()) RadioFetchOutcome.EMPTY else RadioFetchOutcome.SUCCESS
                }
            }

        mutex.withLock {
            if (outcome == RadioFetchOutcome.SUCCESS || outcome == RadioFetchOutcome.EMPTY) {
                lastFailureAtMs = 0L
            } else {
                lastFailureAtMs = System.currentTimeMillis()
                lastFailureOutcome = outcome
            }
        }
        logOutcome(outcome, latencyMs, candidates.size)
        return RadioFetchResult(candidates, outcome, latencyMs)
    }

    private fun classify(error: Throwable?): RadioFetchOutcome {
        if (error is CancellationException) throw error
        val code = (error as? Spotify.SpotifyException)?.statusCode
        return when (code) {
            401 -> RadioFetchOutcome.UNAUTHENTICATED
            429 -> RadioFetchOutcome.RATE_LIMITED
            else -> RadioFetchOutcome.UNAVAILABLE
        }
    }

    private companion object {
        const val FAILURE_COOLDOWN_MS = 5 * 60 * 1000L
        const val OVERFETCH_FACTOR = 2
        const val MAX_RECOMMENDATION_LIMIT = 100
        const val MAX_CONCURRENT_RESOLUTIONS = 4
    }
}

/**
 * Ordered composite: sources are tried in order until [limit] unique
 * candidates are collected. A failing or empty source never fails the
 * fetch — the next source is the fallback (issue #6: "establish an
 * available fallback before enabling the feature").
 */
class CompositeRadioCandidateSource(
    private val sources: List<RadioCandidateSource>,
) : RadioCandidateSource {
    override val sourceId = "composite"

    override suspend fun fetch(
        seed: RadioSeed,
        limit: Int,
    ): RadioFetchResult {
        val startedAt = System.nanoTime()
        val merged = LinkedHashMap<String, RadioCandidate>()
        var firstFailure: RadioFetchOutcome? = null
        for (source in sources) {
            if (merged.size >= limit) break
            val result =
                runCatching { source.fetch(seed, limit - merged.size) }
                    .getOrElse { error ->
                        if (error is CancellationException) throw error
                        RadioFetchResult(outcome = RadioFetchOutcome.UNAVAILABLE)
                    }
            if (result.outcome != RadioFetchOutcome.SUCCESS && firstFailure == null) {
                firstFailure = result.outcome
            }
            result.candidates.forEach { candidate ->
                merged.putIfAbsent(candidate.metadata.id, candidate)
            }
        }
        val latencyMs = (System.nanoTime() - startedAt) / 1_000_000
        val outcome =
            when {
                merged.isNotEmpty() -> RadioFetchOutcome.SUCCESS
                firstFailure != null -> firstFailure
                else -> RadioFetchOutcome.EMPTY
            }
        return RadioFetchResult(merged.values.toList(), outcome, latencyMs)
    }
}

private fun logOutcome(
    outcome: RadioFetchOutcome,
    latencyMs: Long,
    candidateCount: Int,
) {
    // Verification record for issue #6: classification + latency + counts
    // only. Never log seed/track ids, titles, or anything credential-like.
    if (outcome == RadioFetchOutcome.SUCCESS) {
        Timber.i("VoidRadio candidate fetch outcome=%s latencyMs=%d candidates=%d", outcome, latencyMs, candidateCount)
    } else {
        Timber.w("VoidRadio candidate fetch outcome=%s latencyMs=%d candidates=%d", outcome, latencyMs, candidateCount)
    }
}
