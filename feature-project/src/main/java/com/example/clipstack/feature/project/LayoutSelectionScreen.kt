package com.example.clipstack.feature.project

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.clipstack.common.ui.components.PrimaryButton
import com.example.clipstack.domain.LayoutType

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LayoutSelectionScreen(
    onLayoutSelected: (LayoutType) -> Unit,
    onBack: () -> Unit
) {
    var selectedLayout by remember { mutableStateOf(LayoutType.TOP_BOTTOM) }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("Layout", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(onClick = { onLayoutSelected(selectedLayout) }) {
                        Text("Apply", color = MaterialTheme.colorScheme.primary)
                    }
                }
            )
        },
        bottomBar = {
            PrimaryButton(
                text = "Apply Layout",
                onClick = { onLayoutSelected(selectedLayout) },
                modifier = Modifier.padding(24.dp)
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
                .padding(horizontal = 24.dp)
        ) {
            Text(
                text = "Choose how your videos are arranged on screen",
                style = MaterialTheme.typography.bodyLarge,
                color = Color.Gray,
                modifier = Modifier.padding(bottom = 24.dp)
            )

            val layouts = listOf(
                LayoutInfo(LayoutType.TOP_BOTTOM, "Top & Bottom", "Classic split"),
                LayoutInfo(LayoutType.LEFT_RIGHT, "Left & Right", "Side by side"),
                LayoutInfo(LayoutType.PICTURE_IN_PICTURE, "Picture in Picture", "Overlay style"),
                LayoutInfo(LayoutType.FULL_SCREEN, "Full Screen", "Single video")
            )

            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                items(layouts) { info ->
                    LayoutCard(
                        info = info,
                        isSelected = selectedLayout == info.type,
                        onClick = { selectedLayout = info.type }
                    )
                }
            }
        }
    }
}

data class LayoutInfo(val type: LayoutType, val title: String, val subtitle: String)

@Composable
fun LayoutCard(
    info: LayoutInfo,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val borderColor = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent
    val backgroundColor = if (isSelected) Color.White else Color(0xFFF7F7F9)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .border(2.dp, borderColor, RoundedCornerShape(24.dp)),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = backgroundColor)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // Visual Preview Box
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp)
                    .background(Color.White, RoundedCornerShape(16.dp))
                    .padding(8.dp)
            ) {
                LayoutPreview(type = info.type)
            }
            
            Spacer(modifier = Modifier.height(16.dp))
            
            Text(text = info.title, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text(text = info.subtitle, color = Color.Gray, fontSize = 12.sp)
            
            if (isSelected) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 8.dp)
                ) {
                    Icon(
                        Icons.Default.CheckCircle, 
                        contentDescription = null, 
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Selected", color = MaterialTheme.colorScheme.primary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
fun LayoutPreview(type: LayoutType) {
    Box(modifier = Modifier.fillMaxSize().background(Color(0xFFE5E5EA), RoundedCornerShape(8.dp))) {
        when (type) {
            LayoutType.TOP_BOTTOM -> {
                Column {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth().background(Color(0xFF7B61FF), RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp)))
                    Spacer(modifier = Modifier.height(2.dp))
                    Box(modifier = Modifier.weight(1f).fillMaxWidth().background(Color(0xFF4CAF50), RoundedCornerShape(bottomStart = 8.dp, bottomEnd = 8.dp)))
                }
            }
            LayoutType.LEFT_RIGHT -> {
                Row {
                    Box(modifier = Modifier.weight(1f).fillMaxHeight().background(Color(0xFF7B61FF), RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp)))
                    Spacer(modifier = Modifier.width(2.dp))
                    Box(modifier = Modifier.weight(1f).fillMaxHeight().background(Color(0xFF4CAF50), RoundedCornerShape(topEnd = 8.dp, bottomEnd = 8.dp)))
                }
            }
            LayoutType.PICTURE_IN_PICTURE -> {
                Box(modifier = Modifier.fillMaxSize().background(Color(0xFF7B61FF), RoundedCornerShape(8.dp)))
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .size(width = 30.dp, height = 50.dp)
                        .background(Color(0xFF4CAF50), RoundedCornerShape(4.dp))
                )
            }
            LayoutType.FULL_SCREEN -> {
                Box(modifier = Modifier.fillMaxSize().background(Color(0xFF7B61FF), RoundedCornerShape(8.dp)))
            }
        }
    }
}
