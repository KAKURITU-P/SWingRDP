// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import android.content.Context
import android.os.Handler
import android.os.Looper

/** Host-owned selection and observations. A launch result is not proof of rendering or TCP identity. */
internal object InputUiState {
    enum class Picture { WAITING, VISIBLE, FAILED }
    data class Target(val hash: String, val packageName: String, val slot: Int)
    data class Snapshot(val target: Target?, val picture: Picture, val failure: String?, val ready: Boolean,
        val tcp: LoopbackInputServer.Connection, val launching: Boolean, val updating: Boolean) {
        val showGuest: Boolean get() = target != null && target.slot in 0..7 && failure == null && !launching

        fun effective(): String = when {
            target == null -> "内蔵 Input"
            updating -> "新版 Input の起動を確認中"
            failure != null -> "内蔵 Input に復帰"
            launching -> "内蔵 Input · 外部 Input の起動を待っています"
            !showGuest -> "内蔵 Input · 外部 Input は再適用が必要です"
            picture != Picture.VISIBLE -> "外部 Input の描画待ち"
            else -> "外部 Input を表示中"
        }

        fun route(): String = when {
            tcp == LoopbackInputServer.Connection.PAUSED -> "新版の確認中は TCP 入力を一時停止"
            !ready -> "RDP 接続待ち"
            tcp == LoopbackInputServer.Connection.ACTIVE -> "TCP 入力受信中（接続元未認証）"
            tcp == LoopbackInputServer.Connection.CONNECTED -> "TCP 接続中 · 最初の入力を待っています（接続元未認証）"
            tcp == LoopbackInputServer.Connection.LISTENING -> "TCP 受付中 · クライアント未接続"
            !showGuest -> "内蔵 Input を操作可能"
            picture == Picture.VISIBLE -> "表示のみ · TCP 受付は無効"
            else -> "TCP 受付は無効"
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private val observers = mutableSetOf<() -> Unit>()
    private var target: Target? = null
    private var picture = Picture.WAITING
    private var failure: String? = null
    private var starting = false
    private var restored = false
    private var ready = false
    private var trialHash: String? = null
    private var generation = 0L
    private var renderingOwner: Any? = null
    private val timer = Runnable {
        if (!starting) return@Runnable
        starting = false
        picture = Picture.FAILED
        failure = "Input Runtime の起動結果を取得できませんでした。再適用してください。"
        generation++
        publish()
    }

    init {
        HostRuntime.legacy.setConnectionObserver { main.post(::publish) }
    }

    fun observe(listener: () -> Unit) { observers.add(listener); listener() }
    fun unobserve(listener: () -> Unit) { observers.remove(listener) }

    fun snapshot() = Snapshot(target?.takeUnless { it.hash == trialHash }, picture, failure, ready,
        HostRuntime.legacy.connection(), starting, trialHash != null)

    fun beginTrial(previousHash: String): Boolean {
        if (starting || trialHash != null) return false
        trialHash = previousHash
        picture = Picture.WAITING
        HostRuntime.legacy.setTrialPaused(true)
        publish()
        return true
    }

    fun finishTrial(context: Context, entry: InputCatalog.Entry?, slot: Int) {
        trialHash = null
        if (entry != null) {
            reset(Target(entry.sha256(), entry.packageName(), slot))
            RuntimePane.remember(context, entry, slot)
        }
        HostRuntime.legacy.setTrialPaused(false)
        publish()
    }

    fun restore(context: Context) {
        val (hash, name) = RuntimePane.selection(context)
        val next = if (hash != null && name != null) Target(hash, name, RuntimePane.selectedSlot(context)) else null
        val changed = target != next
        if (changed) reset(next, disconnect = restored)
        restored = true
        if (next != null && next.slot in 0..7 && RuntimePane.matchingUid(context) < 0) {
            failed(context, "対応する Input Runtime が利用できません")
        } else if (changed) publish()
    }

    fun begin(context: Context, entry: InputCatalog.Entry): Long {
        val requested = Target(entry.sha256(), entry.packageName(), -1)
        reset(requested)
        starting = true
        restored = true
        RuntimePane.remember(context, entry, -1)
        main.postDelayed(timer, 35_000)
        publish()
        return generation
    }

    fun complete(context: Context, attempt: Long, entry: InputCatalog.Entry, slot: Int, problem: String?): Boolean {
        if (attempt != generation || !starting || target?.hash != entry.sha256()) return false
        main.removeCallbacks(timer)
        starting = false
        if (problem == null && slot in 0..7) {
            target = Target(entry.sha256(), entry.packageName(), slot)
            RuntimePane.remember(context, entry, slot)
        } else {
            picture = Picture.FAILED
            failure = problem ?: "Input Runtime の起動に失敗しました"
        }
        publish()
        return true
    }

    fun builtIn(context: Context) {
        if (target == null) return
        reset(null)
        RuntimePane.remember(context, null, -1)
        publish()
    }

    private fun reset(next: Target?, disconnect: Boolean = true) {
        main.removeCallbacks(timer)
        generation++
        target = next
        picture = Picture.WAITING
        failure = null
        starting = false
        if (disconnect) HostRuntime.replaceInput()
    }

    private fun failed(context: Context, reason: String) {
        val previous = target ?: return
        main.removeCallbacks(timer)
        generation++
        picture = Picture.FAILED
        failure = reason
        starting = false
        target = previous.copy(slot = -1)
        RuntimePane.clearSavedSlot(context)
        HostRuntime.replaceInput()
        publish()
    }

    fun connected(connected: Boolean) {
        if (ready == connected) return
        ready = connected
        publish()
    }

    fun useRenderer(owner: Any) { renderingOwner = owner; picture = Picture.WAITING; publish() }
    fun forgetRenderer(owner: Any) {
        if (renderingOwner === owner) { renderingOwner = null; picture = Picture.WAITING; publish() }
    }

    fun frame(context: Context, owner: Any, update: Target, value: Picture, reason: String? = null) {
        if (renderingOwner !== owner || target != update || starting || target?.hash == trialHash) return
        if (value == Picture.FAILED) {
            failed(context, reason ?: "外部 Input を表示できません")
        } else if (picture != value) {
            picture = value
            publish()
        }
    }

    private fun publish() { observers.toList().forEach { it() } }
}
