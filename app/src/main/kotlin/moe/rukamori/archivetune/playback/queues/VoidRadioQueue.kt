/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback.queues

import androidx.media3.common.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.extensions.toMediaItem
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.playback.withQueueEntry
import moe.rukamori.archivetune.radio.CompositeRadioCandidateSource
import moe.rukamori.archivetune.radio.RadioCandidate
import moe.rukamori.archivetune.radio.RadioCandidateSource
import moe.rukamori.archivetune.radio.RadioFeedbackRecorder
import moe.rukamori.archivetune.radio.RadioRefiller
import moe.rukamori.archivetune.radio.RadioSeed
import moe.rukamori.archivetune.radio.SpotifyRecommendationsCandidateSource
import moe.rukamori.archivetune.radio.YouTubeRelatedCandidateSource

/**
 * Bounded Spotify-seeded radio queue (issues #5/#6).
 *
 * Lifecycle is intentionally the ordinary [Queue] lifecycle: starting the
 * radio is `playQueue(VoidRadioQueue.create(seed))`, stopping is playing
 * anything else or letting the queue exhaust — there is no background
 * job to leak and no state outside this object besides the candidate
 * sources. Refills happen only when the player asks for the next page
 * (MusicService's near-end trigger), one bounded batch at a time through
 * [RadioRefiller]'s single-flight refill.
 *
 * Deliberately NOT a replacement for the existing YouTube automix radio:
 * the seamless "Start radio" path in MusicService is untouched. This
 * queue is the candidate-verified path where Spotify recommendations are
 * tried first (when the seed carries a Spotify id) with YouTube related
 * as the established fallback, deduped and history-bounded by the
 * refiller. Blocked-artist/explicit/video filtering is applied downstream
 * by MusicService's existing `filterPlaybackContent`, as for every queue.
 */
class VoidRadioQueue(
    private val seedMetadata: MediaMetadata,
    private val refiller: RadioRefiller,
    private val batchSize: Int = DEFAULT_BATCH_SIZE,
    // [VoidTune Patch: feedback exclusions (issue #8)]
    // Providers are re-read per refill so newly recorded signals apply
    // to the next batch without recreating the queue. Defaults keep the
    // queue usable in tests/previews with no database bound.
    private val excludedSongIdsProvider: suspend () -> Set<String> = { emptySet() },
    private val blockedArtistIdsProvider: suspend () -> Set<String> = { emptySet() },
) : Queue {
    override val preloadItem: MediaMetadata = seedMetadata

    override val isRadio: Boolean = true

    private var currentSeed: RadioSeed = RadioSeed.from(seedMetadata)
    private val knownIds = mutableSetOf(seedMetadata.id)
    private var exhausted = false
    private var emptyFetches = 0

    override suspend fun getInitialStatus(): Queue.Status {
        val batch = refillNextBatch()
        val items =
            buildList {
                add(seedMetadata.toMediaItem())
                batch.forEach { candidate ->
                    add(candidate.metadata.toMediaItem().withQueueEntry(recommended = true))
                }
            }
        return Queue.Status(
            title = null,
            items = items,
            mediaItemIndex = 0,
        )
    }

    override fun hasNextPage(): Boolean = !exhausted

    override suspend fun nextPage(): List<MediaItem> =
        refillNextBatch().map { candidate ->
            candidate.metadata.toMediaItem().withQueueEntry(recommended = true)
        }

    private suspend fun refillNextBatch(): List<RadioCandidate> =
        withContext(Dispatchers.IO) {
            if (exhausted) return@withContext emptyList()

            val batch =
                refiller.refill(
                    seed = currentSeed,
                    limit = batchSize,
                    knownIds = knownIds,
                    blockedArtistIds = blockedArtistIdsProvider(),
                    excludedIds = excludedSongIdsProvider(),
                )
            if (batch.isEmpty()) {
                // Bounded retries only: a transient failure may recover on
                // the next page request, but an exhausted/failed source
                // must terminate instead of looping forever (issue #6).
                emptyFetches++
                if (emptyFetches >= MAX_EMPTY_FETCHES) {
                    exhausted = true
                }
                return@withContext emptyList()
            }

            emptyFetches = 0
            batch.forEach { candidate ->
                knownIds += candidate.metadata.id
                currentSeed = RadioSeed.from(candidate.metadata)
            }
            batch
        }

    companion object {
        const val DEFAULT_BATCH_SIZE = 20
        const val MAX_EMPTY_FETCHES = 2

        fun create(seed: MediaMetadata): VoidRadioQueue =
            VoidRadioQueue(
                seedMetadata = seed,
                refiller =
                    RadioRefiller(
                        source =
                            CompositeRadioCandidateSource(
                                sources = defaultSources(),
                            ),
                    ),
                excludedSongIdsProvider = { RadioFeedbackRecorder.excludedSongIds() },
                blockedArtistIdsProvider = { RadioFeedbackRecorder.excludedArtistIds() },
            )

        /** Spotify first (verified/fallback-safe), then proven YouTube related. */
        fun defaultSources(): List<RadioCandidateSource> =
            listOf(
                SpotifyRecommendationsCandidateSource(),
                YouTubeRelatedCandidateSource(),
            )
    }
}
