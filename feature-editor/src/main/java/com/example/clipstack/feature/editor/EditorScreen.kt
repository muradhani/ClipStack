package com.example.clipstack.feature.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.clipstack.common.ui.GLView
import com.example.clipstack.core.renderer.VideoEngine

@Composable
fun EditorScreen(
    videoEngine: VideoEngine,
    onBack: () -> Unit,
    onExport: () -> Unit,
) {
    Scaffold(
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Text(
                    text = "Morning Vlog.mp4",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Button(
                    onClick = onExport,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Text("Save")
                }
            }
        },
        bottomBar = {
            EditorBottomBar()
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
                .background(Color(0xFFF2F2F7))
        ) {
            // Video Preview Area
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1.5f)
                    .padding(16.dp)
                    .background(Color.Black, RoundedCornerShape(32.dp)),
                contentAlignment = Alignment.Center
            ) {
                GLView(engine = videoEngine)
                
                // Play/Pause Overlay
                IconButton(
                    onClick = { /* Toggle play */ },
                    modifier = Modifier
                        .size(64.dp)
                        .background(Color.White.copy(alpha = 0.2f), RoundedCornerShape(32.dp))
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = "Play", tint = Color.White, modifier = Modifier.size(32.dp))
                }
            }

            // Timeline Area
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(Color.White, RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
                    .padding(24.dp)
            ) {
                Column {
                    // Seek bar placeholder
                    LinearProgressIndicator(
                        progress = { 0.35f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = Color.LightGray
                    )
                    
                    Spacer(modifier = Modifier.height(24.dp))
                    
                    // Tracks placeholder
                    TimelineTrack(name = "MAIN VIDEO", color = Color(0xFF7B61FF))
                    Spacer(modifier = Modifier.height(8.dp))
                    TimelineTrack(name = "GAMEPLAY", color = Color(0xFF4CAF50))
                    Spacer(modifier = Modifier.height(8.dp))
                    TimelineTrack(name = "SUBTITLES", color = Color(0xFFFF9800))
                }
            }
        }
    }
}

@Composable
fun TimelineTrack(name: String, color: Color) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = name,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.width(80.dp),
            color = Color.Gray
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .background(color.copy(alpha = 0.2f), RoundedCornerShape(8.dp))
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.7f)
                    .fillMaxHeight(0.8f)
                    .background(color, RoundedCornerShape(6.dp))
            )
        }
    }
}

@Composable
fun EditorBottomBar() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = Color.White,
        tonalElevation = 8.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            ToolButton(Icons.Default.Layers, "Layout")
            ToolButton(Icons.Default.Videocam, "Gameplay")
            ToolButton(Icons.Default.TextFields, "Subtitles")
            ToolButton(Icons.Default.MusicNote, "Audio")
            ToolButton(Icons.Default.FileDownload, "Export", isPrimary = true)
        }
    }
}

@Composable
fun ToolButton(icon: ImageVector, label: String, isPrimary: Boolean = false) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .background(
                    if (isPrimary) Color(0xFF7B61FF) else Color.Transparent,
                    RoundedCornerShape(12.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                icon, 
                contentDescription = label,
                tint = if (isPrimary) Color.White else Color.Black
            )
        }
        Text(text = label, style = MaterialTheme.typography.labelMedium)
    }
}
