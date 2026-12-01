package mx.puntoventa;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.util.JsonReader;
import android.util.JsonToken;
import android.util.JsonWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

final class BackupPack {
    static final String MIME_TYPE = "application/vnd.puntoventa.pdvpack";

    private static final String MANIFEST = "inventario-y-caja.json";
    private static final String FORMAT = "punto-de-venta";
    private static final int VERSION = 1;
    private static final long DATA_LIMIT = 32L * 1024 * 1024;
    private static final long PHOTO_LIMIT = 8L * 1024 * 1024;
    private static final long PACK_LIMIT = 256L * 1024 * 1024;
    private static final int MAX_PHOTOS = 20_000;
    private static final int MAX_ROWS = 500_000;

    private static final Table[] TABLES = {
        new Table("products", "id bulk price stock ignored_alert", "name description", "purchase_price retired_at",
            "barcode image retired_barcode"),
        new Table("sales", "id date total", "", "voided_at", ""),
        new Table("movements", "id bulk quantity date", "type name", "sale total cost product_id", ""),
        new Table("tickets", "id", "", "", ""),
        new Table("ticket_lines", "ticket product quantity", "", "", ""),
        new Table("cash_entries", "id amount date", "concept description", "", ""),
        new Table("cash_cuts", "id expected counted date period_start", "zone", "", ""),
        new Table("cash_cut_items", "entry cut", "", "", ""),
    };

    private BackupPack() {}

    private record Column(String name, boolean number, boolean optional) {}

    private static final class Table {
        final String name;
        final Column[] columns;
        final String select;

        Table(String name, String numbers, String text, String optionalNumbers, String optionalText) {
            this.name = name;
            ArrayList<Column> fields = new ArrayList<>();
            add(fields, numbers, true, false);
            add(fields, text, false, false);
            add(fields, optionalNumbers, true, true);
            add(fields, optionalText, false, true);
            columns = fields.toArray(new Column[0]);
            StringBuilder query = new StringBuilder("SELECT ");
            for (int i = 0; i < columns.length; i++) {
                if (i != 0) query.append(',');
                query.append(columns[i].name());
            }
            select = query.append(" FROM ").append(name).append(" ORDER BY rowid").toString();
        }

        private static void add(ArrayList<Column> fields, String keys, boolean number, boolean optional) {
            if (keys.isEmpty()) return;
            for (String key : keys.split(" ")) fields.add(new Column(key, number, optional));
        }
    }

    static void write(Context context, Store store, ZipOutputStream output) throws IOException {
        SQLiteDatabase db = store.getWritableDatabase();
        db.beginTransaction();
        try {
            Set<String> photos = new HashSet<>();
            output.putNextEntry(new ZipEntry(MANIFEST));
            ManifestOutput manifest = new ManifestOutput(output);
            JsonWriter writer = new JsonWriter(new OutputStreamWriter(manifest, StandardCharsets.UTF_8));
            int rowCount = 0;
            writer.beginObject();
            writer.name("format").value(FORMAT);
            writer.name("version").value(VERSION);
            for (Table table : TABLES) {
                writer.name(table.name).beginArray();
                try (Cursor c = db.rawQuery(table.select, null)) {
                    while (c.moveToNext()) {
                        if (++rowCount > MAX_ROWS) throw tooLarge();
                        writer.beginArray();
                        for (int i = 0; i < table.columns.length; i++) {
                            Column column = table.columns[i];
                            if (c.isNull(i)) writer.nullValue();
                            else if (column.number()) writer.value(c.getLong(i));
                            else if ("image".equals(column.name())) {
                                String photo = c.getString(i);
                                if (photoName(photo) && new File(context.getFilesDir(), photo).isFile()) {
                                    photos.add(photo);
                                    if (photos.size() > MAX_PHOTOS) throw tooLarge();
                                    writer.value(photo);
                                } else {
                                    writer.nullValue();
                                }
                            } else {
                                String value = c.getString(i);
                                if (value.length() > 65536) throw tooLarge();
                                writer.value(value);
                            }
                        }
                        writer.endArray();
                    }
                }
                writer.endArray();
            }
            writer.endObject();
            writer.flush();
            output.closeEntry();
            long total = manifest.count;
            for (String photo : photos) {
                output.putNextEntry(new ZipEntry("fotos/" + photo));
                try (InputStream input = new FileInputStream(new File(context.getFilesDir(), photo))) {
                    total += copy(input, output, Math.min(PHOTO_LIMIT, PACK_LIMIT - total));
                }
                output.closeEntry();
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    static void restore(Context context, Uri source) throws IOException {
        InputStream input = context.getContentResolver().openInputStream(source);
        if (input == null) throw new IOException("No se pudo abrir el respaldo.");
        restore(context, input);
    }

    static void restore(Context context, InputStream source) throws IOException {
        Map<String, File> photos = new HashMap<>();
        File manifest = null;
        boolean committed = false;
        try {
            try (ZipInputStream zip = new ZipInputStream(source)) {
                long total = 0;
                ZipEntry entry;
                while ((entry = zip.getNextEntry()) != null) {
                    String name = entry.getName();
                    if (entry.isDirectory()) throw invalid();
                    if (MANIFEST.equals(name) && manifest == null) {
                        manifest = File.createTempFile("pdv-manifest-", ".json", context.getCacheDir());
                        try (OutputStream out = new FileOutputStream(manifest)) {
                            total += copy(zip, out, Math.min(DATA_LIMIT, PACK_LIMIT - total));
                        }
                    } else if (name.startsWith("fotos/") && photoName(name.substring(6))
                            && !photos.containsKey(name.substring(6)) && photos.size() < MAX_PHOTOS) {
                        File file = new File(context.getFilesDir(), "producto-" + UUID.randomUUID() + ".jpg");
                        photos.put(name.substring(6), file);
                        try (OutputStream out = new FileOutputStream(file)) {
                            total += copy(zip, out, Math.min(PHOTO_LIMIT, PACK_LIMIT - total));
                        }
                        BitmapFactory.Options options = new BitmapFactory.Options();
                        options.inJustDecodeBounds = true;
                        BitmapFactory.decodeFile(file.getPath(), options);
                        if (!"image/jpeg".equals(options.outMimeType) || options.outWidth < 1 || options.outHeight < 1
                                || options.outWidth > 2048 || options.outHeight > 2048) throw invalid();
                    } else {
                        throw invalid();
                    }
                    zip.closeEntry();
                }
            }
            if (manifest == null) throw invalid();
            apply(context, manifest, photos);
            committed = true;
        } catch (IllegalStateException | NumberFormatException ex) {
            throw invalid();
        } finally {
            if (manifest != null) manifest.delete();
            if (!committed) for (File file : photos.values()) file.delete();
        }
    }

    private static void apply(Context context, File manifest, Map<String, File> photos) throws IOException {
        synchronized (CashCutArchive.class) {
            try (Store store = new Store(context);
                 JsonReader reader = new JsonReader(new InputStreamReader(new FileInputStream(manifest), StandardCharsets.UTF_8))) {
                SQLiteDatabase db = store.getWritableDatabase();
                db.beginTransaction();
                try {
                    reader.beginObject();
                    if (!"format".equals(reader.nextName()) || !FORMAT.equals(reader.nextString())
                            || !"version".equals(reader.nextName()) || reader.nextInt() != VERSION) throw invalid();
                    for (int i = TABLES.length - 1; i >= 0; i--) db.delete(TABLES[i].name, null, null);
                    Set<String> used = new HashSet<>();
                    int count = 0;
                    for (Table table : TABLES) {
                        if (!table.name.equals(reader.nextName())) throw invalid();
                        reader.beginArray();
                        while (reader.hasNext()) {
                            if (++count > MAX_ROWS) throw invalid();
                            db.insertOrThrow(table.name, null, readRow(reader, table, photos, used));
                        }
                        reader.endArray();
                    }
                    reader.endObject();
                    if (reader.peek() != JsonToken.END_DOCUMENT || used.size() != photos.size()) throw invalid();
                    validate(db);
                    store.cashBalance();
                    ContentValues state = new ContentValues();
                    state.put("id", 1);
                    state.put("archive_key", UUID.randomUUID().toString());
                    db.replaceOrThrow("backup_state", null, state);
                    db.setTransactionSuccessful();
                } finally {
                    db.endTransaction();
                }
            }
        }
    }

    private static ContentValues readRow(JsonReader reader, Table table, Map<String, File> photos,
                                         Set<String> used) throws IOException {
        ContentValues row = new ContentValues();
        reader.beginArray();
        for (Column column : table.columns) {
            JsonToken kind = reader.peek();
            if (kind == JsonToken.NULL && column.optional()) {
                reader.nextNull();
                row.putNull(column.name());
            } else if (kind == JsonToken.NUMBER && column.number()) {
                row.put(column.name(), Long.parseLong(reader.nextString()));
            } else if (kind == JsonToken.STRING && !column.number()) {
                String value = reader.nextString();
                if (value.length() > 65536) throw invalid();
                if ("image".equals(column.name())) {
                    File photo = photos.get(value);
                    if (photo == null) throw invalid();
                    used.add(value);
                    value = photo.getName();
                }
                row.put(column.name(), value);
            } else {
                throw invalid();
            }
        }
        reader.endArray();
        return row;
    }

    private static void validate(SQLiteDatabase db) throws IOException {
        check(db, "products", "id <= 0 OR bulk NOT IN (0,1) OR stock < 0 OR stock > 999999999"
            + " OR (bulk = 0 AND stock % 1000 != 0) OR price < 0 OR price > 99999999999"
            + " OR purchase_price < 0 OR purchase_price > 99999999999 OR ignored_alert NOT IN (0,1,2)");
        check(db, "sales", "id <= 0 OR date < 0 OR total < 0");
        check(db, "movements", "id <= 0 OR date < 0 OR bulk NOT IN (0,1) OR quantity < -999999999 OR quantity > 999999999"
            + " OR (sale IS NOT NULL AND sale NOT IN (SELECT id FROM sales))"
            + " OR (product_id IS NOT NULL AND product_id NOT IN (SELECT id FROM products))");
        check(db, "ticket_lines", "ticket NOT IN (SELECT id FROM tickets)"
            + " OR product NOT IN (SELECT id FROM products WHERE retired_at IS NULL)"
            + " OR quantity <= 0 OR quantity > 999999999"
            + " OR (quantity % 1000 != 0 AND product IN (SELECT id FROM products WHERE bulk = 0))");
        check(db, "cash_cuts", "id <= 0 OR date < 0 OR period_start < 0 OR period_start > date OR counted < 0 OR length(zone) > 100");
        check(db, "cash_cut_items", "entry NOT IN (SELECT id FROM cash_entries) OR cut NOT IN (SELECT id FROM cash_cuts)");
    }

    private static void check(SQLiteDatabase db, String table, String invalidWhere) throws IOException {
        try (Cursor cursor = db.rawQuery("SELECT 1 FROM " + table + " WHERE " + invalidWhere + " LIMIT 1", null)) {
            if (cursor.moveToFirst()) throw invalid();
        }
    }

    private static boolean photoName(String name) {
        return name.matches("[A-Za-z0-9_-]{1,100}\\.jpg");
    }

    private static long copy(InputStream input, OutputStream output, long limit) throws IOException {
        byte[] buffer = new byte[8192];
        long bytes = 0;
        int count;
        while ((count = input.read(buffer)) != -1) {
            bytes += count;
            if (bytes > limit) throw tooLarge();
            output.write(buffer, 0, count);
        }
        return bytes;
    }

    private static final class ManifestOutput extends OutputStream {
        private final OutputStream output;
        private long count;

        ManifestOutput(OutputStream output) {
            this.output = output;
        }

        @Override public void write(int value) throws IOException {
            if (++count > DATA_LIMIT) throw tooLarge();
            output.write(value);
        }

        @Override public void write(byte[] bytes, int offset, int length) throws IOException {
            count += length;
            if (count > DATA_LIMIT) throw tooLarge();
            output.write(bytes, offset, length);
        }
    }

    private static IOException tooLarge() {
        return new IOException("El respaldo excede el tamaño permitido.");
    }

    private static IOException invalid() {
        return new IOException("El respaldo es inválido o incompatible con esta versión.");
    }
}
