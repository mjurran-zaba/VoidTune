/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.db.entities

import androidx.compose.runtime.Immutable
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Explicit "Listen Later" bookmark (issue #11).
 *
 * Deliberately separate from `liked` (favorite): saving for later is an
 * intent to play soon, not a taste judgment, and the two must not be
 * conflated in ranking or UI. [addedAt] is the bookmark timestamp (epoch
 * millis) used for ordering — the actual library-add time, never a
 * release date.
 */
@Immutable
@Entity(tableName = "listen_later")
data class ListenLaterEntity(
    @PrimaryKey val songId: String,
    val addedAt: Long,
)
