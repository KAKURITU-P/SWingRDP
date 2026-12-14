// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import dev.swingrdp.w2in.W2inInputView

/**
 * W2IN Input の導入・承認・実行を RDP セッション外でも行える管理画面。
 *
 * RDP 未接続時は入力の最終配送先がないため、パッケージ側の入力は NOT_CONNECTED として
 * 拒否される。WebView の境界、パッケージ検証、権限、保存の確認に使う。
 */
class W2inActivity : Activity() {
    private lateinit var input: W2inInputView

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        input = W2inInputView(this) { ownership -> HostRuntime.openW2inInput(ownership) }.apply {
            onClose = { finish() }
        }
        root.addView(input, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        HostRuntime.resumeInput(this)
        input.onResume()
        input.show()
    }

    override fun onPause() {
        input.onPause()
        HostRuntime.pauseInput(this)
        super.onPause()
    }

    override fun onDestroy() {
        input.onDestroy()
        super.onDestroy()
    }

    @Deprecated("Activity result for the W2IN input pane")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (input.onActivityResult(requestCode, resultCode, data)) return
        super.onActivityResult(requestCode, resultCode, data)
    }
}
