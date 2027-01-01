package com.kazuma.music.master

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink

/**
 * 앱 전체가 하나만 쓰는 ExoPlayer.
 *
 * 화면(MainActivity)과 백그라운드 재생 서비스(KazumaPlaybackService)가 같은 플레이어를
 * 나눠 쓰기 때문에, 화면을 닫거나 다른 앱으로 넘어가도 재생이 이어지고
 * 알림·잠금 화면·헤드폰/블루투스 컨트롤이 지금 재생 중인 곡을 그대로 조종한다.
 * - Rust DSP 10밴드 EQ AudioProcessor 를 재생 파이프라인에 그대로 끼운다.
 * - 오디오 포커스: 다른 앱이 소리를 내면 잠시 멈추고, 끝나면 다시 재생한다.
 * - 오디오가 헤드셋에서 빠지면(이어폰을 뽑으면) 자동으로 일시정지한다.
 */
object PlaybackEngine {
    /** 화면의 EQ 슬라이더와 재생 파이프라인이 함께 쓰는 DSP 프로세서. */
    val dspProcessor = RustDspAudioProcessor()

    @Volatile
    private var instance: ExoPlayer? = null

    fun get(context: Context): ExoPlayer {
        instance?.let { return it }
        synchronized(this) {
            instance?.let { return it }
            val appContext = context.applicationContext
            val renderers = object : DefaultRenderersFactory(appContext) {
                override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
                    DefaultAudioSink.Builder(context)
                        .setAudioProcessorChain(DefaultAudioSink.DefaultAudioProcessorChain(dspProcessor))
                        .setEnableFloatOutput(false)
                        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                        .build()
            }
            val created = ExoPlayer.Builder(appContext)
                .setRenderersFactory(renderers)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                        .build(),
                    true
                )
                .setHandleAudioBecomingNoisy(true)
                .build()
            instance = created
            return created
        }
    }
}
