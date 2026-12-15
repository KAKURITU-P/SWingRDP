// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import android.content.Context
import dev.swingrdp.app.R
import dev.swingrdp.w2in.W2inPackageStore

/** One selectable Input. Trackpad and every installed W2IN package are peers. */
internal sealed interface InputEntry {
    val key: String
    fun title(context: Context): String
    fun subtitle(context: Context): String
    val iconFile: java.io.File? get() = null

    data object Trackpad : InputEntry {
        override val key = "trackpad"
        override fun title(context: Context) = context.getString(R.string.ux_input_trackpad)
        override fun subtitle(context: Context) = context.getString(R.string.ux_input_trackpad_subtitle)
    }

    data class W2in(val installed: W2inPackageStore.Installed) : InputEntry {
        override val key: String = "w2in:" + installed.directory.absolutePath
        override fun title(context: Context) = installed.identity.name
        override fun subtitle(context: Context): String = context.getString(
            if (installed.identity.signatureVerified) R.string.ux_input_version_signed
            else R.string.ux_input_version_unsigned,
            installed.identity.version,
        )
        override val iconFile: java.io.File? get() = installed.iconFile
    }
}

/** Shared selection state for the connection screen and the in-session menu. */
internal class InputSelectionStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("interface", Context.MODE_PRIVATE)

    fun entries(): List<InputEntry> =
        listOf(InputEntry.Trackpad) + W2inPackageStore(context).list().map { InputEntry.W2in(it) }

    fun selectedKey(): String = prefs.getString(KEY, InputEntry.Trackpad.key) ?: InputEntry.Trackpad.key

    fun selected(): InputEntry = entries().firstOrNull { it.key == selectedKey() } ?: InputEntry.Trackpad

    fun select(entry: InputEntry) {
        prefs.edit().putString(KEY, entry.key).apply()
    }

    private companion object {
        const val KEY = "selectedInput"
    }
}
