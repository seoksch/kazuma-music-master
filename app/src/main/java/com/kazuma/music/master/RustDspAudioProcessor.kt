package com.kazuma.music.master

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * ExoPlayer 의 오디오 파이프라인에 끼워 넣는 이퀄라이저 AudioProcessor.
 *
 * 들어오는 16비트 PCM 을 Rust DSP 코어(kazuma_dsp)로 넘겨 10밴드 biquad EQ + 프리앰프 +
 * 소프트 클리퍼를 적용한 뒤 그대로 내보낸다. 네이티브 코어를 쓸 수 없으면
 * onConfigure 에서 NOT_SET 을 돌려 비활성화되고, 앱은 기기 Equalizer 로 넘어간다.
 */
class RustDspAudioProcessor : BaseAudioProcessor() {

    private val gainLock = Any()
    private var desiredGains: FloatArray = FloatArray(NativeDsp.BAND_COUNT)
    private var desiredPreampDb: Float = 0f
    private var desiredEnabled: Boolean = true

    @Volatile
    private var handle: Long = 0L

    /** 실제로 DSP 를 통과시킨 샘플 블록 수. */
    @Volatile
    var processedBlocks: Long = 0L
        private set

    /** 슬라이더 값이 바뀔 때마다 메인 스레드에서 호출한다. */
    fun updateEq(gainsDb: FloatArray, preampDb: Float, enabled: Boolean) {
        synchronized(gainLock) {
            desiredGains = gainsDb.copyOf(NativeDsp.BAND_COUNT)
            desiredPreampDb = preampDb
            desiredEnabled = enabled
            val h = handle
            if (h != 0L) NativeDsp.setGains(h, desiredGains, desiredPreampDb, desiredEnabled)
        }
    }

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (!NativeDsp.ready) return AudioFormat.NOT_SET
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) return AudioFormat.NOT_SET
        if (inputAudioFormat.channelCount !in 1..2) return AudioFormat.NOT_SET
        // 같은 포맷 그대로 내보낸다(샘플레이트·채널 수를 바꾸지 않는다).
        return AudioFormat(inputAudioFormat.sampleRate, inputAudioFormat.channelCount, C.ENCODING_PCM_16BIT)
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        val sampleCount = remaining / 2
        if (sampleCount <= 0) {
            inputBuffer.position(inputBuffer.limit())
            return
        }
        val samples = ShortArray(sampleCount)
        inputBuffer.order(ByteOrder.nativeOrder()).asShortBuffer().get(samples)
        inputBuffer.position(inputBuffer.limit())

        val h = handle
        val processed = if (h != 0L) NativeDsp.process(h, samples) else samples
        if (h != 0L) processedBlocks++

        val out = replaceOutputBuffer(processed.size * 2)
        out.order(ByteOrder.nativeOrder()).asShortBuffer().put(processed)
        out.position(processed.size * 2)
        out.flip()
    }

    /** 곡이 바뀌거나 탐색할 때 필터 지연선을 새로 만든다. */
    override fun onFlush() {
        releaseHandle()
        if (!NativeDsp.ready) return
        val format = inputAudioFormat
        if (format.sampleRate <= 0 || format.channelCount !in 1..2) return
        val created = NativeDsp.createProcessor(format.sampleRate.toFloat(), format.channelCount)
        if (created == 0L) return
        synchronized(gainLock) {
            NativeDsp.setGains(created, desiredGains, desiredPreampDb, desiredEnabled)
            handle = created
        }
    }

    override fun onReset() {
        releaseHandle()
    }

    private fun releaseHandle() {
        synchronized(gainLock) {
            val h = handle
            handle = 0L
            if (h != 0L) NativeDsp.destroyProcessor(h)
        }
    }
}
