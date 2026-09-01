package com.example.clipstack.feature.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FormatAlignCenter
import androidx.compose.material.icons.filled.FormatAlignLeft
import androidx.compose.material.icons.filled.FormatAlignRight
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.clipstack.common.ui.components.BackBar
import com.example.clipstack.common.ui.theme.Amber
import com.example.clipstack.common.ui.theme.Cyan
import com.example.clipstack.common.ui.theme.Green
import com.example.clipstack.common.ui.theme.LocalClipStackColors
import com.example.clipstack.common.ui.theme.Violet

@Composable
fun SubtitleScreen(
    onBack: () -> Unit,
    onSave: (text: String, style: String, color: Int, positionY: Float) -> Unit
) {
    val colors = LocalClipStackColors.current
    val styleOptions = remember {
        listOf(
            SubtitleStyleOption("TikTok", "Bold, punchy captions"),
            SubtitleStyleOption("Minimal", "Clean and subtle"),
            SubtitleStyleOption("Glow", "Soft neon highlight"),
            SubtitleStyleOption("Pop", "Playful emphasis")
        )
    }
    val fontOptions = remember {
        listOf(
            FontOption("Outfit", FontFamily.SansSerif),
            FontOption("Inter", FontFamily.SansSerif),
            FontOption("DM Mono", FontFamily.Monospace),
            FontOption("Montserrat", FontFamily.SansSerif),
            FontOption("Pacifico", FontFamily.Cursive)
        )
    }
    val alignmentOptions = remember {
        listOf(
            AlignmentOption("Left", Icons.Default.FormatAlignLeft, TextAlign.Left),
            AlignmentOption("Center", Icons.Default.FormatAlignCenter, TextAlign.Center),
            AlignmentOption("Right", Icons.Default.FormatAlignRight, TextAlign.Right)
        )
    }
    val subtitleColors = remember {
        listOf(
            Color(0xFFFFFFFF),
            Color(0xFFFFE600),
            Violet,
            Cyan,
            Color(0xFFFF4444),
            Green,
            Color(0xFFFF9500),
            Color(0xFFFF2D78)
        )
    }

    var text by remember { mutableStateOf("This moment changes everything.") }
    var selectedStyle by remember { mutableStateOf(styleOptions.first()) }
    var selectedFont by remember { mutableStateOf(fontOptions.first()) }
    var selectedColor by remember { mutableStateOf(subtitleColors[0]) }
    var selectedAlignment by remember { mutableStateOf(alignmentOptions[1]) }
    var positionY by remember { mutableStateOf(72f) }
    var strokeEnabled by remember { mutableStateOf(true) }
    var shadowEnabled by remember { mutableStateOf(true) }
    var backgroundEnabled by remember { mutableStateOf(false) }

    val handleSave = remember(text, selectedStyle, selectedColor, positionY) {
        { onSave(text, selectedStyle.name, selectedColor.toArgb(), positionY) }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.bg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        BackBar(
            title = "Subtitles",
            onBack = onBack,
            modifier = Modifier.padding(top = 4.dp),
            rightContent = {
                Text(
                    text = "Done",
                    color = Violet,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable(onClick = handleSave)
                )
            }
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            PreviewCard(
                text = text,
                style = selectedStyle,
                font = selectedFont,
                textColor = selectedColor,
                textAlign = selectedAlignment.textAlign,
                positionY = positionY,
                strokeEnabled = strokeEnabled,
                shadowEnabled = shadowEnabled,
                backgroundEnabled = backgroundEnabled
            )

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionLabel("TEXT", colors.mu)
                TextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth(),
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.TextFields,
                            contentDescription = null,
                            tint = colors.mu
                        )
                    },
                    placeholder = {
                        Text(text = "Enter subtitle text", color = colors.mu)
                    },
                    singleLine = false,
                    minLines = 2,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.tx),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    shape = RoundedCornerShape(20.dp),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = colors.s1,
                        unfocusedContainerColor = colors.s1,
                        disabledContainerColor = colors.s1,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        cursorColor = Violet
                    )
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionLabel("ANIMATION STYLE", colors.mu)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    styleOptions.forEach { option ->
                        StyleCard(
                            option = option,
                            selected = option == selectedStyle,
                            onClick = { selectedStyle = option },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionLabel("FONT", colors.mu)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    fontOptions.forEach { option ->
                        FontPill(
                            label = option.name,
                            fontFamily = option.fontFamily,
                            selected = option == selectedFont,
                            onClick = { selectedFont = option },
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionLabel("COLOR", colors.mu)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    subtitleColors.forEach { option ->
                        ColorDot(
                            color = option,
                            selected = option == selectedColor,
                            onClick = { selectedColor = option }
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionLabel("ALIGNMENT", colors.mu)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    alignmentOptions.forEach { option ->
                        AlignmentButton(
                            option = option,
                            selected = option == selectedAlignment,
                            onClick = { selectedAlignment = option },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SectionLabel("VERTICAL POSITION", colors.mu)
                    Text(
                        text = "${positionY.toInt()}%",
                        color = colors.tx,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Slider(
                    value = positionY,
                    onValueChange = { positionY = it },
                    valueRange = 10f..90f,
                    colors = SliderDefaults.colors(
                        thumbColor = Violet,
                        activeTrackColor = Violet,
                        inactiveTrackColor = colors.s3
                    )
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionLabel("EFFECTS", colors.mu)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ToggleChip(
                        label = "Stroke",
                        active = strokeEnabled,
                        onClick = { strokeEnabled = !strokeEnabled },
                        modifier = Modifier.weight(1f)
                    )
                    ToggleChip(
                        label = "Shadow",
                        active = shadowEnabled,
                        onClick = { shadowEnabled = !shadowEnabled },
                        modifier = Modifier.weight(1f)
                    )
                    ToggleChip(
                        label = "Background",
                        active = backgroundEnabled,
                        onClick = { backgroundEnabled = !backgroundEnabled },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Button(
                onClick = handleSave,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Violet)
            ) {
                Text(
                    text = "Save Subtitle",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun PreviewCard(
    text: String,
    style: SubtitleStyleOption,
    font: FontOption,
    textColor: Color,
    textAlign: TextAlign,
    positionY: Float,
    strokeEnabled: Boolean,
    shadowEnabled: Boolean,
    backgroundEnabled: Boolean
) {
    val colors = LocalClipStackColors.current
    val subtitleText = if (text.isBlank()) "Your subtitle preview" else text
    val styleAccent = when (style.name) {
        "TikTok" -> Violet
        "Minimal" -> Color.White
        "Glow" -> Cyan
        else -> Amber
    }
    val styleTextStyle = when (style.name) {
        "TikTok" -> MaterialTheme.typography.headlineSmall.copy(
            fontFamily = font.fontFamily,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 0.2.sp
        )
        "Minimal" -> MaterialTheme.typography.titleLarge.copy(
            fontFamily = font.fontFamily,
            fontWeight = FontWeight.SemiBold
        )
        "Glow" -> MaterialTheme.typography.headlineSmall.copy(
            fontFamily = font.fontFamily,
            fontWeight = FontWeight.Bold,
            shadow = Shadow(color = Cyan.copy(alpha = 0.65f), blurRadius = 18f)
        )
        else -> MaterialTheme.typography.headlineMedium.copy(
            fontFamily = font.fontFamily,
            fontWeight = FontWeight.Black,
            letterSpacing = 0.4.sp
        )
    }
    val previewBackground = Brush.verticalGradient(
        colors = listOf(Color(0xFF11131A), Color(0xFF05060A))
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(24.dp))
            .background(previewBackground)
            .border(1.dp, colors.border.copy(alpha = 0.8f), RoundedCornerShape(24.dp))
            .padding(16.dp)
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .clip(RoundedCornerShape(999.dp))
                .background(colors.s2.copy(alpha = 0.9f))
                .padding(horizontal = 10.dp, vertical = 5.dp)
        ) {
            Text(
                text = "16:9 PREVIEW",
                color = colors.mu,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium
            )
        }

        val topOffset = maxHeight * (positionY / 100f)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = topOffset)
                .align(Alignment.TopCenter),
            contentAlignment = Alignment.Center
        ) {
            if (strokeEnabled) {
                Text(
                    text = subtitleText,
                    modifier = Modifier.fillMaxWidth(0.88f),
                    color = Color.Black.copy(alpha = 0.85f),
                    textAlign = textAlign,
                    style = styleTextStyle.copy(fontSize = (styleTextStyle.fontSize.value + 1f).sp),
                    maxLines = 3
                )
            }
            Text(
                text = subtitleText,
                modifier = Modifier
                    .fillMaxWidth(0.88f)
                    .background(
                        if (backgroundEnabled) styleAccent.copy(alpha = 0.18f) else Color.Transparent,
                        RoundedCornerShape(14.dp)
                    )
                    .padding(horizontal = if (backgroundEnabled) 12.dp else 0.dp, vertical = if (backgroundEnabled) 6.dp else 0.dp),
                color = textColor,
                textAlign = textAlign,
                style = styleTextStyle.merge(
                    TextStyle(
                        shadow = when {
                            shadowEnabled && style.name == "Glow" -> Shadow(
                                color = styleAccent.copy(alpha = 0.9f),
                                blurRadius = 22f
                            )
                            shadowEnabled -> Shadow(
                                color = Color.Black.copy(alpha = 0.55f),
                                offset = androidx.compose.ui.geometry.Offset(0f, 4f),
                                blurRadius = 12f
                            )
                            else -> Shadow(color = Color.Transparent)
                        }
                    )
                ),
                maxLines = 3
            )
        }
    }
}

@Composable
private fun SectionLabel(title: String, muted: Color) {
    Text(
        text = title,
        color = muted,
        fontSize = 10.sp,
        lineHeight = 10.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.sp
    )
}

@Composable
private fun StyleCard(
    option: SubtitleStyleOption,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalClipStackColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(colors.s1)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) Violet else colors.border,
                shape = RoundedCornerShape(18.dp)
            )
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (selected) Violet.copy(alpha = 0.16f) else colors.s2),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = option.name.take(1),
                color = if (selected) Violet else colors.mu,
                fontWeight = FontWeight.Bold
            )
        }
        Text(
            text = option.name,
            color = colors.tx,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = option.description,
            color = colors.mu,
            style = MaterialTheme.typography.labelSmall,
            lineHeight = 14.sp
        )
    }
}

@Composable
private fun FontPill(
    label: String,
    fontFamily: FontFamily,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = LocalClipStackColors.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) Violet else colors.s1)
            .border(
                width = if (selected) 0.dp else 1.dp,
                color = colors.border,
                shape = RoundedCornerShape(999.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Text(
            text = label,
            color = if (selected) Color.White else colors.tx,
            fontFamily = fontFamily,
            fontWeight = FontWeight.Medium,
            style = MaterialTheme.typography.labelLarge
        )
    }
}

@Composable
private fun ColorDot(
    color: Color,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = LocalClipStackColors.current
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(color)
            .border(
                width = if (selected) 3.dp else 1.dp,
                color = if (selected) colors.tx else colors.border,
                shape = CircleShape
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = if (color == Color.White || color == Color(0xFFFFE600)) Color.Black else Color.White,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun AlignmentButton(
    option: AlignmentOption,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalClipStackColors.current
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) Violet else colors.s1)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = option.icon,
            contentDescription = option.label,
            tint = if (selected) Color.White else colors.mu,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = option.label,
            color = if (selected) Color.White else colors.tx,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun ToggleChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalClipStackColors.current
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (active) Violet.copy(alpha = 0.14f) else colors.s1)
            .border(
                width = 1.dp,
                color = if (active) Violet.copy(alpha = 0.55f) else colors.border,
                shape = RoundedCornerShape(16.dp)
            )
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (active) Violet else colors.tx,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Medium
        )
    }
}

private data class SubtitleStyleOption(
    val name: String,
    val description: String
)

private data class FontOption(
    val name: String,
    val fontFamily: FontFamily
)

private data class AlignmentOption(
    val label: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val textAlign: TextAlign
)
