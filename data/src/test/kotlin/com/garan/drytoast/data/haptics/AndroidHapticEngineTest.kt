package com.garan.drytoast.data.haptics

import android.content.Context
import android.os.FakeVibrator
import android.os.VibrationEffect
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadows.ShadowVibrator

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 30, 31, 34], shadows = [AndroidHapticEngineTest.FakeVibratorShadow::class])
class AndroidHapticEngineTest {

    private lateinit var context: Context
    private lateinit var shadowVibrator: ShadowVibrator
    private lateinit var engine: AndroidHapticEngine

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val vibrator = AndroidHapticEngine.resolveVibrator(context)!!
        shadowVibrator = Shadows.shadowOf(vibrator)
        ShadowVibrator.reset()
        engine = AndroidHapticEngine(context, vibrator)
    }

    @Test
    fun noVibratorHardware_dispatchesNoVibrations() {
        shadowVibrator.setHasVibrator(false)

        engine.rotaryDetent()
        engine.targetSnap()
        engine.resistanceDetent()
        engine.relaySnap()
        engine.clockworkTick()

        assertThat(shadowVibrator.isVibrating).isFalse()
        assertThat(shadowVibrator.primitiveEffects.orEmpty()).isEmpty()
    }

    @Test
    @Config(sdk = [31, 34])
    fun primitiveSupported_dispatchesPrimitiveComposition() {
        shadowVibrator.setHasVibrator(true)
        shadowVibrator.setSupportedPrimitives(
            listOf(
                VibrationEffect.Composition.PRIMITIVE_TICK,
                VibrationEffect.Composition.PRIMITIVE_CLICK,
                VibrationEffect.Composition.PRIMITIVE_THUD,
                VibrationEffect.Composition.PRIMITIVE_LOW_TICK,
            ),
        )

        engine.rotaryDetent()
        assertThat(shadowVibrator.isVibrating).isTrue()

        engine.targetSnap()
        assertThat(shadowVibrator.isVibrating).isTrue()

        engine.resistanceDetent()
        assertThat(shadowVibrator.isVibrating).isTrue()

        engine.relaySnap()
        assertThat(shadowVibrator.isVibrating).isTrue()

        engine.clockworkTick()
        assertThat(shadowVibrator.isVibrating).isTrue()
    }

    @Test
    fun primitivesUnsupported_fallsBackToPredefinedEffectsAndDualImpulseWaveform() {
        shadowVibrator.setHasVibrator(true)
        shadowVibrator.setSupportedPrimitives(emptyList())

        assertThat(engine.rotaryDetentEffect)
            .isEqualTo(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
        assertThat(engine.targetSnapEffect)
            .isEqualTo(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK))
        assertThat(engine.resistanceDetentEffect)
            .isEqualTo(VibrationEffect.createPredefined(VibrationEffect.EFFECT_DOUBLE_CLICK))
        assertThat(engine.clockworkTickEffect)
            .isEqualTo(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))

        engine.rotaryDetent()
        engine.targetSnap()
        engine.resistanceDetent()
        engine.relaySnap()
        engine.clockworkTick()

        assertThat(shadowVibrator.primitiveEffects.orEmpty()).isEmpty()
    }

    @Test
    @Config(sdk = [30], shadows = [FakeVibratorShadow::class])
    fun api30_neverQueriesApi31ThudOrLowTickPrimitives_avoidingIllegalArgumentException() {
        val strictApi30Vibrator = FakeVibrator { primitiveIds ->
            primitiveIds.all { id ->
                when (id) {
                    VibrationEffect.Composition.PRIMITIVE_THUD,
                    VibrationEffect.Composition.PRIMITIVE_LOW_TICK,
                    -> throw IllegalArgumentException("Primitive $id requires API 31+")
                    VibrationEffect.Composition.PRIMITIVE_CLICK,
                    VibrationEffect.Composition.PRIMITIVE_TICK,
                    -> true
                    else -> false
                }
            }
        }
        val api30Engine = AndroidHapticEngine(context, strictApi30Vibrator)

        api30Engine.rotaryDetent()
        api30Engine.targetSnap()
        api30Engine.resistanceDetent()
        api30Engine.relaySnap()
        api30Engine.clockworkTick()

        assertThat(strictApi30Vibrator.vibrateCount).isEqualTo(5)
    }

    @Test
    @Config(sdk = [30, 31, 34], shadows = [FakeVibratorShadow::class])
    fun whenArePrimitivesSupportedThrows_fallsBackToPredefinedEffectsWithoutCrashing() {
        val buggyOemVibrator = FakeVibrator {
            throw IllegalStateException("OEM HAL primitive query failure")
        }
        val safeEngine = AndroidHapticEngine(context, buggyOemVibrator)

        safeEngine.rotaryDetent()
        safeEngine.targetSnap()
        safeEngine.resistanceDetent()
        safeEngine.relaySnap()
        safeEngine.clockworkTick()

        assertThat(safeEngine.rotaryDetentEffect)
            .isEqualTo(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
        assertThat(safeEngine.resistanceDetentEffect)
            .isEqualTo(VibrationEffect.createPredefined(VibrationEffect.EFFECT_DOUBLE_CLICK))
        assertThat(buggyOemVibrator.vibrateCount).isEqualTo(5)
    }

    @Test
    fun defaultConstructor_resolvesSystemVibrator() {
        val defaultEngine = AndroidHapticEngine(context)
        defaultEngine.rotaryDetent()
        defaultEngine.targetSnap()
        defaultEngine.resistanceDetent()
        defaultEngine.relaySnap()
        defaultEngine.clockworkTick()
    }

    @Test
    @Config(sdk = [30, 31, 34])
    fun whenThudUnsupported_resistanceDetentIsDistinctFromTargetSnap_andEffectsAreCached() {
        shadowVibrator.setHasVibrator(true)
        shadowVibrator.setSupportedPrimitives(
            listOf(
                VibrationEffect.Composition.PRIMITIVE_TICK,
                VibrationEffect.Composition.PRIMITIVE_CLICK,
            ),
        )

        val targetEffect1 = engine.targetSnapEffect
        val targetEffect2 = engine.targetSnapEffect
        val resistanceEffect = engine.resistanceDetentEffect

        assertThat(targetEffect1).isNotNull()
        assertThat(targetEffect1).isSameInstanceAs(targetEffect2)
        assertThat(resistanceEffect).isNotNull()
        assertThat(resistanceEffect).isNotEqualTo(targetEffect1)
    }

    @Implements(FakeVibrator::class)
    internal class FakeVibratorShadow : ShadowVibrator() {
        @RealObject
        private lateinit var realFakeVibrator: FakeVibrator

        @Implementation(minSdk = 30)
        override fun areAllPrimitivesSupported(vararg primitiveIds: Int): Boolean =
            realFakeVibrator.queryAllPrimitivesSupported(primitiveIds)
    }
}
