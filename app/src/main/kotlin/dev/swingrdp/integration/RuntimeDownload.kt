// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.Executors
import javax.net.ssl.HttpsURLConnection
import org.json.JSONException
import org.json.JSONObject

/** One explicit download, retained while the user rotates or leaves the catalog. */
internal object RuntimeDownload {
    sealed interface State {
        data object Idle : State
        data class Loading(val received: Long, val total: Long) : State
        data object Cancelling : State
        data object Ready : State
        data class Failed(val message: String) : State
    }

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val listeners = mutableSetOf<(State) -> Unit>()
    private var current: Transfer? = null
    var state: State = State.Idle
        private set

    fun observe(listener: (State) -> Unit) { listeners.add(listener); listener(state) }
    fun unobserve(listener: (State) -> Unit) { listeners.remove(listener) }

    fun start(context: Context) {
        if (current != null) return
        val app = context.applicationContext
        val task = Transfer()
        current = task
        show(State.Loading(0, -1))
        worker.execute {
            val destination = RuntimeRelease.file(app)
            var partial: File? = null
            var result: State = State.Idle
            try {
                if (destination.isFile) {
                    try { RuntimeRelease.verify(app, destination) }
                    catch (_: IOException) { destination.delete() }
                    catch (_: SecurityException) { destination.delete() }
                }
                if (!destination.isFile) {
                    Files.createDirectories(destination.parentFile!!.toPath())
                    partial = File.createTempFile("runtime-", ".part", destination.parentFile)
                    val staging = partial
                    task.download(staging, RuntimeRelease.expectedHash(app)) { downloaded, total ->
                        main.post {
                            if (current === task && !task.cancelled) show(State.Loading(downloaded, total))
                        }
                    }
                    RuntimeRelease.verify(app, staging)
                    if (!task.cancelled) {
                        Files.move(staging.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE,
                            StandardCopyOption.REPLACE_EXISTING)
                    }
                }
                result = State.Ready
            } catch (error: SecurityException) {
                result = State.Failed(error.message ?: "Runtime APK を検証できません")
            } catch (error: IOException) {
                result = State.Failed(error.message ?: "Runtime APK を取得できませんでした")
            } finally {
                partial?.delete()
                main.post {
                    if (current === task) {
                        current = null
                        show(if (task.cancelled) State.Idle else result)
                    }
                }
            }
        }
    }

    fun cancel() {
        current?.let { task ->
            task.cancelled = true
            show(State.Cancelling)
        }
    }

    fun invalidate(message: String) {
        if (current == null) show(State.Failed(message))
    }

    private fun show(value: State) {
        state = value
        listeners.toList().forEach { it(value) }
    }

    private class Transfer {
        @Volatile var cancelled = false

        fun download(file: File, pin: String, progress: (Long, Long) -> Unit) {
            val direct = RuntimeRelease.url.toString()
            var url = URL(direct)
            repeat(5) {
                if (cancelled) return
                if (!trustedDownloadUrl(url)) throw SecurityException("Runtime のダウンロード先が許可されていません")
                val connection = url.openConnection() as HttpsURLConnection
                try {
                    connection.instanceFollowRedirects = false
                    connection.connectTimeout = 10_000
                    connection.readTimeout = 5_000
                    connection.setRequestProperty("Accept-Encoding", "identity")
                    when (val status = connection.responseCode) {
                        200 -> {
                            val size = connection.contentLengthLong
                            var lastUpdate = -1_000L
                            connection.inputStream.use { input ->
                                file.outputStream().use { output ->
                                    copy(input, output, size, { cancelled }) { received ->
                                        val now = SystemClock.elapsedRealtime()
                                        if (now - lastUpdate >= 150 || received == size) {
                                            lastUpdate = now
                                            progress(received, size)
                                        }
                                    }
                                }
                            }
                            return
                        }
                        301, 302, 303, 307, 308 -> {
                            val location = connection.getHeaderField("Location")
                                ?: throw IOException("GitHub の転送先を取得できませんでした")
                            url = URL(url, location)
                        }
                        404 -> {
                            if (url.toExternalForm() != direct || cancelled) {
                                throw IOException("GitHub から Runtime を取得できませんでした（HTTP 404）")
                            }
                            val resolved = releaseAssetUrl(pin)
                            if (resolved.toExternalForm() == direct) throw IOException("GitHub から Runtime を取得できませんでした（HTTP 404）")
                            url = resolved
                        }
                        else -> throw IOException("GitHub から Runtime を取得できませんでした（HTTP $status）")
                    }
                } finally { connection.disconnect() }
            }
            throw IOException("GitHub からの転送回数が上限を超えました")
        }
    }

    // GitHub can normalize non-ASCII asset filenames. Only accept a renamed copy of the pinned artifact.
    private fun releaseAssetUrl(pin: String): URL {
        val connection = URL(RuntimeRelease.RELEASE_API).openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 5_000
            connection.readTimeout = 5_000
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            if (connection.responseCode != 200) {
                throw IOException("GitHub から Runtime を取得できませんでした（HTTP ${connection.responseCode}）")
            }
            val limit = 256 * 1024
            val bytes = connection.inputStream.buffered().use { it.readNBytes(limit + 1) }
            if (bytes.size > limit) throw IOException("GitHub のリリース情報が大きすぎます")
            return assetForPin(String(bytes, Charsets.UTF_8), pin)
        } finally { connection.disconnect() }
    }

    fun assetForPin(metadata: String, pin: String): URL {
        val candidates = try {
            val release = JSONObject(metadata)
            if (release.optString("tag_name") != RuntimeRelease.TAG || release.optBoolean("draft")) {
                throw IOException("対応する Runtime リリースがありません")
            }
            val assets = release.getJSONArray("assets")
            (0 until assets.length()).mapNotNull {
                val asset = assets.optJSONObject(it) ?: return@mapNotNull null
                if (asset.optString("digest") != "sha256:$pin" ||
                    asset.optString("name") != RuntimeRelease.ASSET) return@mapNotNull null
                URL(asset.getString("browser_download_url")).takeIf { url ->
                    trustedDownloadUrl(url) && url.host == "github.com" && url.path.startsWith(RuntimeRelease.GITHUB_PATH)
                }
            }
        } catch (_: JSONException) { throw IOException("GitHub のリリース情報を確認できませんでした") }
        return candidates.singleOrNull() ?: throw IOException("一致する Runtime APK を GitHub で確認できませんでした")
    }

    fun trustedDownloadUrl(url: URL): Boolean =
        url.protocol == "https" && url.userInfo == null && (url.port == -1 || url.port == 443) &&
            url.host in setOf("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com")

    fun copy(input: InputStream, output: OutputStream, size: Long, cancelled: () -> Boolean, progress: (Long) -> Unit) {
        val limit = 64L * 1024 * 1024
        if (size > limit) throw IOException("Runtime APK がサイズ上限を超えています")
        val buffer = ByteArray(64 * 1024)
        var received = 0L
        while (!cancelled()) {
            val count = input.read(buffer)
            if (count < 0) break
            received += count
            if (received > limit || (size >= 0 && received > size)) throw IOException("Runtime APK のサイズが正しくありません")
            output.write(buffer, 0, count)
            progress(received)
        }
        if (!cancelled() && (received == 0L || (size >= 0 && received != size))) {
            throw IOException("Runtime APK のダウンロードが途中で終了しました")
        }
    }
}
