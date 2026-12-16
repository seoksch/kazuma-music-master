package com.kazuma.music.master

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setStatusBarColor(android.graphics.Color.BLACK)
        window.setNavigationBarColor(android.graphics.Color.BLACK)
        setContent { KazumaPlayerTheme { KazumaMainScreen() } }
    }
}

@Composable
fun KazumaPlayerTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = darkColorScheme(background = Color(0xFF05070B), surface = Color(0xFF121720), primary = Color(0xFF00C8FF)), content = content)
}

@Composable
fun KazumaMainScreen() {
    val context = LocalContext.current
    val player = remember { ExoPlayer.Builder(context.applicationContext).build() }
    var trackName by remember { mutableStateOf("음악을 선택해 주세요") }
    var isPlaying by remember { mutableStateOf(false) }
    var positionMs by remember { mutableStateOf(0L) }
    var durationMs by remember { mutableStateOf(0L) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) { isPlaying = playing }
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) durationMs = player.duration.coerceAtLeast(0L)
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener); player.release() }
    }
    LaunchedEffect(player) {
        while (true) {
            positionMs = player.currentPosition.coerceAtLeast(0L)
            if (player.duration > 0L) durationMs = player.duration
            delay(500)
        }
    }
    val musicPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            trackName = uri.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/') ?: "선택한 음악"
            player.setMediaItem(MediaItem.fromUri(uri))
            player.prepare()
            player.play()
        }
    }
    val progress = if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val cyan = Color(0xFF00D9FF)
    val muted = Color(0xFF9AA6B5)
    Surface(Modifier.fillMaxSize(), color = Color(0xFF05070B)) {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 24.dp, vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceBetween) {
            Text("KAZUMA MUSIC MASTER", color = cyan, fontSize = 14.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(250.dp).clip(RoundedCornerShape(32.dp)).background(Brush.linearGradient(listOf(Color(0xFF182536), Color(0xFF0B1018)))), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.MusicNote, contentDescription = null, tint = cyan, modifier = Modifier.size(100.dp))
                }
                Spacer(Modifier.height(28.dp))
                Text(trackName, color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                Spacer(Modifier.height(8.dp))
                Text(if (player.mediaItemCount > 0) "기기에서 선택한 오디오" else "로컬 음악 플레이어", color = muted, fontSize = 14.sp)
                Spacer(Modifier.height(22.dp))
                Slider(value = progress, onValueChange = { value -> if (durationMs > 0L) player.seekTo((value * durationMs).toLong()) }, enabled = durationMs > 0L, colors = SliderDefaults.colors(thumbColor = cyan, activeTrackColor = cyan, inactiveTrackColor = Color(0xFF27313D)))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(formatTime(positionMs), color = muted, fontSize = 12.sp)
                    Text(formatTime(durationMs), color = muted, fontSize = 12.sp)
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                FilledIconButton(onClick = { musicPicker.launch(arrayOf("audio/*")) }, modifier = Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(16.dp), colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xFF172432), contentColor = cyan)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null)
                        Spacer(Modifier.width(10.dp))
                        Text("기기에서 음악 선택", fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(18.dp))
                FilledIconButton(onClick = { if (player.isPlaying) player.pause() else if (player.mediaItemCount > 0) player.play() }, modifier = Modifier.size(76.dp), shape = CircleShape, colors = IconButtonDefaults.filledIconButtonColors(containerColor = cyan, contentColor = Color.Black)) {
                    Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, contentDescription = if (isPlaying) "일시정지" else "재생", modifier = Modifier.size(42.dp))
                }
            }
        }
    }
}

private fun formatTime(milliseconds: Long): String {
    val totalSeconds = milliseconds.coerceAtLeast(0L) / 1000L
    return "%d:%02d".format(totalSeconds / 60L, totalSeconds % 60L)
}
