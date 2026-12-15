package com.example.clipstack.feature.export

import com.example.clipstack.common.ui.theme.MonoFont
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.clipstack.common.ui.components.BackBar
import com.example.clipstack.common.ui.theme.Cyan
import com.example.clipstack.common.ui.theme.Green
import com.example.clipstack.common.ui.theme.LocalClipStackColors
import com.example.clipstack.common.ui.theme.Violet
import com.example.clipstack.common.ui.theme.VioletDark
import kotlin.math.roundToInt

private data class QualityPreset(
    val key: String,
    val title: String,
    val description: String,
    val sizeLabel: String,
    val icon: ImageVector
)

@Composable
fun ExportScreen(
    viewModel: ExportViewModel,
    onBack: () -> Unit,
    onSaveToGallery: () -> Unit,
    onShare: () -> Unit,
    onTikTok: () -> Unit,
    onInstagram: () -> Unit,
    videoDurationMs: Long = 0L
) {
    val colors = LocalClipStackColors.current
    var resolution by remember { mutableStateOf("1080p") }
    var fps by remember { mutableIntStateOf(60) }
    var quality by remember { mutableStateOf("Best") }
    var useHevc by remember { mutableStateOf(false) }
    var sourceFps by remember { mutableFloatStateOf(0f) }
    val hevcSupported = remember { viewModel.isHevcSupported() }
    LaunchedEffect(Unit) { sourceFps = viewModel.probeSourceFps() }
    // A source can't be upsampled; this is the rate the file will really have.
    val sourceIsSlower = sourceFps > 0f && sourceFps < fps - 1.5f

    val exportState by viewModel.state.collectAsState()

    val animatedProgress by animateFloatAsState(
        targetValue = when (val s = exportState) {
            is ExportState.Exporting -> s.progress.coerceIn(0f, 1f)
            else -> 0f
        },
        animationSpec = spring(dampingRatio = 0.9f, stiffness = 180f),
        label = "export-progress"
    )

    // Clear finished/failed state when leaving the screen. ExportController
    // ignores this while an export is still running, so backgrounding the app
    // mid-export no longer discards progress.
    DisposableEffect(Unit) { onDispose { viewModel.reset() } }

    val qualityPresets = remember(resolution, fps, videoDurationMs, sourceFps, useHevc) {
        listOf(
            QualityPreset("Good", "Good", "Balanced quality for quick exports",
                ExportViewModel.formatFileSize(ExportViewModel.estimateFileSize("Good", resolution, fps, videoDurationMs, sourceFps, useHevc)),
                Icons.Default.HighQuality),
            QualityPreset("Best", "Best", "Sharper details with smooth playback",
                ExportViewModel.formatFileSize(ExportViewModel.estimateFileSize("Best", resolution, fps, videoDurationMs, sourceFps, useHevc)),
                Icons.Default.AutoAwesome),
            QualityPreset("Ultra", "Ultra", "Maximum bitrate for final delivery",
                ExportViewModel.formatFileSize(ExportViewModel.estimateFileSize("Ultra", resolution, fps, videoDurationMs, sourceFps, useHevc)),
                Icons.Default.Bolt)
        )
    }

    val estimatedSize = remember(resolution, fps, quality, videoDurationMs, sourceFps, useHevc) {
        val bytes = ExportViewModel.estimateFileSize(quality, resolution, fps, videoDurationMs, sourceFps, useHevc)
        ExportViewModel.formatFileSize(bytes)
    }

    Scaffold(
        containerColor = colors.bg,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            BackBar(
                title = "Export",
                onBack = onBack,
                modifier = Modifier.statusBarsPadding()
            )
        }
    ) { innerPadding ->
        when (val state = exportState) {
            is ExportState.Done -> ExportDoneState(
                modifier = Modifier.padding(innerPadding),
                onSave = onSaveToGallery,
                onShare = onShare,
                onTikTok = onTikTok,
                onInstagram = onInstagram
            )

            is ExportState.Error -> ExportErrorState(
                modifier = Modifier.padding(innerPadding),
                message = state.message,
                onRetry = { viewModel.reset() },
                onUpgrade = { activity -> viewModel.purchasePro(activity) }
            )

            is ExportState.Exporting -> ExportingState(
                modifier = Modifier.padding(innerPadding),
                progress = animatedProgress,
                onCancel = { viewModel.cancelExport() }
            )

            else -> Column(
                modifier = Modifier
                    .padding(innerPadding)
                    .fillMaxSize()
                    .background(colors.bg)
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp)
            ) {
                ExportSectionLabel("RESOLUTION")
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    listOf("720p", "1080p").forEach { option ->
                        ResolutionCard(
                            modifier = Modifier.weight(1f),
                            title = option,
                            selected = resolution == option,
                            onClick = { resolution = option }
                        )
                    }
                }

                ExportSectionLabel("FRAME RATE")
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    listOf(30, 60).forEach { option ->
                        FpsChip(
                            modifier = Modifier.weight(1f),
                            label = "$option fps",
                            selected = fps == option,
                            onClick = { fps = option }
                        )
                    }
                }

                if (sourceIsSlower) {
                    Text(
                        text = "Your video is %d fps, so exporting at %d fps won't look any smoother. The file keeps the source frame rate."
                            .format(sourceFps.roundToInt(), fps),
                        color = colors.mu,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = (-10).dp)
                    )
                }

                if (hevcSupported) {
                    ExportSectionLabel("CODEC")
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        FpsChip(
                            modifier = Modifier.weight(1f),
                            label = "H.264",
                            selected = !useHevc,
                            onClick = { useHevc = false }
                        )
                        FpsChip(
                            modifier = Modifier.weight(1f),
                            label = "HEVC · smaller",
                            selected = useHevc,
                            onClick = { useHevc = true }
                        )
                    }
                }

                ExportSectionLabel("QUALITY PRESET")
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = colors.s1
                ) {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        qualityPresets.forEachIndexed { index, preset ->
                            QualityRow(
                                preset = preset,
                                selected = quality == preset.key,
                                onClick = { quality = preset.key }
                            )
                            if (index != qualityPresets.lastIndex) {
                                HorizontalDivider(color = colors.border)
                            }
                        }
                    }
                }

                val durationLabel = remember(videoDurationMs, fps) {
                    val totalSec = if (videoDurationMs > 0) videoDurationMs / 1000 else 0
                    val min = totalSec / 60
                    val sec = totalSec % 60
                    "%02d:%02d · %dFPS".format(min, sec, fps)
                }

                FileSizeCard(
                    estimatedSize = estimatedSize,
                    duration = durationLabel
                )

                Button(
                    onClick = {
                        viewModel.startExport(resolution, fps, quality, useHevc && hevcSupported)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(58.dp),
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Brush.horizontalGradient(listOf(Violet, VioletDark))),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Download,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Export $resolution · ${fps}fps",
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ResolutionCard(
    modifier: Modifier = Modifier,
    title: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = LocalClipStackColors.current
    val tint = if (selected) Violet else colors.mu
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(22.dp),
        color = if (selected) Violet.copy(alpha = 0.14f) else colors.s1,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .border(1.dp, if (selected) Violet else colors.border, RoundedCornerShape(22.dp))
                .clickable(onClick = onClick)
                .padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(if (selected) Violet.copy(alpha = 0.18f) else colors.s2),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.DesktopWindows,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(22.dp)
                )
            }
            Text(
                text = title,
                color = colors.tx,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun FpsChip(
    modifier: Modifier = Modifier,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = LocalClipStackColors.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = if (selected) Cyan.copy(alpha = 0.12f) else colors.s1
    ) {
        Row(
            modifier = Modifier
                .border(1.dp, if (selected) Cyan else colors.border, RoundedCornerShape(18.dp))
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Default.Speed,
                contentDescription = null,
                tint = if (selected) Cyan else colors.mu,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = label,
                color = colors.tx,
                fontWeight = FontWeight.Medium,
                fontSize = 14.sp
            )
        }
    }
}

@Composable
private fun QualityRow(
    preset: QualityPreset,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = LocalClipStackColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(if (selected) colors.s2 else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp, horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(if (selected) Violet.copy(alpha = 0.18f) else colors.s2),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = preset.icon,
                contentDescription = null,
                tint = if (selected) Violet else colors.mu,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = preset.title,
                color = colors.tx,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = preset.description,
                color = colors.mu,
                fontSize = 12.sp,
                lineHeight = 16.sp
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = preset.sizeLabel,
            color = if (selected) Violet else colors.mu,
            fontSize = 12.sp,
            fontFamily = MonoFont,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun FileSizeCard(
    estimatedSize: String,
    duration: String
) {
    val colors = LocalClipStackColors.current
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = colors.s1
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "ESTIMATED FILE SIZE",
                color = colors.mu,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 1.2.sp
            )
            Text(
                text = estimatedSize,
                color = colors.tx,
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = duration,
                color = Cyan,
                fontSize = 12.sp,
                fontFamily = MonoFont,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun ExportingState(
    modifier: Modifier = Modifier,
    progress: Float,
    onCancel: () -> Unit = {}
) {
    val colors = LocalClipStackColors.current
    val percentage = (progress * 100).roundToInt()
    var showCancelDialog by remember { mutableStateOf(false) }

    if (showCancelDialog) {
        AlertDialog(
            onDismissRequest = { showCancelDialog = false },
            title = { Text("Cancel Export?", fontWeight = FontWeight.SemiBold) },
            text = { Text("This will discard all progress. Are you sure?") },
            confirmButton = {
                TextButton(onClick = {
                    showCancelDialog = false
                    onCancel()
                }) {
                    Text("Cancel Export", color = Color(0xFFFF4444))
                }
            },
            dismissButton = {
                TextButton(onClick = { showCancelDialog = false }) {
                    Text("Continue", color = Violet)
                }
            },
            containerColor = colors.s1,
            titleContentColor = colors.tx,
            textContentColor = colors.mu
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = colors.s1,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Encoding video...",
                        color = colors.tx,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 18.sp
                    )
                    Text(
                        text = "$percentage%",
                        color = Violet,
                        fontSize = 15.sp,
                        fontFamily = MonoFont,
                        fontWeight = FontWeight.Bold
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(14.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(colors.s3)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress.coerceIn(0f, 1f))
                            .height(14.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(Brush.horizontalGradient(listOf(Violet, Cyan)))
                    )
                }
                Text(
                    text = "Optimizing bitrate and packaging frames for export.",
                    color = colors.mu,
                    fontSize = 12.sp,
                    lineHeight = 17.sp
                )
                TextButton(
                    onClick = { showCancelDialog = true },
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) {
                    Text(
                        text = "Cancel",
                        color = colors.mu,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}

@Composable
private fun ExportDoneState(
    modifier: Modifier = Modifier,
    onSave: () -> Unit,
    onShare: () -> Unit,
    onTikTok: () -> Unit,
    onInstagram: () -> Unit
) {
    val colors = LocalClipStackColors.current
    val scale by animateFloatAsState(
        targetValue = 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 240f),
        label = "done-check"
    )
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .padding(horizontal = 24.dp)
            .navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(96.dp)
                .scale(scale)
                .clip(CircleShape)
                .background(Green.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(Green),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(34.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
        Text(
            text = "Export Complete!",
            color = colors.tx,
            fontSize = 28.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Your video is ready to save or share with your audience.",
            color = colors.mu,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            modifier = Modifier.widthIn(max = 280.dp)
        )
        Spacer(modifier = Modifier.height(28.dp))
        
        // Primary Actions
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = onSave,
                modifier = Modifier
                    .weight(1f)
                    .height(54.dp),
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.s1, contentColor = colors.tx)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Save", fontWeight = FontWeight.SemiBold)
                }
            }
            Button(
                onClick = onShare,
                modifier = Modifier
                    .weight(1f)
                    .height(54.dp),
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Violet, contentColor = Color.White)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Share", fontWeight = FontWeight.SemiBold)
                }
            }
        }
        
        Spacer(modifier = Modifier.height(16.dp))
        HorizontalDivider(color = colors.border, thickness = 1.dp)
        Spacer(modifier = Modifier.height(16.dp))
        
        // Social Direct Actions
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SocialButton(
                modifier = Modifier.weight(1f),
                label = "TikTok",
                icon = Icons.Default.Bolt,
                color = Color.Black,
                onClick = onTikTok
            )
            SocialButton(
                modifier = Modifier.weight(1f),
                label = "Instagram",
                icon = Icons.Default.AutoAwesome,
                color = Color(0xFFE4405F),
                onClick = onInstagram
            )
        }
    }
}

@Composable
private fun SocialButton(
    modifier: Modifier = Modifier,
    label: String,
    icon: ImageVector,
    color: Color,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        modifier = modifier.height(54.dp),
        shape = RoundedCornerShape(18.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(label, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        }
    }
}

@Composable
private fun ExportSectionLabel(title: String) {
    val colors = LocalClipStackColors.current
    Text(
        text = title,
        color = colors.mu,
        fontSize = 10.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 1.4.sp
    )
}

@Composable
private fun ExportErrorState(
    modifier: Modifier = Modifier,
    message: String,
    onRetry: () -> Unit,
    onUpgrade: (android.app.Activity) -> Unit
) {
    val colors = LocalClipStackColors.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val isProError = message.contains("Pro feature", ignoreCase = true)
    
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .padding(horizontal = 24.dp)
            .navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(96.dp)
                .clip(CircleShape)
                .background(if (isProError) Violet.copy(alpha = 0.16f) else Color(0xFFFF5252).copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(if (isProError) Violet else Color(0xFFFF5252)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isProError) Icons.Default.Bolt else Icons.Default.ErrorOutline,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(34.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
        Text(
            text = if (isProError) "Pro Feature" else "Export Failed",
            color = colors.tx,
            fontSize = 28.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = message,
            color = colors.mu,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 280.dp)
        )
        Spacer(modifier = Modifier.height(28.dp))
        
        if (isProError) {
            Button(
                onClick = { 
                    val activity = context as? android.app.Activity
                    if (activity != null) onUpgrade(activity)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Violet, contentColor = Color.White)
            ) {
                Text("Unlock Pro", fontWeight = FontWeight.SemiBold)
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
        
        Button(
            onClick = onRetry,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
            shape = RoundedCornerShape(18.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.s1,
                contentColor = colors.tx
            )
        ) {
            Text(if (isProError) "Back" else "Try Again", fontWeight = FontWeight.SemiBold)
        }
    }
}
