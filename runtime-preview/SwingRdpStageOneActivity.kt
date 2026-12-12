// SPDX-License-Identifier: Apache-2.0
package com.nextvm.app

import android.app.Activity
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.ResultReceiver
import android.widget.TextView
import com.nextvm.core.model.VmResult
import java.io.File
import java.security.MessageDigest
import kotlin.concurrent.thread

/** Imports a user-approved standalone catalog original into the separate Runtime UID. */
class SwingRdpStageOneActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(TextView(this).apply { text = "Input を準備しています…" })
        val reply = intent.getParcelableExtra("result", ResultReceiver::class.java) ?: run { finish(); return }
        val uri = intent.data ?: run { finish(); return }
        val expectedPackage = intent.getStringExtra("guest")
        val viewport = intent.getIntArrayExtra("viewport")
        thread(name = "catalog-import") {
            try {
                require(uri.scheme == "content" && uri.authority == "dev.swingrdp.app.input" &&
                    uri.pathSegments.size == 2)
                val hash = uri.pathSegments[0].also { require(it.matches(Regex("[0-9a-f]{64}"))) }
                val file = File.createTempFile("guest-", ".apk", cacheDir)
                val engine = (application as NextVmApplication).engine
                val app = try {
                    val digest = MessageDigest.getInstance("SHA-256")
                    requireNotNull(contentResolver.openInputStream(uri)).use { input ->
                        file.outputStream().use { output ->
                            val bytes = ByteArray(65536)
                            var length = 0L
                            while (true) {
                                val count = input.read(bytes)
                                if (count < 0) break
                                length += count
                                require(length <= 64L * 1024 * 1024) { "APK が64 MiBを超えています" }
                                digest.update(bytes, 0, count)
                                output.write(bytes, 0, count)
                            }
                        }
                    }
                    check(digest.digest().toHex() == hash) { "カタログとAPKのSHA-256が一致しません" }
                    val flags = PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_ACTIVITIES
                    val metadata = requireNotNull(packageManager.getPackageArchiveInfo(file.path, flags)) { "単体の署名済みAPKが必要です" }
                    val name = metadata.packageName
                    check(name == expectedPackage && name != packageName && name != "dev.swingrdp.app")
                    check(metadata.signingInfo?.apkContentsSigners?.isNotEmpty() == true)
                    check(!metadata.activities.isNullOrEmpty()) { "起動用Activityがありません" }
                    check(engine.initialize() is VmResult.Success) { "Input Runtimeを初期化できません" }
                    val existing = engine.getInstalledApps().firstOrNull { it.packageName == name }
                    if (existing != null) {
                        check(hashFile(File(existing.apkPath)) == hash) {
                            "Runtimeには同じパッケージの別原本があります。現在の版を選んでください"
                        }
                        existing
                    } else when (val imported = engine.installApp(file.absolutePath)) {
                        is VmResult.Success -> imported.data
                        is VmResult.Error -> error("APKをRuntimeに導入できません。単体APKか確認してください")
                        else -> error("APKの導入が完了しませんでした")
                    }
                } finally { file.delete() }
                check(app.processSlot in 0..7) { "Input Runtimeの実行枠が不足しています" }
                check(hashFile(File(app.apkPath)) == hash) { "導入済みAPKが承認した原本と一致しません" }
                runOnUiThread {
                    val result = engine.launchApp(app.instanceId, remoteGuest = true, guestViewport = viewport)
                    if (result is VmResult.Success) {
                        reply.send(Activity.RESULT_OK, Bundle().apply { putInt("slot", app.processSlot) })
                    } else sendFailure(reply, "起動用Activityを開けません。単体で起動できるInput APKか確認してください")
                    finish()
                }
            } catch (error: Exception) {
                runOnUiThread { sendFailure(reply, error.message ?: "Runtimeで起動できません"); finish() }
            }
        }
    }

    private fun sendFailure(reply: ResultReceiver, message: String) =
        reply.send(Activity.RESULT_CANCELED, Bundle().apply { putString("reason", message) })

    private fun hashFile(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val bytes = ByteArray(65536)
            while (true) {
                val count = input.read(bytes)
                if (count < 0) break
                digest.update(bytes, 0, count)
            }
        }
        return digest.digest().toHex()
    }

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
}
