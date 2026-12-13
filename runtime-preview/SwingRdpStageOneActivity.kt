// SPDX-License-Identifier: Apache-2.0
package com.nextvm.app

import android.app.Activity
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.ResultReceiver
import android.widget.TextView
import com.nextvm.core.model.VirtualApp
import com.nextvm.core.model.VmResult
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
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
        val previousHash = intent.getStringExtra("replaceOriginal")
        val returnToCaller = intent.getBooleanExtra("returnToCaller", false)
        if (!importing.compareAndSet(false, true)) {
            sendFailure(reply, "別のInputの処理中です")
            finish()
            return
        }
        val engine = (application as NextVmApplication).engine
        thread(name = "catalog-import") {
            try {
                require(uri.scheme == "content" && uri.authority == "dev.swingrdp.app.input" &&
                    uri.pathSegments.size == 2)
                val hash = uri.pathSegments[0].also { require(it.matches(HASH)) }
                val file = File.createTempFile("guest-", ".apk", cacheDir)
                var previous: VirtualApp? = null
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
                    val metadata = readApk(file)
                    val name = metadata.packageName
                    check(name == expectedPackage && name != packageName && name != "dev.swingrdp.app")
                    check(!metadata.activities.isNullOrEmpty()) { "起動用Activityがありません" }
                    check(engine.initialize() is VmResult.Success) { "Input Runtimeを初期化できません" }
                    check(!engine.hasGuestUpdate()) { "別のInput更新が進行中です" }
                    val existing = engine.getInstalledApps().firstOrNull { it.packageName == name }
                    if (previousHash != null) {
                        val old = checkNotNull(existing) { "差し替える旧版がRuntimeにありません" }
                        val oldFile = File(old.apkPath)
                        check(previousHash.matches(HASH) && hashFile(oldFile) == previousHash && hash != previousHash) {
                            "差し替える旧版のSHA-256が一致しません"
                        }
                        val oldMeta = readApk(oldFile)
                        check(oldMeta.packageName == metadata.packageName &&
                            signers(oldMeta) == signers(metadata) && metadata.longVersionCode > oldMeta.longVersionCode) {
                            "同じ署名の上位バージョンが必要です"
                        }
                        previous = old
                        engine.beginGuestUpdate(old, file.absolutePath)
                    } else if (existing != null) {
                        check(hashFile(File(existing.apkPath)) == hash) {
                            "Runtimeには同じパッケージの別原本があります。カタログで版の差し替えを選んでください"
                        }
                        existing
                    } else when (val imported = engine.installApp(file.absolutePath)) {
                        is VmResult.Success -> imported.data
                        else -> error("APKをRuntimeに導入できません。単体APKか確認してください")
                    }
                } finally { file.delete() }
                try {
                    check(app.processSlot in 0..7) { "Input Runtimeの実行枠が不足しています" }
                    check(hashFile(File(app.apkPath)) == hash) { "導入済みAPKが承認した原本と一致しません" }
                } catch (error: Exception) {
                    if (previous != null) engine.rollbackGuestUpdate(app.instanceId)
                    throw error
                }
                runOnUiThread {
                    try {
                        val old = previous
                        if (old != null) RuntimeGuestTrial(applicationContext, engine, app, viewport, reply).start()
                        else if (engine.launchApp(app.instanceId, remoteGuest = true, guestViewport = viewport,
                            returnToCaller = returnToCaller) is VmResult.Success) {
                            reply.send(Activity.RESULT_OK, Bundle().apply { putInt("slot", app.processSlot) })
                        } else sendFailure(reply, "起動用Activityを開けません。単体で起動できるInput APKか確認してください")
                    } finally {
                        importing.set(false)
                        finish()
                    }
                }
            } catch (error: Exception) {
                android.util.Log.w("SWingRDP-GuestUpdate", "Could not import catalog original", error)
                importing.set(false)
                runOnUiThread { sendFailure(reply, error.message ?: "Runtimeで起動できません"); finish() }
            }
        }
    }

    private fun readApk(file: File): PackageInfo {
        val flags = PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_ACTIVITIES
        return requireNotNull(packageManager.getPackageArchiveInfo(file.path, flags)) {
            "単体の署名済みAPKが必要です"
        }.also { check(signers(it).isNotEmpty()) { "APKの署名を確認できません" } }
    }

    private fun signers(info: PackageInfo): Set<String> =
        info.signingInfo?.apkContentsSigners?.map {
            MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).toHex()
        }?.toSet().orEmpty()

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

    private companion object {
        val HASH = Regex("[0-9a-f]{64}")
        val importing = AtomicBoolean()
    }
}
