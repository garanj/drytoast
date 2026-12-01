package com.garan.drytoast.ui.friction

internal const val SLICE_COUNT = 8
internal const val VIEWBOX_SIZE = 250f
internal const val ISO_ORIGIN_X = 94f
internal const val ISO_ORIGIN_Y = 136f
internal const val ISO_COS = 0.8660254f
internal const val ISO_SIN = 0.5f

internal const val TOASTER_LENGTH = 132f
internal const val TOASTER_WIDTH = 64f
internal const val TOASTER_HEIGHT = 62f

internal const val DIAL_CENTER_X_WORLD = TOASTER_LENGTH - 31f
internal const val DIAL_CENTER_Z_WORLD = 34f
internal const val DIAL_KNOB_SEGMENTS = 28
internal const val DIAL_KNOB_RADIUS = 11.5f
internal const val DIAL_NEEDLE_RADIUS = 9f

internal const val LEVER_Y_WORLD = TOASTER_WIDTH * 0.5f
internal const val LEVER_Z_UP = 44f
internal const val LEVER_Z_DOWN = 22f
internal const val LEVER_ARM_LENGTH = 12f
internal const val LEVER_KNOB_OFFSET = 13f

internal const val SLICE_FIRST_X = 10.5f
internal const val SLICE_STEP_X = 15.8f
internal const val SLICE_THICKNESS = 5.4f
internal const val SLICE_SLOT_HALF_WIDTH = 3.5f
internal const val SLICE_FULL_RISE = 31f
internal const val SLICE_LOWERED_Z_OFFSET = -23f

/**
 * Pre-sampled unit tin-loaf bread slice profile in world `(y, zRelative)` coordinates.
 * Computed once at class initialization so frame rendering incurs zero Bezier or array allocations.
 */
internal object DualitLoafProfile {
    val yCoords: FloatArray
    val zRelCoords: FloatArray
    val pointCount: Int

    init {
        val yCenter = TOASTER_WIDTH * 0.5f
        val rise = SLICE_FULL_RISE
        val wBody = 17.0f
        val wPinch = 15.2f
        val wShoulder = 20.5f

        val zPinch = rise * 0.44f
        val zShoulder = rise * 0.72f
        val zCrown = rise

        val yLBody = yCenter - wBody
        val yLPinch = yCenter - wPinch
        val yLSh = yCenter - wShoulder
        val yRBody = yCenter + wBody
        val yRPinch = yCenter + wPinch
        val yRSh = yCenter + wShoulder

        // 2 + 5 + 9 + 10 + 9 + 5 + 1 = 41 points
        val ys = ArrayList<Float>(42)
        val zs = ArrayList<Float>(42)

        fun addPoint(y: Float, z: Float) {
            ys.add(y)
            zs.add(z)
        }

        fun addCubic(
            y0: Float,
            z0: Float,
            y1: Float,
            z1: Float,
            y2: Float,
            z2: Float,
            y3: Float,
            z3: Float,
            steps: Int,
        ) {
            for (s in 1..steps) {
                val t = s.toFloat() / steps.toFloat()
                val u = 1f - t
                val uu = u * u
                val tt = t * t
                val uuu = uu * u
                val ttt = tt * t
                val y = uuu * y0 + 3f * uu * t * y1 + 3f * u * tt * y2 + ttt * y3
                val z = uuu * z0 + 3f * uu * t * z1 + 3f * u * tt * z2 + ttt * z3
                addPoint(y, z)
            }
        }

        addPoint(yLBody, 0f)
        addPoint(yLBody, rise * 0.34f)
        // Left tin-line indent
        addCubic(
            yLBody,
            rise * 0.34f,
            yLBody,
            rise * 0.40f,
            yLPinch,
            zPinch - 1.2f,
            yLPinch,
            zPinch,
            steps = 5,
        )
        // Left rounded mushroom shoulder
        addCubic(
            yLPinch,
            zPinch,
            yLSh - 1.2f,
            zPinch + 2.0f,
            yLSh - 0.8f,
            zShoulder + 3.5f,
            yLSh + 3.2f,
            zCrown - 2.4f,
            steps = 9,
        )
        // Domed top crust
        addCubic(
            yLSh + 3.2f,
            zCrown - 2.4f,
            yCenter - 8.5f,
            zCrown + 1.2f,
            yCenter + 8.5f,
            zCrown + 1.2f,
            yRSh - 3.2f,
            zCrown - 2.4f,
            steps = 10,
        )
        // Right rounded mushroom shoulder
        addCubic(
            yRSh - 3.2f,
            zCrown - 2.4f,
            yRSh + 0.8f,
            zShoulder + 3.5f,
            yRSh + 1.2f,
            zPinch + 2.0f,
            yRPinch,
            zPinch,
            steps = 9,
        )
        // Right tin-line indent back to straight lower side
        addCubic(
            yRPinch,
            zPinch,
            yRPinch,
            zPinch - 1.2f,
            yRBody,
            rise * 0.40f,
            yRBody,
            rise * 0.34f,
            steps = 5,
        )
        addPoint(yRBody, 0f)

        yCoords = ys.toFloatArray()
        zRelCoords = zs.toFloatArray()
        pointCount = yCoords.size
    }
}
