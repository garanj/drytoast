package com.garan.drytoast.barcode

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import com.garan.drytoast.ui.theme.PureWhite

object BarcodeScannerIcons {

    /**
     * Tactile 4-corner reticle framing vertical barcode bars.
     */
    val BarcodeScan: ImageVector by lazy {
        ImageVector.Builder(
            name = "BarcodeScan",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(PureWhite)) {
                // Top-left bracket
                moveTo(3f, 8f)
                horizontalLineTo(5f)
                verticalLineTo(5f)
                horizontalLineTo(8f)
                verticalLineTo(3f)
                horizontalLineTo(3f)
                close()
                // Top-right bracket
                moveTo(16f, 3f)
                verticalLineTo(5f)
                horizontalLineTo(19f)
                verticalLineTo(8f)
                horizontalLineTo(21f)
                verticalLineTo(3f)
                close()
                // Bottom-left bracket
                moveTo(3f, 16f)
                verticalLineTo(21f)
                horizontalLineTo(8f)
                verticalLineTo(19f)
                horizontalLineTo(5f)
                verticalLineTo(16f)
                close()
                // Bottom-right bracket
                moveTo(19f, 19f)
                horizontalLineTo(16f)
                verticalLineTo(21f)
                horizontalLineTo(21f)
                verticalLineTo(16f)
                horizontalLineTo(19f)
                close()
                // Vertical barcode bars
                moveTo(7f, 7f)
                horizontalLineTo(9f)
                verticalLineTo(17f)
                horizontalLineTo(7f)
                close()
                moveTo(11f, 7f)
                horizontalLineTo(13f)
                verticalLineTo(17f)
                horizontalLineTo(11f)
                close()
                moveTo(15f, 7f)
                horizontalLineTo(17f)
                verticalLineTo(17f)
                horizontalLineTo(15f)
                close()
            }
        }.build()
    }

    /**
     * Lightning bolt icon for Torch ON.
     */
    val FlashOn: ImageVector by lazy {
        ImageVector.Builder(
            name = "FlashOn",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(PureWhite)) {
                moveTo(7f, 2f)
                verticalLineTo(13f)
                horizontalLineTo(10f)
                verticalLineTo(22f)
                lineTo(17f, 10f)
                horizontalLineTo(13f)
                lineTo(17f, 2f)
                close()
            }
        }.build()
    }

    /**
     * Slashed lightning bolt icon for Torch OFF.
     */
    val FlashOff: ImageVector by lazy {
        ImageVector.Builder(
            name = "FlashOff",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(PureWhite)) {
                moveTo(3.27f, 3f)
                lineTo(2f, 4.27f)
                lineTo(7f, 9.27f)
                verticalLineTo(13f)
                horizontalLineTo(10f)
                verticalLineTo(22f)
                lineTo(13.58f, 15.86f)
                lineTo(17.73f, 20f)
                lineTo(19f, 18.73f)
                lineTo(3.27f, 3f)
                close()
                moveTo(17f, 10f)
                horizontalLineTo(13f)
                lineTo(17f, 2f)
                horizontalLineTo(7f)
                verticalLineTo(4.18f)
                lineTo(15.46f, 12.64f)
                close()
            }
        }.build()
    }
}

@Composable
internal fun MonochromeCornerTickReticle(modifier: Modifier = Modifier) {
    val tickColor = MaterialTheme.colorScheme.onBackground
    val guideColor = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier = modifier) {
        val strokePx = 1.5.dp.toPx()
        val hairlinePx = 1.dp.toPx()
        val tickLen = 28.dp.toPx()
        val w = size.width
        val h = size.height

        drawLine(
            color = guideColor,
            start = Offset(x = tickLen, y = h / 2f),
            end = Offset(x = w - tickLen, y = h / 2f),
            strokeWidth = hairlinePx,
        )

        drawLine(tickColor, Offset(0f, 0f), Offset(tickLen, 0f), strokePx)
        drawLine(tickColor, Offset(0f, 0f), Offset(0f, tickLen), strokePx)

        drawLine(tickColor, Offset(w - tickLen, 0f), Offset(w, 0f), strokePx)
        drawLine(tickColor, Offset(w, 0f), Offset(w, tickLen), strokePx)

        drawLine(tickColor, Offset(0f, h - tickLen), Offset(0f, h), strokePx)
        drawLine(tickColor, Offset(0f, h), Offset(tickLen, h), strokePx)

        drawLine(tickColor, Offset(w - tickLen, h), Offset(w, h), strokePx)
        drawLine(tickColor, Offset(w, h - tickLen), Offset(w, h), strokePx)
    }
}
