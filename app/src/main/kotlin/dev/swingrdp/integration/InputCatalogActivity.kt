// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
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
    private var page = Page.SELECT
    private lateinit var runtime: RuntimeInstallPanel
    private val packageChanges = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.data?.schemeSpecificPart == RuntimeRelease.PACKAGE) {
                runtime.refresh()
                refresh(null)
            }
        }
    }
    private lateinit var inputStatus: android.widget.TextView
    private var versionTrial: InputVersionTrial? = null
    private val inputObserver: () -> Unit = ::renderInputStatus

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        catalog = InputCatalog(this)
        page = Page.entries.firstOrNull { it.name == (state?.getString(PAGE) ?: intent.getStringExtra(PAGE)) }
            ?: Page.SELECT
        pageTitle = label(page.title, 22f, R.color.text_strong).apply { setPadding(dp(12), 0, 0, 0) }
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
        root.addView(LinearLayout(this).apply {
            for (destination in Page.entries) addWeighted(action(destination.title) { showPage(destination) })
        })
        add = action("ローカル APK を追加", true) {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/vnd.android.package-archive"), OPEN_APK)
        }
        runtime = RuntimeInstallPanel(this)
        root.addView(runtime)
        inputStatus = label("", 14f, R.color.text_muted)
        root.addView(inputStatus)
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

    private fun showPage(destination: Page) {
        page = destination
        updatePageVisibility()
        if (page == Page.RUNTIME) runtime.refresh() else refresh(null)
    }

    private fun updatePageVisibility() {
        pageTitle.text = page.title
        runtime.visibility = if (page == Page.RUNTIME) View.VISIBLE else View.GONE
        catalogList.visibility = if (page == Page.RUNTIME) View.GONE else View.VISIBLE
        inputStatus.visibility = if (page == Page.SELECT) View.VISIBLE else View.GONE
        add.visibility = if (page == Page.MANAGE) View.VISIBLE else View.GONE
    }

    override fun onStart() {
        super.onStart()
        runtime.startObserving()
        InputUiState.observe(inputObserver)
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
        InputUiState.unobserve(inputObserver)
        super.onStop()
    }

    private fun refresh(uri: Uri?) {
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
                val (selected, _) = RuntimePane.selection(this)
                if (page == Page.SELECT) cards.addView(action(if (selected == null) "内蔵 Input（使用中）" else "内蔵 Input を適用", selected != null) {
                    if (!InputUiState.snapshot().updating) {
                        InputUiState.builtIn(this)
                        finish()
                    }
                })
                if (entries.isEmpty()) cards.addView(label("外部Inputを使うにはInput管理からAPKを追加してください。", 14f, R.color.text_muted))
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
            addView(label(unavailable.ifEmpty { "適用候補 · 起動互換性はRuntimeで確認" }, 12f,
                if (unavailable.isEmpty()) R.color.text_muted else R.color.error))
            if (page == Page.SELECT) addView(LinearLayout(this@InputCatalogActivity).apply {
                addWeighted(action(if (selected) "再適用" else "Input領域に適用", true) { select(entry) }
                    .apply { isEnabled = unavailable.isEmpty() })
                addWeighted(action("APK 情報") {
                    AlertDialog.Builder(this@InputCatalogActivity).setTitle(entry.title())
                        .setMessage("APK SHA-256\n${entry.sha256()}\n\n署名証明書 SHA-256\n${entry.signers().joinToString("\n")}")
                        .setPositiveButton("閉じる", null).show()
                })
            })
            if (page != Page.MANAGE) return@apply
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

    private fun select(entry: InputCatalog.Entry) {
        if (InputUiState.snapshot().let { it.launching || it.updating }) return
        val approved = getSharedPreferences("input-approvals", MODE_PRIVATE)
        if (!approved.getBoolean(entry.sha256(), false)) {
            AlertDialog.Builder(this).setTitle("このAPKをInputとして実行しますか？")
                .setMessage("配布元を確認してください。実行したAPKは別UIDの Runtime 内で動作します。他のゲストとRuntimeの権限・保存領域を共有します。")
                .setNegativeButton("キャンセル", null)
                .setPositiveButton("この原本を承認") { _, _ ->
                    approved.edit().putBoolean(entry.sha256(), true).apply()
                    confirmTcp(entry)
                }.show()
        } else confirmTcp(entry)
    }

    private fun confirmTcp(entry: InputCatalog.Entry) {
        if (HostRuntime.legacy.isEnabled) { launch(entry); return }
        AlertDialog.Builder(this).setTitle("従来TCP入力")
            .setMessage("旧TCP対応Inputが操作を送るにはローカル受付が必要です。有効中は同じ端末の別アプリからも認証なしで接続できます。")
            .setNegativeButton("キャンセル", null)
            .setNeutralButton("TCP無効のまま選択") { _, _ -> launch(entry) }
            .setPositiveButton("有効にして適用") { _, _ ->
                try { HostRuntime.legacy.start(); launch(entry) }
                catch (_: IOException) { launchError("TCP ポート 3390 を開けません。") }
            }.show()
    }

    private fun launch(entry: InputCatalog.Entry) {
        if (InputUiState.snapshot().let { it.launching || it.updating }) return
        if (!getSharedPreferences("input-approvals", MODE_PRIVATE).getBoolean(entry.sha256(), false)) {
            launchError("このAPKの原本を承認してください")
            return
        }
        val app = applicationContext
        val attempt = InputUiState.begin(app, entry)
        fun complete(slot: Int, problem: String?) {
            if (!InputUiState.complete(app, attempt, entry, slot, problem) || isDestroyed) return
            if (problem == null) finish()
            else launchError(problem)
        }
        val result = object : android.os.ResultReceiver(android.os.Handler(mainLooper)) {
            override fun onReceiveResult(code: Int, data: Bundle?) {
                val slot = data?.getInt("slot", -1) ?: -1
                if (code == RESULT_OK && slot in 0..7) complete(slot, null)
                else complete(-1, data?.getString("reason") ?: "Input Runtimeで起動できません")
            }
        }
        try { RuntimePane.launch(this, entry, RuntimePane.viewport(this), result) }
        catch (_: ActivityNotFoundException) { complete(-1, "Input Runtimeを起動できません") }
        catch (_: SecurityException) { complete(-1, "署名の一致するInput Runtimeが必要です") }
        catch (_: IllegalStateException) { complete(-1, "Input APKとRuntimeを確認してください") }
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
    private fun renderInputStatus() {
        val state = InputUiState.snapshot()
        inputStatus.text = state.failure ?: "${state.effective()} · ${state.route()}"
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
    }

    override fun onDestroy() { versionTrial?.cancel(); worker.shutdown(); super.onDestroy() }

    private enum class Page(val title: String) {
        SELECT("Input選択"), MANAGE("Input管理"), RUNTIME("Runtime管理")
    }
    internal companion object {
        private const val OPEN_APK = 1
        private const val PAGE = "catalog_page"
        fun runtimeIntent(context: Context) = Intent(context, InputCatalogActivity::class.java)
            .putExtra(PAGE, Page.RUNTIME.name)
    }
}
