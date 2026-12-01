package com.garan.drytoast.ui.friction

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ToasterGeometryAndSceneTest {

    @Test
    fun dualitLoafProfile_has41SymmetricPointsBoundedBySliceRise() {
        assertThat(DualitLoafProfile.pointCount).isEqualTo(41)
        assertThat(DualitLoafProfile.yCoords).hasLength(41)
        assertThat(DualitLoafProfile.zRelCoords).hasLength(41)

        // Base endpoints rest squarely on zRelative == 0f
        assertThat(DualitLoafProfile.zRelCoords.first()).isWithin(0.001f).of(0f)
        assertThat(DualitLoafProfile.zRelCoords.last()).isWithin(0.001f).of(0f)

        // Mirror symmetry across yCenter = TOASTER_WIDTH * 0.5f
        for (i in 0 until DualitLoafProfile.pointCount) {
            val mirrorIdx = DualitLoafProfile.pointCount - 1 - i
            val ySum = DualitLoafProfile.yCoords[i] + DualitLoafProfile.yCoords[mirrorIdx]
            assertThat(ySum).isWithin(0.001f).of(TOASTER_WIDTH)
            assertThat(DualitLoafProfile.zRelCoords[i]).isWithin(0.001f).of(DualitLoafProfile.zRelCoords[mirrorIdx])
            assertThat(DualitLoafProfile.zRelCoords[i]).isAtLeast(0f)
            assertThat(DualitLoafProfile.zRelCoords[i]).isAtMost(SLICE_FULL_RISE + 1f)
        }

        // Midpoint crown peaks near SLICE_FULL_RISE
        val crownZ = DualitLoafProfile.zRelCoords[DualitLoafProfile.pointCount / 2]
        assertThat(crownZ).isGreaterThan(SLICE_FULL_RISE - 1f)
    }

    @Test
    fun cachedToasterScene_centersAndScalesAcrossAspectRatios() {
        val portrait = CachedToasterScene(width = 250f, height = 500f)
        assertThat(portrait.scale).isWithin(0.001f).of(1f)
        assertThat(portrait.offsetX).isWithin(0.001f).of(0f)
        assertThat(portrait.offsetY).isWithin(0.001f).of(125f)

        val landscape = CachedToasterScene(width = 600f, height = 300f)
        assertThat(landscape.scale).isWithin(0.001f).of(1.2f)
        assertThat(landscape.offsetX).isWithin(0.001f).of(150f)
        assertThat(landscape.offsetY).isWithin(0.001f).of(0f)

        // Isometric vertical rise (+z) strictly decreases screen Y without shifting screen X
        val xAtDeck = landscape.isoX(20f, 32f)
        val xAboveDeck = landscape.isoX(20f, 32f)
        val yAtDeck = landscape.isoY(20f, 32f, TOASTER_HEIGHT)
        val yAboveDeck = landscape.isoY(20f, 32f, TOASTER_HEIGHT + 10f)
        assertThat(xAboveDeck).isEqualTo(xAtDeck)
        assertThat(yAboveDeck).isWithin(0.001f).of(yAtDeck - 10f * landscape.scale)
    }

    @Test
    fun clipProfileAtDeck_clipsLoweredSliceCleanlyAtToasterDeckPlane() {
        val scene = CachedToasterScene(width = 300f, height = 300f)

        // Idle / popped (zOffset = 0f): entire 41-point profile sits >= TOASTER_HEIGHT
        val fullCount = scene.clipProfileAtDeck(0f)
        assertThat(fullCount).isEqualTo(DualitLoafProfile.pointCount)
        for (i in 0 until fullCount) {
            assertThat(scene.scratchClippedZ[i]).isAtLeast(TOASTER_HEIGHT - 0.001f)
        }

        // Lowered carriage (zOffset = SLICE_LOWERED_Z_OFFSET): clipped crown peeks above slot,
        // with entry and exit vertices clamped cleanly onto z == TOASTER_HEIGHT
        val loweredCount = scene.clipProfileAtDeck(SLICE_LOWERED_Z_OFFSET)
        assertThat(loweredCount).isGreaterThan(2)
        assertThat(loweredCount).isLessThan(DualitLoafProfile.pointCount)
        assertThat(scene.scratchClippedZ[0]).isWithin(0.001f).of(TOASTER_HEIGHT)
        assertThat(scene.scratchClippedZ[loweredCount - 1]).isWithin(0.001f).of(TOASTER_HEIGHT)
        for (i in 0 until loweredCount) {
            assertThat(scene.scratchClippedZ[i]).isAtLeast(TOASTER_HEIGHT - 0.001f)
        }

        // Completely submerged below deck: 0 visible vertices
        val submergedCount = scene.clipProfileAtDeck(-SLICE_FULL_RISE - 5f)
        assertThat(submergedCount).isEqualTo(0)
    }
}
