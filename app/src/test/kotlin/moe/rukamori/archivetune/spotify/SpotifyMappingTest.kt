/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.spotify

import moe.rukamori.archivetune.models.MediaMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpotifyMappingTest {
    // ISRC normalization (issue #2, Tier 1 gate in SpotifyMapper.normalizeIsrc)

    @Test
    fun normalizeIsrcAcceptsDashedLowercaseCode() {
        assertEquals("USRC12300001", SpotifyMapper.normalizeIsrc("us-rc1-23-00001"))
    }

    @Test
    fun normalizeIsrcStripsWhitespaceAndSeparators() {
        assertEquals("USRC12300001", SpotifyMapper.normalizeIsrc("  US RC1 23 00001 "))
    }

    @Test
    fun normalizeIsrcAcceptsCanonicalTwelveCharacters() {
        assertEquals("USRC12300001", SpotifyMapper.normalizeIsrc("USRC12300001"))
    }

    @Test
    fun normalizeIsrcRejectsNullBlankAndShortValues() {
        assertNull(SpotifyMapper.normalizeIsrc(null))
        assertNull(SpotifyMapper.normalizeIsrc(""))
        assertNull(SpotifyMapper.normalizeIsrc("USRC123"))
    }

    @Test
    fun normalizeIsrcRejectsNonCodeText() {
        assertNull(SpotifyMapper.normalizeIsrc("not an isrc!!!"))
        assertNull(SpotifyMapper.normalizeIsrc("USRC1230000!")) // 11 clean chars
        assertNull(SpotifyMapper.normalizeIsrc("USRC123000011")) // 13 clean chars
    }

    // L2 artist snapshot encoding (issue #1)

    @Test
    fun artistEncodingRoundTripsIdsAndNames() {
        val artists =
            listOf(
                MediaMetadata.Artist(id = "UC123", name = "The Example Band"),
                MediaMetadata.Artist(id = null, name = "Guest Singer"),
            )

        assertEquals(artists, decodeMappingArtists(encodeMappingArtists(artists)))
    }

    @Test
    fun artistEncodingStripsTabsAndNewlinesFromNames() {
        val artists = listOf(MediaMetadata.Artist(id = "UC1", name = "A\tB\nC"))

        val decoded = decodeMappingArtists(encodeMappingArtists(artists))

        assertEquals(1, decoded.size)
        assertEquals("A B C", decoded.single().name)
    }

    @Test
    fun artistDecodingToleratesBlankAndMalformedRows() {
        assertTrue(decodeMappingArtists("").isEmpty())
        assertTrue(decodeMappingArtists("\n\n").isEmpty())
        assertEquals(
            listOf(MediaMetadata.Artist(id = "UC9", name = "Solo Artist")),
            decodeMappingArtists("UC9\tSolo Artist"),
        )
    }
}
