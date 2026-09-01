package com.example.clipstack.feature.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.clipstack.common.ui.theme.LocalClipStackColors
import com.example.clipstack.common.ui.theme.Violet

data class AspectRatioOption(
    val label: String,
    val ratio: String,
    val widthRatio: Float,
    val heightRatio: Float,
)

private val ASPECT_RATIOS = listOf(
    AspectRatioOption("Portrait", "9:16", 9f, 16f),
    AspectRatioOption("Landscape", "16:9", 16f, 9f),
    AspectRatioOption("Square", "1:1", 1f, 1f),
    AspectRatioOption("Vertical", "4:5", 4f, 5f),
    AspectRatioOption("Cinema", "21:9", 21f, 9f),
    AspectRatioOption("Classic", "4:3", 4f, 3f),
)

@Composable
fun AspectRatioScreen(
    initialWidth: Float = 9f,
    initialHeight: Float = 16f,
    onBack: () -> Unit,
    onApply: (widthRatio: Float, heightRatio: Float) -> Unit,
) {
    val colors = LocalClipStackColors.current
    
    // Find matching option based on ratios to handle float imprecision
    fun findMatchingOption(w: Float, h: Float): AspectRatioOption {
        val targetRatio = if (h != 0f) w / h else 0.56f
        return ASPECT_RATIOS.minByOrNull { 
            kotlin.math.abs((it.widthRatio / it.heightRatio) - targetRatio) 
        } ?: ASPECT_RATIOS[0]
    }

    var selected by remember { mutableStateOf(findMatchingOption(initialWidth, initialHeight)) }

    // Update selection if initial values change (e.g. state finally loaded from engine)
    LaunchedEffect(initialWidth, initialHeight) {
        selected = findMatchingOption(initialWidth, initialHeight)
    }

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
            Text("Aspect Ratio", color = colors.tx, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Spacer(Modifier.weight(1f))
            Surface(
                shape = RoundedCornerShape(50),
                color = Violet,
                modifier = Modifier.clickable { onApply(selected.widthRatio, selected.heightRatio) },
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

        Spacer(Modifier.height(24.dp))

        // Preview
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(200.dp),
            contentAlignment = Alignment.Center,
        ) {
            val previewW = 120.dp * (selected.widthRatio / selected.heightRatio).coerceAtMost(2f)
            val previewH = 120.dp * (selected.heightRatio / selected.widthRatio).coerceAtMost(2f)
            Box(
                modifier = Modifier
                    .size(width = previewW.coerceAtLeast(60.dp), height = previewH.coerceAtLeast(60.dp))
                    .clip(RoundedCornerShape(12.dp))
                    .background(Violet.copy(alpha = 0.15f))
                    .border(2.dp, Violet, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    selected.ratio,
                    color = Violet,
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp,
                )
            }
        }

        Spacer(Modifier.height(24.dp))

        Text("Select Ratio", color = colors.tx, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        Spacer(Modifier.height(12.dp))

        // Ratio grid
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(ASPECT_RATIOS) { option ->
                val isSelected = option == selected
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (isSelected) Violet.copy(alpha = 0.15f) else colors.s1,
                    modifier = Modifier
                        .clickable { selected = option }
                        .then(
                            if (isSelected) Modifier.border(1.5.dp, Violet, RoundedCornerShape(14.dp))
                            else Modifier
                        ),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(
                            modifier = Modifier.size(36.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (isSelected) {
                                Icon(Icons.Default.Check, "Selected", tint = Violet, modifier = Modifier.size(20.dp))
                            } else {
                                Icon(Icons.Default.AspectRatio, "Ratio", tint = colors.mu, modifier = Modifier.size(20.dp))
                            }
                        }
                        Text(
                            option.ratio,
                            color = if (isSelected) Violet else colors.tx,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            option.label,
                            color = colors.mu,
                            fontSize = 10.sp,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}
