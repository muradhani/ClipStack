package com.example.clipstack.feature.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.clipstack.common.ui.components.BackBar
import com.example.clipstack.common.ui.theme.Cyan
import com.example.clipstack.common.ui.theme.LocalClipStackColors
import com.example.clipstack.common.ui.theme.Violet

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
    hardwareAccelerationEnabled: Boolean = true,
    onHardwareAccelerationChanged: (Boolean) -> Unit = {},
    notificationsEnabled: Boolean = true,
    onNotificationsChanged: (Boolean) -> Unit = {},
    isPro: Boolean = false,
    onUpgrade: (android.app.Activity) -> Unit = {}
) {
    val colors = LocalClipStackColors.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        BackBar(
            title = "Settings",
            onBack = onBack,
            modifier = Modifier.padding(top = 4.dp)
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp)
        ) {
            Spacer(modifier = Modifier.height(4.dp))
            if (!isPro) {
                ProCard(onClick = { onUpgrade(it) })
            } else {
                ProStatusCard()
            }

            SettingsSection(title = "APPEARANCE") {
                SettingsRow(
                    icon = { MoonSunIcon(isDarkTheme = isDarkTheme, tint = colors.tx) },
                    title = "Theme",
                    trailing = {
                        ThemeSegmentedToggle(
                            isDarkTheme = isDarkTheme,
                            onToggleTheme = onToggleTheme
                        )
                    }
                )
            }

            SettingsSection(title = "PERFORMANCE") {
                SettingsRow(
                    icon = { AccelerationIcon(tint = colors.tx) },
                    title = "Hardware Acceleration",
                    trailing = {
                        ClipStackSwitch(
                            checked = hardwareAccelerationEnabled,
                            onCheckedChange = { onHardwareAccelerationChanged(it) }
                        )
                    }
                )
                SettingsRow(
                    icon = { GpuIcon(tint = colors.tx) },
                    title = "GPU Encoder",
                    value = "MediaCodec (H.264)",
                    trailing = { ChevronIndicator(color = colors.mu) }
                )
            }

            SettingsSection(title = "EXPORT") {
                SettingsRow(
                    icon = { FolderIcon(tint = colors.tx) },
                    title = "Export Location",
                    value = "Downloads / ClipStack",
                    trailing = { ChevronIndicator(color = colors.mu) }
                )
                SettingsRow(
                    icon = { FileIcon(tint = colors.tx) },
                    title = "Default Format",
                    value = "MP4 (H.264 / AAC)",
                    trailing = { ChevronIndicator(color = colors.mu) }
                )
            }

            SettingsSection(title = "APP") {
                SettingsRow(
                    icon = { GlobeIcon(tint = colors.tx) },
                    title = "Language",
                    value = "English (United States)",
                    trailing = { ChevronIndicator(color = colors.mu) }
                )
                SettingsRow(
                    icon = { BellIcon(tint = colors.tx) },
                    title = "Notifications",
                    trailing = {
                        ClipStackSwitch(
                            checked = notificationsEnabled,
                            onCheckedChange = { onNotificationsChanged(it) }
                        )
                    }
                )
            }

            SettingsSection(title = "ABOUT") {
                SettingsRow(
                    icon = { InfoIcon(tint = colors.tx) },
                    title = "ClipStack",
                    value = "Version 2.4.1 · Build 241",
                    trailing = { ChevronIndicator(color = colors.mu) }
                )
            }

            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}

@Composable
private fun ProCard(onClick: (android.app.Activity) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(Color(0xFF2A1470), Violet)
                )
            )
            .clickable { 
                val activity = context as? android.app.Activity
                if (activity != null) onClick(activity)
            }
            .padding(20.dp)
    ) {
        Box(
            modifier = Modifier
                .size(132.dp)
                .offset(x = 88.dp, y = (-40).dp)
                .clip(CircleShape)
                .background(Cyan.copy(alpha = 0.20f))
                .align(Alignment.TopEnd)
        )

        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ZapIcon()
                Text(
                    text = "CLIPSTACK PRO",
                    color = Cyan,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.1.sp
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Unlock everything",
                    color = Color.White,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "4K export · No watermark · All templates",
                    color = Color.White.copy(alpha = 0.74f),
                    fontSize = 13.sp
                )
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(Cyan)
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Text(
                    text = "\$4.99/mo",
                    color = Color(0xFF09101E),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun ProStatusCard() {
    val colors = LocalClipStackColors.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Brush.horizontalGradient(listOf(Color(0xFF00C2FF), Color(0xFF007AFF))))
            .padding(20.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ZapIcon()
                Spacer(modifier = Modifier.width(8.dp))
                Text("PRO ACCOUNT ACTIVE", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            Text("You have unlimited access to all features.", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable () -> Unit
) {
    val colors = LocalClipStackColors.current

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = title,
            color = colors.mu,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.2.sp
        )
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            content()
        }
    }
}

@Composable
private fun SettingsRow(
    icon: @Composable () -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    value: String? = null,
    trailing: @Composable () -> Unit
) {
    val colors = LocalClipStackColors.current

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.s1)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(colors.s2),
            contentAlignment = Alignment.Center
        ) {
            icon()
        }
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = title,
            color = colors.tx,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f)
        )
        if (value != null) {
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = value,
                color = colors.mu,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        trailing()
    }
}

@Composable
private fun ThemeSegmentedToggle(
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit
) {
    val colors = LocalClipStackColors.current

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(colors.s2)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        ThemeSegment(
            label = "Dark",
            active = isDarkTheme,
            onClick = { if (!isDarkTheme) onToggleTheme() }
        )
        ThemeSegment(
            label = "Light",
            active = !isDarkTheme,
            onClick = { if (isDarkTheme) onToggleTheme() }
        )
    }
}

@Composable
private fun ThemeSegment(
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    val colors = LocalClipStackColors.current

    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) Violet else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) {
        Text(
            text = label,
            color = if (active) Color.White else colors.mu,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun ClipStackSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalClipStackColors.current

    Box(
        modifier = modifier
            .requiredSize(width = 44.dp, height = 24.dp)
            .clip(RoundedCornerShape(50))
            .background(if (checked) Violet else colors.s3)
            .clickable { onCheckedChange(!checked) }
            .padding(3.dp)
    ) {
        Box(
            modifier = Modifier
                .size(18.dp)
                .offset(x = if (checked) 20.dp else 0.dp)
                .clip(CircleShape)
                .background(Color.White)
        )
    }
}

@Composable
private fun ChevronIndicator(color: Color) {
    Canvas(modifier = Modifier.size(14.dp)) {
        val path = Path().apply {
            moveTo(size.width * 0.28f, size.height * 0.18f)
            lineTo(size.width * 0.70f, size.height * 0.50f)
            lineTo(size.width * 0.28f, size.height * 0.82f)
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = size.minDimension * 0.12f, cap = StrokeCap.Round)
        )
    }
}

@Composable
private fun ZapIcon() {
    Canvas(modifier = Modifier.size(14.dp)) {
        val path = Path().apply {
            moveTo(size.width * 0.52f, 0f)
            lineTo(size.width * 0.18f, size.height * 0.54f)
            lineTo(size.width * 0.44f, size.height * 0.54f)
            lineTo(size.width * 0.34f, size.height)
            lineTo(size.width * 0.82f, size.height * 0.38f)
            lineTo(size.width * 0.56f, size.height * 0.38f)
            close()
        }
        drawPath(path = path, color = Cyan)
    }
}

@Composable
private fun MoonSunIcon(
    isDarkTheme: Boolean,
    tint: Color
) {
    val s2Color = LocalClipStackColors.current.s2
    if (isDarkTheme) {
        Canvas(modifier = Modifier.size(16.dp)) {
            drawCircle(color = tint, radius = size.minDimension * 0.34f)
            drawCircle(
                color = s2Color,
                radius = size.minDimension * 0.34f,
                center = Offset(size.width * 0.60f, size.height * 0.38f),
                blendMode = BlendMode.SrcOver
            )
        }
    } else {
        Canvas(modifier = Modifier.size(16.dp)) {
            drawCircle(color = tint, radius = size.minDimension * 0.24f)
            val stroke = size.minDimension * 0.10f
            listOf(
                Offset(size.width / 2f, 1.5f),
                Offset(size.width / 2f, size.height - 1.5f),
                Offset(1.5f, size.height / 2f),
                Offset(size.width - 1.5f, size.height / 2f),
                Offset(size.width * 0.18f, size.height * 0.18f),
                Offset(size.width * 0.82f, size.height * 0.18f),
                Offset(size.width * 0.18f, size.height * 0.82f),
                Offset(size.width * 0.82f, size.height * 0.82f)
            ).forEach { end ->
                val start = Offset(
                    x = size.width / 2f + (end.x - size.width / 2f) * 0.58f,
                    y = size.height / 2f + (end.y - size.height / 2f) * 0.58f
                )
                drawLine(color = tint, start = start, end = end, strokeWidth = stroke, cap = StrokeCap.Round)
            }
        }
    }
}

@Composable
private fun AccelerationIcon(tint: Color) {
    Canvas(modifier = Modifier.size(16.dp)) {
        drawRoundRect(
            color = tint,
            topLeft = Offset(size.width * 0.18f, size.height * 0.46f),
            size = Size(size.width * 0.42f, size.height * 0.18f),
            cornerRadius = CornerRadius(size.minDimension * 0.08f)
        )
        drawPath(
            path = Path().apply {
                moveTo(size.width * 0.62f, size.height * 0.30f)
                lineTo(size.width * 0.86f, size.height * 0.50f)
                lineTo(size.width * 0.62f, size.height * 0.70f)
                close()
            },
            color = tint
        )
    }
}

@Composable
private fun GpuIcon(tint: Color) {
    Canvas(modifier = Modifier.size(16.dp)) {
        drawRoundRect(
            color = tint,
            topLeft = Offset(size.width * 0.20f, size.height * 0.22f),
            size = Size(size.width * 0.60f, size.height * 0.56f),
            cornerRadius = CornerRadius(size.minDimension * 0.12f),
            style = Stroke(width = size.minDimension * 0.10f)
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(size.width * 0.34f, size.height * 0.36f),
            size = Size(size.width * 0.32f, size.height * 0.28f),
            cornerRadius = CornerRadius(size.minDimension * 0.06f),
            style = Stroke(width = size.minDimension * 0.08f)
        )
        repeat(3) { index ->
            val x = size.width * (0.12f + index * 0.25f)
            drawLine(
                color = tint,
                start = Offset(x, size.height * 0.82f),
                end = Offset(x, size.height),
                strokeWidth = size.minDimension * 0.07f,
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
private fun FolderIcon(tint: Color) {
    Canvas(modifier = Modifier.size(16.dp)) {
        val path = Path().apply {
            moveTo(size.width * 0.10f, size.height * 0.36f)
            lineTo(size.width * 0.34f, size.height * 0.36f)
            lineTo(size.width * 0.44f, size.height * 0.24f)
            lineTo(size.width * 0.90f, size.height * 0.24f)
            lineTo(size.width * 0.90f, size.height * 0.78f)
            lineTo(size.width * 0.10f, size.height * 0.78f)
            close()
        }
        drawPath(path = path, color = tint)
    }
}

@Composable
private fun FileIcon(tint: Color) {
    Canvas(modifier = Modifier.size(16.dp)) {
        val outline = Path().apply {
            moveTo(size.width * 0.26f, size.height * 0.14f)
            lineTo(size.width * 0.62f, size.height * 0.14f)
            lineTo(size.width * 0.80f, size.height * 0.32f)
            lineTo(size.width * 0.80f, size.height * 0.86f)
            lineTo(size.width * 0.26f, size.height * 0.86f)
            close()
        }
        drawPath(path = outline, color = tint, style = Stroke(width = size.minDimension * 0.10f))
        drawLine(
            color = tint,
            start = Offset(size.width * 0.60f, size.height * 0.14f),
            end = Offset(size.width * 0.60f, size.height * 0.34f),
            strokeWidth = size.minDimension * 0.10f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(size.width * 0.60f, size.height * 0.34f),
            end = Offset(size.width * 0.80f, size.height * 0.34f),
            strokeWidth = size.minDimension * 0.10f,
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun GlobeIcon(tint: Color) {
    Canvas(modifier = Modifier.size(16.dp)) {
        drawCircle(color = tint, style = Stroke(width = size.minDimension * 0.10f))
        drawArc(
            color = tint,
            startAngle = -90f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(size.width * 0.18f, size.height * 0.10f),
            size = Size(size.width * 0.64f, size.height * 0.80f),
            style = Stroke(width = size.minDimension * 0.08f)
        )
        drawArc(
            color = tint,
            startAngle = 90f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(size.width * 0.18f, size.height * 0.10f),
            size = Size(size.width * 0.64f, size.height * 0.80f),
            style = Stroke(width = size.minDimension * 0.08f)
        )
        drawLine(
            color = tint,
            start = Offset(size.width * 0.10f, size.height / 2f),
            end = Offset(size.width * 0.90f, size.height / 2f),
            strokeWidth = size.minDimension * 0.08f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(size.width / 2f, size.height * 0.10f),
            end = Offset(size.width / 2f, size.height * 0.90f),
            strokeWidth = size.minDimension * 0.08f,
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun BellIcon(tint: Color) {
    Canvas(modifier = Modifier.size(16.dp)) {
        drawArc(
            color = tint,
            startAngle = 200f,
            sweepAngle = 140f,
            useCenter = false,
            topLeft = Offset(size.width * 0.18f, size.height * 0.10f),
            size = Size(size.width * 0.64f, size.height * 0.68f),
            style = Stroke(width = size.minDimension * 0.10f)
        )
        drawLine(
            color = tint,
            start = Offset(size.width * 0.22f, size.height * 0.68f),
            end = Offset(size.width * 0.78f, size.height * 0.68f),
            strokeWidth = size.minDimension * 0.10f,
            cap = StrokeCap.Round
        )
        drawCircle(
            color = tint,
            radius = size.minDimension * 0.08f,
            center = Offset(size.width / 2f, size.height * 0.82f)
        )
    }
}

@Composable
private fun InfoIcon(tint: Color) {
    Canvas(modifier = Modifier.size(16.dp)) {
        drawCircle(color = tint, style = Stroke(width = size.minDimension * 0.10f))
        drawCircle(
            color = tint,
            radius = size.minDimension * 0.06f,
            center = Offset(size.width / 2f, size.height * 0.30f)
        )
        drawLine(
            color = tint,
            start = Offset(size.width / 2f, size.height * 0.42f),
            end = Offset(size.width / 2f, size.height * 0.70f),
            strokeWidth = size.minDimension * 0.10f,
            cap = StrokeCap.Round
        )
    }
}
