package dev.dsh.mobile;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;

/** Serves only the downloaded update APK to the system package installer. */
public class ApkFileProvider extends ContentProvider {
    public static final String AUTHORITY = "dev.dsh.mobile.apk";
    public static final String UPDATE_NAME = "update.apk";
    public static final String MIME_APK = "application/vnd.android.package-archive";

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public String getType(Uri uri) {
        return MIME_APK;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (getContext() == null) throw new FileNotFoundException("no context");
        if (!"r".equals(mode)) throw new FileNotFoundException("read-only provider");
        String name = uri == null || uri.getLastPathSegment() == null ? "" : uri.getLastPathSegment();
        if (!UPDATE_NAME.equals(name)) throw new FileNotFoundException("unknown update file");
        File dir = new File(getContext().getCacheDir(), "update");
        File file = new File(dir, UPDATE_NAME);
        try {
            String dirPath = dir.getCanonicalPath() + File.separator;
            if (!file.getCanonicalPath().startsWith(dirPath) || !file.isFile()) {
                throw new FileNotFoundException("update file missing");
            }
        } catch (FileNotFoundException e) {
            throw e;
        } catch (Throwable t) {
            throw new FileNotFoundException("update path check failed");
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        return null;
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
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
