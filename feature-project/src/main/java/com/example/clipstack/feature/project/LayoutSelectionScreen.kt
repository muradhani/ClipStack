package com.example.clipstack.feature.project

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.clipstack.common.ui.components.BackBar
import com.example.clipstack.common.ui.components.PrimaryButton
import com.example.clipstack.common.ui.theme.*
import com.example.clipstack.domain.LayoutType

@Composable
fun LayoutSelectionScreen(
    onLayoutSelected: (LayoutType) -> Unit,
    onBack: () -> Unit
) {
    val colors = LocalClipStackColors.current
    var selectedLayout by remember { mutableStateOf(LayoutType.TOP_BOTTOM) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
            .statusBarsPadding()
            .padding(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())
    ) {
        BackBar(
            title = "Layout",
            onBack = onBack,
            rightContent = {
                Text(
                    text = "Apply",
                    color = Violet,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    modifier = Modifier.clickable { onLayoutSelected(selectedLayout) }
                )
            }
        )

        Text(
            text = "Choose how your videos are arranged on screen",
            color = colors.mu,
            fontSize = 13.sp,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
        )

        val layouts = listOf(
            LayoutInfo(LayoutType.TOP_BOTTOM, "Top & Bottom", "Classic split"),
            LayoutInfo(LayoutType.LEFT_RIGHT, "Left & Right", "Side by side"),
            LayoutInfo(LayoutType.PICTURE_IN_PICTURE, "Picture-in-Picture", "Overlay style"),
            LayoutInfo(LayoutType.FULL_SCREEN, "Blurred Background", "Cinematic feel")
        )

        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(layouts) { info ->
                LayoutCard(
                    info = info,
                    isSelected = selectedLayout == info.type,
                    onClick = { selectedLayout = info.type },
                    colors = colors
                )
            }
        }

        Box(modifier = Modifier.padding(20.dp)) {
            PrimaryButton(
                text = "Apply Layout",
                onClick = { onLayoutSelected(selectedLayout) }
            )
        }
    }
}

data class LayoutInfo(val type: LayoutType, val title: String, val subtitle: String)

@Composable
private fun LayoutCard(
    info: LayoutInfo,
    isSelected: Boolean,
    onClick: () -> Unit,
    colors: ClipStackColors
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(colors.s1)
            .border(
                width = 2.dp,
                color = if (isSelected) Violet else Color.Transparent,
                shape = RoundedCornerShape(20.dp)
            )
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Preview
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(9f / 16f)
                .clip(RoundedCornerShape(10.dp))
        ) {
            LayoutPreview(type = info.type, colors = colors)
        }

        Column {
            Text(
                text = info.title,
                color = colors.tx,
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.sp
            )
            Text(
                text = info.subtitle,
                color = colors.mu,
                fontSize = 10.sp
            )
        }

        if (isSelected) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(Violet),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.Check,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(8.dp)
                    )
                }
                Text(
                    text = "Selected",
                    color = Violet,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 10.sp
                )
            }
        }
    }
}

@Composable
private fun LayoutPreview(type: LayoutType, colors: ClipStackColors) {
    when (type) {
        LayoutType.TOP_BOTTOM -> {
            Column(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(Violet)
                )
                Spacer(modifier = Modifier.height(2.dp))
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(Green)
                )
            }
        }
        LayoutType.LEFT_RIGHT -> {
            Row(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(Violet)
                )
                Spacer(modifier = Modifier.width(2.dp))
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(Green)
                )
            }
        }
        LayoutType.PICTURE_IN_PICTURE -> {
            Box(modifier = Modifier.fillMaxSize().background(Violet)) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .fillMaxWidth(0.33f)
                        .fillMaxHeight(0.33f)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Green)
                        .border(2.dp, Color.White, RoundedCornerShape(5.dp))
                )
            }
        }
        LayoutType.FULL_SCREEN -> {
            Box(modifier = Modifier.fillMaxSize()) {
                // Blurred background effect
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Violet.copy(alpha = 0.4f))
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .fillMaxWidth(0.8f)
                        .fillMaxHeight(0.5f)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Violet)
                        .border(1.5.dp, Cyan.copy(alpha = 0.4f), RoundedCornerShape(6.dp))
                )
            }
        }
    }
}
