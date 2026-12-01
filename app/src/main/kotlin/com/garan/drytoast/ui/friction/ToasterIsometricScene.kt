package com.garan.drytoast.ui.friction

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.garan.drytoast.ui.theme.OutlineGray
import com.garan.drytoast.ui.theme.PureWhite
import com.garan.drytoast.ui.theme.SubtleGray
import com.garan.drytoast.ui.theme.SurfaceContainerLow
import com.garan.drytoast.ui.theme.ToasterBodyFront
import com.garan.drytoast.ui.theme.ToasterBodySide
import com.garan.drytoast.ui.theme.ToasterBodyTop
import com.garan.drytoast.ui.theme.ToasterBreadIdleCrust
import com.garan.drytoast.ui.theme.ToasterBreadIdleCrustFill
import com.garan.drytoast.ui.theme.ToasterBreadIdleOutline
import com.garan.drytoast.ui.theme.ToasterBreadLoweredCrust
import com.garan.drytoast.ui.theme.ToasterBreadLoweredCrustFill
import com.garan.drytoast.ui.theme.ToasterBreadNewestCrust
import com.garan.drytoast.ui.theme.ToasterBreadNewestCrustFill
import com.garan.drytoast.ui.theme.ToasterBreadNewestFace
import com.garan.drytoast.ui.theme.ToasterBreadPoppedCrust
import com.garan.drytoast.ui.theme.ToasterBreadPoppedCrustFill
import com.garan.drytoast.ui.theme.ToasterBreadPoppedOutline
import com.garan.drytoast.ui.theme.ToasterFloorShadow
import com.garan.drytoast.ui.theme.ToasterNameplateBorder
import com.garan.drytoast.ui.theme.ToasterNameplateRule
import com.garan.drytoast.ui.theme.ToasterSlotBorder
import com.garan.drytoast.ui.theme.ToasterSlotRecess
import com.garan.drytoast.ui.theme.ToasterTrimGray
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal enum class SliceVisualMode {
    IDLE_UP,
    LOWERED,
    POPPED,
    POPPED_NEWEST,
}

/**
 * Size-dependent geometry, cached [Path]s, [Stroke] styles, and reusable scratch buffers for
 * zero-allocation 120Hz isometric toaster rendering inside `Modifier.drawWithCache`.
 */
internal class CachedToasterScene(width: Float, height: Float) {
    val scale: Float = minOf(width, height) / VIEWBOX_SIZE
    val offsetX: Float = (width - VIEWBOX_SIZE * scale) * 0.5f
    val offsetY: Float = (height - VIEWBOX_SIZE * scale) * 0.5f

    // Static body & slot paths
    val floorShadowPath = Path()
    val topDeckPath = Path()
    val frontFacePath = Path()
    val sideCheekPath = Path()
    val nameplatePath = Path()
    val dialKnobPath = Path()
    val slotPaths = Array(SLICE_COUNT) { Path() }

    // Pre-projected static line segments: [x1, y1, x2, y2, ...]
    val feetCoords = FloatArray(3 * 4)
    val trimCoords = FloatArray(2 * 4)
    val nameplateBarCoords = FloatArray(4)
    val dialTickCoords = FloatArray(SLICE_COUNT * 4)
    val leverTrackCoords = FloatArray(4)

    val dialCenterX: Float = isoX(DIAL_CENTER_X_WORLD, TOASTER_WIDTH)
    val dialCenterY: Float = isoY(DIAL_CENTER_X_WORLD, TOASTER_WIDTH, DIAL_CENTER_Z_WORLD)

    // Pre-allocated Stroke objects scaled to viewport
    val bodyStroke = Stroke(width = 2.2f * scale, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val trimStrokeWidth = 1.4f * scale
    val feetStrokeWidth = 5.0f * scale
    val nameplateBorderStroke = Stroke(width = 1.2f * scale, join = StrokeJoin.Round)
    val nameplateBarStrokeWidth = 1.6f * scale
    val slotStroke = Stroke(width = 1.1f * scale, join = StrokeJoin.Round)
    val dialLitStrokeWidth = 2.2f * scale
    val dialDimStrokeWidth = 1.3f * scale
    val dialKnobStroke = Stroke(width = 1.9f * scale, join = StrokeJoin.Round)
    val dialNeedleStrokeWidth = 2.4f * scale
    val dialHubRadius = 2.2f * scale
    val leverTrackStrokeWidth = 3.4f * scale
    val leverArmStrokeWidth = 3.6f * scale
    val leverKnobRadius = 4.0f * scale
    val leverIdleRingRadius = 12.0f * scale
    val leverIdleRingStroke = Stroke(
        width = 1.2f * scale,
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f * scale, 3f * scale), 0f),
    )
    val leverCueArrowStrokeWidth = 1.4f * scale

    val crustBackStroke = Stroke(width = 1.35f * scale, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val breadIdleStroke = Stroke(width = 1.6f * scale, join = StrokeJoin.Round)
    val breadLoweredStroke = Stroke(width = 1.6f * scale, join = StrokeJoin.Round)
    val breadPoppedStroke = Stroke(width = 1.9f * scale, join = StrokeJoin.Round)
    val breadNewestStroke = Stroke(width = 2.0f * scale, join = StrokeJoin.Round)

    // Reusable scratch buffers for per-frame slice rendering (zero heap allocation in onDrawBehind)
    val scratchCrustRibbonPath = Path()
    val scratchBackPath = Path()
    val scratchFrontPath = Path()
    val scratchClippedY = FloatArray(DualitLoafProfile.pointCount + 4)
    val scratchClippedZ = FloatArray(DualitLoafProfile.pointCount + 4)

    init {
        val l = TOASTER_LENGTH
        val w = TOASTER_WIDTH
        val h = TOASTER_HEIGHT

        // Floor shadow
        buildQuad(floorShadowPath, -4f, w + 5f, -6f, l + 4f, w + 5f, -6f, l + 6f, -2f, -6f, -2f, -2f, -6f)

        // 3 visible rubber feet
        writeSegment(feetCoords, 0, 10f, w - 2f, 0f, 10f, w - 2f, -6f)
        writeSegment(feetCoords, 4, l - 10f, w - 2f, 0f, l - 10f, w - 2f, -6f)
        writeSegment(feetCoords, 8, l - 2f, 10f, 0f, l - 2f, 10f, -6f)

        // Toaster housing faces
        buildQuad(topDeckPath, 0f, 0f, h, l, 0f, h, l, w, h, 0f, w, h)
        buildQuad(frontFacePath, 0f, w, 0f, l, w, 0f, l, w, h, 0f, w, h)
        buildQuad(sideCheekPath, l, 0f, 0f, l, w, 0f, l, w, h, l, 0f, h)

        // Lower trim band
        writeSegment(trimCoords, 0, 0f, w, 9f, l, w, 9f)
        writeSegment(trimCoords, 4, l, 0f, 9f, l, w, 9f)

        // Dualit nameplate badge
        buildQuad(nameplatePath, 14f, w, 40f, 56f, w, 40f, 56f, w, 26f, 14f, w, 26f)
        writeSegment(nameplateBarCoords, 0, 21f, w, 33f, 49f, w, 33f)

        // 8 radial dial ticks
        for (t in 0 until SLICE_COUNT) {
            val angle = (-PI / 2.0 + (t.toDouble() / SLICE_COUNT) * PI * 2.0).toFloat()
            val cosA = cos(angle)
            val sinA = sin(angle)
            val tx1 = DIAL_CENTER_X_WORLD + cosA * 15f
            val tz1 = DIAL_CENTER_Z_WORLD - sinA * 15f
            val tx2 = DIAL_CENTER_X_WORLD + cosA * 18.5f
            val tz2 = DIAL_CENTER_Z_WORLD - sinA * 18.5f
            writeSegment(dialTickCoords, t * 4, tx1, w, tz1, tx2, w, tz2)
        }

        // Isometric circular dial knob on front plane (y = w)
        for (k in 0 until DIAL_KNOB_SEGMENTS) {
            val angle = ((k.toDouble() / DIAL_KNOB_SEGMENTS) * PI * 2.0).toFloat()
            val kx = DIAL_CENTER_X_WORLD + cos(angle) * DIAL_KNOB_RADIUS
            val kz = DIAL_CENTER_Z_WORLD - sin(angle) * DIAL_KNOB_RADIUS
            val sx = isoX(kx, w)
            val sy = isoY(kx, w, kz)
            if (k == 0) dialKnobPath.moveTo(sx, sy) else dialKnobPath.lineTo(sx, sy)
        }
        dialKnobPath.close()

        // Vertical carriage lever slot on right cheek (x = l, y = w / 2)
        writeSegment(leverTrackCoords, 0, l, LEVER_Y_WORLD, 15f, l, LEVER_Y_WORLD, 47f)

        // 8 recessed rectangular slot openings on top deck (z = h)
        for (i in 0 until SLICE_COUNT) {
            val sx = SLICE_FIRST_X + i * SLICE_STEP_X
            buildQuad(
                slotPaths[i],
                sx - SLICE_SLOT_HALF_WIDTH,
                10f,
                h,
                sx + SLICE_SLOT_HALF_WIDTH,
                10f,
                h,
                sx + SLICE_SLOT_HALF_WIDTH,
                w - 10f,
                h,
                sx - SLICE_SLOT_HALF_WIDTH,
                w - 10f,
                h,
            )
        }
    }

    fun isoX(x: Float, y: Float): Float = offsetX + (ISO_ORIGIN_X + (x - y) * ISO_COS) * scale

    fun isoY(x: Float, y: Float, z: Float): Float = offsetY + (ISO_ORIGIN_Y + (x + y) * ISO_SIN - z) * scale

    private fun buildQuad(
        target: Path,
        x0: Float,
        y0: Float,
        z0: Float,
        x1: Float,
        y1: Float,
        z1: Float,
        x2: Float,
        y2: Float,
        z2: Float,
        x3: Float,
        y3: Float,
        z3: Float,
    ) {
        target.reset()
        target.moveTo(isoX(x0, y0), isoY(x0, y0, z0))
        target.lineTo(isoX(x1, y1), isoY(x1, y1, z1))
        target.lineTo(isoX(x2, y2), isoY(x2, y2, z2))
        target.lineTo(isoX(x3, y3), isoY(x3, y3, z3))
        target.close()
    }

    private fun writeSegment(
        target: FloatArray,
        baseIndex: Int,
        x1: Float,
        y1: Float,
        z1: Float,
        x2: Float,
        y2: Float,
        z2: Float,
    ) {
        target[baseIndex] = isoX(x1, y1)
        target[baseIndex + 1] = isoY(x1, y1, z1)
        target[baseIndex + 2] = isoX(x2, y2)
        target[baseIndex + 3] = isoY(x2, y2, z2)
    }

    /**
     * Clips [DualitLoafProfile] offset by [zOffset] to `z >= TOASTER_HEIGHT` directly into
     * [scratchClippedY] and [scratchClippedZ], returning the clipped vertex count.
     */
    fun clipProfileAtDeck(zOffset: Float): Int {
        val srcY = DualitLoafProfile.yCoords
        val srcZRel = DualitLoafProfile.zRelCoords
        val n = DualitLoafProfile.pointCount
        val zClip = TOASTER_HEIGHT
        val zBase = TOASTER_HEIGHT + zOffset

        var outCount = 0
        var prevY = 0f
        var prevZ = 0f
        var prevAbove = false

        for (i in 0 until n) {
            val currY = srcY[i]
            val currZ = zBase + srcZRel[i]
            val currAbove = currZ >= zClip

            if (i > 0 && prevAbove != currAbove) {
                val denom = currZ - prevZ
                val t = if (denom != 0f) (zClip - prevZ) / denom else 0f
                val yInt = prevY + t * (currY - prevY)
                if (!(currAbove && currZ == zClip)) {
                    scratchClippedY[outCount] = yInt
                    scratchClippedZ[outCount] = zClip
                    outCount++
                }
            }
            if (currAbove) {
                scratchClippedY[outCount] = currY
                scratchClippedZ[outCount] = currZ
                outCount++
            }

            prevY = currY
            prevZ = currZ
            prevAbove = currAbove
        }
        return outCount
    }

    fun drawScene(
        scope: DrawScope,
        poppedCount: Int,
        dialFraction: Float,
        leverFraction: Float,
        isHolding: Boolean,
        sliceOffsetsZ: Array<Animatable<Float, AnimationVector1D>>,
    ) {
        with(scope) {
            // Floor shadow
            drawPath(floorShadowPath, color = ToasterFloorShadow)

            // Rubber feet
            for (f in 0 until 3) {
                val idx = f * 4
                drawLine(
                    color = SubtleGray,
                    start = Offset(feetCoords[idx], feetCoords[idx + 1]),
                    end = Offset(feetCoords[idx + 2], feetCoords[idx + 3]),
                    strokeWidth = feetStrokeWidth,
                    cap = StrokeCap.Round,
                )
            }

            // 1. Top deck (z = H)
            drawPath(topDeckPath, color = ToasterBodyTop)
            drawPath(topDeckPath, color = PureWhite, style = bodyStroke)

            // 2. Front-left long face (y = W)
            drawPath(frontFacePath, color = ToasterBodyFront)
            drawPath(frontFacePath, color = PureWhite, style = bodyStroke)

            // 3. Front-right end cheek (x = L)
            drawPath(sideCheekPath, color = ToasterBodySide)
            drawPath(sideCheekPath, color = PureWhite, style = bodyStroke)

            // Dualit lower trim band
            drawLine(
                color = ToasterTrimGray,
                start = Offset(trimCoords[0], trimCoords[1]),
                end = Offset(trimCoords[2], trimCoords[3]),
                strokeWidth = trimStrokeWidth,
            )
            drawLine(
                color = ToasterTrimGray,
                start = Offset(trimCoords[4], trimCoords[5]),
                end = Offset(trimCoords[6], trimCoords[7]),
                strokeWidth = trimStrokeWidth,
            )

            // Dualit nameplate badge
            drawPath(nameplatePath, color = ToasterNameplateBorder, style = nameplateBorderStroke)
            drawLine(
                color = ToasterNameplateRule,
                start = Offset(nameplateBarCoords[0], nameplateBarCoords[1]),
                end = Offset(nameplateBarCoords[2], nameplateBarCoords[3]),
                strokeWidth = nameplateBarStrokeWidth,
            )

            // Rotary timer dial ticks
            for (t in 0 until SLICE_COUNT) {
                val idx = t * 4
                val lit = t < poppedCount
                drawLine(
                    color = if (lit) PureWhite else OutlineGray,
                    start = Offset(dialTickCoords[idx], dialTickCoords[idx + 1]),
                    end = Offset(dialTickCoords[idx + 2], dialTickCoords[idx + 3]),
                    strokeWidth = if (lit) dialLitStrokeWidth else dialDimStrokeWidth,
                    cap = StrokeCap.Round,
                )
            }

            // Rotary dial knob + sweeping needle
            drawPath(dialKnobPath, color = SurfaceContainerLow)
            drawPath(dialKnobPath, color = PureWhite, style = dialKnobStroke)

            val needleAngle = (-PI / 2.0 + dialFraction.toDouble() * PI * 2.0).toFloat()
            val needleWorldX = DIAL_CENTER_X_WORLD + cos(needleAngle) * DIAL_NEEDLE_RADIUS
            val needleWorldZ = DIAL_CENTER_Z_WORLD - sin(needleAngle) * DIAL_NEEDLE_RADIUS
            drawLine(
                color = PureWhite,
                start = Offset(dialCenterX, dialCenterY),
                end = Offset(isoX(needleWorldX, TOASTER_WIDTH), isoY(needleWorldX, TOASTER_WIDTH, needleWorldZ)),
                strokeWidth = dialNeedleStrokeWidth,
                cap = StrokeCap.Round,
            )
            drawCircle(
                color = PureWhite,
                radius = dialHubRadius,
                center = Offset(dialCenterX, dialCenterY),
            )

            // Carriage lever track + animated lever handle
            drawLine(
                color = ToasterNameplateBorder,
                start = Offset(leverTrackCoords[0], leverTrackCoords[1]),
                end = Offset(leverTrackCoords[2], leverTrackCoords[3]),
                strokeWidth = leverTrackStrokeWidth,
                cap = StrokeCap.Round,
            )

            val leverZ = LEVER_Z_UP + (LEVER_Z_DOWN - LEVER_Z_UP) * leverFraction
            val leverBaseX = isoX(TOASTER_LENGTH, LEVER_Y_WORLD)
            val leverBaseY = isoY(TOASTER_LENGTH, LEVER_Y_WORLD, leverZ)
            val leverArmEndX = isoX(TOASTER_LENGTH + LEVER_ARM_LENGTH, LEVER_Y_WORLD)
            val leverArmEndY = isoY(TOASTER_LENGTH + LEVER_ARM_LENGTH, LEVER_Y_WORLD, leverZ)
            val knobX = isoX(TOASTER_LENGTH + LEVER_KNOB_OFFSET, LEVER_Y_WORLD)
            val knobY = isoY(TOASTER_LENGTH + LEVER_KNOB_OFFSET, LEVER_Y_WORLD, leverZ)

            if (!isHolding && poppedCount == 0) {
                drawCircle(
                    color = ToasterBreadIdleOutline,
                    radius = leverIdleRingRadius,
                    center = Offset(knobX, knobY),
                    style = leverIdleRingStroke,
                )
                // Downward mechanical push cue below knob
                val arrowTopY = knobY + 16f * scale
                val arrowBottomY = knobY + 25f * scale
                val arrowWing = 3f * scale
                drawLine(
                    color = SubtleGray,
                    start = Offset(knobX, arrowTopY),
                    end = Offset(knobX, arrowBottomY),
                    strokeWidth = leverCueArrowStrokeWidth,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = SubtleGray,
                    start = Offset(knobX - arrowWing, arrowBottomY - arrowWing),
                    end = Offset(knobX, arrowBottomY),
                    strokeWidth = leverCueArrowStrokeWidth,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = SubtleGray,
                    start = Offset(knobX + arrowWing, arrowBottomY - arrowWing),
                    end = Offset(knobX, arrowBottomY),
                    strokeWidth = leverCueArrowStrokeWidth,
                    cap = StrokeCap.Round,
                )
            }

            drawLine(
                color = PureWhite,
                start = Offset(leverBaseX, leverBaseY),
                end = Offset(leverArmEndX, leverArmEndY),
                strokeWidth = leverArmStrokeWidth,
                cap = StrokeCap.Round,
            )
            drawCircle(
                color = PureWhite,
                radius = leverKnobRadius,
                center = Offset(knobX, knobY),
            )

            // 8 recessed slots & 3D thick-cut tin-loaf slices (back-to-front painter's order)
            for (i in 0 until SLICE_COUNT) {
                drawPath(slotPaths[i], color = ToasterSlotRecess)
                drawPath(slotPaths[i], color = ToasterSlotBorder, style = slotStroke)

                val sliceX = SLICE_FIRST_X + i * SLICE_STEP_X
                val zOffset = sliceOffsetsZ[i].value
                val mode = when {
                    !isHolding && poppedCount == 0 -> SliceVisualMode.IDLE_UP
                    i < poppedCount -> {
                        if (i == poppedCount - 1) SliceVisualMode.POPPED_NEWEST else SliceVisualMode.POPPED
                    }
                    else -> SliceVisualMode.LOWERED
                }
                drawThickToastSlice(scope, sliceX, zOffset, mode)
            }
        }
    }

    private fun drawThickToastSlice(scope: DrawScope, sliceX: Float, zOffset: Float, mode: SliceVisualMode) {
        val count = clipProfileAtDeck(zOffset)
        if (count < 2) return

        val halfT = SLICE_THICKNESS * 0.5f
        val xBack = sliceX - halfT
        val xFront = sliceX + halfT

        val frontStrokeColor: Color
        val crustStrokeColor: Color
        val crustFillColor: Color
        val faceFillColor: Color
        val frontStrokeStyle: Stroke

        when (mode) {
            SliceVisualMode.POPPED_NEWEST -> {
                frontStrokeColor = PureWhite
                crustStrokeColor = ToasterBreadNewestCrust
                crustFillColor = ToasterBreadNewestCrustFill
                faceFillColor = ToasterBreadNewestFace
                frontStrokeStyle = breadNewestStroke
            }
            SliceVisualMode.POPPED -> {
                frontStrokeColor = ToasterBreadPoppedOutline
                crustStrokeColor = ToasterBreadPoppedCrust
                crustFillColor = ToasterBreadPoppedCrustFill
                faceFillColor = ToasterBodyFront
                frontStrokeStyle = breadPoppedStroke
            }
            SliceVisualMode.LOWERED -> {
                frontStrokeColor = SubtleGray
                crustStrokeColor = ToasterBreadLoweredCrust
                crustFillColor = ToasterBreadLoweredCrustFill
                faceFillColor = ToasterBodyFront
                frontStrokeStyle = breadLoweredStroke
            }
            SliceVisualMode.IDLE_UP -> {
                frontStrokeColor = ToasterBreadIdleOutline
                crustStrokeColor = ToasterBreadIdleCrust
                crustFillColor = ToasterBreadIdleCrustFill
                faceFillColor = ToasterBodyFront
                frontStrokeStyle = breadIdleStroke
            }
        }

        // Populate reusable scratch paths using rewind() to retain native Skia vertex buffers
        scratchBackPath.rewind()
        scratchFrontPath.rewind()
        scratchCrustRibbonPath.rewind()

        var prevBx = 0f
        var prevBy = 0f
        var prevFx = 0f
        var prevFy = 0f

        for (k in 0 until count) {
            val y = scratchClippedY[k]
            val z = scratchClippedZ[k]
            val bx = isoX(xBack, y)
            val by = isoY(xBack, y, z)
            val fx = isoX(xFront, y)
            val fy = isoY(xFront, y, z)
            if (k == 0) {
                scratchBackPath.moveTo(bx, by)
                scratchFrontPath.moveTo(fx, fy)
            } else {
                scratchBackPath.lineTo(bx, by)
                scratchFrontPath.lineTo(fx, fy)
                // Emit non-self-intersecting extruded crust quad for segment (k - 1) -> k
                scratchCrustRibbonPath.moveTo(prevBx, prevBy)
                scratchCrustRibbonPath.lineTo(bx, by)
                scratchCrustRibbonPath.lineTo(fx, fy)
                scratchCrustRibbonPath.lineTo(prevFx, prevFy)
                scratchCrustRibbonPath.close()
            }
            prevBx = bx
            prevBy = by
            prevFx = fx
            prevFy = fy
        }
        scratchFrontPath.close()

        with(scope) {
            // 1. Extruded 3D crust band (single drawPath over non-self-intersecting quad subpaths)
            drawPath(scratchCrustRibbonPath, color = crustFillColor)
            // 2. Back crust ridge outline
            drawPath(scratchBackPath, color = crustStrokeColor, style = crustBackStroke)
            // 3. Front slice face (occludes hidden back lines) + crisp Hollow Crust outline
            drawPath(scratchFrontPath, color = faceFillColor)
            drawPath(scratchFrontPath, color = frontStrokeColor, style = frontStrokeStyle)
        }
    }
}
