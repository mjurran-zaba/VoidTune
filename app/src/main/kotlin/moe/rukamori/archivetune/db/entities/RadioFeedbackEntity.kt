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
 * On-device radio feedback signal (issue #8).
 *
 * Signals are stored as plain strings (see `RadioFeedbackSignal` in the
 * radio package) so new signal kinds never need a schema change. Rows are
 * private by construction: they live only in this local table, are cleared
 * by the existing privacy reset, and are never uploaded anywhere.
 */
@Immutable
@Entity(
    tableName = "radio_feedback",
    indices = [Index(value = ["songId"])],
)
data class RadioFeedbackEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val songId: String,
    val artistId: String?,
    val signal: String,
    val createdAt: Long,
)
