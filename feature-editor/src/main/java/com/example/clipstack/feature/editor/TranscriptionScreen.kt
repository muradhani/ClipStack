package com.example.clipstack.feature.editor

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.os.IBinder
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.clipstack.common.ui.theme.Cyan
import com.example.clipstack.common.ui.theme.Green
import com.example.clipstack.common.ui.theme.LocalClipStackColors
import com.example.clipstack.common.ui.theme.Violet
import com.example.clipstack.core.renderer.VideoEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

@Composable
fun TranscriptionScreen(
    videoEngine: VideoEngine,
    videoUri: Uri?,
    onBack: () -> Unit,
    onApplySubtitles: (List<TranscriptSegment>) -> Unit,
) {
    val colors = LocalClipStackColors.current
    val context = LocalContext.current

    var service by remember { mutableStateOf<TranscriptionService?>(null) }
    val transcriptionState by (service?.getTranscriptionState() ?: MutableStateFlow(TranscriptionState.Idle)).collectAsState()

    val segments = remember { mutableStateListOf<TranscriptSegment>() }
    var editingIndex by remember { mutableStateOf(-1) }
    var editText by remember { mutableStateOf("") }
    var selectedLanguage by remember { mutableStateOf(TranscriptLanguage.AUTO) }

    // Handle service connection
    DisposableEffect(context) {
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                service = (binder as? TranscriptionService.LocalBinder)?.getService()
            }
            override fun onServiceDisconnected(name: ComponentName?) {
                service = null
            }
        }
        val intent = Intent(context, TranscriptionService::class.java)
        context.bindService(intent, connection, Context.BIND_AUTO_CREATE)
        onDispose {
            context.unbindService(connection)
        }
    }

    // Update segments when transcription succeeds
    if (transcriptionState is TranscriptionState.Success && segments.isEmpty()) {
        val newSegments = (transcriptionState as TranscriptionState.Success).segments
        segments.addAll(newSegments)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
            .statusBarsPadding()
            .navigationBarsPadding()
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
            Text("AI Subtitles", color = colors.tx, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Spacer(Modifier.weight(1f))
            if (segments.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = Green,
                    modifier = Modifier.clickable { onApplySubtitles(segments.toList()) },
                ) {
                    Text(
                        "Apply",
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp,
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        // Status card
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = colors.s1,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    Icons.Default.AutoAwesome,
                    "AI",
                    tint = Violet,
                    modifier = Modifier.size(32.dp),
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    "On-Device Transcription",
                    color = colors.tx,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                )
                Spacer(Modifier.height(4.dp))
                
                val statusText = when (val s = transcriptionState) {
                    is TranscriptionState.Idle -> "Select language and tap 'Generate'"
                    is TranscriptionState.Processing -> s.status
                    is TranscriptionState.Success -> "${s.segments.size} segments generated"
                    is TranscriptionState.Error -> "Error: ${s.message}"
                }
                
                Text(statusText, color = colors.mu, fontSize = 12.sp)

                if (transcriptionState is TranscriptionState.Processing) {
                    val progress = (transcriptionState as TranscriptionState.Processing).progress
                    Spacer(Modifier.height(16.dp))
                    LinearProgressIndicator(
                        progress = { progress.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(4.dp)),
                        color = Violet,
                        trackColor = colors.s3,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "${(progress * 100).toInt()}%",
                        color = Violet,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }

                if (transcriptionState is TranscriptionState.Idle && segments.isEmpty()) {
                    Spacer(Modifier.height(16.dp))

                    // Language selector
                    Text("Language", color = colors.mu, fontSize = 12.sp)
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TranscriptLanguage.entries.filter { !it.name.startsWith("DETECTION") }.forEach { lang ->
                            val isSelected = selectedLanguage == lang
                            val isDownloaded = remember(lang) { isModelDownloaded(context, lang) }
                            
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (isSelected) Violet else colors.s2,
                                modifier = Modifier.clickable { selectedLanguage = lang },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        lang.label,
                                        color = if (isSelected) Color.White else colors.tx,
                                        fontSize = 12.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                        maxLines = 1,
                                    )
                                    if (isDownloaded && lang != TranscriptLanguage.AUTO) {
                                        Icon(
                                            Icons.Default.Check,
                                            contentDescription = "Downloaded",
                                            tint = if (isSelected) Color.White else Green,
                                            modifier = Modifier.size(12.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = {
                            if (videoUri == null) return@Button
                            TranscriptionService.start(context, videoUri, selectedLanguage)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Violet),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(Icons.Default.AutoAwesome, "Generate", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Generate from Video", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        Spacer(Modifier.height(20.dp))

        // Transcript segments list
        if (segments.isNotEmpty()) {
            Text(
                "Transcript (${segments.size} segments)",
                color = colors.tx,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
            )
            Spacer(Modifier.height(8.dp))

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(segments) { index, segment ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = colors.s1,
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    "${formatTime(segment.startMs)} → ${formatTime(segment.endMs)}",
                                    color = Cyan,
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(
                                        Icons.Default.Edit, "Edit",
                                        tint = colors.mu,
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clickable {
                                                editingIndex = index
                                                editText = segment.text
                                            },
                                    )
                                    Icon(
                                        Icons.Default.Delete, "Delete",
                                        tint = Color(0xFFFF5555),
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clickable { segments.removeAt(index) },
                                    )
                                }
                            }

                            Spacer(Modifier.height(6.dp))

                            if (editingIndex == index) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    TextField(
                                        value = editText,
                                        onValueChange = { editText = it },
                                        modifier = Modifier.weight(1f),
                                        colors = TextFieldDefaults.colors(
                                            focusedContainerColor = colors.s2,
                                            unfocusedContainerColor = colors.s2,
                                            focusedTextColor = colors.tx,
                                            unfocusedTextColor = colors.tx,
                                        ),
                                        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.sp),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Box(
                                        modifier = Modifier
                                            .size(32.dp)
                                            .clip(CircleShape)
                                            .background(Green)
                                            .clickable {
                                                segments[index] = segment.copy(text = editText)
                                                editingIndex = -1
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(Icons.Default.Check, "Save", tint = Color.White, modifier = Modifier.size(16.dp))
                                    }
                                }
                            } else {
                                Text(
                                    segment.text,
                                    color = colors.tx,
                                    fontSize = 13.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatTime(ms: Long): String {
    val totalSeconds = (ms / 1000).toInt().coerceAtLeast(0)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "$minutes:${seconds.toString().padStart(2, '0')}"
}
