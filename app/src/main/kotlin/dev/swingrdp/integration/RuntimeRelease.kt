// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Process
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** Runtime revisions supported by this Host's catalog and surface protocol. */
internal object RuntimeRelease {
    const val PACKAGE = "dev.swingrdp.input.runtime"
    const val CURRENT_CODE = 10L
    private const val FIRST_TRIAL_CODE = 9L
    const val CURRENT_VERSION = "0.3.1"
    const val ASSET = "SWingRDP.InputRuntime.apk"
    private const val PREVIOUS_CODE = 3L
    private const val SIGNER = "7fbd1083ef5ad508424999a40fc9991db2a4a995943f552e7db7629e86a7cc1d"

    const val TAG = "v$CURRENT_VERSION"
    const val GITHUB_PATH = "/KAKURITU-P/SWingRDP/releases/download/$TAG/"
    const val RELEASE_API = "https://api.github.com/repos/KAKURITU-P/SWingRDP/releases/tags/$TAG"
    val url: Uri = Uri.parse("https://github.com/KAKURITU-P/SWingRDP/releases/download")
        .buildUpon().appendPath(TAG).appendPath(ASSET).build()

    enum class State { MISSING, OLD, COMPATIBLE, CURRENT, NEWER, UNUSABLE }
    data class Installed(val state: State, val version: String? = null, val uid: Int = -1, val code: Long = 0) {
        val supportsVersionTrial: Boolean get() = uid >= 0 && code >= FIRST_TRIAL_CODE
        val offersDownload: Boolean
            get() = state == State.MISSING || state == State.OLD || state == State.COMPATIBLE
    }

    fun classify(code: Long, trusted: Boolean): State = when {
        !trusted -> State.UNUSABLE
        code < PREVIOUS_CODE -> State.OLD
        code in PREVIOUS_CODE until CURRENT_CODE -> State.COMPATIBLE
        code == CURRENT_CODE -> State.CURRENT
        else -> State.NEWER
    }

    fun installed(context: Context): Installed {
        val pm = context.packageManager
        val info = try { pm.getPackageInfo(PACKAGE, PackageManager.GET_SIGNING_CERTIFICATES) }
        catch (_: PackageManager.NameNotFoundException) { return Installed(State.MISSING) }
        val app = info.applicationInfo
        val sameSigner = isWingSigned(info) &&
            pm.checkSignatures(context.packageName, PACKAGE) == PackageManager.SIGNATURE_MATCH
        // Old debug previews use the same key and can be upgraded, but cannot receive catalog APKs.
        val safe = app != null && app.enabled && app.uid != Process.myUid() && app.minSdkVersion <= Build.VERSION.SDK_INT
        val code = info.longVersionCode
        val preliminary = classify(code, sameSigner && safe)
        val state = if ((preliminary == State.COMPATIBLE || preliminary == State.CURRENT) && app!!.isDebuggable()) {
            State.UNUSABLE
        } else preliminary
        val uid = if (state == State.COMPATIBLE || state == State.CURRENT) app!!.uid else -1
        return Installed(state, info.versionName ?: code.toString(), uid, code)
    }

    fun file(context: Context) = File(File(context.cacheDir, "runtime-release"), ASSET)

    fun verify(context: Context, file: File) {
        if (InputCatalog.hash(file.toPath()) != expectedHash(context)) {
            throw SecurityException("Runtime APK の SHA-256 が一致しません")
        }
        verifyPackage(context, file)
    }

    fun expectedHash(context: Context): String {
        val pin = context.assets.open("runtime-release.sha256").bufferedReader().use { it.readText().trim() }
        if (!pin.matches(Regex("[0-9a-f]{64}"))) throw SecurityException("Runtime APK の検証情報を読み込めません")
        return pin
    }

    fun verifyPackage(context: Context, file: File) {
        val info = context.packageManager.getPackageArchiveInfo(file.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES)
            ?: throw IOException("Runtime APK を開けません")
        val app = info.applicationInfo
        if (info.packageName != PACKAGE || info.longVersionCode != CURRENT_CODE ||
            info.versionName != CURRENT_VERSION || app == null || app.isDebuggable() ||
            app.minSdkVersion > Build.VERSION.SDK_INT || !isWingSigned(info)) {
            throw SecurityException("Runtime APK のアプリ ID・バージョン・署名を確認できません")
        }
    }

    private fun isWingSigned(info: PackageInfo): Boolean {
        val signer = info.signingInfo?.apkContentsSigners?.singleOrNull() ?: return false
        val sha = MessageDigest.getInstance("SHA-256").digest(signer.toByteArray())
        return InputCatalog.hex(sha) == SIGNER
    }

    private fun ApplicationInfo.isDebuggable() = flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
}
