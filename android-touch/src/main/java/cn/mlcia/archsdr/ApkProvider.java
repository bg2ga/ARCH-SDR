package cn.mlcia.archsdr;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;

/** 把缓存目录中的升级 APK 以 content:// URI 临时提供给系统安装器。 */
public final class ApkProvider extends ContentProvider {
    public static final String AUTHORITY = "cn.mlcia.archsdr.files";

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (getContext() == null) throw new FileNotFoundException("no context");
        File directory = new File(getContext().getCacheDir(), "upgrade");
        String name = uri.getLastPathSegment();
        File file = new File(directory, name == null ? "" : name);
        try {
            String base = directory.getCanonicalPath() + File.separator;
            if (!file.getCanonicalPath().startsWith(base)) {
                throw new FileNotFoundException("非法路径");
            }
        } catch (IOException e) {
            throw new FileNotFoundException("非法路径");
        }
        if (!file.exists()) throw new FileNotFoundException(file.getName());
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public String getType(Uri uri) {
        return "application/vnd.android.package-archive";
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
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
