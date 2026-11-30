package android.os

/**
 * Package-scoped test subclass of [Vibrator] (whose constructor is package-private in `android.os`)
 * paired with a Robolectric shadow in `AndroidHapticEngineTest` to simulate strict API-level
 * primitive validation and OEM Binder exceptions.
 */
internal class FakeVibrator(
    private val hasHardware: Boolean = true,
    val queryAllPrimitivesSupported: (IntArray) -> Boolean,
) : Vibrator() {
    var vibrateCount: Int = 0
        private set

    override fun hasVibrator(): Boolean = hasHardware

    override fun hasAmplitudeControl(): Boolean = true

    override fun vibrate(vibe: VibrationEffect) {
        vibrateCount++
    }

    override fun vibrate(vibe: VibrationEffect, attributes: VibrationAttributes) {
        vibrateCount++
    }

    @Deprecated("Deprecated in Java")
    override fun vibrate(milliseconds: Long) {
        vibrateCount++
    }

    @Deprecated("Deprecated in Java")
    override fun vibrate(pattern: LongArray, repeat: Int) {
        vibrateCount++
    }

    override fun cancel() = Unit
}
