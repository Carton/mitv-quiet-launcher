package local.mitv.launcher;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileNotFoundException;

/** Read-only, non-exported access to the verified update APK for the system installer. */
public final class UpdateFileProvider extends ContentProvider {
    static final String AUTHORITY = "local.mitv.launcher.updatefile";
    private static final String[] DEFAULT_COLUMNS = {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};

    static File file(Context context) {
        return new File(new File(context.getCacheDir(), "update"), UpdatePolicy.ASSET_NAME);
    }

    static Uri uri(Context context) {
        return new Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(UpdatePolicy.ASSET_NAME).build();
    }

    private static boolean matches(Uri uri) {
        return uri != null && "content".equals(uri.getScheme()) && AUTHORITY.equals(uri.getAuthority())
            && uri.getPathSegments().size() == 1 && UpdatePolicy.ASSET_NAME.equals(uri.getPathSegments().get(0));
    }

    @Override public boolean onCreate() { return true; }

    @Override public String getType(Uri uri) {
        return matches(uri) ? "application/vnd.android.package-archive" : null;
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        if (!matches(uri) || getContext() == null) return null;
        File target = file(getContext());
        if (!target.isFile()) return null;
        String[] columns = projection == null ? DEFAULT_COLUMNS : projection;
        Object[] row = new Object[columns.length];
        for (int i = 0; i < columns.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(columns[i])) row[i] = UpdatePolicy.ASSET_NAME;
            else if (OpenableColumns.SIZE.equals(columns[i])) row[i] = target.length();
        }
        MatrixCursor cursor = new MatrixCursor(columns, 1);
        cursor.addRow(row);
        return cursor;
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!matches(uri) || !"r".equals(mode) || getContext() == null) throw new FileNotFoundException("Unsupported update file request");
        File target = file(getContext());
        if (!target.isFile()) throw new FileNotFoundException("Update package has not been downloaded");
        return ParcelFileDescriptor.open(target, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String selection, String[] selectionArgs) { return 0; }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) { return 0; }
}
