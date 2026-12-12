// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import java.io.File;
import java.io.FileNotFoundException;
import java.util.Set;

/** Read-only content for the two pinned validation APKs. Android enforces temporary URI grants. */
public final class CatalogApkProvider extends ContentProvider {
    private static final Set<String> ALLOWED = Set.of(
        "02a0a78f30f2b2ebed90913ec85fa8f5e31ef49d029d741d9ae3efd942fe7c2b",
        "2f8c8652dc7d19026102afa3d0b20b3e377762559cc3afe3a220a320c9a3b7a8");

    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri uri) { return "application/vnd.android.package-archive"; }
    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode) || uri.getPathSegments().size() != 1 || !ALLOWED.contains(uri.getLastPathSegment()))
            throw new FileNotFoundException("Unknown catalog item");
        var file = new File(new File(getContext().getFilesDir(), "input-catalog"), uri.getLastPathSegment() + ".apk");
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }
    @Override public Cursor query(Uri uri, String[] fields, String filter, String[] args, String order) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String filter, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String filter, String[] args) { throw new UnsupportedOperationException(); }
}
