// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import android.content.Context
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import android.provider.Settings
import android.view.View

internal object InputHaptics {
    private val touchUsage = VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH)
    private val keyClick = VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
    private val longPress = VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK)

    fun systemEnabled(context: Context): Boolean =
        Settings.System.getInt(context.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) != 0

    fun key(view: View) = play(view, keyClick)
    fun longPress(view: View) = play(view, longPress)

    private fun play(view: View, effect: VibrationEffect) {
        if (!view.isHapticFeedbackEnabled || !view.isShown || !view.hasWindowFocus()) return
        if (!systemEnabled(view.context)) return
        val vibrator = view.context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        if (vibrator?.hasVibrator() == true) vibrator.vibrate(effect, touchUsage)
    }
}
