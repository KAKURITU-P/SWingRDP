// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.w2in

import dev.swingrdp.integration.InputDispatcher
import dev.w2in.core.InputEvent
import dev.w2in.core.InputTransport
import dev.w2in.core.PointerButton
import dev.w2in.core.TransportState

/**
 * W2IN Runtime Core の型付き入力を、TCP・JSON を介さず Host の [InputDispatcher] へ渡す。
 *
 * [send] の true は「Host の入力経路が受理し、RDP Sink の呼び出しまで行った」ことを意味する。
 * リモートの RDP 接続先が実際にその入力を受信・実行したことまでは保証しない。
 *
 * ポインター移動量はここで倍率変換しない。SWingRDP の倍率適用は RDP Sink 側の
 * 一箇所だけに置き、W2IN・Legacy TCP・内蔵 Trackpad で同じ経路を使う。
 */
class InternalInputTransport @JvmOverloads constructor(
    private val dispatcher: InputDispatcher,
    private val ownership: Ownership = Ownership.WAIT,
    private val displayTouch: ((Boolean) -> Boolean)? = null,
) : InputTransport {
    enum class Ownership {
        /** 他の入力源が所有中なら奪わない。Legacy TCP と同じ規則。 */
        WAIT,

        /** Host UI が明示的に W2IN を選んだ場合だけ所有権を交代する。 */
        TAKE_OVER,
    }

    override val kind: String = "internal"

    private val lock = Any()

    @Volatile
    private var currentState = TransportState.DISCONNECTED

    @Volatile
    private var listener: InputTransport.Listener? = null

    @Volatile
    private var source: InputDispatcher.Source? = null

    @Volatile
    private var generationCounter = 0L

    override val state: TransportState get() = currentState

    /** 所有権の世代。停止・再開始のたびに進み、古い世代の判断を混ぜないために使う。 */
    val ownershipGeneration: Long get() = generationCounter

    override fun start(listener: InputTransport.Listener) {
        val result: Pair<TransportState, String?>
        synchronized(lock) {
            generationCounter++
            this.listener = listener
            val existing = source
            if (existing == null || !existing.ownsInput()) {
                existing?.close()
                source = acquire()
            }
            currentState = if (source != null) TransportState.CONNECTED else TransportState.DISCONNECTED
            result = currentState to
                if (source != null) null else "input is owned by another source"
        }
        listener.onState(result.first, result.second)
    }

    override fun stop() {
        val previous: InputTransport.Listener?
        synchronized(lock) {
            generationCounter++
            source?.close()
            source = null
            currentState = TransportState.DISCONNECTED
            previous = listener
            listener = null
        }
        previous?.onState(TransportState.DISCONNECTED, "stopped")
    }

    override fun retryNow() {
        var result: Pair<TransportState, String?>? = null
        synchronized(lock) {
            if (currentState != TransportState.CONNECTED) {
                val existing = source
                if (existing == null || !existing.ownsInput()) {
                    existing?.close()
                    source = acquire()
                }
                val current = source
                currentState = when {
                    current == null -> TransportState.DISCONNECTED
                    current.isActive() -> TransportState.CONNECTED
                    else -> TransportState.DISCONNECTED
                }
                result = currentState to when {
                    current == null -> "input is owned by another source"
                    currentState == TransportState.CONNECTED -> "retry succeeded"
                    else -> "input is not active"
                }
            }
        }
        result?.let { (state, detail) -> listener?.onState(state, detail) }
    }

    override fun send(event: InputEvent): Boolean {
        var notify: InputTransport.Listener? = null
        var detail: String? = null
        val accepted: Boolean
        synchronized(lock) {
            val current = source
            if (current == null || currentState != TransportState.CONNECTED) {
                accepted = false
            } else if (!current.isActive()) {
                // Keep ownership while backgrounded or while RDP has no sink;
                // the session must still clear its ledger so nothing is replayed.
                currentState = TransportState.DISCONNECTED
                notify = listener
                detail = if (current.ownsInput()) "input is not active" else {
                    source = null
                    "input ownership lost"
                }
                accepted = false
            } else if (event is InputEvent.Disconnect) {
                // 入力の解放と Transport の停止まで。RDP セッションは終了しない。
                current.close()
                source = null
                currentState = TransportState.DISCONNECTED
                notify = listener
                detail = "disconnect requested by package"
                accepted = true
            } else {
                accepted = deliver(current, event)
            }
        }
        notify?.onState(TransportState.DISCONNECTED, detail)
        return accepted
    }

    /**
     * この Transport は入力を呼び出し元スレッドで同期的に Sink へ渡すため、
     * 送信待ちキューを持たない。受理済みのイベントは既に Sink に到達している。
     */
    override fun flush(timeoutMs: Long): Boolean = true

    private fun acquire(): InputDispatcher.Source? = when (ownership) {
        Ownership.WAIT -> dispatcher.tryAcquire()
        Ownership.TAKE_OVER -> dispatcher.replaceOwner()
    }

    private fun deliver(source: InputDispatcher.Source, event: InputEvent): Boolean = when (event) {
        is InputEvent.Key -> source.key(event.scancode, event.down, event.extended, 0)
        is InputEvent.Text -> source.unicode(event.codePoint)
        is InputEvent.PointerMove -> source.move(event.dx, event.dy)
        is InputEvent.PointerButtonEvent -> source.button(hostButton(event.button), event.down)
        is InputEvent.PointerClick -> source.tap(hostButton(event.button))
        is InputEvent.Wheel -> source.wheel(event.dx, event.dy)
        is InputEvent.DisplayTouch -> displayTouch?.invoke(event.enabled) ?: false
        InputEvent.Disconnect -> false
    }

    private fun hostButton(button: PointerButton): Int = when (button) {
        PointerButton.LEFT -> 1
        PointerButton.RIGHT -> 2
    }
}
