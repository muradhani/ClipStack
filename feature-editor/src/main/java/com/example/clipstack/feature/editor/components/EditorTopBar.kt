package com.example.clipstack.feature.editor.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Redo
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.clipstack.common.ui.theme.ClipStackColors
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
            size = 32.dp,
            color = colors.s2,
            onClick = {
                if (state.isTrimMode) {
                    onIntent(EditorIntent.SetTrimMode(false))
                } else {
                    onBack()
                }
            },
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = colors.tx, modifier = Modifier.size(18.dp))
        }

        Text(
            text = if (state.isTrimMode) "Trim Video" else projectTitle,
            modifier = Modifier.weight(1f),
            color = colors.tx,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        if (state.isTrimMode) {
            TextButton(
                onClick = {
                    onIntent(EditorIntent.SetTrimMode(false))
                },
                colors = ButtonDefaults.textButtonColors(contentColor = colors.mu)
            ) {
                Text("Cancel", fontWeight = FontWeight.Medium, fontSize = 12.sp)
            }

            TextButton(
                onClick = {
                    onIntent(EditorIntent.ApplyTrim)
                },
                colors = ButtonDefaults.textButtonColors(contentColor = Violet)
            ) {
                Text("Apply", fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
        } else {
            CircleButton(size = 32.dp, color = colors.s2, onClick = { onIntent(EditorIntent.Undo) }) {
                Icon(Icons.Default.Undo, "Undo", tint = if (state.canUndo) colors.tx else colors.mu, modifier = Modifier.size(14.dp))
            }
            CircleButton(size = 32.dp, color = colors.s2, onClick = { onIntent(EditorIntent.Redo) }) {
                Icon(Icons.Default.Redo, "Redo", tint = if (state.canRedo) colors.tx else colors.mu, modifier = Modifier.size(14.dp))
            }

            Surface(
                shape = RoundedCornerShape(50),
                color = Violet,
                onClick = onExport,
            ) {
                Text(
                    text = "Export",
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp,
                )
            }
        }
    }
}
