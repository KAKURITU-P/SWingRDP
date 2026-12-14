// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.w2in

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import dev.w2in.core.HapticEffect
import dev.w2in.core.HostServices

/**
 * Android Host が W2IN パッケージに提供する操作。
 * 文書の読み書きは Activity の結果を受け取れる [DocumentDelegate] に委譲する。
 */
internal class W2inHostServices(
    private val activity: Activity,
    private val documents: DocumentDelegate,
) : HostServices {
    interface DocumentDelegate {
        fun openDocument(requestId: Any, mimeTypes: List<String>): Boolean
        fun saveDocument(requestId: Any, suggestedName: String, mimeType: String, text: String): Boolean
    }

    private val touchUsage = VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH)

    override fun openDocument(requestId: Any, mimeTypes: List<String>): Boolean =
        documents.openDocument(requestId, mimeTypes)

    override fun saveDocument(
        requestId: Any,
        suggestedName: String,
        mimeType: String,
        text: String,
    ): Boolean = documents.saveDocument(requestId, suggestedName, mimeType, text)

    override fun haptic(effect: HapticEffect): Boolean {
        val vibrator = activity.getSystemService(VibratorManager::class.java)?.defaultVibrator
            ?: return false
        if (!vibrator.hasVibrator()) return false
        val vibration = when (effect) {
            HapticEffect.TICK -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
            HapticEffect.TAP -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
            HapticEffect.LONG_PRESS -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK)
            HapticEffect.CONFIRM -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_DOUBLE_CLICK)
            HapticEffect.REJECT -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK)
        }
        vibrator.vibrate(vibration, touchUsage)
        return true
    }

    override fun writeClipboard(text: String): Boolean {
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return false
        clipboard.setPrimaryClip(ClipData.newPlainText("W2IN", text))
        return true
    }

    override fun shareText(text: String, subject: String?): Boolean {
        val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        if (subject != null) intent.putExtra(Intent.EXTRA_SUBJECT, subject)
        return try {
            activity.startActivity(Intent.createChooser(intent, null))
            true
        } catch (_: Exception) {
            false
        }
    }
}
