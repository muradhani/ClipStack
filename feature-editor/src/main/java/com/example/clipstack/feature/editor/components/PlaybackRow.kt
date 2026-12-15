package com.example.clipstack.feature.editor.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.clipstack.common.ui.theme.ClipStackColors
import com.example.clipstack.common.ui.theme.DisplayFont
import com.example.clipstack.common.ui.theme.MonoFont
import com.example.clipstack.feature.editor.EditorIntent
import com.example.clipstack.feature.editor.EditorUiState

private val SnapOnDark = Color(0xFF4FD8F7)
private val SnapOnLight = Color(0xFF006783)

/** "0:00 / 1:40", transport buttons and the Snap toggle, as in the design. */
@Composable
fun PlaybackRow(
    state: EditorUiState,
    colors: ClipStackColors,
    snapEnabled: Boolean,
    onSnapChange: (Boolean) -> Unit,
    onIntent: (EditorIntent) -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "${formatTime(state.currentTimeMs)} / ${formatTime(state.durationMs)}",
            modifier = Modifier.align(Alignment.CenterStart),
            color = colors.tx,
            fontSize = 12.sp,
            fontFamily = MonoFont,
        )

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            CircleButton(size = 44.dp, color = Color.Transparent, onClick = { onIntent(EditorIntent.SkipBack) }) {
                Icon(Icons.Default.SkipPrevious, "Go to start", tint = colors.tx, modifier = Modifier.size(22.dp))
            }
            CircleButton(size = 44.dp, color = colors.tx, onClick = { onIntent(EditorIntent.TogglePlayPause) }) {
                Icon(
                    if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    if (state.isPlaying) "Pause" else "Play",
                    tint = colors.bg,
                    modifier = Modifier.size(22.dp),
                )
            }
            CircleButton(size = 44.dp, color = Color.Transparent, onClick = { onIntent(EditorIntent.SkipForward) }) {
                Icon(Icons.Default.SkipNext, "Go to end", tint = colors.tx, modifier = Modifier.size(22.dp))
            }
        }

        val snapTint = when {
            !snapEnabled -> colors.tx
            colors.isDark -> SnapOnDark
            else -> SnapOnLight
        }
        Row(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .clip(RoundedCornerShape(50))
                .clickable { onSnapChange(!snapEnabled) }
                .padding(horizontal = 4.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(Icons.Default.Link, null, tint = snapTint, modifier = Modifier.size(14.dp))
            Text("Snap", color = snapTint, fontFamily = DisplayFont, fontWeight = FontWeight.Medium, fontSize = 13.sp)
        }
    }
}
