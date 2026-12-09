package com.example.clipstack.common.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.clipstack.common.ui.R

/**
 * The official Reelo Brand App Icon / Logo Mark.
 */
@Composable
fun ReeloMark(
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
) {
    Image(
        painter = painterResource(id = R.drawable.ic_reelo_logo),
        contentDescription = "Reelo Logo",
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(size * (224f / 1024f))),
    )
}

/**
 * Backward compatibility alias for ReeloMark.
 */
@Composable
fun ClipStackMark(
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
) {
    ReeloMark(modifier = modifier, size = size)
}
