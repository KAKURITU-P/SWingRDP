// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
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
    private lateinit var catalogList: ScrollView
    private lateinit var pageTitle: android.widget.TextView
    private var page = Page.MANAGE
    private lateinit var runtime: RuntimeInstallPanel
    private val packageChanges = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.data?.schemeSpecificPart == RuntimeRelease.PACKAGE) {
                runtime.refresh()
                refresh(null)
            }
        }
    }
    private var versionTrial: InputVersionTrial? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        catalog = InputCatalog(this)
        page = Page.entries.firstOrNull { it.name == (state?.getString(PAGE) ?: intent.getStringExtra(PAGE)) }
            ?: Page.MANAGE
        pageTitle = label(getString(page.title), 22f, R.color.text_strong).apply { setPadding(dp(12), 0, 0, 0) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.app_bg))
            setPadding(dp(12), dp(6), dp(12), dp(6))
        }
        root.addView(LinearLayout(this).apply {
            gravity = android.view.Gravity.CENTER_VERTICAL
            addView(action("戻る") { finish() })
            addView(pageTitle)
        })
        add = action("ローカル APK を追加", true) {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/vnd.android.package-archive"), OPEN_APK)
        }
        runtime = RuntimeInstallPanel(this)
        root.addView(runtime)
        root.addView(add)
        cards = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        catalogList = ScrollView(this).apply { addView(cards) }
        root.addView(catalogList, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        updatePageVisibility()
    }

    override fun onSaveInstanceState(state: Bundle) {
        state.putString(PAGE, page.name)
        super.onSaveInstanceState(state)
    }

    private fun updatePageVisibility() {
        pageTitle.setText(page.title)
        runtime.visibility = if (page == Page.RUNTIME) View.VISIBLE else View.GONE
        catalogList.visibility = if (page == Page.RUNTIME) View.GONE else View.VISIBLE
        add.visibility = if (page == Page.MANAGE) View.VISIBLE else View.GONE
    }

    override fun onStart() {
        super.onStart()
        runtime.startObserving()
        registerReceiver(packageChanges, IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }, Context.RECEIVER_NOT_EXPORTED)
    }

    override fun onResume() {
        super.onResume()
        runtime.refresh()
        InputUiState.restore(this)
        refresh(null)
    }

    override fun onStop() {
        unregisterReceiver(packageChanges)
        runtime.stopObserving()
        super.onStop()
    }

    private fun refresh(uri: Uri?) {
        if (page != Page.MANAGE) return
        add.isEnabled = false
        worker.execute {
            val failure = try {
                if (uri != null) catalog.add(uri)
                false
            } catch (_: IOException) { true }
              catch (_: SecurityException) { true }
            val entries = catalog.list().map { it to catalog.eligibility(it) }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                add.isEnabled = true
                cards.removeAllViews()
                if (failure) cards.addView(label("APK を読み取れませんでした。署名済みの APK を選んでください。", 14f, R.color.error))
                if (entries.isEmpty()) cards.addView(label("外部Inputを使うにはローカルAPKを追加して承認してください。", 14f, R.color.text_muted))
                val originals = entries.map { it.first }
                entries.forEach { (entry, reason) -> render(entry, reason, originals) }
            }
        }
    }

    private fun render(entry: InputCatalog.Entry, reason: String, originals: List<InputCatalog.Entry>) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = box()
            setPadding(dp(12), dp(8), dp(12), dp(8))
            val selected = RuntimePane.selection(this@InputCatalogActivity).first == entry.sha256()
            addView(label(entry.title() + if (selected) "（希望Input）" else "", 17f, R.color.text_strong))
            addView(label("${entry.packageName()} · ${entry.version()}", 12f, R.color.text_muted))
            val unavailable = reason.ifEmpty {
                if (RuntimePane.matchingUid(this@InputCatalogActivity) < 0)
                    "Runtime管理で導入状況を確認してください" else ""
            }
            val approved = isApproved(entry)
            addView(label(unavailable.ifEmpty { if (approved) "承認済み" else "未承認" }, 12f,
                if (unavailable.isEmpty()) R.color.text_muted else R.color.error))
            addView(action(if (approved) "承認済み" else "このAPKを承認", !approved) { approve(entry) }
                .apply { isEnabled = !approved && reason.isEmpty() })
            addView(action("APKの署名とSHA-256") {
                AlertDialog.Builder(this@InputCatalogActivity).setTitle(entry.title())
                    .setMessage("APK SHA-256\n${entry.sha256()}\n\n署名証明書 SHA-256\n${entry.signers().joinToString("\n")}")
                    .setPositiveButton("閉じる", null).show()
            })
            val older = originals.filter { old -> old.packageName() == entry.packageName() &&
                old.sha256() != entry.sha256() && old.signers().toSet() == entry.signers().toSet() &&
                old.versionCode() < entry.versionCode() }
            if (older.isNotEmpty()) {
                val supported = RuntimeRelease.installed(this@InputCatalogActivity).supportsVersionTrial
                addView(action("新版へ差し替え") { choosePrevious(older, entry) }
                    .apply { isEnabled = supported && unavailable.isEmpty() })
                if (!supported) addView(label("版の差し替えには対応するRuntimeが必要です", 12f, R.color.text_muted))
            }
            addView(action("登録を削除") { delete(entry) })
        }
        cards.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(9) })
    }

    private fun choosePrevious(older: List<InputCatalog.Entry>, candidate: InputCatalog.Entry) {
        if (InputUiState.snapshot().launching || InputUiState.snapshot().updating) return
        if (older.size == 1) approveVersion(older.single(), candidate)
        else AlertDialog.Builder(this).setTitle("Runtimeに導入済みの版を選択")
            .setItems(older.map { it.version() }.toTypedArray()) { _, index -> approveVersion(older[index], candidate) }
            .setNegativeButton("キャンセル", null).show()
    }

    private fun approveVersion(previous: InputCatalog.Entry, candidate: InputCatalog.Entry) {
        AlertDialog.Builder(this).setTitle("この新版を承認して試しますか？")
            .setMessage("${candidate.title()}　${previous.version()} → ${candidate.version()}\n\n" +
                "旧版の設定・プリセットは新版へ引き継がれません。新版は初期状態で起動します。\n" +
                "旧版のAPKとデータは保持し、新版の起動と描画を確認できない場合は旧版へ戻します。\n\n" +
                "新版の APK SHA-256\n${candidate.sha256()}")
            .setNegativeButton("キャンセル", null)
            .setPositiveButton("この新版を承認して試す") { _, _ -> startVersionTrial(previous, candidate) }.show()
    }

    private fun startVersionTrial(previous: InputCatalog.Entry, candidate: InputCatalog.Entry) {
        val state = InputUiState.snapshot()
        if (state.updating || state.launching || !RuntimeRelease.installed(this).supportsVersionTrial) return
        getSharedPreferences("input-approvals", MODE_PRIVATE).edit().putBoolean(candidate.sha256(), true).apply()
        versionTrial = InputVersionTrial(this, previous, candidate) { failure ->
            versionTrial = null
            if (failure == null) finish()
            else { refresh(null); launchError(failure) }
        }.also { it.start() }
    }

    private fun isApproved(entry: InputCatalog.Entry) =
        getSharedPreferences("input-approvals", MODE_PRIVATE).getBoolean(entry.sha256(), false)

    private fun approve(entry: InputCatalog.Entry) {
        if (InputUiState.snapshot().updating) return
        AlertDialog.Builder(this).setTitle("このAPKをInputとして承認しますか？")
            .setMessage("配布元を確認してください。実行したAPKは別UIDのRuntime内で動作します。他のゲストとRuntimeの権限・保存領域を共有します。\n\nAPK SHA-256\n" + entry.sha256())
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton("この原本を承認") { _, _ ->
                getSharedPreferences("input-approvals", MODE_PRIVATE).edit().putBoolean(entry.sha256(), true).apply()
                refresh(null)
            }.show()
    }

    private fun delete(entry: InputCatalog.Entry) {
        if (InputUiState.snapshot().updating) return
        AlertDialog.Builder(this).setTitle("このAPKの登録を削除しますか？")
            .setMessage("カタログの原本を削除します。Runtime内の設定や導入済みの版は保持します。")
            .setNegativeButton("キャンセル", null)
            .setPositiveButton("登録を削除") { _, _ ->
                worker.execute {
                    val removed = try { catalog.remove(entry); true } catch (_: IOException) { false }
                    runOnUiThread {
                        if (isDestroyed) return@runOnUiThread
                        if (!removed) { launchError("APKを削除できません"); return@runOnUiThread }
                        getSharedPreferences("input-approvals", MODE_PRIVATE)
                            .edit().remove(entry.sha256()).apply()
                        if (RuntimePane.selection(this).first == entry.sha256()) {
                            InputUiState.builtIn(this)
                        }
                        refresh(null)
                    }
                }
            }.show()
    }
    private fun launchError(message: String) {
        AlertDialog.Builder(this).setTitle("Input を適用できません").setMessage(message)
            .setPositiveButton("閉じる", null).show()
    }
    @Deprecated("Android platform document picker callback")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        super.onActivityResult(request, result, data)
        if (request == OPEN_APK && result == RESULT_OK) data?.data?.let { refresh(it) }
        if (request == RuntimeInstallPanel.SOURCE_SETTINGS) runtime.onSourceSettingsReturned()
        if (request == RuntimeInstallPanel.INSTALL_RUNTIME) runtime.onInstallerReturned()
    }

    override fun onDestroy() { versionTrial?.cancel(); worker.shutdown(); super.onDestroy() }

    private enum class Page(val title: Int) {
        MANAGE(R.string.ux_input_apks), RUNTIME(R.string.ux_runtime_management)
    }
    internal companion object {
        private const val OPEN_APK = 1
        private const val PAGE = "catalog_page"
        fun manageIntent(context: Context) = Intent(context, InputCatalogActivity::class.java)
        fun runtimeIntent(context: Context) = Intent(context, InputCatalogActivity::class.java)
            .putExtra(PAGE, Page.RUNTIME.name)
    }
}
