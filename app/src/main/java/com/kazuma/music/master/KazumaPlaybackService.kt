package com.kazuma.music.master

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/**
 * 백그라운드 재생 서비스.
 *
 * - MediaSessionService 가 재생 중에는 포그라운드로 올라가 알림을 띄우고,
 *   알림·잠금 화면·헤드폰/블루투스 버튼의 재생·일시정지·이전/다음 곡·탐색을 받는다.
 * - 알림을 누르면 MainActivity 가 앞으로 올라온다.
 * - 플레이어는 화면과 함께 쓰는 PlaybackEngine 의 하나뿐인 ExoPlayer 다.
 */
class KazumaPlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        mediaSession = MediaSession.Builder(this, PlaybackEngine.get(this))
            .setSessionActivity(sessionActivity)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    /** 최근 앱 목록에서 앱을 지웠을 때: 재생 중이 아니면 서비스를 내린다. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
    }
}
