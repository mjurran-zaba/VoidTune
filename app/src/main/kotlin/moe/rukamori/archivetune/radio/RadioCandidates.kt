/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.radio

import moe.rukamori.archivetune.models.MediaMetadata

/**
 * Seed for a bounded radio session (issues #5/#6).
 *
 * [spotifyTrackId] is what makes the Spotify candidate source usable at all:
 * without it that source reports [RadioFetchOutcome.NO_SEED] and the
 * composite falls back to YouTube related tracks. IDs are never logged.
 */
data class RadioSeed(
    val youtubeVideoId: String,
    val spotifyTrackId: String?,
    val title: String,
    val artistNames: List<String>,
) {
    companion object {
        fun from(metadata: MediaMetadata) =
            RadioSeed(
                youtubeVideoId = metadata.id,
                spotifyTrackId = metadata.spotifyTrackId?.takeIf(String::isNotBlank),
                title = metadata.title,
                artistNames = metadata.artists.map { it.name },
            )
    }
}

/**
 * Why a candidate was suggested. Only evidence-backed reasons exist here:
 * a UI explanation must never be fabricated (see issue #8 addendum on
 * explainable discovery), so there is deliberately no generic reason.
 */
enum class RadioReasonCode {
    /** From the YouTube related page of the seed/last track. */
    RELATED_TO_PREVIOUS,

    /** From Spotify recommendations seeded by the Spotify track id. */
    SPOTIFY_RECOMMENDATION,
}

/** One playable candidate plus its provenance. */
data class RadioCandidate(
    val metadata: MediaMetadata,
    val sourceId: String,
    val reasonCode: RadioReasonCode,
)

/**
 * Verification outcome of one candidate fetch (issue #6 gate). These are
 * the classes a source must be able to report without leaking credentials
 * or listening history: counts and latencies only, never seed ids.
 */
enum class RadioFetchOutcome {
    SUCCESS,
    EMPTY,
    NO_SEED,

    /** HTTP 401 — no/expired authorized session. */
    UNAUTHENTICATED,

    /** HTTP 429 — rate limited; caller must back off, not retry blindly. */
    RATE_LIMITED,
    UNAVAILABLE,
    SKIPPED_RECENT_FAILURE,
}

data class RadioFetchResult(
    val candidates: List<RadioCandidate> = emptyList(),
    val outcome: RadioFetchOutcome,
    val latencyMs: Long = 0L,
)

/**
 * A provider-independent source of radio candidates. Implementations must
 * be bounded (honor [limit]), cancellable, and fail soft: every provider
 * failure is reported as an outcome, never thrown past the composite.
 */
interface RadioCandidateSource {
    val sourceId: String

    suspend fun fetch(
        seed: RadioSeed,
        limit: Int,
    ): RadioFetchResult
}
