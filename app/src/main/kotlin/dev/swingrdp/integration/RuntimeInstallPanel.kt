// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import dev.swingrdp.app.R

/** Runtime maintenance is separate from launching a catalog Input. */
internal class RuntimeInstallPanel(private val activity: Activity) : LinearLayout(activity) {
    private var installed = RuntimeRelease.Installed(RuntimeRelease.State.MISSING)
    private val status = TextView(activity).apply { textSize = 14f; setTextColor(activity.getColor(R.color.text_strong)) }
    private val progress = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal)
    private val button = TextView(activity).apply {
        textSize = 14f
        setPadding(activity.dp(8), activity.dp(10), activity.dp(8), activity.dp(10))
        setTextColor(activity.getColor(R.color.text_strong))
        isFocusable = true
    }
    private var openWhenReady = false
    private val listener: (BundledRuntime.State) -> Unit = {
        render(it)
        if (it == BundledRuntime.State.Ready && openWhenReady && activity.hasWindowFocus()) {
            openWhenReady = false
            install()
        }
    }

    init {
        orientation = VERTICAL
        setPadding(activity.dp(8), activity.dp(4), activity.dp(8), activity.dp(4))
        addView(status)
        addView(progress, LayoutParams(-1, -2))
        addView(button)
    }

    fun startObserving() {
        installed = RuntimeRelease.installed(activity)
        BundledRuntime.observe(listener)
    }
    fun stopObserving() {
        openWhenReady = false
        BundledRuntime.unobserve(listener)
    }
    fun refresh() {
        installed = RuntimeRelease.installed(activity)
        render(BundledRuntime.state)
    }

    private fun render(transfer: BundledRuntime.State) {
        val description = when (installed.state) {
            RuntimeRelease.State.MISSING -> "Input Runtime は未導入です。内蔵 Input は使えます。"
            RuntimeRelease.State.OLD -> "Input Runtime ${installed.version} は更新が必要です。"
            RuntimeRelease.State.COMPATIBLE -> "Input Runtime ${installed.version} は利用できます。${RuntimeRelease.CURRENT_VERSION} に更新できます。"
            RuntimeRelease.State.CURRENT -> "Input Runtime ${installed.version} は利用可能です。"
            RuntimeRelease.State.NEWER -> "Input Runtime ${installed.version} はこの Host より新しいため、Host を更新してください。"
            RuntimeRelease.State.UNUSABLE -> "Input Runtime ${installed.version} の署名またはアプリの状態を確認してください。"
        }
        status.text = description
        progress.visibility = View.GONE
        button.visibility = View.GONE
        if (!installed.offersInstall) return
        if (HostRuntime.rdp.isActive) {
            status.append("\nRDPを切断するとRuntimeを導入・更新できます。")
            return
        }

        when (transfer) {
            BundledRuntime.State.Idle -> action(if (installed.state == RuntimeRelease.State.MISSING)
                "同梱の Input Runtime を導入" else "同梱の Input Runtime に更新", ::prepare)
            BundledRuntime.State.Preparing -> {
                progress.visibility = View.VISIBLE
                progress.isIndeterminate = true
                status.text = "同梱の Input Runtime を検証しています…"
            }
            BundledRuntime.State.Installing -> status.text = "Android インストーラーで確認してください。"
            BundledRuntime.State.Ready -> {
                status.text = "Input Runtime ${RuntimeRelease.CURRENT_VERSION} の APK を検証済みです。"
                action("Android インストーラーを開く") { install() }
            }
            is BundledRuntime.State.Failed -> {
                status.text = transfer.message
                action("再試行", ::prepare)
            }
        }
    }

    private fun prepare() {
        if (!RuntimeRelease.installed(activity).offersInstall) { refresh(); return }
        openWhenReady = true
        BundledRuntime.prepare(activity)
    }

    private fun action(text: String, run: () -> Unit) {
        button.text = text
        button.visibility = View.VISIBLE
        button.setOnClickListener { run() }
    }

    fun onSourceSettingsReturned() {
        if (activity.packageManager.canRequestPackageInstalls() && BundledRuntime.state == BundledRuntime.State.Ready) install()
        else onInstallerReturned()
    }

    fun onInstallerReturned() {
        BundledRuntime.finish(activity)
        refresh()
    }

    @Suppress("DEPRECATION")
    private fun install() {
        // Another installer may have updated the package during preparation.
        if (!RuntimeRelease.installed(activity).offersInstall) { onInstallerReturned(); return }
        if (HostRuntime.rdp.isActive) {
            AlertDialog.Builder(activity).setMessage("RDP 接続を終了してから Input Runtime を導入・更新してください。")
                .setPositiveButton("閉じる", null).show()
            return
        }
        if (!RuntimeRelease.file(activity).isFile) {
            BundledRuntime.finish(activity, "Runtime APK が見つかりません。もう一度準備してください。")
            return
        }
        try {
            if (!activity.packageManager.canRequestPackageInstalls()) {
                activity.startActivityForResult(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.fromParts("package", activity.packageName, null)), SOURCE_SETTINGS)
                return
            }
            val uri = RuntimeApkProvider.apkUri
            activity.startActivityForResult(Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                clipData = ClipData.newRawUri(RuntimeRelease.ASSET, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                putExtra(Intent.EXTRA_RETURN_RESULT, true)
            }, INSTALL_RUNTIME)
            BundledRuntime.installing()
        } catch (_: ActivityNotFoundException) {
            BundledRuntime.finish(activity, "この端末の Android インストーラーを開けませんでした。")
        } catch (_: SecurityException) {
            BundledRuntime.finish(activity, "Android のインストール許可を確認してください。")
        }
    }

    companion object {
        const val SOURCE_SETTINGS = 2
        const val INSTALL_RUNTIME = 3
    }
}
