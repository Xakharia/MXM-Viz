package com.example.data.repository

import com.example.data.local.AppDatabase
import com.example.data.local.CachedLyricsEntity
import com.example.data.local.UserPreferencesRepository
import com.example.data.remote.LrcParser
import com.example.data.remote.LrclibClient
import com.example.data.remote.LrclibService
import com.example.model.AudioInputSource
import com.example.model.SyncedLyrics
import com.example.model.VisualizerConfig
import kotlinx.coroutines.flow.Flow

class AudioRepository(
    database: AppDatabase,
    private val prefs: UserPreferencesRepository,
    private val lrclib: LrclibService = LrclibClient.api
) {
    private val lyricsDao = database.cachedLyricsDao()

    val visualizerConfig: Flow<VisualizerConfig> = prefs.visualizerConfig
    val audioInputSource: Flow<AudioInputSource> = prefs.audioInputSource
    val autoLyricsEnabled: Flow<Boolean> = prefs.autoLyricsEnabled
    val firstRunPermissionsPrompted: Flow<Boolean> = prefs.firstRunPermissionsPrompted

    suspend fun setAudioInputSource(source: AudioInputSource) = prefs.setAudioInputSource(source)
    suspend fun setAutoLyrics(enabled: Boolean) = prefs.setAutoLyrics(enabled)
    suspend fun markFirstRunPermissionsPrompted() = prefs.markFirstRunPermissionsPrompted()
    suspend fun updateVisualizerConfig(transform: (VisualizerConfig) -> VisualizerConfig) =
        prefs.updateVisualizerConfig(transform)

    suspend fun fetchLyrics(title: String, artist: String, durationSec: Int): Result<SyncedLyrics> {
        val cleanTitle = title.trim()
        val cleanArtist = artist.trim()
        if (cleanTitle.isEmpty()) {
            return Result.failure(IllegalArgumentException("Track title is required"))
        }
        val cacheKey = "${cleanArtist.lowercase()}|${cleanTitle.lowercase()}|$durationSec"
        lyricsDao.getByKey(cacheKey)?.let { cached ->
            val parsed = cached.toDomain(LrcParser::parse)
            if (parsed.lines.isNotEmpty()) return Result.success(parsed)
        }

        return runCatching {
            val exactResp = if (cleanArtist.isNotEmpty() && durationSec > 0) {
                lrclib.getExactLyrics(cleanTitle, cleanArtist, durationSec)
            } else null

            val dto = if (exactResp != null && exactResp.isSuccessful && exactResp.body() != null) {
                exactResp.body()
            } else {
                val searchResp = lrclib.searchLyrics(cleanTitle, cleanArtist)
                if (searchResp.isSuccessful) {
                    val list = searchResp.body().orEmpty()
                    list.firstOrNull { !it.syncedLyrics.isNullOrBlank() } ?: list.firstOrNull()
                } else null
            }

            if (dto == null || (dto.syncedLyrics.isNullOrBlank() && dto.plainLyrics.isNullOrBlank())) {
                error("No synchronized lyrics found on LRCLIB for \"$cleanTitle\"")
            }

            val resolvedDuration = dto.duration?.toInt() ?: durationSec.coerceAtLeast(180)
            val lines = LrcParser.parse(dto.syncedLyrics, dto.plainLyrics, resolvedDuration)
            lyricsDao.upsert(
                CachedLyricsEntity(
                    trackKey = cacheKey,
                    trackTitle = dto.trackName ?: cleanTitle,
                    artistName = dto.artistName ?: cleanArtist,
                    durationSec = resolvedDuration,
                    rawLrc = dto.syncedLyrics,
                    plainLyrics = dto.plainLyrics,
                    fetchedAtMs = System.currentTimeMillis()
                )
            )
            SyncedLyrics(
                trackTitle = dto.trackName ?: cleanTitle,
                artistName = dto.artistName ?: cleanArtist,
                durationSec = resolvedDuration,
                lines = lines,
                isSynced = !dto.syncedLyrics.isNullOrBlank(),
                source = "LRCLIB"
            )
        }
    }
}
