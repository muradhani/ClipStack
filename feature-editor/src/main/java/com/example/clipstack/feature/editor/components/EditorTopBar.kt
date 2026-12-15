package com.example.clipstack.feature.editor.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBackIos
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.clipstack.common.ui.theme.ClipStackColors
import com.example.clipstack.common.ui.theme.DisplayFont
import com.example.clipstack.common.ui.theme.Violet
import com.example.clipstack.feature.editor.EditorIntent
import com.example.clipstack.feature.editor.EditorUiState

@Composable
fun EditorTopBar(
    state: EditorUiState,
    projectTitle: String,
    colors: ClipStackColors,
    onBack: () -> Unit,
    onExport: () -> Unit,
    onIntent: (EditorIntent) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CircleButton(
            size = 36.dp,
            color = Color.Transparent,
            onClick = {
                if (state.isTrimMode) {
                    onIntent(EditorIntent.SetTrimMode(false))
                } else {
                    onBack()
                }
            },
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBackIos, "Back", tint = colors.tx, modifier = Modifier.size(18.dp))
        }

        Text(
            text = projectTitle,
            modifier = Modifier.weight(1f),
            color = colors.tx,
            fontFamily = DisplayFont,
            fontWeight = FontWeight.Bold,
            fontSize = 17.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        CircleButton(size = 36.dp, color = Color.Transparent, onClick = { onIntent(EditorIntent.Undo) }) {
            Icon(Icons.Default.Replay, "Undo", tint = if (state.canUndo) colors.tx else colors.mu, modifier = Modifier.size(20.dp))
        }
        CircleButton(size = 36.dp, color = Color.Transparent, onClick = { onIntent(EditorIntent.Redo) }) {
            Icon(Icons.Default.Refresh, "Redo", tint = if (state.canRedo) colors.tx else colors.mu, modifier = Modifier.size(20.dp))
        }

        Surface(
            shape = RoundedCornerShape(50),
            color = Violet,
            onClick = {
                // An unapplied trim draft would otherwise be dropped by the export.
                if (state.isTrimMode) onIntent(EditorIntent.ApplyTrim)
                onExport()
            },
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Default.Download, null, tint = Color.White, modifier = Modifier.size(16.dp))
                Text(
                    text = "Export",
                    color = Color.White,
                    fontFamily = DisplayFont,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                )
            }
        }
    }
}
