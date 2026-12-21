// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

/**
 * Defers Input restoration until the Display Surface and layout are ready.
 * It prevents a transient zero-sized Surface from starting an Input twice.
 */
internal class InputStartup {
    private var pending = false

    fun request() {
        pending = true
    }

    fun consume(ready: Boolean, hidden: Boolean): Boolean {
        if (!pending || !ready || hidden) return false
        pending = false
        return true
    }

    fun cancel() {
        pending = false
    }
}
