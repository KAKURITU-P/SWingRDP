// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.Executors

/** Stages the Host's signed Runtime only when the user requests installation. */
internal object BundledRuntime {
    sealed interface State {
        data object Idle : State
        data object Preparing : State
        data object Ready : State
        data object Installing : State
        data class Failed(val message: String) : State
    }

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val listeners = mutableSetOf<(State) -> Unit>()
    var state: State = State.Idle
        private set

    fun observe(listener: (State) -> Unit) { listeners.add(listener); listener(state) }
    fun unobserve(listener: (State) -> Unit) { listeners.remove(listener) }

    fun prepare(context: Context) {
        if (state == State.Preparing || state == State.Installing) return
        val app = context.applicationContext
        show(State.Preparing)
        worker.execute {
            val destination = RuntimeRelease.file(app)
            var partial: File? = null
            val result = try {
                val dir = requireNotNull(destination.parentFile)
                Files.createDirectories(dir.toPath())
                destination.delete()
                val staging = File.createTempFile("bundled-runtime-", ".part", dir)
                partial = staging
                app.assets.openFd(RuntimeRelease.ASSET).use { asset ->
                    if (asset.length !in 1..MAX_RUNTIME_BYTES) throw IOException("同梱 Runtime APK のサイズが不正です")
                    asset.createInputStream().use { input ->
                        if (staging.outputStream().use { input.copyTo(it) } != asset.length) {
                            throw IOException("同梱 Runtime APK を読み取れません")
                        }
                    }
                }
                RuntimeRelease.verify(app, staging)
                Files.move(staging.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE)
                State.Ready
            } catch (failure: IOException) {
                State.Failed(failure.message ?: "同梱 Runtime APK を準備できません")
            } catch (failure: SecurityException) {
                State.Failed(failure.message ?: "同梱 Runtime APK を検証できません")
            } finally {
                partial?.delete()
            }
            main.post { show(result) }
        }
    }

    fun installing() = show(State.Installing)

    fun finish(context: Context, error: String? = null) {
        context.revokeUriPermission(RuntimeApkProvider.apkUri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        RuntimeRelease.file(context).delete()
        show(if (error == null) State.Idle else State.Failed(error))
    }

    private fun show(next: State) {
        state = next
        listeners.toList().forEach { it(next) }
    }

    private const val MAX_RUNTIME_BYTES = 64L * 1024 * 1024
}
