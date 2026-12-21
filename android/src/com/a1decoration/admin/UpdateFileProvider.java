package com.a1decoration.admin;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.List;

/**
 * Minimal FileProvider equivalent (no AndroidX in this project).
 * Serves only the downloaded update APK from the app cache
 * "updates" folder to the Android package installer, through
 * per-URI read grants. Not exported; path traversal is rejected
 * by requiring the canonical file to live inside cache/updates.
 */
public class UpdateFileProvider extends ContentProvider {

    private File resolve(Uri uri) throws FileNotFoundException {
        List<String> segments = uri.getPathSegments();
        if (segments == null || segments.size() != 2
                || !"updates".equals(segments.get(0))) {
            throw new FileNotFoundException("Unknown uri: " + uri);
        }
        String name = segments.get(1);
        if (name == null || name.contains("/") || name.contains("\\")
                || name.contains("..") || !name.endsWith(".apk")) {
            throw new FileNotFoundException("Bad file name");
        }
        try {
            File dir = new File(getContext().getCacheDir(), "updates");
            File file = new File(dir, name);
            String dirPath = dir.getCanonicalPath();
            String filePath = file.getCanonicalPath();
            if (!filePath.startsWith(dirPath + File.separator)) {
                throw new FileNotFoundException("Outside updates folder");
            }
            return file;
        } catch (FileNotFoundException e) {
            throw e;
        } catch (Exception e) {
            throw new FileNotFoundException(String.valueOf(e.getMessage()));
        }
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        MatrixCursor cursor = new MatrixCursor(
                new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
        try {
            File file = resolve(uri);
            if (file.exists()) {
                cursor.addRow(new Object[]{file.getName(), file.length()});
            }
        } catch (Exception ignored) {
        }
        return cursor;
    }

    @Override
    public String getType(Uri uri) {
        return "application/vnd.android.package-archive";
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode)
            throws FileNotFoundException {
        if (mode != null && mode.contains("w")) {
            throw new FileNotFoundException("Read-only provider");
        }
        File file = resolve(uri);
        if (!file.exists()) {
            throw new FileNotFoundException("Update file not found");
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection,
                      String[] selectionArgs) {
        return 0;
    }
}
