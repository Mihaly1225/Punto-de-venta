package mx.puntoventa;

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
import java.util.List;

public final class ReportProvider extends ContentProvider {
    static final String AUTHORITY = "mx.puntoventa.reports";

    static File reportCache(Context context) {
        return new File(context.getCacheDir(), "shared-reports");
    }

    @Override public boolean onCreate() { return true; }

    private File report(Uri uri) throws FileNotFoundException {
        List<String> path = uri.getPathSegments();
        if (path.size() != 2 || !path.get(0).matches("[0-9a-f-]{36}")
                || !path.get(1).matches("[A-Za-z0-9_-]{1,100}\\.(xlsx|pdf|pdvpack)")) {
            throw new FileNotFoundException("Archivo de reporte inválido");
        }
        File file = new File(new File(reportCache(getContext()), path.get(0)), path.get(1));
        if (!file.isFile()) throw new FileNotFoundException("El reporte ya no está disponible");
        return file;
    }

    @Override public String getType(Uri uri) {
        String filename = uri.getLastPathSegment();
        if (filename != null && filename.endsWith(".pdf")) return CatalogPdf.MIME_TYPE;
        if (filename != null && filename.endsWith(".pdvpack")) return BackupPack.MIME_TYPE;
        return ExcelReport.MIME_TYPE;
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException("El reporte es de solo lectura");
        return ParcelFileDescriptor.open(report(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection,
                                  String[] args, String sortOrder) {
        String[] columns = projection == null
            ? new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE} : projection;
        MatrixCursor cursor = new MatrixCursor(columns, 1);
        try {
            File file = report(uri);
            Object[] values = new Object[columns.length];
            for (int i = 0; i < columns.length; i++) {
                if (OpenableColumns.DISPLAY_NAME.equals(columns[i])) values[i] = file.getName();
                if (OpenableColumns.SIZE.equals(columns[i])) values[i] = file.length();
            }
            cursor.addRow(values);
        } catch (FileNotFoundException ignored) {
            // A cached report may have expired before the receiving app opens it.
        }
        return cursor;
    }

    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }

    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) {
        throw new UnsupportedOperationException();
    }

    @Override public int delete(Uri uri, String selection, String[] args) { throw new UnsupportedOperationException(); }
}
