package com.kazuma.music.master

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    val dao = remember { KazumaDatabase.getInstance(context).libraryTrackDao() }
    val scope = rememberCoroutineScope()
    var tracks by remember { mutableStateOf(emptyList<LibraryTrack>()) }
    var trackName by remember { mutableStateOf("음악을 선택해 주세요") }
    var selectedUri by remember { mutableStateOf<String?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var positionMs by remember { mutableStateOf(0L) }
    var durationMs by remember { mutableStateOf(0L) }

    LaunchedEffect(dao) {
        dao.observeAll().collect { tracks = it }
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) { isPlaying = playing }
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) durationMs = player.duration.coerceAtLeast(0L)
            }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                selectedUri = mediaItem?.localConfiguration?.uri?.toString()
                mediaItem?.mediaMetadata?.title?.toString()?.takeIf { it.isNotBlank() }?.let { trackName = it }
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
    fun playTrack(track: LibraryTrack) {
        selectedUri = track.uri
        trackName = track.title
        player.setMediaItem(MediaItem.fromUri(Uri.parse(track.uri)))
        player.prepare()
        player.play()
    }
    val musicPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            val title = uri.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "선택한 음악"
            selectedUri = uri.toString()
            trackName = title
            player.setMediaItem(MediaItem.fromUri(uri))
            player.prepare()
            player.play()
            scope.launch(Dispatchers.IO) { dao.upsert(LibraryTrack(uri.toString(), title)) }
        }
    }
    val progress = if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val cyan = Color(0xFF00D9FF)
    val muted = Color(0xFF9AA6B5)
    Surface(Modifier.fillMaxSize(), color = Color(0xFF05070B)) {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 24.dp, vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("KAZUMA MUSIC MASTER", color = cyan, fontSize = 14.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
            Spacer(Modifier.height(16.dp))
            Box(Modifier.size(150.dp).clip(RoundedCornerShape(28.dp)).background(Brush.linearGradient(listOf(Color(0xFF182536), Color(0xFF0B1018)))), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.MusicNote, contentDescription = null, tint = cyan, modifier = Modifier.size(76.dp))
            }
            Spacer(Modifier.height(14.dp))
            Text(trackName, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(if (player.mediaItemCount > 0) "기기에서 선택한 오디오" else "로컬 음악 플레이어", color = muted, fontSize = 13.sp)
            Slider(value = progress, onValueChange = { value -> if (durationMs > 0L) player.seekTo((value * durationMs).toLong()) }, enabled = durationMs > 0L, colors = SliderDefaults.colors(thumbColor = cyan, activeTrackColor = cyan, inactiveTrackColor = Color(0xFF27313D)))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatTime(positionMs), color = muted, fontSize = 12.sp)
                Text(formatTime(durationMs), color = muted, fontSize = 12.sp)
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("내 음악 라이브러리", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text("${tracks.size}곡", color = muted, fontSize = 12.sp)
            }
            if (tracks.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("음악을 추가하면 다음에도 여기서 바로 재생할 수 있어요.", color = muted, fontSize = 12.sp)
                }
            } else {
                LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(tracks, key = { it.uri }) { track ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (track.uri == selectedUri) Color(0xFF172432) else Color.Transparent).clickable { playTrack(track) }.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.MusicNote, contentDescription = null, tint = if (track.uri == selectedUri) cyan else muted, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(track.title, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            IconButton(onClick = { scope.launch(Dispatchers.IO) { dao.delete(track.uri) } }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Default.Delete, contentDescription = "${track.title} 삭제", tint = muted, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            FilledIconButton(onClick = { musicPicker.launch(arrayOf("audio/*")) }, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(16.dp), colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xFF172432), contentColor = cyan)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null)
                    Spacer(Modifier.width(10.dp))
                    Text("기기에서 음악 추가", fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(12.dp))
            FilledIconButton(onClick = { if (player.isPlaying) player.pause() else if (player.mediaItemCount > 0) player.play() }, modifier = Modifier.size(64.dp), shape = CircleShape, colors = IconButtonDefaults.filledIconButtonColors(containerColor = cyan, contentColor = Color.Black)) {
                Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, contentDescription = if (isPlaying) "일시정지" else "재생", modifier = Modifier.size(38.dp))
            }
        }
    }
}

private fun formatTime(milliseconds: Long): String {
    val totalSeconds = milliseconds.coerceAtLeast(0L) / 1000L
    return "%d:%02d".format(totalSeconds / 60L, totalSeconds % 60L)
}
