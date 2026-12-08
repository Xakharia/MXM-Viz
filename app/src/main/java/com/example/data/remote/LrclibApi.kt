package com.example.data.remote

import com.example.model.LyricLine
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.OkHttpClient
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.GET
import retrofit2.http.Query
import java.util.concurrent.TimeUnit

@JsonClass(generateAdapter = true)
data class LrclibTrackDto(
    @Json(name = "id") val id: Long? = null,
    @Json(name = "trackName") val trackName: String? = null,
    @Json(name = "artistName") val artistName: String? = null,
    @Json(name = "duration") val duration: Double? = null,
    @Json(name = "plainLyrics") val plainLyrics: String? = null,
    @Json(name = "syncedLyrics") val syncedLyrics: String? = null
)

interface LrclibService {
    @GET("api/get")
    suspend fun getExactLyrics(
        @Query("track_name") trackName: String,
        @Query("artist_name") artistName: String,
        @Query("duration") durationSeconds: Int?
    ): Response<LrclibTrackDto>

    @GET("api/search")
    suspend fun searchLyrics(
        @Query("track_name") trackName: String,
        @Query("artist_name") artistName: String
    ): Response<List<LrclibTrackDto>>
}

object LrclibClient {
    val api: LrclibService by lazy {
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request().newBuilder()
                    .header("User-Agent", "AAVisualizer/1.0 (Android Audio Companion)")
                    .build()
                chain.proceed(req)
            }
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .build()

        val moshi = Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()

        Retrofit.Builder()
            .baseUrl("https://lrclib.net/")
            .client(client)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(LrclibService::class.java)
    }
}

object LrcParser {
    private val lineRegex = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?](.*)""")
    private val wordTagRegex = Regex("""<(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?>""")
    private data class RawLrcEntry(val timeMs: Long, val rawText: String)

    private fun parseTimeMs(minStr: String, secStr: String, fracStr: String): Long {
        val min = minStr.toLongOrNull() ?: 0L
        val sec = secStr.toLongOrNull() ?: 0L
        val millis = when (fracStr.length) {
            0 -> 0L
            1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
            2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
            else -> fracStr.take(3).toLongOrNull() ?: 0L
        }
        return min * 60_000L + sec * 1_000L + millis
    }

    internal fun isDramaticWord(word: String): Boolean {
        val cleaned = word.trim { !it.isLetterOrDigit() }
        if (cleaned.isEmpty()) return false
        val hasStrongPunct = word.endsWith("!") || word.endsWith("?")
        val isShoutedCaps = cleaned.length >= 3 && cleaned.all { it.isUpperCase() }
        return hasStrongPunct || isShoutedCaps || cleaned.length >= 8
    }

    private fun parseEnhancedWords(rawText: String, lineEndMs: Long): Pair<String, List<com.example.model.LyricWord>> {
        val matches = wordTagRegex.findAll(rawText).toList()
        if (matches.isEmpty()) {
            return rawText.trim() to emptyList()
        }
        val cleanBuilder = StringBuilder()
        val timedWords = mutableListOf<com.example.model.LyricWord>()
        val leadingText = rawText.substring(0, matches.first().range.first).trim()
        if (leadingText.isNotEmpty()) {
            cleanBuilder.append(leadingText)
        }
        for (idx in matches.indices) {
            val match = matches[idx]
            val startMs = parseTimeMs(match.groupValues[1], match.groupValues[2], match.groupValues[3])
            val segStart = match.range.last + 1
            val segEnd = matches.getOrNull(idx + 1)?.range?.first ?: rawText.length
            val segment = rawText.substring(segStart, segEnd).trim()
            if (segment.isNotEmpty()) {
                val nextWordTimeMs = matches.getOrNull(idx + 1)?.let { nextM ->
                    parseTimeMs(nextM.groupValues[1], nextM.groupValues[2], nextM.groupValues[3])
                }
                val endMs = (nextWordTimeMs ?: lineEndMs).coerceAtLeast(startMs + 140L)
                segment.split(Regex("\\s+")).filter { it.isNotEmpty() }.forEachIndexed { subIdx, token ->
                    if (cleanBuilder.isNotEmpty()) cleanBuilder.append(' ')
                    cleanBuilder.append(token)
                    val subStart = startMs + subIdx * 120L
                    timedWords += com.example.model.LyricWord(
                        timeMs = subStart,
                        endTimeMs = endMs.coerceAtLeast(subStart + 140L),
                        text = token,
                        isEmphasized = isDramaticWord(token)
                    )
                }
            }
        }
        return cleanBuilder.toString().trim() to timedWords
    }

    fun parse(syncedLrc: String?, plainLyrics: String?, durationSec: Int): List<LyricLine> {
        if (!syncedLrc.isNullOrBlank()) {
            val rawEntries = mutableListOf<RawLrcEntry>()
            syncedLrc.lineSequence().forEach { rawLine ->
                val matches = lineRegex.findAll(rawLine).toList()
                if (matches.isNotEmpty()) {
                    val rawText = matches.last().groupValues[4].trim()
                    matches.forEach { m ->
                        val t = parseTimeMs(m.groupValues[1], m.groupValues[2], m.groupValues[3])
                        rawEntries += RawLrcEntry(t, rawText)
                    }
                }
            }
            val sorted = rawEntries.sortedBy { it.timeMs }
            val result = mutableListOf<LyricLine>()
            for (i in sorted.indices) {
                val entry = sorted[i]
                val strippedForCheck = wordTagRegex.replace(entry.rawText, "").trim()
                if (strippedForCheck.isEmpty()) continue
                val nextEntry = sorted.getOrNull(i + 1)
                val wordCount = strippedForCheck.split(Regex("\\s+")).count { it.isNotBlank() }
                val naturalSpanMs = (3800L + wordCount * 400L).coerceIn(4800L, 7600L)
                val endMs = when {
                    nextEntry == null -> entry.timeMs + naturalSpanMs
                    wordTagRegex.replace(nextEntry.rawText, "").trim().isEmpty() ->
                        nextEntry.timeMs.coerceAtLeast(entry.timeMs + 600L)
                    nextEntry.timeMs - entry.timeMs > naturalSpanMs + 900L -> entry.timeMs + naturalSpanMs
                    else -> nextEntry.timeMs
                }
                val (cleanText, enhancedWords) = parseEnhancedWords(entry.rawText, endMs)
                if (cleanText.isNotEmpty()) {
                    result += LyricLine(
                        timeMs = entry.timeMs,
                        text = cleanText,
                        endTimeMs = endMs,
                        words = enhancedWords
                    )
                }
            }
            if (result.isNotEmpty()) {
                return result
            }
        }

        if (!plainLyrics.isNullOrBlank()) {
            val lines = plainLyrics.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isNotEmpty()) {
                val totalMs = (durationSec.coerceAtLeast(30) * 1000L)
                val stepMs = totalMs / lines.size.coerceAtLeast(1)
                return lines.mapIndexed { idx, line ->
                    val startMs = idx * stepMs
                    LyricLine(timeMs = startMs, text = line, endTimeMs = startMs + stepMs)
                }
            }
        }
        return emptyList()
    }
}
