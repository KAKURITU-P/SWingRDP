// SPDX-License-Identifier: Apache-2.0
package com.nextvm.app

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ResultReceiver
import com.nextvm.core.model.VirtualApp
import com.nextvm.core.model.VmResult
import com.nextvm.core.virtualization.engine.VirtualEngine

/** Resolves an in-flight trial only on a decision from the actual Host UID. */
internal class RuntimeGuestTrial(
    context: Context,
    private val engine: VirtualEngine,
    private val candidate: VirtualApp,
    private val viewport: IntArray?,
    private val result: ResultReceiver
) {
    private val hostUid = context.packageManager.getPackageUid("dev.swingrdp.app", 0)
    private val handler = Handler(Looper.getMainLooper())
    private val timeout = Runnable { rollback("新版の描画を確認できなかったため、旧版に戻しました") }
    private val control = Messenger(Handler(Looper.getMainLooper(), ::decide))
    private var resolved = false

    fun start() {
        val launch = engine.launchApp(candidate.instanceId, remoteGuest = true, guestViewport = viewport, returnToCaller = true)
        if (launch !is VmResult.Success) {
            rollback("新版を起動できなかったため、旧版に戻しました")
            return
        }
        android.util.Log.i("SWingRDP-GuestUpdate", "trial started slot=${candidate.processSlot}")
        handler.postDelayed(timeout, 15_000)
        result.send(Activity.RESULT_FIRST_USER, Bundle().apply {
            putInt("slot", candidate.processSlot)
            putString("instance", candidate.instanceId)
            putParcelable("control", control)
        })
    }

    private fun decide(message: Message): Boolean {
        if (message.sendingUid != hostUid || message.data.getString("instance") != candidate.instanceId || resolved)
            return true
        when (message.what) {
            1 -> {
                try {
                    engine.commitGuestUpdate(candidate.instanceId)
                } catch (_: Exception) {
                    rollback("新版を確定できなかったため、旧版に戻しました")
                    return true
                }
                android.util.Log.i("SWingRDP-GuestUpdate", "trial committed slot=${candidate.processSlot}")
                resolved = true
                handler.removeCallbacks(timeout)
                result.send(Activity.RESULT_OK, Bundle().apply { putInt("slot", candidate.processSlot) })
            }
            2 -> rollback("新版の試行を終了し、旧版に戻しました")
        }
        return true
    }

    private fun rollback(reason: String) {
        if (resolved) return
        resolved = true
        handler.removeCallbacks(timeout)
        val restored = runCatching { engine.rollbackGuestUpdate(candidate.instanceId) }
            .onFailure { android.util.Log.e("SWingRDP-GuestUpdate", "guest rollback failed", it) }.isSuccess
        android.util.Log.i("SWingRDP-GuestUpdate", "trial rolled back restored=$restored")
        result.send(Activity.RESULT_CANCELED, Bundle().apply {
            putBoolean("restored", restored)
            putString("reason", if (restored) reason
                else "旧版の復元を完了できませんでした。Runtime再起動時に復旧します。")
        })
    }
}

/** Keeps the main process attached to the foreground Host for the duration of a trial. */
class RuntimeGuestUpdateService : android.app.Service() {
    override fun onBind(intent: android.content.Intent): android.os.IBinder = android.os.Binder()
}
