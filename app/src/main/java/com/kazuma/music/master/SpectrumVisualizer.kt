package com.kazuma.music.master

import android.media.audiofx.Visualizer
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.exoplayer.ExoPlayer
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

@Composable
fun SpectrumVisualizerPanel(player: ExoPlayer) {
    var magnitudes by remember { mutableStateOf<List<Float>>(emptyList()) }
    var status by remember { mutableStateOf("오디오 세션 연결 중") }
    DisposableEffect(player) {
        var visualizer: Visualizer? = null
        try {
            val sessionId = player.audioSessionId
            if (sessionId == 0) {
                status = "재생 중인 곡이 없습니다"
            } else {
                val range = Visualizer.getCaptureSizeRange()
                val captureSize = range[1]
                visualizer = Visualizer(sessionId).apply {
                    captureSize = captureSize
                    setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                        override fun onWaveFormDataCapture(v: Visualizer?, wave: ByteArray?, samplingRate: Int) {}
                        override fun onFftDataCapture(v: Visualizer?, fft: ByteArray?, samplingRate: Int) {
                            if (fft == null || fft.size < 4) return
                            val bands = 24
                            val values = FloatArray(bands)
                            val counts = IntArray(bands)
                            var i = 2
                            var bin = 0
                            while (i + 1 < fft.size && bin < (fft.size - 2) / 2) {
                                val re = fft[i].toFloat()
                                val im = fft[i + 1].toFloat()
                                val magnitude = sqrt((re * re + im * im).toDouble()).toFloat()
                                val band = (log10((bin + 2).toDouble()) * 10).toInt().coerceIn(0, bands - 1)
                                values[band] += magnitude
                                counts[band]++
                                i += 2
                                bin++
                            }
                            magnitudes = values.mapIndexed { index, v ->
                                val avg = if (counts[index] > 0) v / counts[index] else 0f
                                (abs(avg) / 128f).coerceIn(0f, 1f)
                            }
                            status = "실시간 FFT 수신 중"
                        }
                    }, Visualizer.getMaxCaptureRate() / 2, false, true)
                    enabled = true
                }
            }
        } catch (e: Exception) {
            status = "스펙트럼을 사용할 수 없습니다"
            visualizer = null
        }
        onDispose {
            try {
                visualizer?.enabled = false
            } catch (e: Exception) {
            }
            visualizer?.release()
        }
    }
    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Text("실시간 스펙트럼", fontSize = 13.sp)
        if (magnitudes.isEmpty() || magnitudes.all { it == 0f }) {
            Text(status, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
        } else {
            Canvas(Modifier.fillMaxWidth().height(110.dp).padding(top = 6.dp)) {
                val barWidth = size.width / magnitudes.size.coerceAtLeast(1)
                magnitudes.forEachIndexed { index, value ->
                    val h = (value * size.height).coerceAtLeast(2f)
                    drawRect(
                        color = Color(0xFF7C4DFF),
                        topLeft = Offset(index * barWidth + 1f, size.height - h),
                        size = Size((barWidth - 2f).coerceAtLeast(1f), h)
                    )
                }
            }
            Text(status, fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp))
        }
    }
}
