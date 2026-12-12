// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import dev.swingrdp.app.R
import java.io.IOException
import java.util.concurrent.Executors

class InputCatalogActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var catalog: InputCatalog
    private lateinit var cards: LinearLayout
    private lateinit var add: View

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        catalog = InputCatalog(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.app_bg))
            setPadding(dp(12), dp(6), dp(12), dp(6))
        }
        root.addView(LinearLayout(this).apply {
            gravity = android.view.Gravity.CENTER_VERTICAL
            addView(action("戻る") { finish() })
            addView(label("Input カタログ", 22f, R.color.text_strong).apply { setPadding(dp(12), 0, 0, 0) })
        })
        add = action("ローカル APK を追加", true) {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/vnd.android.package-archive"), OPEN_APK)
        }
        root.addView(add)
        cards = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ScrollView(this).apply { addView(cards) })
        setContentView(root)
        refresh(null)
    }

    private fun refresh(uri: Uri?) {
        add.isEnabled = false
        worker.execute {
            val failure = try {
                if (uri != null) catalog.add(uri)
                false
            } catch (_: IOException) { true }
              catch (_: SecurityException) { true }
            val entries = catalog.list()
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                add.isEnabled = true
                cards.removeAllViews()
                if (failure) cards.addView(label("APK を読み取れませんでした。署名済みの APK を選んでください。", 14f, R.color.error))
                if (entries.isEmpty()) cards.addView(label("Input APK を追加すると、情報を確認できます。", 14f, R.color.text_muted))
                entries.forEach(::render)
            }
        }
    }

    private fun render(entry: InputCatalog.Entry) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = box()
            setPadding(dp(12), dp(8), dp(12), dp(8))
            addView(label(entry.title(), 17f, R.color.text_strong))
            addView(label("${entry.packageName()} · ${entry.version()}", 12f, R.color.text_muted))
            addView(LinearLayout(this@InputCatalogActivity).apply {
                if (InstalledInput.supports(entry)) addWeighted(action("起動", true) { launch(entry) })
                addWeighted(action("APK 情報") {
                    AlertDialog.Builder(this@InputCatalogActivity).setTitle(entry.title())
                        .setMessage("APK SHA-256\n${entry.sha256()}\n\n署名証明書 SHA-256\n${entry.signers().joinToString("\n")}")
                        .setPositiveButton("閉じる", null).show()
                })
            })
        }
        cards.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(9) })
    }

    private fun launch(entry: InputCatalog.Entry) {
        worker.execute {
            try {
                val intent = InstalledInput.verifiedLaunch(this, entry)
                runOnUiThread {
                    if (isDestroyed || !hasWindowFocus()) return@runOnUiThread
                    try {
                        HostRuntime.replaceInput()
                        startActivity(intent)
                    } catch (_: ActivityNotFoundException) { launchError() }
                      catch (_: SecurityException) { launchError() }
                }
            } catch (_: IOException) { runOnUiThread { if (!isDestroyed) launchError() } }
        }
    }

    private fun launchError() {
        AlertDialog.Builder(this).setTitle("Input を開けません")
            .setMessage("取り込んだ原本と同じ APK が Android にインストールされているか確認してください。")
            .setPositiveButton("閉じる", null).show()
    }

    @Deprecated("Android platform document picker callback")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        super.onActivityResult(request, result, data)
        if (request == OPEN_APK && result == RESULT_OK) data?.data?.let { refresh(it) }
    }

    override fun onDestroy() { worker.shutdown(); super.onDestroy() }

    private companion object { const val OPEN_APK = 1 }
}
