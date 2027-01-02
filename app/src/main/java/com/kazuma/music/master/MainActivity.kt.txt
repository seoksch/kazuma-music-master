package com.kazuma.music.master

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.media.audiofx.Equalizer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt

private val EQ_FREQUENCIES_HZ = listOf(31, 62, 125, 250, 500, 1_000, 2_000, 4_000, 8_000, 16_000)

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
    val dspProcessor = PlaybackEngine.dspProcessor
    val dspReady = NativeDsp.ready
    val dspStatus = remember {
        when {
            !NativeDsp.available -> "Rust DSP 라이브러리를 찾지 못해 기기 EQ로 동작해요"
            NativeDsp.selfTestResult != 0 -> "Rust DSP 자가진단 실패(${NativeDsp.selfTestResult}) · 기기 EQ로 동작해요"
            else -> "Rust DSP 코어 v${NativeDsp.version} · ${NativeDsp.abi} · 자가진단 통과"
        }
    }
    val player = remember { PlaybackEngine.get(context) }
    // 백그라운드 재생 서비스(MediaSession)에 연결한다. 재생 중이면 알림·잠금 화면·헤드폰 컨트롤이 뜬다.
    DisposableEffect(context) {
        val sessionToken = SessionToken(context, ComponentName(context, KazumaPlaybackService::class.java))
        val controllerFuture = MediaController.Builder(context, sessionToken).buildAsync()
        onDispose { MediaController.releaseFuture(controllerFuture) }
    }
    val dao = remember { KazumaDatabase.getInstance(context).libraryTrackDao() }
    val playlistDao = remember { KazumaDatabase.getInstance(context).playlistDao() }
    val scope = rememberCoroutineScope()
    var tracks by remember { mutableStateOf(emptyList<LibraryTrack>()) }
    var trackName by remember { mutableStateOf("음악을 선택해 주세요") }
    var selectedUri by remember { mutableStateOf<String?>(null) }
    var nowPlayingMeta by remember { mutableStateOf(NowPlayingMeta()) }
    var isPlaying by remember { mutableStateOf(false) }
    var positionMs by remember { mutableStateOf(0L) }
    var durationMs by remember { mutableStateOf(0L) }
    var audioSessionId by remember { mutableIntStateOf(player.audioSessionId) }
    var eqEngine by remember { mutableStateOf<Equalizer?>(null) }
    var eqStatus by remember { mutableStateOf("음악을 재생하면 기기 EQ에 연결돼요") }
    var eqEnabled by remember { mutableStateOf(true) }
    var preampDb by remember { mutableFloatStateOf(0f) }
    var showEq by remember { mutableStateOf(false) }
    var lyricLines by remember { mutableStateOf(emptyList<LyricLine>()) }
    var lyricLabel by remember { mutableStateOf("LRC 가사 없음") }
    var scanStatus by remember { mutableStateOf("기기 음악 폴더를 훑어 라이브러리에 담을 수 있어요") }
    var scanning by remember { mutableStateOf(false) }
    var shuffleOn by remember { mutableStateOf(false) }
    var repeatMode by remember { mutableIntStateOf(Player.REPEAT_MODE_OFF) }
    var playbackSpeed by remember { mutableFloatStateOf(1f) }
    var sleepTimerMinutes by remember { mutableStateOf<Int?>(null) }
    var sleepRemainingMs by remember { mutableStateOf(0L) }
    var showSleepMenu by remember { mutableStateOf(false) }
    var playlists by remember { mutableStateOf(emptyList<Playlist>()) }
    var activePlaylist by remember { mutableStateOf<String?>(null) }
    var playlistTracks by remember { mutableStateOf(emptyList<PlaylistTrack>()) }
    var allPlaylistTracks by remember { mutableStateOf(emptyList<PlaylistTrack>()) }
    var addToTrack by remember { mutableStateOf<LibraryTrack?>(null) }
    var showNewPlaylistDialog by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    var m3uStatus by remember { mutableStateOf<String?>(null) }
    var pendingM3uExport by remember { mutableStateOf<Pair<String, String>?>(null) }
    val eqGains = remember { mutableStateListOf(*Array(EQ_FREQUENCIES_HZ.size) { 0f }) }
    var resumeState by remember { mutableStateOf<SavedPlaybackState?>(null) }

    /** 지금 재생 상태(대기열·위치·모드·EQ)를 "이어 듣기" 저장소에 남긴다. */
    fun savePlaybackState() {
        if (player.mediaItemCount == 0) return
        val queue = ArrayList<SavedQueueItem>()
        for (i in 0 until player.mediaItemCount) {
            val item = player.getMediaItemAt(i)
            val uri = item.localConfiguration?.uri?.toString() ?: continue
            queue.add(SavedQueueItem(uri, displayTitleOf(item) ?: "제목 없는 곡"))
        }
        if (queue.isEmpty()) return
        val currentUri = player.currentMediaItem?.localConfiguration?.uri?.toString()
        val matched = queue.indexOfFirst { it.uri == currentUri }
        val index = if (matched >= 0) matched else player.currentMediaItemIndex.coerceIn(0, queue.lastIndex)
        val position = if (player.playbackState == Player.STATE_ENDED) 0L else player.currentPosition.coerceAtLeast(0L)
        PlaybackStateStore.save(
            context,
            SavedPlaybackState(
                queue = queue,
                index = index,
                positionMs = position,
                shuffleOn = shuffleOn,
                repeatMode = repeatMode,
                playbackSpeed = playbackSpeed,
                eqEnabled = eqEnabled,
                preampDb = preampDb,
                eqGains = eqGains.toList()
            )
        )
    }

    // 앱을 새로 열면 마지막 재생 상태를 불러와 대기열·위치·설정을 그대로 되살린다.
    LaunchedEffect(Unit) {
        if (player.mediaItemCount > 0) return@LaunchedEffect
        val saved = withContext(Dispatchers.IO) { PlaybackStateStore.load(context) } ?: return@LaunchedEffect
        val index = saved.index.coerceIn(0, saved.queue.lastIndex)
        eqEnabled = saved.eqEnabled
        preampDb = saved.preampDb.coerceIn(-12f, 6f)
        if (saved.eqGains.size == eqGains.size) saved.eqGains.forEachIndexed { i, gain -> eqGains[i] = gain.coerceIn(-12f, 12f) }
        shuffleOn = saved.shuffleOn
        repeatMode = saved.repeatMode
        playbackSpeed = saved.playbackSpeed
        val items = saved.queue.map { mediaItemFor(it.uri, it.title) }
        player.setMediaItems(items, index, saved.positionMs)
        player.prepare()
        selectedUri = saved.queue[index].uri
        trackName = saved.queue[index].title
        resumeState = saved
    }
    LaunchedEffect(isPlaying) { if (isPlaying) resumeState = null }

    LaunchedEffect(dao) { dao.observeAll().collect { tracks = it } }
    LaunchedEffect(playlistDao) { playlistDao.observePlaylists().collect { playlists = it } }
    LaunchedEffect(playlistDao) { playlistDao.observeAllTracks().collect { allPlaylistTracks = it } }
    LaunchedEffect(playlistDao, activePlaylist) {
        val name = activePlaylist
        if (name == null) {
            playlistTracks = emptyList()
            return@LaunchedEffect
        }
        playlistDao.observeTracks(name).collect { playlistTracks = it }
    }
    LaunchedEffect(selectedUri) {
        val uri = selectedUri
        if (uri == null) {
            nowPlayingMeta = NowPlayingMeta()
            return@LaunchedEffect
        }
        nowPlayingMeta = withContext(Dispatchers.IO) {
            runCatching { AlbumArtLoader.load(context, uri) }.getOrDefault(NowPlayingMeta())
        }
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (!playing) savePlaybackState()
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    durationMs = player.duration.coerceAtLeast(0L)
                    audioSessionId = player.audioSessionId
                }
                if (playbackState == Player.STATE_ENDED) savePlaybackState()
            }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val uri = mediaItem?.localConfiguration?.uri?.toString()
                selectedUri = uri
                val title = tracks.firstOrNull { it.uri == uri }?.title
                    ?: mediaItem?.let { displayTitleOf(it) }
                if (title != null) trackName = title
                savePlaybackState()
            }
        }
        player.addListener(listener)
        onDispose {
            savePlaybackState()
            player.removeListener(listener)
        }
    }
    DisposableEffect(audioSessionId, dspReady) {
        if (dspReady) {
            eqEngine = null
            eqStatus = "Rust DSP 코어가 10밴드 EQ를 처리해요 · 재생 중 실시간"
            onDispose { }
        } else {
            val created = if (audioSessionId != 0) runCatching { Equalizer(0, audioSessionId) }.getOrNull() else null
            eqEngine = created
            eqStatus = when {
                audioSessionId == 0 -> "음악을 재생하면 기기 EQ에 연결돼요"
                created != null -> "기기 오디오 EQ 연결됨 · ${created.numberOfBands}개 실제 밴드"
                else -> "이 기기에서 오디오 EQ를 사용할 수 없어요"
            }
            onDispose {
                created?.release()
                if (eqEngine === created) eqEngine = null
            }
        }
    }
    LaunchedEffect(dspProcessor, eqEnabled, preampDb, eqGains.toList()) {
        dspProcessor.updateEq(eqGains.toList().toFloatArray(), preampDb, eqEnabled)
    }
    LaunchedEffect(eqEngine, eqEnabled, eqGains.toList()) {
        val engine = eqEngine ?: return@LaunchedEffect
        runCatching {
            engine.setEnabled(eqEnabled)
            if (eqEnabled) {
                val range = engine.getBandLevelRange()
                val nativeBandCount = engine.numberOfBands.toInt()
                for (nativeBand in 0 until nativeBandCount) {
                    val mapped = EQ_FREQUENCIES_HZ.indices.filter { index -> nearestNativeBand(engine, EQ_FREQUENCIES_HZ[index]) == nativeBand }
                    val gainDb = if (mapped.isEmpty()) 0f else mapped.map { eqGains[it] }.average().toFloat()
                    val level = (gainDb * 100f).roundToInt().coerceIn(range[0].toInt(), range[1].toInt())
                    engine.setBandLevel(nativeBand.toShort(), level.toShort())
                }
            }
        }.onFailure { eqStatus = "기기 EQ 설정을 적용하지 못했어요" }
    }
    LaunchedEffect(player, shuffleOn) { player.shuffleModeEnabled = shuffleOn }
    LaunchedEffect(player, repeatMode) { player.repeatMode = repeatMode }
    LaunchedEffect(player, playbackSpeed) { player.setPlaybackSpeed(playbackSpeed) }
    LaunchedEffect(sleepTimerMinutes) {
        val minutes = sleepTimerMinutes
        if (minutes == null) {
            sleepRemainingMs = 0L
            return@LaunchedEffect
        }
        var remaining = minutes * 60_000L
        sleepRemainingMs = remaining
        while (remaining > 0L) {
            delay(1000L)
            remaining -= 1000L
            sleepRemainingMs = remaining
        }
        player.pause()
        sleepTimerMinutes = null
    }
    LaunchedEffect(player) {
        var tick = 0
        while (true) {
            positionMs = player.currentPosition.coerceAtLeast(0L)
            if (player.duration > 0L) durationMs = player.duration
            tick++
            // 재생 중에는 5초마다, 그 밖에는 바뀐 게 있을 때만 이어 듣기 상태를 남긴다.
            if (tick % 10 == 0 && player.mediaItemCount > 0 && player.playbackState != Player.STATE_IDLE) savePlaybackState()
            delay(500)
        }
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    fun playTrack(track: LibraryTrack, queue: List<LibraryTrack> = tracks) {
        val playQueue = queue.ifEmpty { listOf(track) }
        val startIndex = playQueue.indexOfFirst { it.uri == track.uri }.coerceAtLeast(0)
        selectedUri = track.uri
        trackName = track.title
        player.setMediaItems(playQueue.map { mediaItemFor(it.uri, it.title) }, startIndex, 0L)
        player.prepare()
        player.play()
        askNotificationPermission()
    }
    fun playlistAsTracks(items: List<PlaylistTrack>): List<LibraryTrack> = items.map { LibraryTrack(uri = it.uri, title = it.title) }
    fun scanDeviceMusic() {
        if (scanning) return
        scanning = true
        scanStatus = "기기 음악을 찾는 중…"
        scope.launch {
            val found = withContext(Dispatchers.IO) { runCatching { DeviceMusicScanner.scan(context) }.getOrNull() }
            if (found == null) {
                scanStatus = "기기 음악 목록을 읽지 못했어요"
            } else {
                withContext(Dispatchers.IO) { found.forEach { dao.upsert(it.toLibraryTrack()) } }
                scanStatus = if (found.isEmpty()) "기기에 조건에 맞는 음악 파일이 없어요"
                else "기기에서 ${found.size}곡을 찾아 라이브러리에 담았어요"
            }
            scanning = false
        }
    }
    val scanPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted: Boolean ->
        if (granted) scanDeviceMusic() else scanStatus = "음악 파일 접근 권한을 허용해야 스캔할 수 있어요"
    }
    val musicPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            val title = uri.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "선택한 음악"
            selectedUri = uri.toString()
            trackName = title
            player.setMediaItem(mediaItemFor(uri.toString(), title))
            player.prepare()
            player.play()
            askNotificationPermission()
            scope.launch(Dispatchers.IO) { dao.upsert(LibraryTrack(uri.toString(), title)) }
        }
    }
    val lyricPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            val name = uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "가사"
            scope.launch {
                val loaded = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }?.let { LrcParser.parse(LrcParser.decodeText(it)) }
                    }.getOrNull().orEmpty()
                }
                lyricLines = loaded
                lyricLabel = if (loaded.isEmpty()) "$name · 타임코드 가사가 없어요" else "$name · ${loaded.size}줄"
            }
        }
    }
    val m3uImportPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            val fileName = uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':')?.takeIf { it.isNotBlank() } ?: "가져온 재생목록.m3u"
            m3uStatus = "M3U를 읽는 중…"
            scope.launch {
                val entries = withContext(Dispatchers.IO) {
                    runCatching { context.contentResolver.openInputStream(uri)?.use { M3uCodec.parse(M3uCodec.decodeText(it.readBytes())) } }.getOrNull()
                }
                if (entries == null) {
                    m3uStatus = "M3U 파일을 읽지 못했어요"
                    return@launch
                }
                if (entries.isEmpty()) {
                    m3uStatus = "M3U 파일에서 곡을 찾지 못했어요"
                    return@launch
                }
                val baseName = fileName.substringBeforeLast('.').trim().ifBlank { "가져온 재생목록" }
                val taken = playlists.map { it.name }.toSet()
                var targetName = baseName
                var suffix = 2
                while (targetName in taken) {
                    targetName = "$baseName ($suffix)"
                    suffix++
                }
                withContext(Dispatchers.IO) {
                    playlistDao.insertPlaylist(Playlist(name = targetName))
                    entries.forEach { entry ->
                        val trackUri = M3uCodec.toTrackUri(entry.location)
                        playlistDao.addTrack(PlaylistTrack(playlistName = targetName, uri = trackUri, title = entry.title))
                        dao.upsert(LibraryTrack(uri = trackUri, title = entry.title, durationMs = entry.durationMs))
                    }
                }
                activePlaylist = targetName
                m3uStatus = "M3U에서 ${entries.size}곡을 '$targetName' 재생목록으로 가져왔어요"
            }
        }
    }
    val m3uExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/x-mpegurl")) { uri: Uri? ->
        val pending = pendingM3uExport
        pendingM3uExport = null
        if (uri != null && pending != null) {
            val saved = runCatching {
                val stream = context.contentResolver.openOutputStream(uri) ?: return@runCatching false
                stream.use { it.write(pending.second.toByteArray(Charsets.UTF_8)) }
                true
            }.getOrDefault(false)
            m3uStatus = if (saved) "M3U 파일을 저장했어요 · ${pending.first}" else "M3U 파일을 저장하지 못했어요"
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
                val art = nowPlayingMeta.albumArt
                if (art != null) {
                    Image(bitmap = art.asImageBitmap(), contentDescription = "앨범 아트", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else {
                    Icon(Icons.Default.MusicNote, contentDescription = null, tint = cyan, modifier = Modifier.size(76.dp))
                }
            }
            Spacer(Modifier.height(14.dp))
            Text(trackName, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(nowPlayingMeta.creditLine ?: if (player.mediaItemCount > 0) "기기에서 선택한 오디오" else "로컬 음악 플레이어", color = muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val resume = resumeState
            if (resume != null) {
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("이어 듣기", color = cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text("${formatTime(resume.positionMs)}부터 · ${resume.queue.size}곡 대기열", color = muted, fontSize = 11.sp)
                    }
                    TextButton(onClick = { resumeState = null; player.seekTo(0L); player.play(); askNotificationPermission() }) { Text("처음부터", color = muted, fontSize = 12.sp) }
                    TextButton(onClick = { resumeState = null; player.play(); askNotificationPermission() }) { Text("이어 듣기 ▶", color = cyan, fontSize = 12.sp) }
                }
            }
            Slider(value = progress, onValueChange = { value -> if (durationMs > 0L) player.seekTo((value * durationMs).toLong()) }, enabled = durationMs > 0L, colors = SliderDefaults.colors(thumbColor = cyan, activeTrackColor = cyan, inactiveTrackColor = Color(0xFF27313D)))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatTime(positionMs), color = muted, fontSize = 12.sp)
                Text(formatTime(durationMs), color = muted, fontSize = 12.sp)
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("10밴드 이퀄라이저", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { showEq = !showEq }) { Text(if (showEq) "접기" else "조절", color = cyan) }
                    Switch(checked = eqEnabled, onCheckedChange = { eqEnabled = it })
                }
            }
            Text(eqStatus, color = muted, fontSize = 11.sp, modifier = Modifier.fillMaxWidth())
            Text(dspStatus, color = muted, fontSize = 11.sp, modifier = Modifier.fillMaxWidth())
            SpectrumVisualizerPanel(audioSessionId = audioSessionId, isPlaying = isPlaying)
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("싱크 가사 (LRC)", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text(lyricLabel, color = muted, fontSize = 11.sp)
                }
                TextButton(onClick = { lyricPicker.launch(arrayOf("text/*", "application/octet-stream")) }) {
                    Text("가사 불러오기", color = cyan, fontSize = 12.sp)
                }
            }
            if (lyricLines.isNotEmpty()) {
                Box(Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF0B1119))) {
                    LyricsPanel(lines = lyricLines, positionMs = positionMs, modifier = Modifier.fillMaxSize())
                }
            }
            if (showEq) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 2.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EQ_FREQUENCIES_HZ.forEachIndexed { index, frequency ->
                        Column(Modifier.width(72.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(formatFrequency(frequency), color = cyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Slider(value = eqGains[index], onValueChange = { eqGains[index] = it }, valueRange = -12f..12f, steps = 23, enabled = eqEnabled && (eqEngine != null || dspReady), modifier = Modifier.width(72.dp))
                            Text("${eqGains[index].roundToInt()} dB", color = muted, fontSize = 10.sp)
                        }
                    }
                    Column(Modifier.width(72.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("프리앰프", color = cyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Slider(value = preampDb, onValueChange = { preampDb = it }, valueRange = -12f..6f, steps = 17, enabled = eqEnabled && dspReady, modifier = Modifier.width(72.dp))
                        Text("${preampDb.roundToInt()} dB", color = muted, fontSize = 10.sp)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Text("내 음악 라이브러리", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text(scanStatus, color = muted, fontSize = 11.sp)
                }
                Text("${tracks.size}곡", color = muted, fontSize = 12.sp)
                TextButton(onClick = {
                    val permission = DeviceMusicScanner.requiredPermission()
                    if (ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED) scanDeviceMusic()
                    else scanPermissionLauncher.launch(permission)
                }, enabled = !scanning) { Text(if (scanning) "찾는 중…" else "기기 음악 스캔", color = cyan, fontSize = 12.sp) }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                PlaylistChip(label = "전체 라이브러리", selected = activePlaylist == null) { activePlaylist = null }
                playlists.forEach { playlist ->
                    PlaylistChip(label = playlist.name, selected = activePlaylist == playlist.name) {
                        activePlaylist = if (activePlaylist == playlist.name) null else playlist.name
                    }
                }
                TextButton(onClick = { newPlaylistName = ""; showNewPlaylistDialog = true }) { Text("+ 새 재생목록", color = cyan, fontSize = 12.sp) }
            }
            if (activePlaylist != null) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("재생목록 · ${playlistTracks.size}곡", color = muted, fontSize = 11.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = { val queue = playlistAsTracks(playlistTracks); if (queue.isNotEmpty()) playTrack(queue.first(), queue) }) { Text("전체 재생", color = cyan, fontSize = 12.sp) }
                    TextButton(onClick = {
                        val name = activePlaylist ?: return@TextButton
                        scope.launch(Dispatchers.IO) { playlistDao.clearTracks(name); playlistDao.deletePlaylist(name) }
                        activePlaylist = null
                    }) { Text("재생목록 삭제", color = muted, fontSize = 12.sp) }
                }
            }
            val visibleTracks = if (activePlaylist == null) tracks else playlistAsTracks(playlistTracks)
            fun exportVisibleM3u() {
                val list = visibleTracks
                if (list.isEmpty()) {
                    m3uStatus = "내보낼 곡이 없어요"
                    return
                }
                val libraryByUri = tracks.associateBy { it.uri }
                val label = activePlaylist ?: "KAZUMA 라이브러리"
                val fileName = label.replace(Regex("[/\\\\:*?\"<>|]"), "_").trim().ifBlank { "KAZUMA" } + ".m3u"
                val entries = list.map { track ->
                    val duration = track.durationMs.takeIf { it > 0L } ?: libraryByUri[track.uri]?.durationMs ?: 0L
                    M3uEntry(location = track.uri, title = track.title, durationMs = duration)
                }
                pendingM3uExport = fileName to M3uCodec.write(entries)
                m3uExportLauncher.launch(fileName)
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { m3uImportPicker.launch(arrayOf("*/*")) }) { Text("M3U 가져오기", color = cyan, fontSize = 12.sp) }
                Text("·", color = muted, fontSize = 12.sp)
                TextButton(onClick = { exportVisibleM3u() }, enabled = visibleTracks.isNotEmpty()) {
                    Text(if (activePlaylist == null) "라이브러리 M3U 내보내기" else "이 재생목록 M3U 내보내기", color = if (visibleTracks.isEmpty()) muted else cyan, fontSize = 12.sp)
                }
                val status = m3uStatus
                if (status != null) Text(status, color = muted, fontSize = 11.sp, modifier = Modifier.padding(start = 6.dp))
            }
            if (activePlaylist == null && visibleTracks.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("음악을 추가하면 다음에도 여기서 바로 재생할 수 있어요.", color = muted, fontSize = 12.sp)
                }
            } else if (visibleTracks.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("이 재생목록은 비어 있어요. 라이브러리에서 곡 옆 버튼으로 담아 보세요.", color = muted, fontSize = 12.sp)
                }
            } else {
                LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(visibleTracks, key = { it.uri }) { track ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (track.uri == selectedUri) Color(0xFF172432) else Color.Transparent).clickable { playTrack(track, visibleTracks) }.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.MusicNote, contentDescription = null, tint = if (track.uri == selectedUri) cyan else muted, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(track.title, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            if (activePlaylist == null) {
                                IconButton(onClick = { newPlaylistName = ""; addToTrack = track }, modifier = Modifier.size(36.dp)) {
                                    Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = "${track.title} 재생목록에 담기", tint = cyan, modifier = Modifier.size(20.dp))
                                }
                            }
                            IconButton(onClick = {
                                val name = activePlaylist
                                scope.launch(Dispatchers.IO) {
                                    if (name == null) dao.delete(track.uri) else playlistDao.removeTrack(name, track.uri)
                                }
                            }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Default.Delete, contentDescription = if (activePlaylist == null) "${track.title} 삭제" else "${track.title} 재생목록에서 빼기", tint = muted, modifier = Modifier.size(18.dp))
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
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                IconButton(onClick = { shuffleOn = !shuffleOn }) {
                    Icon(Icons.Default.Shuffle, contentDescription = if (shuffleOn) "셔플 끄기" else "셔플 켜기", tint = if (shuffleOn) cyan else muted)
                }
                IconButton(onClick = { player.seekToPreviousMediaItem() }, enabled = player.hasPreviousMediaItem()) {
                    Icon(Icons.Default.SkipPrevious, contentDescription = "이전 곡", tint = if (player.hasPreviousMediaItem()) Color.White else muted, modifier = Modifier.size(34.dp))
                }
                FilledIconButton(onClick = {
                    if (player.isPlaying) player.pause()
                    else if (player.mediaItemCount > 0) {
                        player.play()
                        askNotificationPermission()
                    }
                }, modifier = Modifier.size(64.dp), shape = CircleShape, colors = IconButtonDefaults.filledIconButtonColors(containerColor = cyan, contentColor = Color.Black)) {
                    Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, contentDescription = if (isPlaying) "일시정지" else "재생", modifier = Modifier.size(38.dp))
                }
                IconButton(onClick = { player.seekToNextMediaItem() }, enabled = player.hasNextMediaItem()) {
                    Icon(Icons.Default.SkipNext, contentDescription = "다음 곡", tint = if (player.hasNextMediaItem()) Color.White else muted, modifier = Modifier.size(34.dp))
                }
                IconButton(onClick = {
                    repeatMode = when (repeatMode) {
                        Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                        Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                        else -> Player.REPEAT_MODE_OFF
                    }
                }) {
                    Icon(if (repeatMode == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat, contentDescription = when (repeatMode) { Player.REPEAT_MODE_ONE -> "한 곡 반복" ; Player.REPEAT_MODE_ALL -> "전체 반복" ; else -> "반복 끄기" }, tint = if (repeatMode == Player.REPEAT_MODE_OFF) muted else cyan)
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                TextButton(onClick = { playbackSpeed = nextPlaybackSpeed(playbackSpeed) }) {
                    Text("재생 속도 ${formatSpeed(playbackSpeed)}", color = if (abs(playbackSpeed - 1f) > 0.001f) cyan else muted, fontSize = 12.sp)
                }
                Text("·", color = muted, fontSize = 12.sp)
                TextButton(onClick = { showSleepMenu = !showSleepMenu }) {
                    val label = if (sleepTimerMinutes != null) "취침 타이머 ${formatTime(sleepRemainingMs)} 남음" else "취침 타이머"
                    Text(label, color = if (sleepTimerMinutes != null) cyan else muted, fontSize = 12.sp)
                }
            }
            if (showSleepMenu) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    listOf(15, 30, 60).forEach { minutes ->
                        TextButton(onClick = { sleepTimerMinutes = minutes; showSleepMenu = false }) {
                            Text("${minutes}분 후 정지", color = cyan, fontSize = 12.sp)
                        }
                    }
                    if (sleepTimerMinutes != null) {
                        TextButton(onClick = { sleepTimerMinutes = null; showSleepMenu = false }) {
                            Text("타이머 끄기", color = muted, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
        if (showNewPlaylistDialog) {
            AlertDialog(
                onDismissRequest = { showNewPlaylistDialog = false },
                containerColor = Color(0xFF121720),
                title = { Text("새 재생목록", color = Color.White, fontWeight = FontWeight.Bold) },
                text = {
                    OutlinedTextField(value = newPlaylistName, onValueChange = { newPlaylistName = it }, label = { Text("재생목록 이름") }, singleLine = true)
                },
                confirmButton = {
                    TextButton(onClick = {
                        val name = newPlaylistName.trim()
                        if (name.isNotEmpty()) {
                            scope.launch(Dispatchers.IO) { playlistDao.insertPlaylist(Playlist(name = name)) }
                            activePlaylist = name
                        }
                        showNewPlaylistDialog = false
                    }) { Text("만들기", color = cyan) }
                },
                dismissButton = { TextButton(onClick = { showNewPlaylistDialog = false }) { Text("취소", color = muted) } }
            )
        }
        val addTarget = addToTrack
        if (addTarget != null) {
            AlertDialog(
                onDismissRequest = { addToTrack = null },
                containerColor = Color(0xFF121720),
                title = { Text("재생목록에 담기", color = Color.White, fontWeight = FontWeight.Bold) },
                text = {
                    Column(Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState())) {
                        Text(addTarget.title, color = muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(value = newPlaylistName, onValueChange = { newPlaylistName = it }, label = { Text("새 재생목록 이름") }, singleLine = true)
                        TextButton(onClick = {
                            val name = newPlaylistName.trim()
                            if (name.isEmpty()) return@TextButton
                            scope.launch(Dispatchers.IO) {
                                playlistDao.insertPlaylist(Playlist(name = name))
                                playlistDao.addTrack(PlaylistTrack(playlistName = name, uri = addTarget.uri, title = addTarget.title))
                            }
                            newPlaylistName = ""
                            addToTrack = null
                        }) { Text("만들고 담기", color = cyan, fontSize = 12.sp) }
                        Spacer(Modifier.height(4.dp))
                        if (playlists.isEmpty()) {
                            Text("아직 재생목록이 없어요. 위에서 새로 만들어 보세요.", color = muted, fontSize = 12.sp)
                        }
                        playlists.forEach { playlist ->
                            val included = allPlaylistTracks.any { it.playlistName == playlist.name && it.uri == addTarget.uri }
                            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(playlist.name, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                TextButton(onClick = {
                                    scope.launch(Dispatchers.IO) {
                                        if (included) playlistDao.removeTrack(playlist.name, addTarget.uri)
                                        else playlistDao.addTrack(PlaylistTrack(playlistName = playlist.name, uri = addTarget.uri, title = addTarget.title))
                                    }
                                }) { Text(if (included) "빼기" else "담기", color = if (included) muted else cyan, fontSize = 12.sp) }
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { addToTrack = null }) { Text("닫기", color = cyan) } }
            )
        }
    }
}

@Composable
private fun PlaylistChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(if (selected) Color(0xFF00D9FF) else Color(0xFF172432)).clickable { onClick() }.padding(horizontal = 14.dp, vertical = 7.dp)
    ) {
        Text(label, color = if (selected) Color.Black else Color(0xFFCFE8F5), fontSize = 12.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
    }
}

/** 알림·잠금 화면에 곡 제목과 아티스트가 보이도록 MediaMetadata 를 붙인 재생 항목. */
private fun mediaItemFor(uri: String, title: String): MediaItem {
    val separator = title.indexOf(" · ")
    val metadata = MediaMetadata.Builder().setTitle(if (separator > 0) title.substring(0, separator) else title)
    if (separator > 0) metadata.setArtist(title.substring(separator + 3))
    return MediaItem.Builder()
        .setUri(Uri.parse(uri))
        .setMediaMetadata(metadata.build())
        .build()
}

/** 재생 항목에서 표시용 제목을 되살린다. 아티스트가 있으면 "제목 · 아티스트" 꼴로. */
private fun displayTitleOf(item: MediaItem): String? {
    val title = item.mediaMetadata.title?.toString()?.takeIf { it.isNotBlank() } ?: return null
    val artist = item.mediaMetadata.artist?.toString()?.takeIf { it.isNotBlank() }
    return if (artist != null) "$title · $artist" else title
}

private fun nearestNativeBand(equalizer: Equalizer, targetHz: Int): Int? {
    val count = equalizer.numberOfBands.toInt()
    if (count <= 0) return null
    return (0 until count).minByOrNull { band ->
        val centerHz = (equalizer.getCenterFreq(band.toShort()) / 1000.0).coerceAtLeast(1.0)
        abs(ln(centerHz / targetHz.toDouble()))
    }
}

private val PLAYBACK_SPEEDS = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

private fun nextPlaybackSpeed(current: Float): Float {
    val index = PLAYBACK_SPEEDS.indexOfFirst { abs(it - current) < 0.001f }
    return PLAYBACK_SPEEDS[(index + 1).mod(PLAYBACK_SPEEDS.size)]
}

private fun formatSpeed(speed: Float): String {
    val text = if (abs(speed * 10 - (speed * 10).roundToInt()) < 0.05f) "%.1f".format(speed) else "%.2f".format(speed)
    return "${text}x"
}

private fun formatFrequency(frequencyHz: Int): String = if (frequencyHz >= 1000) "${frequencyHz / 1000}k" else frequencyHz.toString()

private fun formatTime(milliseconds: Long): String {
    val totalSeconds = milliseconds.coerceAtLeast(0L) / 1000L
    return "%d:%02d".format(totalSeconds / 60L, totalSeconds % 60L)
}
