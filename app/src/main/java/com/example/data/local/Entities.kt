package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.model.LyricLine
import com.example.model.SyncedLyrics

@Entity(tableName = "cached_lyrics")
data class CachedLyricsEntity(
    @PrimaryKey val trackKey: String,
    val trackTitle: String,
    val artistName: String,
    val durationSec: Int,
    val rawLrc: String?,
    val plainLyrics: String?,
    val fetchedAtMs: Long
) {
    fun toDomain(parser: (String?, String?, Int) -> List<LyricLine>): SyncedLyrics {
        val parsed = parser(rawLrc, plainLyrics, durationSec)
        return SyncedLyrics(
            trackTitle = trackTitle,
            artistName = artistName,
            durationSec = durationSec,
            lines = parsed,
            isSynced = !rawLrc.isNullOrBlank(),
            source = "LRCLIB (Cached)"
        )
    }
}
