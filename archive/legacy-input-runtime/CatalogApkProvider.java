// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import java.io.File;
import java.io.FileNotFoundException;
import java.util.UUID;


/** A system URI grant plus a short-lived, single-use ticket gate the approved original. */
public final class CatalogApkProvider extends ContentProvider {
    private static final String AUTHORITY = "dev.swingrdp.app.input";
    private static final long TICKET_TTL_MS = 30_000;
    private record Ticket(Uri uri, String hash, int uid, long expiresAt) {}
    private static Ticket pending;

    static synchronized Uri issue(Context context, String hash, int runtimeUid) {
        if (runtimeUid < 0 || !hash.matches("[0-9a-f]{64}") || !approved(context, hash)) {
            throw new SecurityException("Input original must be approved in the catalog");
        }
        Uri uri = new Uri.Builder().scheme("content").authority(AUTHORITY)
            .appendPath(hash).appendPath(UUID.randomUUID().toString()).build();
        pending = new Ticket(uri, hash, runtimeUid, SystemClock.elapsedRealtime() + TICKET_TTL_MS);
        return uri;
    }

    static synchronized void cancel(Uri uri) {
        if (pending != null && pending.uri().equals(uri)) pending = null;
    }

    private static synchronized String consume(Context context, Uri uri, int caller) {
        var ticket = pending;
        if (ticket == null || caller != ticket.uid() || !ticket.uri().equals(uri)) {
            throw new SecurityException("No matching catalog launch");
        }
        pending = null;
        if (SystemClock.elapsedRealtime() >= ticket.expiresAt() || !approved(context, ticket.hash())) {
            throw new SecurityException("Catalog launch expired or was revoked");
        }
        return ticket.hash();
    }

    private static boolean approved(Context context, String hash) {
        return context.getSharedPreferences("input-approvals", Context.MODE_PRIVATE).getBoolean(hash, false);
    }

    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri uri) { return "application/vnd.android.package-archive"; }
    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException("Catalog items are read-only");
        var context = getContext();
        var hash = consume(context, uri, Binder.getCallingUid());
        var file = new File(new File(context.getFilesDir(), "input-catalog"), hash + ".apk");
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }
    @Override public Cursor query(Uri uri, String[] fields, String filter, String[] args, String order) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String filter, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String filter, String[] args) { throw new UnsupportedOperationException(); }
}
