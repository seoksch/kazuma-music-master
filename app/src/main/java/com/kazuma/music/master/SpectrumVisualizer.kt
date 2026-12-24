package com.kazuma.music.master

import android.Manifest
import android.content.pm.PackageManager
import android.media.audiofx.Visualizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlin.math.log10
import kotlin.math.sqrt

private const val SPECTRUM_BARS = 32

/**
 * 실시간 FFT 스펙트럼 비주얼라이저.
 * 현재 재생 중인 오디오 세션에 android.media.audiofx.Visualizer 를 붙여
 * FFT 데이터를 막대 그래프로 그린다. Visualizer 사용에는 RECORD_AUDIO 권한이 필요하다.
 */
@Composable
fun SpectrumVisualizerPanel(audioSessionId: Int, isPlaying: Boolean) {
    val context = LocalContext.current
    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasPermission = granted
    }
    var bars by remember { mutableStateOf(FloatArray(SPECTRUM_BARS)) }
    var status by remember { mutableStateOf("스펙트럼을 보려면 마이크 권한이 필요해요") }

    DisposableEffect(audioSessionId, hasPermission) {
        if (!hasPermission) {
            status = "스펙트럼을 보려면 마이크 권한이 필요해요"
            onDispose { }
        } else if (audioSessionId == 0) {
            status = "음악을 재생하면 실시간 스펙트럼이 움직여요"
            onDispose { }
        } else {
            val visualizer = runCatching { Visualizer(audioSessionId) }.getOrNull()
            if (visualizer == null) {
                status = "이 기기에서 실시간 스펙트럼을 사용할 수 없어요"
                onDispose { }
            } else {
                val started = runCatching {
                    val captureSize = Visualizer.getCaptureSizeRange()[1].coerceAtMost(1024)
                    visualizer.captureSize = captureSize
                    visualizer.scalingMode = Visualizer.SCALING_MODE_NORMALIZED
                    visualizer.setDataCaptureListener(
                        object : Visualizer.OnDataCaptureListener {
                            override fun onWaveFormDataCapture(visualizer: Visualizer?, waveform: ByteArray?, samplingRate: Int) { }

                            override fun onFftDataCapture(visualizer: Visualizer?, fft: ByteArray?, samplingRate: Int) {
                                if (fft == null) return
                                val bins = fft.size / 2
                                val next = FloatArray(SPECTRUM_BARS)
                                for (bar in 0 until SPECTRUM_BARS) {
                                    val start = ((bar * bins) / SPECTRUM_BARS).coerceAtLeast(1)
                                    val end = (((bar + 1) * bins) / SPECTRUM_BARS).coerceAtLeast(start + 1)
                                    var peak = 0f
                                    var i = start
                                    while (i < end && i < bins) {
                                        val re = fft[i * 2].toFloat()
                                        val im = fft[i * 2 + 1].toFloat()
                                        val magnitude = sqrt(re * re + im * im)
                                        if (magnitude > peak) peak = magnitude
                                        i++
                                    }
                                    val db = 20f * log10(peak.coerceAtLeast(1f))
                                    next[bar] = ((db + 60f) / 60f).coerceIn(0f, 1f)
                                }
                                bars = next
                            }
                        },
                        Visualizer.getMaxCaptureRate() / 2,
                        false,
                        true
                    )
                    visualizer.enabled = true
                }
                if (started.isSuccess) {
                    status = "실시간 FFT 스펙트럼 연결됨"
                } else {
                    status = "실시간 스펙트럼을 켜지 못했어요"
                }
                onDispose {
                    runCatching { visualizer.enabled = false }
                    runCatching { visualizer.release() }
                }
            }
        }
    }

    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("실시간 FFT 스펙트럼", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (!hasPermission) {
                TextButton(onClick = { permissionLauncher.launch(Manifest.permission.RECORD_AUDIO) }) {
                    Text("마이크 권한 허용", color = Color(0xFF00D9FF), fontSize = 12.sp)
                }
            }
        }
        Text(if (isPlaying) "$status · 재생 중" else status, color = Color(0xFF9AA6B5), fontSize = 11.sp, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(4.dp))
        Canvas(Modifier.fillMaxWidth().height(72.dp).clip(RoundedCornerShape(14.dp))) {
            val count = bars.size
            val gap = 3.dp.toPx()
            val barWidth = ((size.width - gap * (count - 1)) / count).coerceAtLeast(1f)
            bars.forEachIndexed { index, value ->
                val barHeight = (size.height * value).coerceAtLeast(2.dp.toPx())
                drawRoundRect(
                    color = Color(0xFF00D9FF).copy(alpha = 0.35f + 0.65f * value),
                    topLeft = Offset(index * (barWidth + gap), size.height - barHeight),
                    size = Size(barWidth, barHeight),
                    cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
                )
            }
        }
    }
}
