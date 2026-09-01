package com.example.clipstack.feature.project

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import coil.request.ImageRequest
import com.example.clipstack.common.ui.components.Pill
import com.example.clipstack.common.ui.theme.ClipStackColors
import com.example.clipstack.common.ui.theme.LocalClipStackColors
import com.example.clipstack.common.ui.theme.Violet
import com.example.clipstack.core.media.ClipDownload
import com.example.clipstack.core.media.GameplayLibraryRepository
import com.example.clipstack.domain.GameplayClip
import com.example.clipstack.domain.MediaItem
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private const val ALL_CATEGORIES = "All"

/**
 * Browsable library of ready-made background/gameplay clips.
 *
 * Clips are described by a JSON catalog and downloaded on demand into
 * app-private storage, then handed back as a [MediaItem] so the rest of the
 * pipeline treats them exactly like a gallery pick.
 */
@Composable
fun GameplayLibraryTab(
    onClipReady: (MediaItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalClipStackColors.current
    val context = LocalContext.current
    val repository = remember { GameplayLibraryRepository(context) }
    val scope = rememberCoroutineScope()

    val isOnline = remember { repository.hasOnlineSource }
    val presets = remember { repository.onlinePresets }

    var clips by remember { mutableStateOf<List<GameplayClip>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var loadFailed by remember { mutableStateOf(false) }
    var selectedCategory by remember {
        mutableStateOf(if (isOnline) presets.first().first else ALL_CATEGORIES)
    }
    var reloadToken by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var activeSearch by remember { mutableStateOf<String?>(null) }
    val downloads = remember { mutableStateMapOf<String, ClipDownload>() }
    val jobs = remember { mutableMapOf<String, Job>() }

    // Online mode: the selected preset (or a free-text search) drives the results.
    // Offline mode: the curated catalog is loaded once and filtered locally.
    LaunchedEffect(reloadToken, selectedCategory, activeSearch, isOnline) {
        isLoading = true
        loadFailed = false
        val loaded = if (isOnline) {
            val term = activeSearch
            if (!term.isNullOrBlank()) {
                repository.search(query = term, category = "Results")
            } else {
                val preset = presets.firstOrNull { it.first == selectedCategory } ?: presets.first()
                repository.search(query = preset.second, category = preset.first)
            }
        } else {
            repository.getCatalog(forceRefresh = reloadToken > 0)
        }
        clips = loaded
        loadFailed = loaded.isEmpty()
        isLoading = false
    }

    val categories = remember(clips, isOnline, presets) {
        if (isOnline) presets.map { it.first }
        else listOf(ALL_CATEGORIES) + clips.map { it.category }.distinct().sorted()
    }
    val visibleClips = remember(clips, selectedCategory, isOnline) {
        when {
            isOnline -> clips
            selectedCategory == ALL_CATEGORIES -> clips
            else -> clips.filter { it.category == selectedCategory }
        }
    }

    fun startDownload(clip: GameplayClip) {
        if (jobs[clip.id]?.isActive == true) return
        jobs[clip.id] = scope.launch {
            repository.download(clip).collect { state ->
                downloads[clip.id] = state
                if (state is ClipDownload.Complete) onClipReady(state.media)
            }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        if (isOnline) {
            LibrarySearchField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                onSubmit = {
                    activeSearch = searchQuery.trim().takeIf { it.isNotEmpty() }
                },
                onClear = {
                    searchQuery = ""
                    activeSearch = null
                },
                colors = colors
            )
        }

        if (categories.size > 1) {
            LazyRow(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(categories, key = { it }) { category ->
                    Pill(
                        label = category,
                        active = activeSearch == null && selectedCategory == category,
                        onClick = {
                            searchQuery = ""
                            activeSearch = null
                            selectedCategory = category
                        }
                    )
                }
            }
        }

        when {
            isLoading -> {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = Violet)
                }
            }

            loadFailed -> {
                LibraryEmptyState(
                    isOnline = isOnline,
                    hasSearch = activeSearch != null,
                    colors = colors,
                    onRetry = { reloadToken++ },
                    modifier = Modifier.weight(1f)
                )
            }

            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 20.dp),
                    contentPadding = PaddingValues(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(visibleClips, key = { it.id }) { clip ->
                        val state = downloads[clip.id]
                        val downloadedPath = remember(clip.id, state) {
                            repository.downloadedFile(clip)?.absolutePath
                        }
                        GameplayClipCard(
                            clip = clip,
                            downloadedPath = downloadedPath,
                            state = state,
                            colors = colors,
                            onClick = { startDownload(clip) }
                        )
                    }
                }
            }
        }

        // Pixabay's API terms require showing users where results come from.
        Text(
            text = if (isOnline) "Footage from Pixabay · downloaded once, then reused offline"
            else "Clips are downloaded once and reused offline.",
            color = colors.mu,
            fontSize = 11.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp)
        )
    }
}

@Composable
private fun LibrarySearchField(
    value: String,
    onValueChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onClear: () -> Unit,
    colors: ClipStackColors
) {
    val keyboard = LocalSoftwareKeyboardController.current
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        placeholder = { Text("Search background clips", fontSize = 13.sp) },
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
        trailingIcon = {
            if (value.isNotEmpty()) {
                Icon(
                    Icons.Default.Close,
                    contentDescription = "Clear search",
                    modifier = Modifier.clickable {
                        keyboard?.hide()
                        onClear()
                    }
                )
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = {
            keyboard?.hide()
            onSubmit()
        }),
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Violet,
            unfocusedBorderColor = colors.s3,
            focusedTextColor = colors.tx,
            unfocusedTextColor = colors.tx,
            focusedLeadingIconColor = Violet,
            unfocusedLeadingIconColor = colors.mu,
            focusedTrailingIconColor = colors.mu,
            unfocusedTrailingIconColor = colors.mu,
            focusedPlaceholderColor = colors.mu,
            unfocusedPlaceholderColor = colors.mu
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 4.dp)
    )
}

@Composable
private fun LibraryEmptyState(
    isOnline: Boolean,
    hasSearch: Boolean,
    colors: ClipStackColors,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    val title = if (hasSearch) "No Clips Found" else "Library Unavailable"
    val message = when {
        hasSearch -> "Try a different search term,\nor pick a category above"
        isOnline -> "Could not reach the clip library.\nCheck your connection and retry"
        else -> "Check your connection, or pick a clip\nfrom your gallery instead"
    }
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(80.dp)
                .clip(CircleShape)
                .background(colors.s2),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                if (hasSearch) Icons.Default.Search else Icons.Default.CloudOff,
                contentDescription = null,
                tint = colors.mu,
                modifier = Modifier.size(36.dp)
            )
        }
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = title,
            color = colors.tx,
            fontWeight = FontWeight.SemiBold,
            fontSize = 16.sp
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = message,
            color = colors.mu,
            fontSize = 13.sp,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(20.dp))
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(Violet)
                .clickable(onClick = onRetry)
                .padding(horizontal = 28.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                Icons.Default.Refresh,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "Retry",
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp
            )
        }
    }
}

@Composable
private fun GameplayClipCard(
    clip: GameplayClip,
    downloadedPath: String?,
    state: ClipDownload?,
    colors: ClipStackColors,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val isDownloading = state is ClipDownload.Progress
    val failure = (state as? ClipDownload.Failed)?.message

    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(colors.s2)
            .clickable(enabled = !isDownloading, onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(9f / 12f)
                .background(colors.s3)
        ) {
            val thumbnailModel = clip.thumbnailUrl ?: downloadedPath
            if (thumbnailModel != null) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(thumbnailModel)
                        .decoderFactory(VideoFrameDecoder.Factory())
                        .crossfade(true)
                        .build(),
                    contentDescription = clip.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = if (isDownloading) 0.55f else 0.2f))
            )

            when {
                isDownloading -> {
                    val progress = (state as ClipDownload.Progress)
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (progress.percent >= 0) {
                            CircularProgressIndicator(
                                progress = { progress.percent / 100f },
                                color = Violet,
                                trackColor = Color.White.copy(alpha = 0.25f),
                                modifier = Modifier.size(34.dp)
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "${progress.percent}%",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        } else {
                            CircularProgressIndicator(
                                color = Violet,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                    }
                }

                else -> {
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.5f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            if (downloadedPath != null) Icons.Default.PlayArrow
                            else Icons.Default.CloudDownload,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            if (clip.durationMs > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.72f))
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = formatDuration(clip.durationMs),
                        color = Color(0xFFEEEEEE),
                        fontSize = 9.sp
                    )
                }
            }
        }

        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                text = clip.title,
                color = colors.tx,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = failure ?: buildSubtitle(clip, downloadedPath != null),
                color = if (failure != null) Color(0xFFE5484D) else colors.mu,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun buildSubtitle(clip: GameplayClip, downloaded: Boolean): String {
    val parts = mutableListOf<String>()
    parts += if (downloaded) "Ready" else formatSize(clip.sizeBytes)
    clip.credit?.let { parts += it }
    return parts.filter { it.isNotBlank() }.joinToString(" · ")
}

private fun formatSize(bytes: Long): String = when {
    bytes <= 0L -> "Tap to download"
    bytes >= 1024 * 1024 -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
    else -> "%d KB".format(bytes / 1024)
}
