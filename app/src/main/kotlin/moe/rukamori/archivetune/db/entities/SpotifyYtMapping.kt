/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.db.entities

import androidx.compose.runtime.Immutable
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Persistent Spotify-track → YouTube-recording mapping (issue #1, L2 cache).
 *
 * The six identity fields from the issue (`spotifyTrackId`, `youtubeVideoId`,
 * `matchScore`, `isrc`, `durationDiffSec`, `resolvedAt`) are kept verbatim.
 * The remaining snapshot fields exist because those six alone cannot
 * reconstruct a `MediaMetadata` offline: title, artists and audio flags of
 * the YouTube recording are only known at resolve time. Everything derivable
 * from the incoming Spotify track (Spotify album, Spotify thumbnail,
 * explicit flag, duration) is intentionally NOT duplicated here — the
 * resolver re-derives it from the track it already has in hand.
 *
 * @param youtubeArtists encoded artist list, one `id<TAB>name` pair per line
 *   (see `encodeMappingArtists` in SpotifyPlaybackResolver).
 */
@Immutable
@Entity(
    tableName = "spotify_yt_mapping",
    indices = [Index(value = ["youtubeVideoId"])],
)
data class SpotifyYtMapping(
    @PrimaryKey val spotifyTrackId: String,
    val youtubeVideoId: String,
    val matchScore: Double,
    val isrc: String?,
    val durationDiffSec: Int,
    val resolvedAt: Long,
    val youtubeTitle: String,
    val youtubeArtists: String,
    val isMusicVideo: Boolean,
    val thumbnailUrl: String?,
    val albumId: String?,
    val albumTitle: String?,
    val durationSec: Int,
    val explicit: Boolean,
    // [VoidTune Patch: wrong-recording flag (issue #13)]
    // REASON: "Wrong version" feedback must be reversible. Flagging keeps
    // the row (so it can be restored) while the resolver treats the
    // mapping as a miss and re-resolves on next play; restoring just
    // clears the flag. Null = active mapping.
    val flaggedAt: Long? = null,
)
