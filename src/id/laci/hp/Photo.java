package id.laci.hp;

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

/** Lends the camera app one file to write its photo in. Always that one, whatever address is asked. */
public class Photo extends ContentProvider {
    static final Uri URI = Uri.parse("content://id.laci.hp.foto/foto.jpg");

    static File file(Context c) {
        return new File(c.getCacheDir(), "foto.jpg");
    }

    @Override public boolean onCreate() { return true; }

    @Override public String getType(Uri uri) { return "image/jpeg"; }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        return ParcelFileDescriptor.open(file(getContext()), ParcelFileDescriptor.parseMode(mode));
    }

    @Override public Cursor query(Uri uri, String[] columns, String where, String[] values, String order) {
        MatrixCursor out = new MatrixCursor(new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
        out.addRow(new Object[] {"foto.jpg", file(getContext()).length()});
        return out;
    }

    @Override public Uri insert(Uri uri, ContentValues values) { return null; }

    @Override public int update(Uri uri, ContentValues values, String where, String[] args) { return 0; }

    @Override public int delete(Uri uri, String where, String[] args) { return 0; }
}
