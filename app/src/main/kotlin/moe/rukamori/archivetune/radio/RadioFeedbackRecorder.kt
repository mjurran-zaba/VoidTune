/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.radio

import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.RadioFeedbackEntity

/**
 * Explicit feedback signals (issue #8). Stored verbatim as strings in the
 * `radio_feedback` table so new kinds never require a schema migration.
 *
 * Semantics are deliberately narrow:
 * - [WRONG_VERSION] the recording itself is wrong (identity failure, not
 *   taste) — recorded separately from recommendation dissatisfaction;
 * - [DISLIKE] / [BLOCK_TRACK] the user does not want this track suggested;
 * - [BLOCK_ARTIST] the user does not want this artist suggested.
 * A skip is NOT a signal here: skipping alone never becomes permanent
 * feedback, and unplayed recommendations are never recorded as rejected.
 */
enum class RadioFeedbackSignal {
    WRONG_VERSION,
    DISLIKE,
    BLOCK_TRACK,
    BLOCK_ARTIST,
}

/**
 * Binds feedback recording to the local database, mirroring
 * `SpotifyPlaybackResolver.bindDatabase` for the same reason: callers in
 * Compose menus have no Hilt entry point. Bound once from
 * `AppModule.provideDatabase`; every operation is fail-open (recording
 * feedback must never break playback), and rows stay on-device — the
 * existing privacy reset clears them via `clearRadioFeedback`.
 */
object RadioFeedbackRecorder {
    @Volatile
    private var database: MusicDatabase? = null

    fun bindDatabase(database: MusicDatabase) {
        this.database = database
    }

    suspend fun record(
        signal: RadioFeedbackSignal,
        songId: String,
        artistId: String? = null,
    ) {
        if (songId.isBlank()) return
        val db = database ?: return
        runCatching {
            db.insertRadioFeedback(
                RadioFeedbackEntity(
                    songId = songId,
                    artistId = artistId?.takeIf(String::isNotBlank),
                    signal = signal.name,
                    createdAt = System.currentTimeMillis(),
                ),
            )
        }
    }

    /** Song ids the radio must never suggest again (track-level signals). */
    suspend fun excludedSongIds(): Set<String> {
        val db = database ?: return emptySet()
        return runCatching {
            db.radioFeedbackSongIds(EXCLUDING_SIGNALS).toSet()
        }.getOrDefault(emptySet())
    }

    /** Artist ids the radio must never suggest again (artist-level signals). */
    suspend fun excludedArtistIds(): Set<String> {
        val db = database ?: return emptySet()
        return runCatching {
            db.radioFeedbackArtistIds(listOf(RadioFeedbackSignal.BLOCK_ARTIST.name)).toSet()
        }.getOrDefault(emptySet())
    }

    private val EXCLUDING_SIGNALS =
        listOf(
            RadioFeedbackSignal.DISLIKE.name,
            RadioFeedbackSignal.BLOCK_TRACK.name,
            RadioFeedbackSignal.WRONG_VERSION.name,
        )
}
