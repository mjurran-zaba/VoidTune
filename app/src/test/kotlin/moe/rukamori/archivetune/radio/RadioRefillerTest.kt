/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.radio

import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import moe.rukamori.archivetune.models.MediaMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class RadioRefillerTest {
    private fun metadata(
        id: String,
        title: String = "Song $id",
        artistId: String = "artist-$id",
        artistName: String = "Artist $id",
        durationSec: Int = 200,
    ) = MediaMetadata(
        id = id,
        title = title,
        artists = listOf(MediaMetadata.Artist(id = artistId, name = artistName)),
        duration = durationSec,
    )

    private fun candidate(metadata: MediaMetadata) =
        RadioCandidate(metadata, "test", RadioReasonCode.RELATED_TO_PREVIOUS)

    private class FakeSource(
        @Volatile var handler: suspend (seed: RadioSeed, limit: Int) -> List<RadioCandidate>,
    ) : RadioCandidateSource {
        override val sourceId = "fake"
        val calls = AtomicInteger(0)
        val activeNow = AtomicInteger(0)
        val maxActive = AtomicInteger(0)

        override suspend fun fetch(
            seed: RadioSeed,
            limit: Int,
        ): RadioFetchResult {
            calls.incrementAndGet()
            val active = activeNow.incrementAndGet()
            maxActive.updateAndGet { max -> maxOf(max, active) }
            return try {
                val candidates = handler(seed, limit)
                RadioFetchResult(
                    candidates = candidates,
                    outcome = if (candidates.isEmpty()) RadioFetchOutcome.EMPTY else RadioFetchOutcome.SUCCESS,
                )
            } finally {
                activeNow.decrementAndGet()
            }
        }
    }

    private fun seed() = RadioSeed("seed-video", "spotify-seed", "Seed", listOf("Seeder"))

    // ---- pure filtering -------------------------------------------------

    @Test
    fun filterExcludesKnownAndRecentIds() {
        val candidates = listOf(candidate(metadata("a")), candidate(metadata("b")), candidate(metadata("c")))

        val kept =
            filterRadioCandidates(
                candidates = candidates,
                knownIds = setOf("b"),
                recentIds = setOf("c"),
                blockedArtistIds = emptySet(),
                maxPerArtist = 3,
                limit = 10,
            )

        assertEquals(listOf("a"), kept.map { it.metadata.id })
    }

    @Test
    fun filterExcludesBlockedArtists() {
        val candidates =
            listOf(
                candidate(metadata("a", artistId = "blocked", artistName = "Blocked")),
                candidate(metadata("b")),
            )

        val kept =
            filterRadioCandidates(
                candidates = candidates,
                knownIds = emptySet(),
                recentIds = emptySet(),
                blockedArtistIds = setOf("blocked"),
                maxPerArtist = 3,
                limit = 10,
            )

        assertEquals(listOf("b"), kept.map { it.metadata.id })
    }

    @Test
    fun filterTreatsSameTitleArtistWithinTwoSecondsAsDuplicate() {
        val candidates =
            listOf(
                candidate(metadata("a", title = "Blue Sky", artistName = "Band", durationSec = 200)),
                candidate(metadata("b", title = "Blue Sky!", artistName = "Band", durationSec = 202)),
                candidate(metadata("c", title = "Blue Sky", artistName = "Band", durationSec = 260)),
            )

        val kept =
            filterRadioCandidates(
                candidates = candidates,
                knownIds = emptySet(),
                recentIds = emptySet(),
                blockedArtistIds = emptySet(),
                maxPerArtist = 3,
                limit = 10,
            )

        // "b" is a near-duplicate of "a"; "c" is a longer alternate
        // recording and must be kept (issue #6 identity rule).
        assertEquals(listOf("a", "c"), kept.map { it.metadata.id })
    }

    @Test
    fun filterCapsCandidatesPerPrimaryArtist() {
        val candidates =
            (1..5).map { i ->
                candidate(metadata("v$i", title = "Track $i", artistId = "same", artistName = "Same", durationSec = 100 + i))
            }

        val kept =
            filterRadioCandidates(
                candidates = candidates,
                knownIds = emptySet(),
                recentIds = emptySet(),
                blockedArtistIds = emptySet(),
                maxPerArtist = 3,
                limit = 10,
            )

        assertEquals(3, kept.size)
    }

    @Test
    fun filterRespectsLimit() {
        val candidates = (1..10).map { candidate(metadata("v$it")) }

        val kept =
            filterRadioCandidates(
                candidates = candidates,
                knownIds = emptySet(),
                recentIds = emptySet(),
                blockedArtistIds = emptySet(),
                maxPerArtist = 10,
                limit = 4,
            )

        assertEquals(4, kept.size)
    }

    @Test
    fun shouldRefillAtOrBelowWatermarkOnly() {
        assertTrue(shouldRefill(remainingItems = 0, watermark = 5))
        assertTrue(shouldRefill(remainingItems = 5, watermark = 5))
        assertFalse(shouldRefill(remainingItems = 6, watermark = 5))
    }

    // ---- refiller behavior ----------------------------------------------

    @Test
    fun refillRecordsHistoryAndExcludesRepeats() =
        runBlocking {
            val source = FakeSource { _, _ -> listOf(candidate(metadata("a")), candidate(metadata("b"))) }
            val refiller = RadioRefiller(source)

            val first = refiller.refill(seed(), limit = 10, knownIds = emptySet())
            val second = refiller.refill(seed(), limit = 10, knownIds = emptySet())

            assertEquals(listOf("a", "b"), first.map { it.metadata.id })
            assertTrue(second.isEmpty())
        }

    @Test
    fun refillIsSingleFlightUnderConcurrency() =
        runBlocking {
            val source =
                FakeSource { _, _ ->
                    delay(60)
                    listOf(candidate(metadata("a")))
                }
            val refiller = RadioRefiller(source)

            val results: List<Deferred<List<RadioCandidate>>> =
                coroutineScope {
                    (1..5).map {
                        async { refiller.refill(seed(), limit = 10, knownIds = emptySet()) }
                    }
                }
            results.awaitAll()

            assertEquals(1, source.maxActive.get())
            assertEquals(5, source.calls.get())
        }

    @Test
    fun recentHistoryIsBoundedAndEvictsOldest() =
        runBlocking {
            val all = (0 until 210).map { candidate(metadata("v$it")) }
            val source = FakeSource { _, _ -> all }
            val refiller = RadioRefiller(source, maxPerArtist = 1000)

            val first = refiller.refill(seed(), limit = 210, knownIds = emptySet())
            assertEquals(210, first.size)

            // Only the newest MAX_HISTORY_SIZE ids remain excluded; the
            // evicted oldest 10 may be suggested again.
            val second = refiller.refill(seed(), limit = 210, knownIds = emptySet())
            assertEquals((0 until 10).map { "v$it" }, second.map { it.metadata.id })
        }
}
