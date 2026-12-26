package com.kazuma.music.master

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.os.Build
import android.provider.MediaStore

/**
 * 기기(MediaStore)에 저장된 로컬 음악 파일을 훑어 재생 목록으로 묶는다.
 * 지금까지는 문서 선택기로 한 곡씩 골라야 했지만, 스캔하면 기기의 음악 폴더에 있는
 * 곡을 한 번에 찾아 KAZUMA 라이브러리(Room)에 담고 바로 재생할 수 있다.
 */
data class DeviceTrack(
    val uri: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long
) {
    fun toLibraryTrack(): LibraryTrack {
        val cleanArtist = artist.trim()
        val label = if (cleanArtist.isBlank() || cleanArtist == "<unknown>") title else "$title · $cleanArtist"
        return LibraryTrack(uri = uri, title = label, durationMs = durationMs)
    }
}

object DeviceMusicScanner {
    /** 벨소리·알림음·1초짜리 클립을 걸러내는 최소 길이. */
    const val MIN_DURATION_MS = 30_000L

    /** Android 13(API 33)부터는 READ_MEDIA_AUDIO, 그 아래는 READ_EXTERNAL_STORAGE. */
    fun requiredPermission(): String =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE

    fun scan(context: Context): List<DeviceTrack> {
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION
        )
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= ?"
        val selectionArgs = arrayOf(MIN_DURATION_MS.toString())
        val sortOrder = "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"
        val out = mutableListOf<DeviceTrack>()
        context.contentResolver.query(collection, projection, selection, selectionArgs, sortOrder)?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val title = cursor.getString(titleCol)?.takeIf { it.isNotBlank() } ?: "제목 없는 곡"
                val artist = cursor.getString(artistCol) ?: ""
                val album = cursor.getString(albumCol) ?: ""
                val duration = cursor.getLong(durationCol)
                val uri = ContentUris.withAppendedId(collection, id).toString()
                out += DeviceTrack(uri, title, artist, album, duration)
            }
        }
        return out
    }
}
