package com.example.clipstack.feature.editor.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import android.net.Uri
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CallSplit
import androidx.compose.material.icons.filled.PictureInPicture
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VerticalSplit
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.clipstack.common.ui.theme.ClipStackColors
import com.example.clipstack.common.ui.theme.Cyan
import com.example.clipstack.common.ui.theme.DisplayFont
import com.example.clipstack.feature.editor.EditorIntent
import com.example.clipstack.feature.editor.EditorUiState
import com.example.clipstack.common.ui.theme.MonoFont
import com.example.clipstack.common.ui.theme.Violet
import com.example.clipstack.common.ui.theme.VioletDark
import com.example.clipstack.domain.LayoutType

/** Editor tools, in toolbar order. [hasPanel] tools expand an inline panel above the toolbar. */
enum class EditorTool(val label: String, val icon: ImageVector) {
    Trim("Trim", Icons.Default.ContentCut),
    Layout("Layout", Icons.Default.Layers),
    Split("Split", Icons.Default.CallSplit),
    Crop("Crop", Icons.Default.Crop),
    Speed("Speed", Icons.Default.Speed),
    Audio("Audio", Icons.Default.MusicNote),
    Text("Text", Icons.Default.TextFields),
    Overlay("Overlay", Icons.Default.PictureInPicture),
    Adjust("Adjust", Icons.Default.Tune),
}

private fun selectedTint(colors: ClipStackColors) =
    if (colors.isDark) Color(0xFFC8B9FF) else Color(0xFF5133C6)

@Composable
fun EditorToolBar(
    selected: EditorTool?,
    trimActive: Boolean,
    colors: ClipStackColors,
    onSelect: (EditorTool) -> Unit,
    onAi: () -> Unit,
    onMic: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            EditorTool.entries.forEach { tool ->
                val active = selected == tool || (tool == EditorTool.Trim && trimActive)
                val tint = if (active) selectedTint(colors) else colors.tx
                Column(
                    modifier = Modifier
                        .width(64.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (active) Violet.copy(alpha = 0.13f) else Color.Transparent)
                        .clickable { onSelect(tool) }
                        .padding(vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(tool.icon, tool.label, tint = tint, modifier = Modifier.size(20.dp))
                    Text(tool.label, color = tint, fontSize = 13.sp, fontFamily = DisplayFont, fontWeight = FontWeight.Medium, maxLines = 1)
                }
            }
        }
        Row(
            modifier = Modifier.padding(end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(colors.s1)
                    .border(1.dp, colors.border, CircleShape)
                    .clickable(onClick = onMic),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.Mic, "Voice edit", tint = colors.tx, modifier = Modifier.size(18.dp))
            }
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(15.dp))
                    .background(Brush.linearGradient(listOf(Violet, Color(0xFF4A34CE))))
                    .clickable(onClick = onAi),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Default.AutoAwesome, "AI assistant", tint = Color.White,
                    modifier = Modifier.align(Alignment.Center).size(19.dp),
                )
                Text(
                    "AI",
                    color = Color.White,
                    fontSize = 7.sp,
                    fontFamily = DisplayFont,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 3.dp),
                )
            }
        }
    }
}

@Composable
fun EditorPanelCard(colors: ClipStackColors, content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        shape = RoundedCornerShape(16.dp),
        color = colors.s1,
        shadowElevation = if (colors.isDark) 0.dp else 3.dp,
        border = BorderStroke(1.dp, colors.border),
    ) {
        Box(modifier = Modifier.padding(10.dp)) { content() }
    }
}

@Composable
private fun PanelHeader(
    title: String,
    subtitle: String,
    colors: ClipStackColors,
    icon: ImageVector? = null,
    trailing: @Composable () -> Unit = {},
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (icon != null) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Violet.copy(alpha = 0.13f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, tint = Violet, modifier = Modifier.size(16.dp))
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = colors.tx, fontSize = 14.sp, fontFamily = DisplayFont, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = colors.mu, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing()
    }
}

@Composable
private fun ApplyPill(onClick: () -> Unit) {
    Text(
        "Apply",
        color = Violet,
        fontSize = 12.sp,
        fontFamily = DisplayFont,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(Violet.copy(alpha = 0.16f))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    )
}

/** Inline trim editor: frame strip with draggable in/out handles and the IN / DURATION / OUT readout. */
@Composable
fun TrimPanel(
    state: EditorUiState,
    videoUri: Uri?,
    title: String,
    colors: ClipStackColors,
    onIntent: (EditorIntent) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PanelHeader("Trim", title, colors, icon = EditorTool.Trim.icon) {
            ApplyPill { onIntent(EditorIntent.ApplyTrim) }
        }
        TrimEditorBar(state, videoUri, colors, onIntent)
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val inMs = (state.mainStart * state.durationMs).toLong()
            val outMs = (state.mainEnd * state.durationMs).toLong()
            TrimReadout("IN ${formatTimePrecision(inMs)}", Violet)
            TrimReadout("DURATION ${formatTimePrecision(outMs - inMs)}", colors.mu)
            TrimReadout("OUT ${formatTimePrecision(outMs)}", Violet)
        }
    }
}

@Composable
private fun TrimReadout(text: String, color: Color) {
    Text(text.uppercase(), color = color, fontSize = 10.sp, fontFamily = MonoFont)
}

@Composable
private fun Chip(
    label: String,
    selected: Boolean,
    colors: ClipStackColors,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) Violet else colors.s2)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (!enabled) colors.mu.copy(alpha = 0.5f) else if (selected) Color.White else colors.mu,
            fontSize = 12.sp,
            fontFamily = MonoFont,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
fun LayoutPanel(
    layout: LayoutType,
    hasGameplay: Boolean,
    mainName: String,
    gameplayName: String?,
    colors: ClipStackColors,
    onLayout: (LayoutType) -> Unit,
    onSwap: () -> Unit,
    onPickMain: () -> Unit,
    onPickGameplay: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PanelHeader("Video layout", "Arrange two clips in one frame", colors, icon = EditorTool.Layout.icon) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.s2)
                    .clickable(enabled = hasGameplay, onClick = onSwap)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val tint = if (hasGameplay) colors.tx else colors.mu.copy(alpha = 0.5f)
                Icon(Icons.Default.SwapHoriz, null, tint = tint, modifier = Modifier.size(14.dp))
                Text("Swap", color = tint, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            LAYOUT_OPTIONS.forEach { option ->
                val selected = layout == option.type
                val enabled = hasGameplay || option.type == LayoutType.FULL_SCREEN
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) Violet.copy(alpha = 0.16f) else colors.s2)
                        .border(1.5.dp, if (selected) Violet else Color.Transparent, RoundedCornerShape(12.dp))
                        .clickable(enabled = enabled) { onLayout(option.type) }
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val tint = when {
                        !enabled -> colors.mu.copy(alpha = 0.4f)
                        selected -> Violet
                        else -> colors.mu
                    }
                    LayoutGlyph(option.type, tint)
                    Text(option.label, color = tint, fontSize = 9.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Text(
            LAYOUT_OPTIONS.first { it.type == layout }.hint,
            color = colors.mu,
            fontSize = 10.sp,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            SourceButton("A", Violet, mainName, "Replace video", colors, Modifier.weight(1f), onPickMain)
            SourceButton(
                "B", Cyan, gameplayName ?: "No video", if (hasGameplay) "Replace video" else "Add video",
                colors, Modifier.weight(1f), onPickGameplay,
            )
        }
    }
}

@Composable
private fun SourceButton(
    badge: String,
    badgeColor: Color,
    name: String,
    action: String,
    colors: ClipStackColors,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(colors.s2)
            .clickable(onClick = onClick)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(badgeColor),
            contentAlignment = Alignment.Center,
        ) {
            Text(badge, color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(name, color = colors.tx, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(action, color = colors.mu, fontSize = 9.sp)
        }
    }
}

private data class LayoutOption(val type: LayoutType, val label: String, val hint: String)

private val LAYOUT_OPTIONS = listOf(
    LayoutOption(LayoutType.TOP_BOTTOM, "Top & Bottom", "Video A on top, video B below"),
    LayoutOption(LayoutType.LEFT_RIGHT, "Left & Right", "Videos side by side"),
    LayoutOption(LayoutType.PICTURE_IN_PICTURE, "Picture-in-Picture", "Video B floats over video A"),
    LayoutOption(LayoutType.FULL_SCREEN, "Full Screen", "Only video A fills the frame"),
)

@Composable
private fun LayoutGlyph(type: LayoutType, tint: Color) {
    Canvas(modifier = Modifier.size(width = 26.dp, height = 20.dp)) {
        val stroke = Stroke(width = 1.5.dp.toPx())
        val radius = CornerRadius(3.dp.toPx())
        fun box(x: Float, y: Float, w: Float, h: Float) = drawRoundRect(
            tint, Offset(size.width * x, size.height * y), Size(size.width * w, size.height * h), radius, stroke,
        )
        when (type) {
            LayoutType.TOP_BOTTOM -> { box(0.02f, 0.02f, 0.96f, 0.44f); box(0.02f, 0.54f, 0.96f, 0.44f) }
            LayoutType.LEFT_RIGHT -> { box(0.02f, 0.02f, 0.45f, 0.96f); box(0.53f, 0.02f, 0.45f, 0.96f) }
            LayoutType.PICTURE_IN_PICTURE -> { box(0.02f, 0.02f, 0.96f, 0.96f); box(0.52f, 0.5f, 0.38f, 0.38f) }
            else -> box(0.02f, 0.02f, 0.96f, 0.96f)
        }
    }
}

private val CROP_RATIOS = listOf(
    Triple("9:16", 9f, 16f),
    Triple("1:1", 1f, 1f),
    Triple("4:5", 4f, 5f),
    Triple("16:9", 16f, 9f),
)

@Composable
fun CropPanel(
    currentWidth: Float,
    currentHeight: Float,
    colors: ClipStackColors,
    title: String,
    onRatio: (Float, Float) -> Unit,
    onMore: () -> Unit,
    onApply: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PanelHeader("Crop", title, colors, icon = EditorTool.Crop.icon) {
            ApplyPill(onApply)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CROP_RATIOS.forEach { (label, w, h) ->
                val selected = currentHeight > 0f && kotlin.math.abs(currentWidth / currentHeight - w / h) < 0.01f
                Chip(label, selected, colors, Modifier.weight(1f)) { onRatio(w, h) }
            }
        }
        Chip("More ratios", false, colors, Modifier.fillMaxWidth(), onClick = onMore)
    }
}

@Composable
fun AudioPanel(
    volume: Float,
    colors: ClipStackColors,
    onVolume: (Float) -> Unit,
    onMore: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        PanelHeader("Audio", "Video volume and background music", colors, icon = EditorTool.Audio.icon) {
            Text(
                "More",
                color = Violet,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clickable(onClick = onMore),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(
                if (volume <= 0.001f) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                if (volume <= 0.001f) "Muted" else "Volume",
                tint = colors.mu,
                modifier = Modifier
                    .size(20.dp)
                    .clickable { onVolume(if (volume <= 0.001f) 1f else 0f) },
            )
            Slider(
                value = volume,
                onValueChange = onVolume,
                valueRange = 0f..1f,
                modifier = Modifier.weight(1f),
                colors = SliderDefaults.colors(thumbColor = Violet, activeTrackColor = Violet, inactiveTrackColor = colors.s3),
            )
            Text("${(volume * 100).toInt()}%", color = Violet, fontSize = 11.sp, fontFamily = MonoFont, modifier = Modifier.width(34.dp))
        }
    }
}

@Composable
fun TextPanel(colors: ClipStackColors, onOpen: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PanelHeader("Captions", "Generate or edit subtitles on the video", colors, icon = EditorTool.Text.icon)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Brush.linearGradient(listOf(Violet, VioletDark)))
                .clickable(onClick = onOpen)
                .padding(vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text("Open subtitles", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
fun SoonPanel(tool: EditorTool, colors: ClipStackColors) {
    val description = when (tool) {
        EditorTool.Split -> "Cut a clip in two at the playhead"
        EditorTool.Speed -> "Slow down or speed up a clip"
        EditorTool.Overlay -> "Add stickers, photos, logos and GIFs"
        EditorTool.Adjust -> "Brightness, contrast and saturation"
        else -> ""
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(colors.s2),
            contentAlignment = Alignment.Center,
        ) {
            Icon(tool.icon, null, tint = colors.mu, modifier = Modifier.size(18.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(tool.label, color = colors.tx, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(description, color = colors.mu, fontSize = 10.sp)
        }
        Text(
            "Soon",
            color = Violet,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(Violet.copy(alpha = 0.14f))
                .padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
    Spacer(Modifier.height(2.dp))
}
