package com.example.clipstack.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.clipstack.common.ui.theme.ClipStackColors
import com.example.clipstack.common.ui.theme.Violet
import com.example.clipstack.core.media.GameplayLibraryRepository
import com.example.clipstack.domain.GameplayClip
import kotlinx.coroutines.launch

/**
 * Displays a horizontal carousel of gameplay library clips with thumbnail previews
 * for use in the Templates section of the home screen.
 */
@Composable
fun GameplayLibraryTemplates(
    colors: ClipStackColors,
    onClipSelected: (GameplayClip) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val repository = remember { GameplayLibraryRepository(context) }
    
    var clips by remember { mutableStateOf<List<GameplayClip>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    
    val scope = rememberCoroutineScope()
    
    LaunchedEffect(Unit) {
        scope.launch {
            isLoading = true
            try {
                clips = repository.getCatalog()
                // Also try to load from Pixabay if available
                if (clips.isEmpty()) {
                    clips = repository.search("satisfying loop", "Satisfying")
                }
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                isLoading = false
            }
        }
    }
    
    if (isLoading) {
        return  // Don't show section while loading
    }
    
    if (clips.isEmpty()) {
        return  // Don't show the section if no clips available
    }
    
    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Gameplay Clips",
                color = colors.tx,
                fontWeight = FontWeight.SemiBold,
                fontSize = 16.sp
            )
            Text(
                text = "See all",
                color = Violet,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            clips.forEach { clip ->
                GameplayTemplateCard(
                    clip = clip,
                    colors = colors,
                    onClick = { onClipSelected(clip) }
                )
            }
        }
    }
}

@Composable
private fun GameplayTemplateCard(
    clip: GameplayClip,
    colors: ClipStackColors,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .width(140.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
        color = colors.s1,
        shape = RoundedCornerShape(16.dp)
    ) {
        Column {
            // Thumbnail with gradient overlay
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp)
                    .background(colors.s2)
            ) {
                // Show thumbnail if available, else show gradient placeholder
                if (!clip.thumbnailUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = clip.thumbnailUrl,
                        contentDescription = clip.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    // Placeholder gradient when no thumbnail
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(
                                        Color(0xFF6366F1),
                                        Color(0xFF3B82F6)
                                    )
                                )
                            )
                    )
                }
                
                // Gradient overlay
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.6f)
                                ),
                                startY = 80f
                            )
                        )
                )
                
                // Duration badge
                if (clip.duration > 0) {
                    Box(
                        modifier = Modifier
                            .padding(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color.Black.copy(alpha = 0.7f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                            .align(Alignment.BottomEnd)
                    ) {
                        Text(
                            text = "${clip.duration}s",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp
                        )
                    }
                }
            }
            
            // Title
            Box(modifier = Modifier.padding(10.dp)) {
                Text(
                    text = clip.title,
                    color = colors.tx,
                    fontWeight = FontWeight.Medium,
                    fontSize = 12.sp,
                    maxLines = 2,
                    lineHeight = 14.sp
                )
            }
        }
    }
}
