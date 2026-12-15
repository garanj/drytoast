package com.garan.drytoast.ui.settings

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

object DryToastIcons {

    val ArrowBack: ImageVector by lazy {
        ImageVector.Builder(
            name = "ArrowBack",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
            autoMirror = true,
        ).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(20f, 11f)
                horizontalLineTo(7.83f)
                lineTo(13.42f, 5.41f)
                lineTo(12f, 4f)
                lineTo(4f, 12f)
                lineTo(12f, 20f)
                lineTo(13.41f, 18.59f)
                lineTo(7.83f, 13f)
                horizontalLineTo(20f)
                verticalLineTo(11f)
                close()
            }
        }.build()
    }

    val Add: ImageVector by lazy {
        ImageVector.Builder(
            name = "Add",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(19f, 13f)
                horizontalLineTo(13f)
                verticalLineTo(19f)
                horizontalLineTo(11f)
                verticalLineTo(13f)
                horizontalLineTo(5f)
                verticalLineTo(11f)
                horizontalLineTo(11f)
                verticalLineTo(5f)
                horizontalLineTo(13f)
                verticalLineTo(11f)
                horizontalLineTo(19f)
                verticalLineTo(13f)
                close()
            }
        }.build()
    }

    val Remove: ImageVector by lazy {
        ImageVector.Builder(
            name = "Remove",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(19f, 13f)
                horizontalLineTo(5f)
                verticalLineTo(11f)
                horizontalLineTo(19f)
                verticalLineTo(13f)
                close()
            }
        }.build()
    }

    val Delete: ImageVector by lazy {
        ImageVector.Builder(
            name = "Delete",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(6f, 19f)
                curveTo(6f, 20.1f, 6.9f, 21f, 8f, 21f)
                horizontalLineTo(16f)
                curveTo(17.1f, 21f, 18f, 20.1f, 18f, 19f)
                verticalLineTo(7f)
                horizontalLineTo(6f)
                verticalLineTo(19f)
                close()
                moveTo(19f, 4f)
                horizontalLineTo(15.5f)
                lineTo(14.5f, 3f)
                horizontalLineTo(9.5f)
                lineTo(8.5f, 4f)
                horizontalLineTo(5f)
                verticalLineTo(6f)
                horizontalLineTo(19f)
                verticalLineTo(4f)
                close()
            }
        }.build()
    }

    val Close: ImageVector by lazy {
        ImageVector.Builder(
            name = "Close",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(19f, 6.41f)
                lineTo(17.59f, 5f)
                lineTo(12f, 10.59f)
                lineTo(6.41f, 5f)
                lineTo(5f, 6.41f)
                lineTo(10.59f, 12f)
                lineTo(5f, 17.59f)
                lineTo(6.41f, 19f)
                lineTo(12f, 13.41f)
                lineTo(17.59f, 19f)
                lineTo(19f, 17.59f)
                lineTo(13.41f, 12f)
                close()
            }
        }.build()
    }

    val Check: ImageVector by lazy {
        ImageVector.Builder(
            name = "Check",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(9f, 16.17f)
                lineTo(4.83f, 12f)
                lineTo(3.41f, 13.41f)
                lineTo(9f, 19f)
                lineTo(21f, 7f)
                lineTo(19.59f, 5.59f)
                close()
            }
        }.build()
    }

    /**
     * Tactile monochrome shield icon representing Guarded friction checkpoint.
     */
    val Shield: ImageVector by lazy {
        ImageVector.Builder(
            name = "Shield",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(12f, 2f)
                lineTo(4f, 5f)
                verticalLineTo(11f)
                curveTo(4f, 16.55f, 7.41f, 21.74f, 12f, 23f)
                curveTo(16.59f, 21.74f, 20f, 16.55f, 20f, 11f)
                verticalLineTo(5f)
                lineTo(12f, 2f)
                close()
                moveTo(12f, 4.19f)
                lineTo(18f, 6.44f)
                verticalLineTo(11f)
                curveTo(18f, 15.45f, 15.45f, 19.64f, 12f, 20.89f)
                curveTo(8.55f, 19.64f, 6f, 15.45f, 6f, 11f)
                verticalLineTo(6.44f)
                lineTo(12f, 4.19f)
                close()
            }
        }.build()
    }

    /**
     * Tactile monochrome circle-slash icon representing Blocked app state.
     */
    val Block: ImageVector by lazy {
        ImageVector.Builder(
            name = "Block",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(12f, 2f)
                curveTo(6.48f, 2f, 2f, 6.48f, 2f, 12f)
                curveTo(2f, 17.52f, 6.48f, 22f, 12f, 22f)
                curveTo(17.52f, 22f, 22f, 17.52f, 22f, 12f)
                curveTo(22f, 6.48f, 17.52f, 2f, 12f, 2f)
                close()
                moveTo(4f, 12f)
                curveTo(4f, 7.58f, 7.58f, 4f, 12f, 4f)
                curveTo(13.85f, 4f, 15.55f, 4.63f, 16.9f, 5.69f)
                lineTo(5.69f, 16.9f)
                curveTo(4.63f, 15.55f, 4f, 13.85f, 4f, 12f)
                close()
                moveTo(12f, 20f)
                curveTo(10.15f, 20f, 8.45f, 19.37f, 7.1f, 18.31f)
                lineTo(18.31f, 7.1f)
                curveTo(19.37f, 8.45f, 20f, 10.15f, 20f, 12f)
                curveTo(20f, 16.42f, 16.42f, 20f, 12f, 20f)
                close()
            }
        }.build()
    }

    val Schedule: ImageVector by lazy {
        ImageVector.Builder(
            name = "Schedule",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(11.99f, 2f)
                curveTo(6.47f, 2f, 2f, 6.48f, 2f, 12f)
                curveTo(2f, 17.52f, 6.47f, 22f, 11.99f, 22f)
                curveTo(17.52f, 22f, 22f, 17.52f, 22f, 12f)
                curveTo(22f, 6.48f, 17.52f, 2f, 11.99f, 2f)
                close()
                moveTo(12f, 20f)
                curveTo(7.58f, 20f, 4f, 16.42f, 4f, 12f)
                curveTo(4f, 7.58f, 7.58f, 4f, 12f, 4f)
                curveTo(16.42f, 4f, 20f, 7.58f, 20f, 12f)
                curveTo(20f, 16.42f, 16.42f, 20f, 12f, 20f)
                close()
                moveTo(12.5f, 7f)
                horizontalLineTo(11f)
                verticalLineTo(13f)
                lineTo(16.25f, 16.15f)
                lineTo(17f, 14.92f)
                lineTo(12.5f, 12.25f)
                verticalLineTo(7f)
                close()
            }
        }.build()
    }

    val DragHandle: ImageVector by lazy {
        ImageVector.Builder(
            name = "DragHandle",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(20f, 9f)
                horizontalLineTo(4f)
                verticalLineTo(11f)
                horizontalLineTo(20f)
                verticalLineTo(9f)
                close()
                moveTo(4f, 15f)
                horizontalLineTo(20f)
                verticalLineTo(13f)
                horizontalLineTo(4f)
                verticalLineTo(15f)
                close()
            }
        }.build()
    }

    val ChevronRight: ImageVector by lazy {
        ImageVector.Builder(
            name = "ChevronRight",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
            autoMirror = true,
        ).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(10f, 6f)
                lineTo(8.59f, 7.41f)
                lineTo(13.17f, 12f)
                lineTo(8.59f, 16.59f)
                lineTo(10f, 18f)
                lineTo(16f, 12f)
                close()
            }
        }.build()
    }

    val KeyboardArrowUp: ImageVector by lazy {
        ImageVector.Builder(
            name = "KeyboardArrowUp",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(7.41f, 15.41f)
                lineTo(12f, 10.83f)
                lineTo(16.59f, 15.41f)
                lineTo(18f, 14f)
                lineTo(12f, 8f)
                lineTo(6f, 14f)
                close()
            }
        }.build()
    }

    val KeyboardArrowDown: ImageVector by lazy {
        ImageVector.Builder(
            name = "KeyboardArrowDown",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(7.41f, 8.59f)
                lineTo(12f, 13.17f)
                lineTo(16.59f, 8.59f)
                lineTo(18f, 10f)
                lineTo(12f, 16f)
                lineTo(6f, 10f)
                close()
            }
        }.build()
    }

    val Edit: ImageVector by lazy {
        ImageVector.Builder(
            name = "Edit",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(3f, 17.25f)
                verticalLineTo(21f)
                horizontalLineTo(6.75f)
                lineTo(17.81f, 9.94f)
                lineTo(14.06f, 6.19f)
                lineTo(3f, 17.25f)
                close()
                moveTo(20.71f, 7.04f)
                curveTo(21.1f, 6.65f, 21.1f, 6.02f, 20.71f, 5.63f)
                lineTo(18.37f, 3.29f)
                curveTo(17.98f, 2.9f, 17.35f, 2.9f, 16.96f, 3.29f)
                lineTo(15.13f, 5.12f)
                lineTo(18.88f, 8.87f)
                lineTo(20.71f, 7.04f)
                close()
            }
        }.build()
    }

    /**
     * Canonical Material location pin outline icon representing Geo profiles.
     */
    val LocationOn: ImageVector by lazy {
        ImageVector.Builder(
            name = "LocationOn",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(12f, 2f)
                curveTo(8.13f, 2f, 5f, 5.13f, 5f, 9f)
                curveTo(5f, 14.25f, 12f, 22f, 12f, 22f)
                curveTo(12f, 22f, 19f, 14.25f, 19f, 9f)
                curveTo(19f, 5.13f, 15.87f, 2f, 12f, 2f)
                close()
                moveTo(7f, 9f)
                curveTo(7f, 6.24f, 9.24f, 4f, 12f, 4f)
                curveTo(14.76f, 4f, 17f, 6.24f, 17f, 9f)
                curveTo(17f, 11.88f, 14.12f, 16.19f, 12f, 18.88f)
                curveTo(9.92f, 16.21f, 7f, 11.85f, 7f, 9f)
                close()
                moveTo(12f, 6.5f)
                curveTo(10.62f, 6.5f, 9.5f, 7.62f, 9.5f, 9f)
                curveTo(9.5f, 10.38f, 10.62f, 11.5f, 12f, 11.5f)
                curveTo(13.38f, 11.5f, 14.5f, 10.38f, 14.5f, 9f)
                curveTo(14.5f, 7.62f, 13.38f, 6.5f, 12f, 6.5f)
                close()
            }
        }.build()
    }

    /**
     * Crosshair GPS fix icon for "Use Current Location".
     */
    val MyLocation: ImageVector by lazy {
        ImageVector.Builder(
            name = "MyLocation",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(12f, 8f)
                curveTo(9.79f, 8f, 8f, 9.79f, 8f, 12f)
                curveTo(8f, 14.21f, 9.79f, 16f, 12f, 16f)
                curveTo(14.21f, 16f, 16f, 14.21f, 16f, 12f)
                curveTo(16f, 9.79f, 14.21f, 8f, 12f, 8f)
                close()
                moveTo(20.94f, 11f)
                curveTo(20.48f, 6.83f, 17.17f, 3.52f, 13f, 3.06f)
                verticalLineTo(1f)
                horizontalLineTo(11f)
                verticalLineTo(3.06f)
                curveTo(6.83f, 3.52f, 3.52f, 6.83f, 3.06f, 11f)
                horizontalLineTo(1f)
                verticalLineTo(13f)
                horizontalLineTo(3.06f)
                curveTo(3.52f, 17.17f, 6.83f, 20.48f, 11f, 20.94f)
                verticalLineTo(23f)
                horizontalLineTo(13f)
                verticalLineTo(20.94f)
                curveTo(17.17f, 20.48f, 20.48f, 17.17f, 20.94f, 13f)
                horizontalLineTo(23f)
                verticalLineTo(11f)
                horizontalLineTo(20.94f)
                close()
                moveTo(12f, 19f)
                curveTo(8.13f, 19f, 5f, 15.87f, 5f, 12f)
                curveTo(5f, 8.13f, 8.13f, 5f, 12f, 5f)
                curveTo(15.87f, 5f, 19f, 8.13f, 19f, 12f)
                curveTo(19f, 15.87f, 15.87f, 19f, 12f, 19f)
                close()
            }
        }.build()
    }

    /**
     * External launch icon for "Open Map App".
     */
    val OpenInNew: ImageVector by lazy {
        ImageVector.Builder(
            name = "OpenInNew",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
            autoMirror = true,
        ).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(19f, 19f)
                horizontalLineTo(5f)
                verticalLineTo(5f)
                horizontalLineTo(12f)
                verticalLineTo(3f)
                horizontalLineTo(5f)
                curveTo(3.89f, 3f, 3f, 3.9f, 3f, 5f)
                verticalLineTo(19f)
                curveTo(3f, 20.1f, 3.89f, 21f, 5f, 21f)
                horizontalLineTo(19f)
                curveTo(20.1f, 21f, 21f, 20.1f, 21f, 19f)
                verticalLineTo(12f)
                horizontalLineTo(19f)
                verticalLineTo(19f)
                close()
                moveTo(14f, 3f)
                verticalLineTo(5f)
                horizontalLineTo(17.59f)
                lineTo(7.76f, 14.83f)
                lineTo(9.17f, 16.24f)
                lineTo(19f, 6.41f)
                verticalLineTo(10f)
                horizontalLineTo(21f)
                verticalLineTo(3f)
                horizontalLineTo(14f)
                close()
            }
        }.build()
    }

    /**
     * Canonical Material NFC coil icon representing NFC triggers.
     */
    val Nfc: ImageVector by lazy {
        ImageVector.Builder(
            name = "Nfc",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(20f, 2f)
                horizontalLineTo(4f)
                curveTo(2.9f, 2f, 2f, 2.9f, 2f, 4f)
                verticalLineTo(20f)
                curveTo(2f, 21.1f, 2.9f, 22f, 4f, 22f)
                horizontalLineTo(20f)
                curveTo(21.1f, 22f, 22f, 21.1f, 22f, 20f)
                verticalLineTo(4f)
                curveTo(22f, 2.9f, 21.1f, 2f, 20f, 2f)
                close()
                moveTo(20f, 20f)
                horizontalLineTo(4f)
                verticalLineTo(4f)
                horizontalLineTo(20f)
                verticalLineTo(20f)
                close()
                moveTo(18f, 6f)
                horizontalLineTo(13f)
                curveTo(11.9f, 6f, 11f, 6.9f, 11f, 8f)
                verticalLineTo(10.28f)
                curveTo(10.4f, 10.63f, 10f, 11.26f, 10f, 12f)
                curveTo(10f, 13.1f, 10.9f, 14f, 12f, 14f)
                curveTo(13.1f, 14f, 14f, 13.1f, 14f, 12f)
                curveTo(14f, 11.26f, 13.6f, 10.63f, 13f, 10.28f)
                verticalLineTo(8f)
                horizontalLineTo(16f)
                verticalLineTo(16f)
                horizontalLineTo(8f)
                verticalLineTo(8f)
                horizontalLineTo(10f)
                verticalLineTo(6f)
                horizontalLineTo(6f)
                verticalLineTo(18f)
                horizontalLineTo(18f)
                verticalLineTo(6f)
                close()
            }
        }.build()
    }

    /**
     * Canonical Material keypad / dialpad icon for launching the default dialer.
     */
    val Dialpad: ImageVector by lazy {
        ImageVector.Builder(
            name = "Dialpad",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(Color.White)) {
                val keys = arrayOf(
                    6f to 3f,
                    12f to 3f,
                    18f to 3f,
                    6f to 9f,
                    12f to 9f,
                    18f to 9f,
                    6f to 15f,
                    12f to 15f,
                    18f to 15f,
                    12f to 21f,
                )
                for ((cx, cy) in keys) {
                    moveTo(cx, cy - 2f)
                    curveTo(cx - 1.1f, cy - 2f, cx - 2f, cy - 1.1f, cx - 2f, cy)
                    curveTo(cx - 2f, cy + 1.1f, cx - 1.1f, cy + 2f, cx, cy + 2f)
                    curveTo(cx + 1.1f, cy + 2f, cx + 2f, cy + 1.1f, cx + 2f, cy)
                    curveTo(cx + 2f, cy - 1.1f, cx + 1.1f, cy - 2f, cx, cy - 2f)
                    close()
                }
            }
        }.build()
    }

    /**
     * Canonical Material keyboard outline icon for switching time pickers to text input mode.
     */
    val Keyboard: ImageVector by lazy {
        ImageVector.Builder(
            name = "Keyboard",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(20f, 5f)
                horizontalLineTo(4f)
                curveTo(2.9f, 5f, 2.01f, 5.9f, 2.01f, 7f)
                lineTo(2f, 17f)
                curveTo(2f, 18.1f, 2.9f, 19f, 4f, 19f)
                horizontalLineTo(20f)
                curveTo(21.1f, 19f, 22f, 18.1f, 22f, 17f)
                verticalLineTo(7f)
                curveTo(22f, 5.9f, 21.1f, 5f, 20f, 5f)
                close()
                moveTo(20f, 17f)
                horizontalLineTo(4f)
                verticalLineTo(7f)
                horizontalLineTo(20f)
                verticalLineTo(17f)
                close()
                moveTo(11f, 8f)
                horizontalLineTo(13f)
                verticalLineTo(10f)
                horizontalLineTo(11f)
                close()
                moveTo(11f, 11f)
                horizontalLineTo(13f)
                verticalLineTo(13f)
                horizontalLineTo(11f)
                close()
                moveTo(8f, 8f)
                horizontalLineTo(10f)
                verticalLineTo(10f)
                horizontalLineTo(8f)
                close()
                moveTo(8f, 11f)
                horizontalLineTo(10f)
                verticalLineTo(13f)
                horizontalLineTo(8f)
                close()
                moveTo(5f, 11f)
                horizontalLineTo(7f)
                verticalLineTo(13f)
                horizontalLineTo(5f)
                close()
                moveTo(5f, 8f)
                horizontalLineTo(7f)
                verticalLineTo(10f)
                horizontalLineTo(5f)
                close()
                moveTo(8f, 14f)
                horizontalLineTo(16f)
                verticalLineTo(16f)
                horizontalLineTo(8f)
                close()
                moveTo(14f, 11f)
                horizontalLineTo(16f)
                verticalLineTo(13f)
                horizontalLineTo(14f)
                close()
                moveTo(14f, 8f)
                horizontalLineTo(16f)
                verticalLineTo(10f)
                horizontalLineTo(14f)
                close()
                moveTo(17f, 11f)
                horizontalLineTo(19f)
                verticalLineTo(13f)
                horizontalLineTo(17f)
                close()
                moveTo(17f, 8f)
                horizontalLineTo(19f)
                verticalLineTo(10f)
                horizontalLineTo(17f)
                close()
            }
        }.build()
    }

    /**
     * Canonical Material `help_outline` icon for opening the offline launcher quick-reference sheet.
     */
    val HelpOutline: ImageVector by lazy {
        ImageVector.Builder(
            name = "HelpOutline",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(11f, 18f)
                horizontalLineTo(13f)
                verticalLineTo(16f)
                horizontalLineTo(11f)
                verticalLineTo(18f)
                close()
                moveTo(12f, 2f)
                curveTo(6.48f, 2f, 2f, 6.48f, 2f, 12f)
                curveTo(2f, 17.52f, 6.48f, 22f, 12f, 22f)
                curveTo(17.52f, 22f, 22f, 17.52f, 22f, 12f)
                curveTo(22f, 6.48f, 17.52f, 2f, 12f, 2f)
                close()
                moveTo(12f, 20f)
                curveTo(7.59f, 20f, 4f, 16.41f, 4f, 12f)
                curveTo(4f, 7.59f, 7.59f, 4f, 12f, 4f)
                curveTo(16.41f, 4f, 20f, 7.59f, 20f, 12f)
                curveTo(20f, 16.41f, 16.41f, 20f, 12f, 20f)
                close()
                moveTo(12f, 6f)
                curveTo(9.79f, 6f, 8f, 7.79f, 8f, 10f)
                horizontalLineTo(10f)
                curveTo(10f, 8.9f, 10.9f, 8f, 12f, 8f)
                curveTo(13.1f, 8f, 14f, 8.9f, 14f, 10f)
                curveTo(14f, 12f, 11f, 11.75f, 11f, 15f)
                horizontalLineTo(13f)
                curveTo(13f, 12.75f, 16f, 12.5f, 16f, 10f)
                curveTo(16f, 7.79f, 14.21f, 6f, 12f, 6f)
                close()
            }
        }.build()
    }

    /**
     * Canonical Material outlined `settings` gear icon for opening Dry Toast Settings from Home.
     */
    val Settings: ImageVector by lazy {
        ImageVector.Builder(
            name = "Settings",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(19.43f, 12.98f)
                curveTo(19.47f, 12.66f, 19.5f, 12.34f, 19.5f, 12f)
                curveTo(19.5f, 11.66f, 19.47f, 11.34f, 19.43f, 11.02f)
                lineTo(21.54f, 9.37f)
                curveTo(21.73f, 9.22f, 21.78f, 8.95f, 21.66f, 8.73f)
                lineTo(19.66f, 5.27f)
                curveTo(19.54f, 5.05f, 19.27f, 4.97f, 19.05f, 5.05f)
                lineTo(16.56f, 6.05f)
                curveTo(16.04f, 5.65f, 15.48f, 5.32f, 14.87f, 5.07f)
                lineTo(14.49f, 2.42f)
                curveTo(14.46f, 2.18f, 14.25f, 2f, 14f, 2f)
                horizontalLineTo(10f)
                curveTo(9.75f, 2f, 9.54f, 2.18f, 9.51f, 2.42f)
                lineTo(9.13f, 5.07f)
                curveTo(8.52f, 5.32f, 7.96f, 5.66f, 7.44f, 6.05f)
                lineTo(4.95f, 5.05f)
                curveTo(4.72f, 4.96f, 4.46f, 5.05f, 4.34f, 5.27f)
                lineTo(2.34f, 8.73f)
                curveTo(2.21f, 8.95f, 2.27f, 9.22f, 2.46f, 9.37f)
                lineTo(4.57f, 11.02f)
                curveTo(4.53f, 11.34f, 4.5f, 11.67f, 4.5f, 12f)
                curveTo(4.5f, 12.33f, 4.53f, 12.66f, 4.57f, 12.98f)
                lineTo(2.46f, 14.63f)
                curveTo(2.27f, 14.78f, 2.22f, 15.05f, 2.34f, 15.27f)
                lineTo(4.34f, 18.73f)
                curveTo(4.46f, 18.95f, 4.73f, 19.03f, 4.95f, 18.95f)
                lineTo(7.44f, 17.95f)
                curveTo(7.96f, 18.35f, 8.52f, 18.68f, 9.13f, 18.93f)
                lineTo(9.51f, 21.58f)
                curveTo(9.54f, 21.82f, 9.75f, 22f, 10f, 22f)
                horizontalLineTo(14f)
                curveTo(14.25f, 22f, 14.46f, 21.82f, 14.49f, 21.58f)
                lineTo(14.87f, 18.93f)
                curveTo(15.48f, 18.68f, 16.04f, 18.34f, 16.56f, 17.95f)
                lineTo(19.05f, 18.95f)
                curveTo(19.28f, 19.04f, 19.54f, 18.95f, 19.66f, 18.73f)
                lineTo(21.66f, 15.27f)
                curveTo(21.78f, 15.05f, 21.73f, 14.78f, 21.54f, 14.63f)
                lineTo(19.43f, 12.98f)
                close()
                moveTo(17.45f, 11.27f)
                curveTo(17.49f, 11.58f, 17.5f, 11.79f, 17.5f, 12f)
                curveTo(17.5f, 12.21f, 17.48f, 12.43f, 17.45f, 12.73f)
                lineTo(17.31f, 13.86f)
                lineTo(18.2f, 14.56f)
                lineTo(19.28f, 15.4f)
                lineTo(18.58f, 16.61f)
                lineTo(17.31f, 16.1f)
                lineTo(16.27f, 15.68f)
                lineTo(15.37f, 16.36f)
                curveTo(14.94f, 16.68f, 14.53f, 16.92f, 14.12f, 17.09f)
                lineTo(13.06f, 17.52f)
                lineTo(12.91f, 18.65f)
                lineTo(12.73f, 20f)
                horizontalLineTo(11.33f)
                lineTo(11.15f, 18.65f)
                lineTo(11f, 17.52f)
                lineTo(9.94f, 17.09f)
                curveTo(9.5f, 16.91f, 9.09f, 16.67f, 8.69f, 16.36f)
                lineTo(7.79f, 15.68f)
                lineTo(6.75f, 16.1f)
                lineTo(5.48f, 16.61f)
                lineTo(4.78f, 15.4f)
                lineTo(5.86f, 14.56f)
                lineTo(6.75f, 13.86f)
                lineTo(6.61f, 12.73f)
                curveTo(6.58f, 12.43f, 6.56f, 12.21f, 6.56f, 12f)
                curveTo(6.56f, 11.79f, 6.58f, 11.57f, 6.61f, 11.27f)
                lineTo(6.75f, 10.14f)
                lineTo(5.86f, 9.44f)
                lineTo(4.78f, 8.6f)
                lineTo(5.48f, 7.39f)
                lineTo(6.75f, 7.9f)
                lineTo(7.79f, 8.32f)
                lineTo(8.69f, 7.64f)
                curveTo(9.12f, 7.32f, 9.53f, 7.08f, 9.94f, 6.91f)
                lineTo(11f, 6.48f)
                lineTo(11.15f, 5.35f)
                lineTo(11.33f, 4f)
                horizontalLineTo(12.73f)
                lineTo(12.91f, 5.35f)
                lineTo(13.06f, 6.48f)
                lineTo(14.12f, 6.91f)
                curveTo(14.56f, 7.09f, 14.97f, 7.33f, 15.37f, 7.64f)
                lineTo(16.27f, 8.32f)
                lineTo(17.31f, 7.9f)
                lineTo(18.58f, 7.39f)
                lineTo(19.28f, 8.6f)
                lineTo(18.2f, 9.44f)
                lineTo(17.31f, 10.14f)
                lineTo(17.45f, 11.27f)
                close()
                moveTo(12f, 8f)
                curveTo(9.79f, 8f, 8f, 9.79f, 8f, 12f)
                curveTo(8f, 14.21f, 9.79f, 16f, 12f, 16f)
                curveTo(14.21f, 16f, 16f, 14.21f, 16f, 12f)
                curveTo(16f, 9.79f, 14.21f, 8f, 12f, 8f)
                close()
                moveTo(12f, 14f)
                curveTo(10.9f, 14f, 10f, 13.1f, 10f, 12f)
                curveTo(10f, 10.9f, 10.9f, 10f, 12f, 10f)
                curveTo(13.1f, 10f, 14f, 10.9f, 14f, 12f)
                curveTo(14f, 13.1f, 13.1f, 14f, 12f, 14f)
                close()
            }
        }.build()
    }

    /**
     * Crisp geometric command-prompt glyph (`>_`) distinguishing Dry Toast internal actions in search.
     */
    val CommandPrompt: ImageVector by lazy {
        ImageVector.Builder(
            name = "CommandPrompt",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
            autoMirror = true,
        ).apply {
            path(fill = SolidColor(Color.White)) {
                // Leading chevron '>'
                moveTo(4f, 6.59f)
                lineTo(5.41f, 5.17f)
                lineTo(12.24f, 12f)
                lineTo(5.41f, 18.83f)
                lineTo(4f, 17.41f)
                lineTo(9.41f, 12f)
                close()
                // Trailing prompt bar '_'
                moveTo(12f, 17f)
                horizontalLineTo(20f)
                verticalLineTo(19f)
                horizontalLineTo(12f)
                close()
            }
        }.build()
    }

    /**
     * Crisp geometric corner-return arrow (`↳`) distinguishing static manifest app shortcuts.
     */
    val ShortcutArrow: ImageVector by lazy {
        ImageVector.Builder(
            name = "ShortcutArrow",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
            autoMirror = true,
        ).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(19f, 15f)
                lineTo(13f, 21f)
                lineTo(11.58f, 19.58f)
                lineTo(15.17f, 16f)
                horizontalLineTo(4f)
                verticalLineTo(4f)
                horizontalLineTo(6f)
                verticalLineTo(14f)
                horizontalLineTo(15.17f)
                lineTo(11.58f, 10.42f)
                lineTo(13f, 9f)
                lineTo(19f, 15f)
                close()
            }
        }.build()
    }
}
