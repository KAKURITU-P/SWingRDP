// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

/**
 * Host-side two-press Back gate.
 *
 * The first press starts the window and is consumed; a second press within
 * [timeoutMs] opens the Input menu. The state is owned by the host and cannot
 * be changed by a W2IN Input. Every transition that leaves the session or
 * switches Input calls [reset].
 */
internal class DoubleBackGate(private val timeoutMs: Long = 800L) {
    private var firstPressAt: Long? = null

    val waiting: Boolean get() = firstPressAt != null

    /** Returns true when the second press should open the menu. */
    fun press(now: Long): Boolean {
        val first = firstPressAt
        if (first != null && now >= first && now - first <= timeoutMs) {
            firstPressAt = null
            return true
        }
        firstPressAt = now
        return false
    }

    fun reset() {
        firstPressAt = null
    }
}
