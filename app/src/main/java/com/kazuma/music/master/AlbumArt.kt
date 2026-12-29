package com.kazuma.music.master

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.Size
import kotlin.math.max

/**
 * 지금 재생 중인 곡의 앨범 아트와 곡 정보(아티스트 · 앨범).
 * - 앨범 아트: MediaMetadataRetriever 로 오디오 파일에 박힌 커버를 먼저 읽고,
 *   없으면 Android 10(API 29)+ 의 MediaStore 썸네일(loadThumbnail)을 시도한다.
 * - 아트는 최대 512px 로 줄여 디코드해 메모리를 아낀다.
 */
data class NowPlayingMeta(
    val artist: String? = null,
    val album: String? = null,
    val albumArt: Bitmap? = null
) {
    /** "아티스트 · 앨범" 한 줄. 읽을 값이 없으면 null. */
    val creditLine: String?
        get() = listOfNotNull(artist, album)
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "<unknown>" }
            .distinct()
            .joinToString(" · ")
            .takeIf { it.isNotBlank() }
}

object AlbumArtLoader {
    private const val MAX_ART_PX = 512

    fun load(context: Context, uriString: String): NowPlayingMeta {
        val uri = Uri.parse(uriString)
        var artist: String? = null
        var album: String? = null
        var art: Bitmap? = null

        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
            album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
            val picture = retriever.embeddedPicture
            if (picture != null && picture.isNotEmpty()) art = decodeScaled(picture)
        } catch (_: Exception) {
            // 태그가 없거나 파일을 열 수 없으면 아래 썸네일 경로로 넘어간다.
        } finally {
            runCatching { retriever.release() }
        }

        if (art == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            art = runCatching {
                context.contentResolver.loadThumbnail(uri, Size(MAX_ART_PX, MAX_ART_PX), null)
            }.getOrNull()
        }

        return NowPlayingMeta(artist = artist, album = album, albumArt = art)
    }

    /** 커버 이미지 바이트를 MAX_ART_PX 이하가 되도록 inSampleSize 로 줄여 디코드한다. */
    private fun decodeScaled(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > MAX_ART_PX) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }
}
