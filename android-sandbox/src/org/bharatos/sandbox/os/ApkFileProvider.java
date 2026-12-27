package org.bharatos.sandbox.os;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Minimal, zero-dependency read-only ContentProvider that grants temporary URI access
 * exclusively to staged .apk files inside noBackupFilesDir()/bharatos_apks/.
 */
public final class ApkFileProvider extends ContentProvider {
    public static final String AUTHORITY = "org.bharatos.sandbox.apkprovider";

    public static Uri uriForFileName(String fileName) {
        return new Uri.Builder()
                .scheme("content")
                .authority(AUTHORITY)
                .appendPath("apk")
                .appendPath(fileName)
                .build();
    }

    private File resolveSafeApk(Uri uri) throws FileNotFoundException {
        if (getContext() == null) throw new FileNotFoundException("No context");
        String name = uri.getLastPathSegment();
        if (name == null || !name.toLowerCase(java.util.Locale.US).endsWith(".apk")) {
            throw new FileNotFoundException("Only .apk files permitted");
        }
        String safeName = new File(name).getName();
        File base = new File(getContext().getNoBackupFilesDir(), "bharatos_apks");
        try {
            File canonicalBase = base.getCanonicalFile();
            File target = new File(canonicalBase, safeName).getCanonicalFile();
            if (!target.getPath().startsWith(canonicalBase.getPath() + File.separator) || !target.exists()) {
                throw new FileNotFoundException("APK not found");
            }
            return target;
        } catch (Exception e) {
            throw new FileNotFoundException("Invalid APK URI");
        }
    }

    @Override
    public boolean onCreate() { return true; }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (mode != null && !mode.equals("r")) {
            throw new SecurityException("ApkFileProvider is strictly read-only");
        }
        File f = resolveSafeApk(uri);
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public String getType(Uri uri) {
        return "application/vnd.android.package-archive";
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        try {
            File f = resolveSafeApk(uri);
            String[] cols = {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
            MatrixCursor mc = new MatrixCursor(cols, 1);
            mc.addRow(new Object[]{f.getName(), f.length()});
            return mc;
        } catch (Exception e) {
            return null;
        }
    }

    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String selection, String[] selectionArgs) { return 0; }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) { return 0; }
}
