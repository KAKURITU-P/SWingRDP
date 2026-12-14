package dev.w2in.core

class InputLimitException(message: String) : Exception(message)

/**
 * 押下中のキー／マウスボタンを一元管理する。
 *
 * 切断・フォーカス喪失・アプリ終了時に、送られた down を必ず up に戻すための台帳。
 * 解放順は「後から押したものから」。修飾キーは最初に押されるため最後に解放される。
 */
class InputLedger(private val maxKeys: Int = W2in.MAX_HELD_KEYS) {
    private data class HeldKey(val scancode: Int, val extended: Boolean)

    private val keys = LinkedHashMap<HeldKey, Unit>()
    private val buttons = LinkedHashSet<PointerButton>()

    val heldKeyCount: Int get() = keys.size
    val heldButtonCount: Int get() = buttons.size
    val isEmpty: Boolean get() = keys.isEmpty() && buttons.isEmpty()

    fun isKeyHeld(scancode: Int, extended: Boolean): Boolean =
        keys.containsKey(HeldKey(scancode, extended))

    fun isButtonHeld(button: PointerButton): Boolean = buttons.contains(button)

    /** true を返した場合だけ down フレームを送る。二重 down は冪等に無視する。 */
    fun keyDown(scancode: Int, extended: Boolean): Boolean {
        val key = HeldKey(scancode, extended)
        if (keys.containsKey(key)) return false
        if (keys.size >= maxKeys) throw InputLimitException("too many held keys")
        keys[key] = Unit
        return true
    }

    /** true を返した場合だけ up フレームを送る。押していないキーの up は無視する。 */
    fun keyUp(scancode: Int, extended: Boolean): Boolean =
        keys.remove(HeldKey(scancode, extended)) != null

    fun buttonDown(button: PointerButton): Boolean {
        if (buttons.contains(button)) return false
        if (buttons.size >= 2) throw InputLimitException("too many held buttons")
        buttons.add(button)
        return true
    }

    fun buttonUp(button: PointerButton): Boolean = buttons.remove(button)

    /** 現在の押下状態を解放するイベント列を生成し、台帳を空にする。 */
    fun releaseEvents(): List<InputEvent> {
        val events = ArrayList<InputEvent>(keys.size + buttons.size)
        keys.keys.toList().asReversed().forEach {
            events += InputEvent.Key(it.scancode, down = false, extended = it.extended)
        }
        buttons.toList().asReversed().forEach {
            events += InputEvent.PointerButtonEvent(it, down = false)
        }
        keys.clear()
        buttons.clear()
        return events
    }

    /** 送信できない状況（切断済み）で台帳だけを空にする。 */
    fun clear() {
        keys.clear()
        buttons.clear()
    }
}
