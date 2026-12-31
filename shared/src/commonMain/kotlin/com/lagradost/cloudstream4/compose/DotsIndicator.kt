package com.lagradost.cloudstream4.compose

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import kotlin.math.absoluteValue
import kotlin.math.sign

@Composable
@PreviewLightDark
private fun Preview() {
    DotsIndicator(position = 5, desiredPosition = 4, total = 1)
}

@Composable
fun DotsIndicator(position: Int, desiredPosition: Int, total: Int) {
    val normalizedPosition = animateFloatAsState(targetValue = position.toFloat() - 1.0f)
    val normalizedDesiredPosition =
        animateFloatAsState(
            targetValue = desiredPosition.coerceIn(position - 1, position + 1).toFloat() - 1.0f
        )

    val renormalize = when (desiredPosition) {
        0 -> position - 2
        total - 1 -> position
        else -> position - 1
    }
    val centralize =
        animateFloatAsState(targetValue = renormalize.toFloat())

    Box(Modifier.height(20.dp).fillMaxWidth()) {
        if (total < 3) {
            return
        }
        Canvas(Modifier.fillMaxSize()) {
            val radius = 2.5.dp.toPx()
            val color = Color.White.copy(alpha = 0.4f)
            val radius3 = radius * 3.0f
            val offset = center

            val a = centralize.value - normalizedPosition.value
            val b = centralize.value - normalizedDesiredPosition.value

            drawCircle(
                Color.White,
                radius = radius,
                center = offset + Offset(radius3 * a, 0F)
            )
            drawCircle(
                Color.White,
                radius = radius,
                center = offset + Offset(radius3 * b, 0F)
            )
            drawRect(
                Color.White,
                topLeft = offset + Offset(radius3 * b, -radius),
                size = Size(
                    width = radius3 * (a - b),
                    height = radius * 2f
                )
            )

            val remainder = (normalizedDesiredPosition.value % 1.0f)
            val add = -radius3 * remainder

            drawCircle(
                color,
                radius = radius,
                center = offset + Offset(-radius3 + add, 0F)
            )
            drawCircle(
                color,
                radius = radius,
                center = center + Offset(add, 0F)
            )
            drawCircle(
                color, radius = radius,
                center = offset + Offset(radius3 + add, 0F)
            )
        }
    }
}