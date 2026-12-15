package com.example.clipstack.feature.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.clipstack.common.ui.theme.LocalClipStackColors
import com.example.clipstack.common.ui.theme.Violet
import com.example.clipstack.core.renderer.EditorEngine

@Composable
fun AudioScreen(
    videoEngine: EditorEngine,
    onBack: () -> Unit,
    onPickBackgroundMusic: () -> Unit = {},
) {
    val colors = LocalClipStackColors.current
    val initialVolume = remember { videoEngine.getVolume() }
    var volume by remember { mutableFloatStateOf(if (initialVolume > 0f) initialVolume else 1f) }
    var isMuted by remember { mutableStateOf(initialVolume == 0f) }
    var hasBgMusic by remember { mutableStateOf(videoEngine.hasBackgroundMusic()) }
    var bgVolume by remember { mutableFloatStateOf(videoEngine.getBackgroundMusicVolume()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
            .statusBarsPadding()
            .padding(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())
            .padding(horizontal = 20.dp),
    ) {
        // Top bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(colors.s2)
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = colors.tx, modifier = Modifier.size(18.dp))
            }
            Text("Audio", color = colors.tx, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }

        Spacer(Modifier.height(24.dp))

        // Volume section
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = colors.s1,
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Violet.copy(alpha = 0.15f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                if (isMuted) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                                "Volume",
                                tint = Violet,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Column {
                            Text("Master Volume", color = colors.tx, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text(
                                text = if (isMuted) "Muted" else "${(volume * 100).toInt()}%",
                                color = colors.mu,
                                fontSize = 12.sp,
                            )
                        }
                    }
                    Switch(
                        checked = !isMuted,
                        onCheckedChange = {
                            isMuted = !it
                            videoEngine.setVolume(if (isMuted) 0f else volume)
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Violet,
                            checkedTrackColor = Violet.copy(alpha = 0.3f),
                        ),
                    )
                }

                Spacer(Modifier.height(16.dp))

                Slider(
                    value = volume,
                    onValueChange = {
                        volume = it
                        if (!isMuted) videoEngine.setVolume(it)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = SliderDefaults.colors(
                        thumbColor = Violet,
                        activeTrackColor = Violet,
                        inactiveTrackColor = colors.s3,
                    ),
                )
            }
        }

        Spacer(Modifier.height(20.dp))

        // Background Music section
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = colors.s1,
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (hasBgMusic) Violet.copy(alpha = 0.15f) else colors.s2),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Default.MusicNote, "Music",
                            tint = if (hasBgMusic) Violet else colors.mu,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Background Music",
                            color = colors.tx,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp
                        )
                        Text(
                            if (hasBgMusic) "Track loaded" else "Add background audio track",
                            color = colors.mu,
                            fontSize = 12.sp
                        )
                    }
                    if (hasBgMusic) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0xFFFF5252).copy(alpha = 0.15f),
                            modifier = Modifier.clickable {
                                videoEngine.removeBackgroundMusic()
                                hasBgMusic = false
                            },
                        ) {
                            Text(
                                "Remove",
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                color = Color(0xFFFF5252),
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.sp,
                            )
                        }
                    } else {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Violet.copy(alpha = 0.15f),
                            modifier = Modifier.clickable { onPickBackgroundMusic() },
                        ) {
                            Text(
                                "Add",
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                color = Violet,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.sp,
                            )
                        }
                    }
                }

                // Volume slider for bg music (shown when a track is loaded)
                if (hasBgMusic) {
                    Spacer(Modifier.height(16.dp))
                    Text(
                        "Music Volume · ${(bgVolume * 100).toInt()}%",
                        color = colors.mu,
                        fontSize = 12.sp
                    )
                    Spacer(Modifier.height(4.dp))
                    Slider(
                        value = bgVolume,
                        onValueChange = {
                            bgVolume = it
                            videoEngine.setBackgroundMusicVolume(it)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = SliderDefaults.colors(
                            thumbColor = Violet,
                            activeTrackColor = Violet,
                            inactiveTrackColor = colors.s3,
                        ),
                    )
                }
            }
        }

        Spacer(Modifier.height(20.dp))

        // Audio info
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = colors.s1,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Audio Info", color = colors.tx, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Format", color = colors.mu, fontSize = 12.sp)
                    Text("AAC", color = colors.tx, fontSize = 12.sp)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Sample Rate", color = colors.mu, fontSize = 12.sp)
                    Text("44100 Hz", color = colors.tx, fontSize = 12.sp)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Channels", color = colors.mu, fontSize = 12.sp)
                    Text("Stereo", color = colors.tx, fontSize = 12.sp)
                }
            }
        }
    }
}
