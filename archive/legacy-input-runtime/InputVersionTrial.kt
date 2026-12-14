// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.Bundle
import android.os.Handler
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import android.os.ResultReceiver
import android.widget.FrameLayout

/** A temporary preview proves that the exact approved instance produced a frame before commit. */
internal class InputVersionTrial(
    private val activity: Activity,
    private val previous: InputCatalog.Entry,
    private val candidate: InputCatalog.Entry,
    private val onComplete: (String?) -> Unit
) {
    private val app = activity.applicationContext
    private val main = Handler(activity.mainLooper)
    private var control: Messenger? = null
    private var instance: String? = null
    private var preview: RuntimePane? = null
    private var dialog: AlertDialog? = null
    private var cancelling = false
    private var settled = false
    private var deciding = false
    private var restarting = false
    private var restart = false
    private var bound = false
    private var requested = false
    private val keeper = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            if (settled || requested) return
            requested = true
            launchCandidate()
        }
        override fun onNullBinding(name: ComponentName) = keeperLost()
        override fun onBindingDied(name: ComponentName) = keeperLost()
        override fun onServiceDisconnected(name: ComponentName) = keeperLost()
    }
    private val deadline = Runnable {
        cancel()
        main.postDelayed({ finish(-1, "Input Runtime の復旧結果を確認できませんでした") }, 3000)
    }

    fun start() {
        restart = RuntimePane.selection(app).first == previous.sha256()
        check(InputUiState.beginTrial(previous.sha256()))
        main.postDelayed(deadline, 32_000)
        val keep = Intent().setClassName(RuntimeRelease.PACKAGE, "com.nextvm.app.RuntimeGuestUpdateService")
        bound = try { activity.bindService(keep, keeper, Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT) }
        catch (_: SecurityException) { false }
        if (!bound) finish(-1, "Input Runtime の更新サービスに接続できません")
    }

    private fun launchCandidate() {
        val receiver = object : ResultReceiver(main) {
            override fun onReceiveResult(code: Int, data: Bundle?) {
                if (code == Activity.RESULT_FIRST_USER) {
                    val slot = data?.getInt("slot", -1) ?: -1
                    val id = data?.getString("instance")
                    val channel = data?.getParcelable("control", Messenger::class.java)
                    if (id == null || channel == null || slot !in 0..7) return
                    instance = id
                    control = channel
                    if (cancelling || settled || activity.isDestroyed) {
                        resolve(2)
                    } else showPreview(slot, id)
                } else if (!settled) {
                    val slot = data?.getInt("slot", -1) ?: -1
                    if (code == Activity.RESULT_OK && slot in 0..7) finish(slot, null)
                    else {
                        val reason = data?.getString("reason") ?: "新版を適用できません"
                        if (data?.getBoolean("restored") == true && restart && !activity.isDestroyed && !activity.isFinishing)
                            restartPrevious(reason)
                        else finish(-1, reason)
                    }
                }
            }
        }
        try {
            RuntimePane.launch(activity, candidate, RuntimePane.viewport(activity), receiver, previous.sha256())
        } catch (_: RuntimeException) {
            finish(-1, "Input Runtime に差し替えを依頼できません")
        }
    }

    private fun keeperLost() {
        if (settled || restarting) return
        if (!deciding && restart && requested && !activity.isDestroyed && !activity.isFinishing) {
            cancelling = true
            restartPrevious("Input Runtime が停止したため、旧版で再開しました")
        } else finish(-1, "Input Runtime との接続が切れました。カタログから適用状態を確認してください")
    }

    private fun restartPrevious(reason: String) {
        if (restarting) return
        restarting = true
        preview?.clear()
        dialog?.dismiss()
        val failure = "旧版とデータは復元されました。カタログから旧版を再適用してください。"
        val receiver = object : ResultReceiver(main) {
            override fun onReceiveResult(code: Int, data: Bundle?) {
                finish(-1, if (code == Activity.RESULT_OK) reason else failure)
            }
        }
        try { RuntimePane.launch(activity, previous, RuntimePane.viewport(activity), receiver, returnToCaller = true) }
        catch (_: RuntimeException) { finish(-1, failure) }
    }

    private fun showPreview(slot: Int, id: String) {
        val pane = RuntimePane(activity).apply {
            onPicture = { picture, _ -> if (picture == InputUiState.Picture.FAILED) cancel() }
            onTrialDraw = {
                main.postDelayed({
                    if (!cancelling && !settled && !deciding && isTrialDrawn) {
                        deciding = true
                        resolve(1)
                    }
                }, 650)
            }
        }
        preview = pane
        val content = FrameLayout(activity).apply {
            addView(pane, FrameLayout.LayoutParams(-1, activity.dp(250)))
        }
        dialog = AlertDialog.Builder(activity).setTitle("新版の起動を確認中")
            .setView(content).setNegativeButton("試行を取り消す") { _, _ -> cancel() }
            .setOnCancelListener { cancel() }.create().also { it.show() }
        pane.select(candidate.packageName(), slot, trialInstance = id)
    }

    fun cancel() {
        if (settled || deciding) return
        cancelling = true
        if (!requested) finish(-1, "新版の試行を取り消しました")
        else resolve(2)
    }

    private fun resolve(decision: Int) {
        val channel = control ?: return
        try {
            channel.send(Message.obtain(null, decision).apply {
                data = Bundle().apply { putString("instance", instance) }
            })
        } catch (_: RemoteException) {
            finish(-1, "Input Runtime が停止しました。再起動時に旧版の復旧を試みます。")
        }
    }

    private fun finish(slot: Int, message: String?) {
        if (settled) return
        settled = true
        main.removeCallbacksAndMessages(null)
        preview?.clear()
        dialog?.dismiss()
        if (bound) activity.unbindService(keeper)
        bound = false
        InputUiState.finishTrial(app, candidate.takeIf { slot >= 0 }, slot)
        if (!activity.isDestroyed) onComplete(message)
    }
}
