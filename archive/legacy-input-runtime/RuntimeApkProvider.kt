// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.FileNotFoundException
import java.io.IOException

/** A read grant from the Host exposes only the verified Runtime APK to Android's installer. */
class RuntimeApkProvider : ContentProvider() {
    override fun onCreate() = true
    override fun getType(uri: Uri): String? = if (uri == apkUri) "application/vnd.android.package-archive" else null

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (uri != apkUri || mode != "r") throw FileNotFoundException("Unknown Runtime APK")
        val host = requireNotNull(context)
        val file = RuntimeRelease.file(host)
        try { RuntimeRelease.verify(host, file) }
        catch (error: IOException) { throw FileNotFoundException(error.message) }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?,
        sortOrder: String?): Cursor? {
        if (uri != apkUri) return null
        val file = RuntimeRelease.file(requireNotNull(context))
        if (!file.isFile) return null
        val columns = projection?.filter { it == OpenableColumns.DISPLAY_NAME || it == OpenableColumns.SIZE }?.toTypedArray()
            ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        return MatrixCursor(columns, 1).apply {
            addRow(columns.map { if (it == OpenableColumns.DISPLAY_NAME) file.name else file.length() })
        }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?): Int =
        throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?): Int = throw UnsupportedOperationException()

    companion object {
        internal val apkUri: Uri = Uri.parse("content://dev.swingrdp.app.runtime-apk").buildUpon()
            .appendPath(RuntimeRelease.ASSET).build()
    }
}
