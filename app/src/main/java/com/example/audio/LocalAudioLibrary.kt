package com.example.audio

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import com.example.model.PlaybackMetadata
import org.json.JSONArray
import org.json.JSONObject

data class LocalAudioTrack(
    val uriString: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long
)

object LocalAudioLibrary {
    private const val PREFS_NAME = "aa_visualizer_local_audio_library"
    private const val KEY_TRACKS_JSON = "persisted_tracks_json"
    private const val MAX_PERSISTED_TRACKS = 100

    fun rememberTrack(context: Context, uri: Uri, meta: PlaybackMetadata) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        val entry = LocalAudioTrack(
            uriString = uri.toString(),
            title = meta.title.ifBlank { uri.lastPathSegment?.substringAfterLast('/') ?: "Local Audio" },
            artist = meta.artist.ifBlank { "Unknown Artist" },
            album = meta.album,
            durationMs = meta.durationMs
        )
        val existing = loadPersistedTracks(context).toMutableList()
        existing.removeAll { it.uriString == entry.uriString }
        existing.add(0, entry)
        savePersistedTracks(context, existing.take(MAX_PERSISTED_TRACKS))
    }

    fun listTracks(context: Context): List<LocalAudioTrack> {
        val persisted = loadPersistedTracks(context)
        val mediaStoreTracks = queryMediaStoreTracks(context)

        val seenUris = LinkedHashSet<String>()
        val result = mutableListOf<LocalAudioTrack>()

        persisted.forEach { track ->
            if (seenUris.add(track.uriString)) {
                result.add(track)
            }
        }
        mediaStoreTracks.forEach { track ->
            val duplicateByMeta = result.any {
                it.title.equals(track.title, ignoreCase = true) &&
                    it.artist.equals(track.artist, ignoreCase = true) &&
                    track.durationMs > 0 && it.durationMs == track.durationMs
            }
            if (!duplicateByMeta && seenUris.add(track.uriString)) {
                result.add(track)
            }
        }
        return result
    }

    fun nextTrack(context: Context, currentUri: Uri?): LocalAudioTrack? {
        val tracks = listTracks(context)
        if (tracks.isEmpty()) return null
        val curIdx = tracks.indexOfFirst { it.uriString == currentUri?.toString() }
        val nextIdx = if (curIdx >= 0) (curIdx + 1) % tracks.size else 0
        return tracks[nextIdx]
    }

    fun previousTrack(context: Context, currentUri: Uri?): LocalAudioTrack? {
        val tracks = listTracks(context)
        if (tracks.isEmpty()) return null
        val curIdx = tracks.indexOfFirst { it.uriString == currentUri?.toString() }
        val prevIdx = if (curIdx >= 0) (curIdx - 1 + tracks.size) % tracks.size else 0
        return tracks[prevIdx]
    }

    private fun queryMediaStoreTracks(context: Context): List<LocalAudioTrack> {
        val items = mutableListOf<LocalAudioTrack>()
        runCatching {
            val projection = arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.DURATION
            )
            val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                null,
                "${MediaStore.Audio.Media.TITLE} ASC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                while (cursor.moveToNext() && items.size < 100) {
                    val id = cursor.getLong(idCol)
                    val contentUri = ContentUris.withAppendedId(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        id
                    )
                    val title = cursor.getString(titleCol).orEmpty().ifBlank { "Audio Track $id" }
                    val artist = cursor.getString(artistCol).orEmpty()
                        .takeUnless { it == "<unknown>" } ?: "Unknown Artist"
                    val album = cursor.getString(albumCol).orEmpty()
                        .takeUnless { it == "<unknown>" } ?: ""
                    val dur = cursor.getLong(durCol).coerceAtLeast(0L)
                    items.add(
                        LocalAudioTrack(
                            uriString = contentUri.toString(),
                            title = title,
                            artist = artist,
                            album = album,
                            durationMs = dur
                        )
                    )
                }
            }
        }
        return items
    }

    private fun loadPersistedTracks(context: Context): List<LocalAudioTrack> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_TRACKS_JSON, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val uri = obj.optString("uri")
                    if (uri.isBlank()) continue
                    add(
                        LocalAudioTrack(
                            uriString = uri,
                            title = obj.optString("title", "Local Audio"),
                            artist = obj.optString("artist", "Unknown Artist"),
                            album = obj.optString("album", ""),
                            durationMs = obj.optLong("durationMs", 0L)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun savePersistedTracks(context: Context, tracks: List<LocalAudioTrack>) {
        val arr = JSONArray()
        tracks.forEach { t ->
            arr.put(
                JSONObject().apply {
                    put("uri", t.uriString)
                    put("title", t.title)
                    put("artist", t.artist)
                    put("album", t.album)
                    put("durationMs", t.durationMs)
                }
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_TRACKS_JSON, arr.toString())
            .apply()
    }
}
