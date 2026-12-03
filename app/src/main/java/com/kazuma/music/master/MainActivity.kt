package com.kazuma.music.master
import android.graphics.Color as AndroidColor



import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

                window.decorView.setBackgroundColor(AndroidColor.BLACK)
                window.statusBarColor = AndroidColor.BLACK
                window.navigationBarColor = AndroidColor.BLACK
        setContent {
            KazumaPlayerTheme {
                KazumaMainScreen()
            }
        }
    }
}

@Composable
fun KazumaPlayerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            background = Color.Black,
            surface = Color(0xFF0F1015),
            primary = Color(0xFF0066FF)
        ),
        content = content
    )
}

@Composable
fun KazumaMainScreen() {
    val pureBlack = Color(0xFF000000)
    val sapphireBlue = Color(0xFF0066FF)
    val cyanGlow = Color(0xFF00E5FF)
    val silverPrimary = Color(0xFFE5E7EB)
    val silverMuted = Color(0xFF888B96)
    val metalCard = Color(0xFF12141A)

    var isPlaying by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0.35f) }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = pureBlack
    ) {
        Column(
            modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp)
            .systemBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // 상단 헤더
            Row(
                modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Menu, contentDescription = "Menu", tint = silverPrimary)
                Text(
                    text = "KAZUMA MUSIC MASTER",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Black,
                    color = cyanGlow,
                    letterSpacing = 2.sp
                )
                Icon(Icons.Default.GraphicEq, contentDescription = "EQ", tint = sapphireBlue)
            }

            // 대형 앨범 플레이트
            Box(
                modifier = Modifier
                .size(300.dp)
                .clip(RoundedCornerShape(32.dp))
                .background(metalCard)
                .border(
                    1.5.dp,
                    Brush.linearGradient(listOf(Color(0xFF3E414D), Color(0xFF16171B))),
                    RoundedCornerShape(32.dp)
                ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.MusicNote,
                    contentDescription = null,
                    tint = sapphireBlue,
                    modifier = Modifier.size(110.dp)
                )
            }

            // 트랙 메타데이터
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.Start
            ) {
                Text(
                    text = "KAZUMA Master Demo Track",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Black,
                    color = silverPrimary
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Galaxy S23 Ultra • FLAC 24bit/96kHz",
                    fontSize = 14.sp,
                    color = silverMuted
                )
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    color = Color(0xFF14171F),
                    shape = RoundedCornerShape(6.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, sapphireBlue)
                ) {
                    Text(
                        text = "HI-RES AUDIO PRO",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = cyanGlow,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }

            // 탐색 슬라이더
            Column(modifier = Modifier.fillMaxWidth()) {
                Slider(
                    value = progress,
                    onValueChange = { progress = it },
                    colors = SliderDefaults.colors(
                        thumbColor = cyanGlow,
                        activeTrackColor = sapphireBlue,
                        inactiveTrackColor = Color(0xFF22242C)
                    )
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("01:24", fontSize = 12.sp, color = silverMuted)
                    Text("03:58", fontSize = 12.sp, color = silverMuted)
                }
            }

            // 재생 컨트롤 버튼
            Row(
                modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = {}) {
                    Icon(Icons.Default.Shuffle, "Shuffle", tint = silverMuted)
                }
                IconButton(onClick = {}, modifier = Modifier.size(52.dp)) {
                    Icon(Icons.Default.SkipPrevious, "Previous", tint = silverPrimary, modifier = Modifier.size(36.dp))
                }

                // 재생/일시정지 네온 버튼
                Box(
                    modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(listOf(cyanGlow, sapphireBlue))
                    ),
                    contentAlignment = Alignment.Center
                ) {
                    IconButton(
                        onClick = { isPlaying = !isPlaying },
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = "Toggle",
                            tint = Color.Black,
                            modifier = Modifier.size(38.dp)
                        )
                    }
                }

                IconButton(onClick = {}, modifier = Modifier.size(52.dp)) {
                    Icon(Icons.Default.SkipNext, "Next", tint = silverPrimary, modifier = Modifier.size(36.dp))
                }
                IconButton(onClick = {}) {
                    Icon(Icons.Default.Repeat, "Repeat", tint = silverMuted)
                }
            }
        }
    }
}
