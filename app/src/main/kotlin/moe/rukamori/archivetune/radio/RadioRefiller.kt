/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.radio

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.utils.FuzzyMatcher

/**
 * Bounded, single-flight candidate refills (issue #6).
 *
 * Bounds enforced here:
 * - one fetch at a time (mutex-serialized — overlapping refills cannot race);
 * - the source is asked for at most `limit * OVERFETCH_FACTOR` raw
 *   candidates, so filtering surplus is capped too;
 * - recent-history exclusions are capped at [MAX_HISTORY_SIZE] ids (oldest
 *   evicted first), so memory stays bounded for long sessions;
 * - at most [maxPerArtist] candidates sharing a primary artist per batch.
 *
 * Identity rules: exact recording ids always dedupe. Normalized
 * title+artist only dedupes when durations also agree within
 * [NEAR_DUPLICATE_DURATION_TOLERANCE_SEC] — a longer live cut sharing a
 * title is a different recording and is kept (issue #6).
 */
class RadioRefiller(
    private val source: RadioCandidateSource,
    private val maxPerArtist: Int = DEFAULT_MAX_PER_ARTIST,
) {
    private val mutex = Mutex()

    // Bounded LRU of recently handed-out recording ids, eldest first.
    private val recentIds = LinkedHashSet<String>()

    suspend fun recordPlayed(ids: Collection<String>) =
        mutex.withLock {
            ids.forEach { recordLocked(it) }
        }

    /**
     * Fetches one batch, filters it, records the survivors as recent, and
     * returns at most [limit] candidates. Returns empty when the source is
     * exhausted/failed/filtered out — callers must treat empty as "stop",
     * never as "retry immediately" (bounded retries live in the queue).
     */
    suspend fun refill(
        seed: RadioSeed,
        limit: Int,
        knownIds: Set<String>,
        blockedArtistIds: Set<String> = emptySet(),
        excludedIds: Set<String> = emptySet(),
    ): List<RadioCandidate> =
        mutex.withLock {
            if (limit <= 0) return@withLock emptyList()
            val requestLimit = (limit * OVERFETCH_FACTOR).coerceAtMost(MAX_RAW_CANDIDATES)
            val result = runCatchingSource(seed, requestLimit)
            val filtered =
                filterRadioCandidates(
                    candidates = result.candidates,
                    // [VoidTune Patch: feedback exclusions (issue #8)]
                    // Explicit user signals (dislike/block/wrong-version)
                    // exclude exactly like already-queued ids. A mere skip
                    // is never recorded, so skips cannot exclude.
                    knownIds = knownIds + excludedIds,
                    recentIds = recentIds,
                    blockedArtistIds = blockedArtistIds,
                    maxPerArtist = maxPerArtist,
                    limit = limit,
                )
            filtered.forEach { recordLocked(it.metadata.id) }
            filtered
        }

    private suspend fun runCatchingSource(
        seed: RadioSeed,
        limit: Int,
    ): RadioFetchResult =
        try {
            source.fetch(seed, limit)
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (error: Exception) {
            RadioFetchResult(outcome = RadioFetchOutcome.UNAVAILABLE)
        }

    private fun recordLocked(id: String) {
        if (id.isBlank()) return
        recentIds += id
        while (recentIds.size > MAX_HISTORY_SIZE) {
            val eldest = recentIds.iterator().next()
            recentIds.remove(eldest)
        }
    }

    companion object {
        const val DEFAULT_MAX_PER_ARTIST = 3
        const val MAX_HISTORY_SIZE = 200
        const val MAX_RAW_CANDIDATES = 50
        const val OVERFETCH_FACTOR = 2
        const val NEAR_DUPLICATE_DURATION_TOLERANCE_SEC = 2
    }
}

/**
 * Refill watermark: a queue should only fetch more once the number of
 * upcoming items drops to [watermark]. Pure so both the queue and tests
 * share one definition; MusicService's existing near-end trigger is the
 * current caller-side enforcement for player queues.
 */
internal fun shouldRefill(
    remainingItems: Int,
    watermark: Int,
): Boolean = remainingItems <= watermark

/**
 * Pure candidate filtering (unit-tested independently of any source):
 * known/recent ids, blocked artists, near-duplicates, per-artist cap.
 */
internal fun filterRadioCandidates(
    candidates: List<RadioCandidate>,
    knownIds: Set<String>,
    recentIds: Set<String>,
    blockedArtistIds: Set<String>,
    maxPerArtist: Int,
    limit: Int,
): List<RadioCandidate> {
    if (limit <= 0) return emptyList()

    val kept = mutableListOf<RadioCandidate>()
    val keptIds = HashSet<String>()
    val keptDurationsByKey = HashMap<String, Int>()
    val perArtistCount = HashMap<String, Int>()

    for (candidate in candidates) {
        if (kept.size >= limit) break
        val metadata = candidate.metadata
        if (metadata.id.isBlank() || metadata.id in knownIds || metadata.id in recentIds || metadata.id in keptIds) {
            continue
        }
        if (blockedArtistIds.isNotEmpty() &&
            metadata.artists.any { artist -> artist.id != null && artist.id in blockedArtistIds }
        ) {
            continue
        }

        val artistKey = primaryArtistKey(metadata)
        if ((perArtistCount[artistKey] ?: 0) >= maxPerArtist) continue

        val duplicateKey = duplicateKey(metadata)
        val keptDuration = keptDurationsByKey[duplicateKey]
        if (keptDuration != null && isNearDuplicateDuration(keptDuration, metadata.duration)) {
            continue
        }

        kept += candidate
        keptIds += metadata.id
        keptDurationsByKey[duplicateKey] = metadata.duration
        perArtistCount[artistKey] = (perArtistCount[artistKey] ?: 0) + 1
    }
    return kept
}

private fun primaryArtistKey(metadata: MediaMetadata): String {
    val primary = metadata.artists.firstOrNull()
    return primary?.id?.takeIf(String::isNotBlank) ?: FuzzyMatcher.normalize(primary?.name.orEmpty())
}

private fun duplicateKey(metadata: MediaMetadata): String {
    val title = FuzzyMatcher.normalize(metadata.title)
    val artist = FuzzyMatcher.normalize(metadata.artists.firstOrNull()?.name.orEmpty())
    return "$title|$artist"
}

private fun isNearDuplicateDuration(
    keptDurationSec: Int,
    candidateDurationSec: Int,
): Boolean {
    // Unknown duration on either side: same normalized title+artist is
    // treated as the same recording (repeat suppression wins over the
    // small chance a distinct version shares title/artist with no timing).
    if (keptDurationSec <= 0 || candidateDurationSec <= 0) return true
    return kotlin.math.abs(keptDurationSec - candidateDurationSec) <=
        RadioRefiller.NEAR_DUPLICATE_DURATION_TOLERANCE_SEC
}
