package com.example.clipstack.feature.editor.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.clipstack.common.ui.theme.ClipStackColors
import com.example.clipstack.common.ui.theme.Violet
import com.example.clipstack.feature.editor.EditorIntent
import com.example.clipstack.feature.editor.EditorUiState

@Composable
fun TrimControls(
    state: EditorUiState,
    colors: ClipStackColors,
    onIntent: (EditorIntent) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        PrecisionButton(
            label = "-1f",
            icon = Icons.Default.Remove,
            onClick = {
                val newStart = (state.mainStart - 33f / state.durationMs.coerceAtLeast(1L)).coerceIn(0f, state.mainEnd - 0.05f)
                onIntent(EditorIntent.UpdateTrimPreview(newStart, state.mainEnd, anchorToStart = true))
            },
            colors = colors
        )

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = formatTime(state.trimDurationMs),
                color = colors.tx,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                fontFamily = FontFamily.Monospace
            )
            Text(
                text = "Selected duration",
                color = colors.mu,
                fontSize = 11.sp
            )
            if (state.trimActiveHandleLabel != null) {
                Text(
                    text = buildString {
                        append(state.trimActiveHandleLabel)
                        if (state.isTrimLooping) append(" • Looping")
                    },
                    color = Violet,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }

        PrecisionButton(
            label = "+1f",
            icon = Icons.Default.Add,
            onClick = {
                val newEnd = (state.mainEnd + 33f / state.durationMs.coerceAtLeast(1L)).coerceIn(state.mainStart + 0.05f, 1f)
                onIntent(EditorIntent.UpdateTrimPreview(state.mainStart, newEnd, anchorToStart = false))
            },
            colors = colors
        )
    }
}
