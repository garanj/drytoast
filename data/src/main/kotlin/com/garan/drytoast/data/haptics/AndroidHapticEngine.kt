package com.garan.drytoast.data.haptics

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.annotation.RequiresApi
import com.garan.drytoast.core.port.HapticEngine

/**
 * Android implementation of [HapticEngine].
 *
 * Implements Dry Toast's Sensory Contract using hardware-tuned [VibrationEffect.Composition] primitives:
 * - Rotary Detents: [VibrationEffect.Composition.PRIMITIVE_TICK] (API 30+) or [VibrationEffect.EFFECT_TICK]
 * - Target Snap: [VibrationEffect.Composition.PRIMITIVE_CLICK] (API 30+) or [VibrationEffect.EFFECT_CLICK]
 * - Resistance Detent: [VibrationEffect.Composition.PRIMITIVE_THUD] (API 31+), double-notch
 *   [VibrationEffect.Composition.PRIMITIVE_CLICK] stutter (API 30+), or [VibrationEffect.EFFECT_DOUBLE_CLICK]
 * - Relay Snap: [VibrationEffect.Composition.PRIMITIVE_THUD] (API 31+) or
 *   [VibrationEffect.Composition.PRIMITIVE_CLICK] (API 30+) + delayed [VibrationEffect.Composition.PRIMITIVE_TICK] (30ms)
 * - Clockwork Tick: [VibrationEffect.Composition.PRIMITIVE_LOW_TICK] (API 31+), low-scale
 *   [VibrationEffect.Composition.PRIMITIVE_TICK] (API 30+), or [VibrationEffect.EFFECT_TICK]
 *
 * Pre-computes and caches immutable [VibrationEffect] instances on first access so 120Hz scroll detents
 * incur zero heap allocations and only a single Binder call.
 */
class AndroidHapticEngine(
    context: Context,
    private val vibrator: Vibrator? = resolveVibrator(context.applicationContext ?: context),
) : HapticEngine {

    private val hasVibratorHardware: Boolean by lazy(LazyThreadSafetyMode.PUBLICATION) {
        runCatching { vibrator?.hasVibrator() == true }.getOrDefault(false)
    }

    private val touchAttributes: VibrationAttributes? by lazy(LazyThreadSafetyMode.PUBLICATION) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH)
        } else {
            null
        }
    }

    internal val rotaryDetentEffect: VibrationEffect? by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val v = vibrator ?: return@lazy null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            supportsPrimitives(v, Build.VERSION_CODES.R, VibrationEffect.Composition.PRIMITIVE_TICK)
        ) {
            composeSinglePrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.7f)
        } else {
            VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
        }
    }

    internal val targetSnapEffect: VibrationEffect? by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val v = vibrator ?: return@lazy null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            supportsPrimitives(v, Build.VERSION_CODES.R, VibrationEffect.Composition.PRIMITIVE_CLICK)
        ) {
            composeSinglePrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 1.0f)
        } else {
            VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
        }
    }

    internal val resistanceDetentEffect: VibrationEffect? by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val v = vibrator ?: return@lazy null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            supportsPrimitives(v, Build.VERSION_CODES.S, VibrationEffect.Composition.PRIMITIVE_THUD)
        ) {
            composeSinglePrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 1.0f)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            supportsPrimitives(v, Build.VERSION_CODES.R, VibrationEffect.Composition.PRIMITIVE_CLICK)
        ) {
            // Double-notch lock-tumbler resistance so it feels tactilely distinct from single-click targetSnap
            composeDualPrimitives(
                firstPrimitiveId = VibrationEffect.Composition.PRIMITIVE_CLICK,
                firstScale = 1.0f,
                secondPrimitiveId = VibrationEffect.Composition.PRIMITIVE_CLICK,
                secondScale = 0.8f,
                secondDelayMs = 25,
            )
        } else {
            VibrationEffect.createPredefined(VibrationEffect.EFFECT_DOUBLE_CLICK)
        }
    }

    internal val relaySnapEffect: VibrationEffect? by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val v = vibrator ?: return@lazy null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            supportsPrimitives(
                v,
                Build.VERSION_CODES.S,
                VibrationEffect.Composition.PRIMITIVE_THUD,
                VibrationEffect.Composition.PRIMITIVE_TICK,
            )
        ) {
            composeDualPrimitives(
                firstPrimitiveId = VibrationEffect.Composition.PRIMITIVE_THUD,
                firstScale = 1.0f,
                secondPrimitiveId = VibrationEffect.Composition.PRIMITIVE_TICK,
                secondScale = 0.6f,
                secondDelayMs = 30,
            )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            supportsPrimitives(
                v,
                Build.VERSION_CODES.R,
                VibrationEffect.Composition.PRIMITIVE_CLICK,
                VibrationEffect.Composition.PRIMITIVE_TICK,
            )
        ) {
            composeDualPrimitives(
                firstPrimitiveId = VibrationEffect.Composition.PRIMITIVE_CLICK,
                firstScale = 1.0f,
                secondPrimitiveId = VibrationEffect.Composition.PRIMITIVE_TICK,
                secondScale = 0.6f,
                secondDelayMs = 30,
            )
        } else {
            // Dual-impulse fallback waveform: 20ms click, 30ms silence, 10ms tick
            val timings = longArrayOf(0L, 20L, 30L, 10L)
            val amplitudes = intArrayOf(0, 255, 0, 100)
            VibrationEffect.createWaveform(timings, amplitudes, -1)
        }
    }

    internal val clockworkTickEffect: VibrationEffect? by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val v = vibrator ?: return@lazy null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            supportsPrimitives(v, Build.VERSION_CODES.S, VibrationEffect.Composition.PRIMITIVE_LOW_TICK)
        ) {
            composeSinglePrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.35f)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            supportsPrimitives(v, Build.VERSION_CODES.R, VibrationEffect.Composition.PRIMITIVE_TICK)
        ) {
            composeSinglePrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.3f)
        } else {
            VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
        }
    }

    override fun rotaryDetent() {
        if (!hasVibratorHardware) return
        rotaryDetentEffect?.let(::vibrate)
    }

    override fun targetSnap() {
        if (!hasVibratorHardware) return
        targetSnapEffect?.let(::vibrate)
    }

    override fun resistanceDetent() {
        if (!hasVibratorHardware) return
        resistanceDetentEffect?.let(::vibrate)
    }

    override fun relaySnap() {
        if (!hasVibratorHardware) return
        relaySnapEffect?.let(::vibrate)
    }

    override fun clockworkTick() {
        if (!hasVibratorHardware) return
        clockworkTickEffect?.let(::vibrate)
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun composeSinglePrimitive(primitiveId: Int, scale: Float): VibrationEffect =
        VibrationEffect.startComposition()
            .addPrimitive(primitiveId, scale)
            .compose()

    @RequiresApi(Build.VERSION_CODES.R)
    private fun composeDualPrimitives(
        firstPrimitiveId: Int,
        firstScale: Float,
        secondPrimitiveId: Int,
        secondScale: Float,
        secondDelayMs: Int,
    ): VibrationEffect = VibrationEffect.startComposition()
        .addPrimitive(firstPrimitiveId, firstScale)
        .addPrimitive(secondPrimitiveId, secondScale, secondDelayMs)
        .compose()

    @SuppressLint("WrongConstant")
    private fun supportsPrimitives(vibrator: Vibrator, minSdk: Int, vararg primitives: Int): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            Build.VERSION.SDK_INT >= minSdk &&
            runCatching { vibrator.areAllPrimitivesSupported(*primitives) }.getOrDefault(false)

    private fun vibrate(effect: VibrationEffect) {
        try {
            val attrs = touchAttributes
            if (attrs != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                vibrator?.vibrate(effect, attrs)
            } else {
                vibrator?.vibrate(effect)
            }
        } catch (_: Exception) {
            // Guard against device-specific vibration dispatch failures
        }
    }

    companion object {
        fun resolveVibrator(context: Context): Vibrator? {
            val appCtx = context.applicationContext ?: context
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vibratorManager = appCtx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vibratorManager?.defaultVibrator ?: legacyVibrator(appCtx)
            } else {
                legacyVibrator(appCtx)
            }
        }

        @Suppress("DEPRECATION")
        private fun legacyVibrator(context: Context): Vibrator? =
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }
}
