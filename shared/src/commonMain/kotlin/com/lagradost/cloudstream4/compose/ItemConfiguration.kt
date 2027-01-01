package com.lagradost.cloudstream4.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.vectorResource

/**
 * We have this here to make it easier to access the configuration of how *many* items
 * should be displayed, to prevent each item from having a collection of settings.
 * */
@Immutable
data class ItemConfiguration(
    val hd: Boolean,
    val dub: Boolean,
    val sub: Boolean,
    val rating: Boolean,
    val title: Boolean,
    val episode: Boolean,
    val bottomTitle: Boolean,
    val posterSize: Int,
    /** This is an optimization, as we want to avoid bitmap#prepareToDraw */
    val star: ImageBitmap,
    val horizontalFallbackPoster: ImageBitmap,
    val verticalFallbackPoster: ImageBitmap,
    val horizontalPosterWidth : Dp,
    val horizontalPosterHeight : Dp,
    val verticalPosterWidth : Dp,
    val verticalPosterHeight : Dp,
)

/**
 * This pre-renders a vector drawable to a bitmap with the specified (or default) size
 * to avoid pop-ins jank when rendering the same image 10+ times in the same frame.
 * */
@Composable
fun rememberVectorAsBitmap(
    drawable: DrawableResource,
    width: Dp? = null,
    height: Dp? = null,
): ImageBitmap {
    val density = LocalDensity.current
    val imageVector = vectorResource(drawable)
    val painter = rememberVectorPainter(imageVector)
    val layoutDirection = LocalLayoutDirection.current

    return remember(imageVector, width, height, density, layoutDirection) {
        val width = width ?: imageVector.defaultWidth
        val height = height ?: imageVector.defaultHeight

        val pxWidth = with(density) { width.roundToPx().coerceAtLeast(1) }
        val pxHeight = with(density) { height.roundToPx().coerceAtLeast(1) }

        val imageBitmap = ImageBitmap(pxWidth, pxHeight)
        val canvas = Canvas(imageBitmap)
        val drawScope = CanvasDrawScope()

        drawScope.draw(
            density = density,
            layoutDirection = layoutDirection,
            canvas = canvas,
            size = Size(pxWidth.toFloat(), pxHeight.toFloat()),
        ) {
            with(painter) {
                draw(size = size)
            }
        }

        imageBitmap
    }
}
val LocalItemConfiguration: ProvidableCompositionLocal<ItemConfiguration> =
    staticCompositionLocalOf { throw IllegalStateException("ItemConfiguration must be initialized") }