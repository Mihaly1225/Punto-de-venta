package mx.puntoventa;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.UUID;
import java.util.zip.ZipOutputStream;

final class ReportFiles {
    enum Kind {
        MOVEMENTS(ExcelReport.MIME_TYPE), INVENTORY(ExcelReport.MIME_TYPE), CATALOG(CatalogPdf.MIME_TYPE),
        CASH_CUT(ExcelReport.MIME_TYPE), BACKUP(BackupPack.MIME_TYPE);

        final String mime;

        Kind(String mime) { this.mime = mime; }
    }

    private ReportFiles() {}

    static Uri saveDownload(Context context, String name, Kind kind, long[] range) throws IOException {
        ContentResolver resolver = context.getContentResolver();
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        values.put(MediaStore.MediaColumns.MIME_TYPE, kind.mime);
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/");
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri destination = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        if (destination == null) throw new IOException("No hay destino en Descargas");
        boolean published = false;
        try {
            saveDocument(context, destination, kind, range);
            values.clear();
            values.put(MediaStore.MediaColumns.IS_PENDING, 0);
            if (resolver.update(destination, values, null, null) != 1) {
                throw new IOException("No se pudo publicar el archivo");
            }
            published = true;
            return destination;
        } finally {
            if (!published) resolver.delete(destination, null, null);
        }
    }

    static void saveDocument(Context context, Uri destination, Kind kind, long[] range) throws IOException {
        OutputStream stream = context.getContentResolver().openOutputStream(destination, "wt");
        if (stream == null) throw new IOException("Sin destino de exportación");
        write(context, stream, kind, range);
    }

    static Uri forSharing(Context context, String name, Kind kind, long[] range) throws IOException {
        File root = ReportProvider.reportCache(context);
        File[] previous = root.listFiles();
        if (previous != null) {
            long limit = System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000;
            for (File folder : previous) {
                if (folder.isDirectory() && folder.lastModified() < limit) deleteFolder(folder);
            }
        }
        File folder = new File(root, UUID.randomUUID().toString());
        if (!folder.mkdirs()) throw new IOException("No se puede preparar el archivo");
        boolean written = false;
        try {
            write(context, new FileOutputStream(new File(folder, name)), kind, range);
            written = true;
            return new Uri.Builder().scheme("content").authority(ReportProvider.AUTHORITY)
                .appendPath(folder.getName()).appendPath(name).build();
        } finally {
            if (!written) deleteFolder(folder);
        }
    }

    private static void deleteFolder(File folder) {
        File[] files = folder.listFiles();
        if (files != null) for (File file : files) file.delete();
        folder.delete();
    }

    private static void write(Context context, OutputStream destination,
                              Kind kind, long[] range) throws IOException {
        if (kind == Kind.CASH_CUT) {
            try (OutputStream output = destination; Store store = new Store(context)) {
                Store.CashCut cut = store.cashCut(range[0]);
                if (cut == null) throw new IOException("No se encontró el corte de caja");
                File archive = CashCutArchive.ensure(context, store, cut);
                try (FileInputStream input = new FileInputStream(archive)) {
                    byte[] buffer = new byte[8192];
                    int count;
                    while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
                }
            }
            return;
        }
        try (OutputStream output = kind == Kind.CATALOG ? destination : new ZipOutputStream(destination);
             Store store = new Store(context)) {
            if (kind == Kind.CATALOG) {
                CatalogPdf.write(output, context.getFilesDir(), store.products());
                return;
            }
            ZipOutputStream zip = (ZipOutputStream) output;
            if (kind == Kind.INVENTORY) ExcelReport.writeInventory(zip, store.inventory());
            else if (kind == Kind.BACKUP) BackupPack.write(context, store, zip);
            else ExcelReport.write(zip, store.movements(range[0], range[1]));
        }
    }
}
