package mx.puntoventa;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

final class Store extends SQLiteOpenHelper {
    static final long MAX_STOCK = 999_999_999;
    static final String REVERSAL = "Anulación de venta";

    record Product(long id, String name, String description, String barcode, String image,
                   boolean bulk, long price, long stock, Long purchasePrice) {}
    record Movement(String type, String name, boolean bulk, long quantity, long date,
                    Long sale, Long total, Long cost) {}
    record SaleLine(long id, String name, boolean bulk, long quantity, Long productId, Long total, Long cost) {}
    record RetiredProduct(Product product, long date) {}
    record Ticket(long id, int lines) {}
    record CashEntry(String concept, String description, long amount, long date) {}
    record CashCut(long id, long expected, long counted, long date, long start, String zone) {}
    record Inventory(List<Product> active, List<RetiredProduct> retired) {}

    Store(Context context) {
        super(context, "punto-de-venta.db", null, 7);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE products (id INTEGER PRIMARY KEY, name TEXT NOT NULL, description TEXT NOT NULL,"
            + " barcode TEXT UNIQUE, image TEXT, bulk INTEGER NOT NULL, price INTEGER NOT NULL,"
            + " stock INTEGER NOT NULL, purchase_price INTEGER, retired_at INTEGER, retired_barcode TEXT, ignored_alert INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE sales (id INTEGER PRIMARY KEY, date INTEGER NOT NULL, total INTEGER NOT NULL, voided_at INTEGER)");
        db.execSQL("CREATE TABLE movements (id INTEGER PRIMARY KEY, type TEXT NOT NULL, name TEXT NOT NULL,"
            + " bulk INTEGER NOT NULL, quantity INTEGER NOT NULL, date INTEGER NOT NULL, sale INTEGER,"
            + " total INTEGER, cost INTEGER, product_id INTEGER)");
        db.execSQL("CREATE INDEX movements_sale ON movements(sale)");
        createWorkTables(db);
        createCutArchive(db);
        createBackupState(db);
    }

    @Override public void onUpgrade(SQLiteDatabase db, int from, int to) {
        if (from < 2) {
            db.execSQL("ALTER TABLE products ADD COLUMN purchase_price INTEGER");
            db.execSQL("ALTER TABLE movements ADD COLUMN cost INTEGER");
        }
        if (from < 3) {
            db.execSQL("ALTER TABLE sales ADD COLUMN voided_at INTEGER");
            db.execSQL("ALTER TABLE movements ADD COLUMN product_id INTEGER");
            db.execSQL("CREATE INDEX movements_sale ON movements(sale)");
        }
        if (from < 4) {
            db.execSQL("ALTER TABLE products ADD COLUMN retired_at INTEGER");
            db.execSQL("ALTER TABLE products ADD COLUMN retired_barcode TEXT");
        }
        if (from < 5) {
            db.execSQL("ALTER TABLE products ADD COLUMN ignored_alert INTEGER NOT NULL DEFAULT 0");
            createWorkTables(db);
            db.execSQL("INSERT INTO cash_entries(concept,description,amount,date)"
                + " SELECT concept, '', amount, date FROM ("
                + " SELECT 'Venta #' || id AS concept, total AS amount, date FROM sales"
                + " UNION ALL SELECT 'Anulación de venta #' || id, -total, voided_at FROM sales WHERE voided_at IS NOT NULL"
                + " ) ORDER BY date");
        }
        if (from < 6) {
            createCutArchive(db);
            db.execSQL("INSERT INTO cash_cut_items(entry, cut) SELECT e.id, c.id FROM cash_entries e"
                + " JOIN cash_cuts c ON c.id = (SELECT x.id FROM cash_cuts x WHERE x.date >= e.date ORDER BY x.id LIMIT 1)");
            db.execSQL("UPDATE cash_cuts SET period_start = MIN(date, COALESCE("
                + " (SELECT p.date FROM cash_cuts p WHERE p.id < cash_cuts.id ORDER BY p.id DESC LIMIT 1),"
                + " (SELECT MIN(e.date) FROM cash_entries e JOIN cash_cut_items i ON i.entry = e.id WHERE i.cut = cash_cuts.id), date)),"
                + " zone = ?", new Object[]{TimeZone.getDefault().getID()});
        }
        if (from < 7) createBackupState(db);
    }

    private static void createBackupState(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE backup_state (id INTEGER PRIMARY KEY, archive_key TEXT NOT NULL)");
    }

    String archiveKey() {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT archive_key FROM backup_state WHERE id = 1", null)) {
            return c.moveToFirst() ? c.getString(0) : "";
        }
    }

    private static void createCutArchive(SQLiteDatabase db) {
        db.execSQL("ALTER TABLE cash_cuts ADD COLUMN period_start INTEGER NOT NULL DEFAULT 0");
        db.execSQL("ALTER TABLE cash_cuts ADD COLUMN zone TEXT NOT NULL DEFAULT 'UTC'");
        db.execSQL("CREATE TABLE cash_cut_items (entry INTEGER PRIMARY KEY, cut INTEGER NOT NULL)");
        db.execSQL("CREATE INDEX cash_cut_items_by_cut ON cash_cut_items(cut)");
    }

    private static void createWorkTables(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE tickets (id INTEGER PRIMARY KEY AUTOINCREMENT)");
        db.execSQL("CREATE TABLE ticket_lines (ticket INTEGER NOT NULL, product INTEGER NOT NULL, quantity INTEGER NOT NULL,"
            + " PRIMARY KEY(ticket, product))");
        db.execSQL("CREATE TABLE cash_entries (id INTEGER PRIMARY KEY, concept TEXT NOT NULL, description TEXT NOT NULL,"
            + " amount INTEGER NOT NULL, date INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE cash_cuts (id INTEGER PRIMARY KEY, expected INTEGER NOT NULL, counted INTEGER NOT NULL,"
            + " date INTEGER NOT NULL)");
    }

    private Product readProduct(Cursor c) {
        return new Product(c.getLong(0), c.getString(1), c.getString(2), c.getString(3),
            c.getString(4), c.getInt(5) != 0, c.getLong(6), c.getLong(7), nullableLong(c, 8));
    }

    private static Long nullableLong(Cursor cursor, int column) {
        return cursor.isNull(column) ? null : cursor.getLong(column);
    }

    List<Product> products() {
        List<Product> products = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT * FROM products WHERE retired_at IS NULL ORDER BY name COLLATE NOCASE", null)) {
            while (c.moveToNext()) products.add(readProduct(c));
        }
        return products;
    }

    Inventory inventory() {
        List<Product> active = new ArrayList<>();
        List<RetiredProduct> retired = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id, name, description, COALESCE(barcode, retired_barcode), image, bulk, price,"
                + " stock, purchase_price, retired_at FROM products ORDER BY retired_at DESC, name COLLATE NOCASE", null)) {
            while (c.moveToNext()) {
                Product p = readProduct(c);
                if (c.isNull(9)) active.add(p);
                else retired.add(new RetiredProduct(p, c.getLong(9)));
            }
        }
        return new Inventory(active, retired);
    }

    private Product product(String column, String value) {
        try (Cursor c = getReadableDatabase().query("products", null, column + " = ? AND retired_at IS NULL",
                new String[]{value}, null, null, null)) {
            return c.moveToFirst() ? readProduct(c) : null;
        }
    }

    Product product(long id) { return product("id", Long.toString(id)); }
    Product barcode(String value) { return product("barcode", value); }

    void retire(long id) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            Product p = product(id);
            if (p == null) throw new IllegalArgumentException("El producto ya no está en el catálogo.");
            long now = System.currentTimeMillis();
            ContentValues values = new ContentValues();
            values.put("retired_at", now);
            values.put("retired_barcode", p.barcode());
            values.putNull("barcode");
            db.update("products", values, "id = ?", new String[]{Long.toString(id)});
            db.delete("ticket_lines", "product = ?", new String[]{Long.toString(id)});
            movement(db, "Producto retirado", p, -p.stock(), now, null, null, null);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    void save(Product p, Long stockBeforeUnitChange) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            Product previous = p.id() == 0 ? null : product(p.id());
            if (p.id() != 0 && previous == null) throw new IllegalArgumentException("El producto ya no existe.");
            boolean unitChanged = previous != null && previous.bulk() != p.bulk();
            if (previous != null && (unitChanged != (stockBeforeUnitChange != null)
                    || (unitChanged && previous.stock() != stockBeforeUnitChange))) {
                throw new IllegalArgumentException("La unidad o la existencia cambió. Vuelve a abrir la edición.");
            }
            if ((previous == null || unitChanged) && !validStock(p.stock(), p.bulk())) {
                throw new IllegalArgumentException("Ingresa una existencia válida para la unidad de venta.");
            }
            Product duplicate = p.barcode() == null ? null : barcode(p.barcode());
            if (duplicate != null && duplicate.id() != p.id()) {
                throw new IllegalArgumentException("El código ya pertenece a " + duplicate.name() + ".");
            }
            ContentValues values = new ContentValues();
            values.put("name", p.name());
            values.put("description", p.description());
            values.put("barcode", p.barcode());
            values.put("image", p.image());
            values.put("bulk", p.bulk());
            values.put("price", p.price());
            values.put("purchase_price", p.purchasePrice());
            long now = System.currentTimeMillis();
            if (previous == null) {
                values.put("stock", p.stock());
                db.insertOrThrow("products", null, values);
                movement(db, "Alta", p, p.stock(), now, null, null, null);
            } else {
                if (unitChanged) {
                    values.put("stock", p.stock());
                    values.put("ignored_alert", 0);
                    db.delete("ticket_lines", "product = ?", new String[]{Long.toString(p.id())});
                    if (previous.stock() > 0) {
                        movement(db, "Cambio de unidad · salida", previous, -previous.stock(), now, null, null, null);
                    }
                    movement(db, "Cambio de unidad · entrada", p, p.stock(), now, null, null, null);
                }
                db.update("products", values, "id = ?", new String[]{Long.toString(p.id())});
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    static boolean validStock(long stock, boolean bulk) {
        return stock >= 0 && stock <= MAX_STOCK && (bulk || stock % 1000 == 0);
    }

    void adjust(long id, long change) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            Product p = product(id);
            if (p == null || change == 0 || change < -p.stock() || change > MAX_STOCK - p.stock()
                    || (!p.bulk() && change % 1000 != 0)) {
                throw new IllegalArgumentException("El ajuste deja una existencia inválida.");
            }
            setStock(db, p.id(), p.stock() + change);
            movement(db, change > 0 ? "Entrada" : "Salida", p, change, System.currentTimeMillis(), null, null, null);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    long createTicket() {
        return getWritableDatabase().insertOrThrow("tickets", "id", new ContentValues());
    }

    List<Ticket> tickets() {
        List<Ticket> tickets = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT t.id, COUNT(l.product) FROM tickets t"
                + " LEFT JOIN ticket_lines l ON t.id = l.ticket GROUP BY t.id ORDER BY t.id", null)) {
            while (c.moveToNext()) tickets.add(new Ticket(c.getLong(0), c.getInt(1)));
        }
        return tickets;
    }

    Map<Long, Long> ticketLines(long id) {
        Map<Long, Long> lines = new LinkedHashMap<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT product, quantity FROM ticket_lines WHERE ticket = ? ORDER BY rowid",
                new String[]{Long.toString(id)})) {
            while (c.moveToNext()) lines.put(c.getLong(0), c.getLong(1));
        }
        return lines;
    }

    void setTicketQuantity(long ticket, long productId, long quantity) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            if (quantity == 0) {
                db.delete("ticket_lines", "ticket = ? AND product = ?",
                    new String[]{Long.toString(ticket), Long.toString(productId)});
            } else {
                Product product = product(productId);
                String[] entry = {Long.toString(ticket), Long.toString(productId)};
                long previous = DatabaseUtils.longForQuery(db,
                    "SELECT COALESCE(MAX(quantity), 0) FROM ticket_lines WHERE ticket = ? AND product = ?", entry);
                if (quantity > previous || product == null || quantity <= 0
                        || (!product.bulk() && quantity % 1000 != 0)) {
                    requireAvailable(product, quantity);
                }
                if (DatabaseUtils.longForQuery(db, "SELECT COUNT(*) FROM tickets WHERE id = ?",
                        new String[]{entry[0]}) != 1) {
                    throw new IllegalArgumentException("El ticket ya no está disponible.");
                }
                ContentValues values = new ContentValues();
                values.put("quantity", quantity);
                if (db.update("ticket_lines", values, "ticket = ? AND product = ?", entry) == 0) {
                    values.put("ticket", ticket);
                    values.put("product", productId);
                    db.insertOrThrow("ticket_lines", null, values);
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    void discardTicket(long ticket) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            deleteTicket(db, ticket);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private static void deleteTicket(SQLiteDatabase db, long ticket) {
        String[] args = {Long.toString(ticket)};
        db.delete("ticket_lines", "ticket = ?", args);
        db.delete("tickets", "id = ?", args);
    }

    long sellTicket(long ticket, Map<Long, Long> expected) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            Map<Long, Long> cart = ticketLines(ticket);
            if (!cart.equals(expected)) throw new IllegalArgumentException("El ticket cambió. Revísalo antes de cobrar.");
            long sale = sell(db, cart);
            deleteTicket(db, ticket);
            db.setTransactionSuccessful();
            return sale;
        } finally {
            db.endTransaction();
        }
    }

    private static void requireAvailable(Product p, long quantity) {
        if (p == null || quantity <= 0 || quantity > p.stock() || (!p.bulk() && quantity % 1000 != 0)) {
            throw new IllegalArgumentException("Revisa la existencia de " + (p == null ? "un producto" : p.name()) + ".");
        }
    }

    private long sell(SQLiteDatabase db, Map<Long, Long> cart) {
        if (cart.isEmpty()) throw new IllegalArgumentException("Agrega productos a la venta.");
        List<Product> products = new ArrayList<>();
        long total = 0;
        for (Map.Entry<Long, Long> line : cart.entrySet()) {
            Product p = product(line.getKey());
            requireAvailable(p, line.getValue());
            products.add(p);
            long lineTotal = subtotal(p.price(), line.getValue());
            if (Long.MAX_VALUE - total < lineTotal) throw new IllegalArgumentException("El total es demasiado alto.");
            total += lineTotal;
        }
        long now = System.currentTimeMillis();
        ContentValues sale = new ContentValues();
        sale.put("date", now);
        sale.put("total", total);
        long saleId = db.insertOrThrow("sales", null, sale);
        for (Product p : products) {
            long quantity = cart.get(p.id());
            setStock(db, p.id(), p.stock() - quantity);
            Long cost = p.purchasePrice() == null ? null : subtotal(p.purchasePrice(), quantity);
            movement(db, "Venta", p, -quantity, now, saleId, subtotal(p.price(), quantity), cost);
        }
        cashEntry(db, "Venta #" + saleId, "", total, now);
        return saleId;
    }

    static long subtotal(long price, long quantity) {
        return BigDecimal.valueOf(price).multiply(BigDecimal.valueOf(quantity, 3))
            .setScale(0, RoundingMode.HALF_UP).longValueExact();
    }

    List<SaleLine> saleLines(long saleId) {
        List<SaleLine> lines = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id, name, bulk, quantity, product_id, total, cost FROM movements"
                + " WHERE sale = ? AND type = 'Venta' ORDER BY id",
                new String[]{Long.toString(saleId)})) {
            while (c.moveToNext()) lines.add(new SaleLine(c.getLong(0), c.getString(1),
                c.getInt(2) != 0, -c.getLong(3), nullableLong(c, 4), nullableLong(c, 5), nullableLong(c, 6)));
        }
        return lines;
    }

    void voidSale(long saleId, Map<Long, Long> legacyProducts) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            long now = System.currentTimeMillis();
            ContentValues sale = new ContentValues();
            sale.put("voided_at", now);
            if (db.update("sales", sale, "id = ? AND voided_at IS NULL",
                    new String[]{Long.toString(saleId)}) != 1) {
                throw new IllegalArgumentException("Esta venta ya fue anulada o no está disponible.");
            }
            List<SaleLine> lines = saleLines(saleId);
            if (lines.isEmpty()) throw new IllegalArgumentException("La venta no tiene productos para devolver.");
            Map<Long, Long> stock = new LinkedHashMap<>();
            long total = 0;
            for (SaleLine line : lines) {
                Long id = line.productId() == null ? legacyProducts.get(line.id()) : line.productId();
                Product p = id == null ? null : product(id);
                if (p == null || p.bulk() != line.bulk() || line.quantity() <= 0) {
                    throw new IllegalArgumentException("Revisa el producto y la unidad de «" + line.name() + "».");
                }
                Long pending = stock.get(id);
                long updated = (pending == null ? p.stock() : pending) + line.quantity();
                if (!validStock(updated, p.bulk())) {
                    throw new IllegalArgumentException("La devolución supera la existencia permitida de «" + p.name() + "».");
                }
                stock.put(id, updated);
                if (line.total() != null) total += line.total();
                movement(db, REVERSAL, p, line.quantity(), now, saleId, negative(line.total()), negative(line.cost()));
            }
            for (Map.Entry<Long, Long> item : stock.entrySet()) {
                setStock(db, item.getKey(), item.getValue());
            }
            cashEntry(db, REVERSAL + " #" + saleId, "", -total, now);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private static Long negative(Long value) {
        return value == null ? null : -value;
    }

    private void setStock(SQLiteDatabase db, long productId, long stock) {
        db.execSQL("UPDATE products SET stock = ?, ignored_alert = CASE"
            + " WHEN ignored_alert = ? THEN ignored_alert ELSE 0 END WHERE id = ?",
            new Object[]{stock, stockAlert(stock), productId});
    }

    static int stockAlert(long stock) {
        return stock == 0 ? 2 : stock < 5_000 ? 1 : 0;
    }

    Map<Long, Integer> stockAlerts() {
        Map<Long, Integer> alerts = new LinkedHashMap<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id, stock, ignored_alert FROM products WHERE retired_at IS NULL AND stock < 5000", null)) {
            while (c.moveToNext()) {
                int severity = stockAlert(c.getLong(1));
                if (severity != c.getInt(2)) alerts.put(c.getLong(0), severity);
            }
        }
        return alerts;
    }

    void ignoreStockAlert(long product, int severity) {
        ContentValues values = new ContentValues();
        values.put("ignored_alert", severity);
        getWritableDatabase().update("products", values, "id = ? AND retired_at IS NULL"
            + (severity == 2 ? " AND stock = 0" : " AND stock > 0 AND stock < 5000"),
            new String[]{Long.toString(product)});
    }

    long cashBalance() {
        return DatabaseUtils.longForQuery(getReadableDatabase(), "SELECT COALESCE(SUM(amount), 0) FROM cash_entries", null);
    }

    private static void cashEntry(SQLiteDatabase db, String concept, String description, long amount, long date) {
        ContentValues values = new ContentValues();
        values.put("concept", concept);
        values.put("description", description);
        values.put("amount", amount);
        values.put("date", date);
        db.insertOrThrow("cash_entries", null, values);
    }

    void recordCash(String concept, String description, long amount) {
        if (concept.trim().isEmpty() || amount == 0) throw new IllegalArgumentException("Ingresa el concepto y un importe mayor que cero.");
        cashEntry(getWritableDatabase(), concept, description, amount, System.currentTimeMillis());
    }

    List<CashEntry> cashEntries() {
        return readCashEntries(getReadableDatabase().rawQuery(
            "SELECT concept, description, amount, date FROM cash_entries ORDER BY date DESC,id DESC", null));
    }

    List<CashEntry> cashEntriesForCut(long id) {
        return readCashEntries(getReadableDatabase().rawQuery(
            "SELECT e.concept, e.description, e.amount, e.date FROM cash_entries e"
            + " JOIN cash_cut_items i ON i.entry = e.id WHERE i.cut = ? ORDER BY e.date, e.id",
            new String[]{Long.toString(id)}));
    }

    private static List<CashEntry> readCashEntries(Cursor c) {
        List<CashEntry> entries = new ArrayList<>();
        try (Cursor cursor = c) {
            while (cursor.moveToNext()) entries.add(new CashEntry(cursor.getString(0),
                cursor.getString(1), cursor.getLong(2), cursor.getLong(3)));
        }
        return entries;
    }

    CashCut cutCash(long expected, long counted) {
        if (counted < 0) throw new IllegalArgumentException("Ingresa un efectivo contado válido.");
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            if (cashBalance() != expected) throw new IllegalArgumentException("Cambió el saldo. Vuelve a abrir el corte.");
            long now = System.currentTimeMillis();
            long start = DatabaseUtils.longForQuery(db, "SELECT MIN(CAST(? AS INTEGER), COALESCE("
                + " (SELECT date FROM cash_cuts ORDER BY id DESC LIMIT 1),"
                + " (SELECT MIN(date) FROM cash_entries), CAST(? AS INTEGER)))", new String[]{Long.toString(now), Long.toString(now)});
            String zone = TimeZone.getDefault().getID();
            ContentValues values = new ContentValues();
            values.put("expected", expected);
            values.put("counted", counted);
            values.put("date", now);
            values.put("period_start", start);
            values.put("zone", zone);
            long id = db.insertOrThrow("cash_cuts", null, values);
            db.execSQL("INSERT INTO cash_cut_items(entry, cut) SELECT e.id, ? FROM cash_entries e"
                + " WHERE NOT EXISTS (SELECT 1 FROM cash_cut_items i WHERE i.entry = e.id)", new Object[]{id});
            db.setTransactionSuccessful();
            return new CashCut(id, expected, counted, now, start, zone);
        } finally {
            db.endTransaction();
        }
    }

    private static final String CUT_QUERY = "SELECT id, expected, counted, date, period_start, zone FROM cash_cuts";

    List<CashCut> cashCuts() {
        List<CashCut> cuts = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(CUT_QUERY + " ORDER BY id DESC", null)) {
            while (c.moveToNext()) cuts.add(readCashCut(c));
        }
        return cuts;
    }

    CashCut cashCut(long id) {
        try (Cursor c = getReadableDatabase().rawQuery(CUT_QUERY + " WHERE id = ?", new String[]{Long.toString(id)})) {
            return c.moveToFirst() ? readCashCut(c) : null;
        }
    }

    private static CashCut readCashCut(Cursor cursor) {
        return new CashCut(cursor.getLong(0), cursor.getLong(1), cursor.getLong(2), cursor.getLong(3),
            cursor.getLong(4), cursor.getString(5));
    }

    private void movement(SQLiteDatabase db, String type, Product p, long quantity, long date,
                          Long sale, Long total, Long cost) {
        ContentValues values = new ContentValues();
        values.put("type", type);
        values.put("name", p.name());
        values.put("bulk", p.bulk());
        values.put("quantity", quantity);
        values.put("date", date);
        values.put("sale", sale);
        values.put("total", total);
        values.put("cost", cost);
        if (sale != null) values.put("product_id", p.id());
        db.insertOrThrow("movements", null, values);
    }

    List<Movement> movements() {
        return movements(null, null);
    }

    List<Movement> movements(long fromInclusive, long toExclusive) {
        return movements("date >= ? AND date < ?",
            new String[]{Long.toString(fromInclusive), Long.toString(toExclusive)});
    }

    private List<Movement> movements(String selection, String[] args) {
        List<Movement> movements = new ArrayList<>();
        String[] columns = {"type", "name", "bulk", "quantity", "date", "sale", "total", "cost"};
        try (Cursor c = getReadableDatabase().query("movements", columns, selection, args, null, null, "id DESC")) {
            while (c.moveToNext()) movements.add(new Movement(c.getString(0), c.getString(1), c.getInt(2) != 0,
                c.getLong(3), c.getLong(4), nullableLong(c, 5), nullableLong(c, 6), nullableLong(c, 7)));
        }
        return movements;
    }
}
