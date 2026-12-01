package mx.puntoventa;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

final class ExcelReport {
    static final String MIME_TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final String SHEET_NS = "http://schemas.openxmlformats.org/spreadsheetml/2006/main";
    private static final String PACKAGE_RELS = "http://schemas.openxmlformats.org/package/2006/relationships";
    private static final String DOCUMENT_RELS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    private static final String XML = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>";

    private ExcelReport() {}

    static void write(ZipOutputStream zip, List<Store.Movement> movements) throws IOException {
        writeWorkbook(zip, "Movimientos", "Ventas");
        writeSheet(zip, 1, new String[]{"Fecha y hora", "Movimiento", "Producto", "Unidad",
            "Cambio de existencia", "Venta", "Importe (MXN)", "Ganancia bruta (MXN)"},
            new int[]{23, 29, 32, 12, 24, 11, 17, 23}, rows -> {
                SimpleDateFormat dates = reportDates();
                for (Store.Movement movement : movements) {
                    rows.add(dates.format(new Date(movement.date())), movement.type(), movement.name(),
                        unit(movement.bulk()), BigDecimal.valueOf(movement.quantity(), 3), movement.sale(),
                        money(movement.total()), profit(movement.total(), movement.cost()));
                }
            });
        writeSheet(zip, 2, new String[]{"Venta", "Fecha y hora", "Producto", "Unidad", "Cantidad",
            "Costo (MXN)", "Importe (MXN)", "Ganancia bruta (MXN)", "Movimiento"},
            new int[]{11, 23, 32, 12, 13, 16, 16, 23, 23}, rows -> {
                SimpleDateFormat dates = reportDates();
                for (Store.Movement movement : movements) {
                    if (movement.sale() == null) continue;
                    rows.add(movement.sale(), dates.format(new Date(movement.date())), movement.name(),
                        unit(movement.bulk()), BigDecimal.valueOf(-movement.quantity(), 3),
                        money(movement.cost()), money(movement.total()), profit(movement.total(), movement.cost()),
                        movement.type());
                }
            });
    }

    static void writeCashCut(ZipOutputStream zip, Store.CashCut cut, List<Store.CashEntry> entries) throws IOException {
        writeWorkbook(zip, "Resumen", "Movimientos");
        SimpleDateFormat dates = CashCutArchive.dates(cut, "yyyy-MM-dd HH:mm:ss");
        long incoming = 0;
        long outgoing = 0;
        for (Store.CashEntry entry : entries) {
            if (entry.amount() >= 0) incoming += entry.amount();
            else outgoing -= entry.amount();
        }
        long received = incoming;
        long withdrawn = outgoing;
        writeSheet(zip, 1, new String[]{"Concepto", "Valor"}, new int[]{30, 26}, rows -> {
            rows.add("Número de corte", cut.id());
            rows.add("Inicio del período", dates.format(new Date(cut.start())));
            rows.add("Fin del período", dates.format(new Date(cut.date())));
            rows.add("Zona horaria", cut.zone());
            rows.add("Saldo inicial (MXN)", money(cut.expected() - received + withdrawn));
            rows.add("Entradas (MXN)", money(received));
            rows.add("Salidas (MXN)", money(withdrawn));
            rows.add("Saldo esperado (MXN)", money(cut.expected()));
            rows.add("Efectivo contado (MXN)", money(cut.counted()));
            rows.add("Diferencia (MXN)", money(cut.counted() - cut.expected()));
        });
        writeSheet(zip, 2, new String[]{"Fecha y hora", "Concepto", "Descripción", "Entrada (MXN)", "Salida (MXN)"},
            new int[]{25, 32, 40, 18, 18}, rows -> {
                for (Store.CashEntry entry : entries) {
                    rows.add(dates.format(new Date(entry.date())), entry.concept(), entry.description(),
                        entry.amount() >= 0 ? money(entry.amount()) : null,
                        entry.amount() < 0 ? money(-entry.amount()) : null);
                }
            });
    }

    static void writeInventory(ZipOutputStream zip, Store.Inventory inventory) throws IOException {
        writeWorkbook(zip, "Inventario", "Productos retirados");
        String[] headers = {"Producto", "Descripción", "Código de barras", "Unidad", "Existencia",
            "Precio de compra (MXN)", "Precio de venta (MXN)", "Ganancia bruta unitaria (MXN)", "Valor al costo (MXN)"};
        int[] widths = {32, 38, 23, 12, 13, 24, 24, 31, 23};
        writeSheet(zip, 1, headers, widths, rows -> {
            for (Store.Product product : inventory.active()) rows.add(inventoryRow(product));
        });
        String[] retiredHeaders = java.util.Arrays.copyOf(headers, headers.length + 1);
        retiredHeaders[4] = "Existencia al retirar";
        retiredHeaders[headers.length] = "Fecha y hora de retiro";
        int[] retiredWidths = java.util.Arrays.copyOf(widths, widths.length + 1);
        retiredWidths[4] = 21;
        retiredWidths[widths.length] = 24;
        writeSheet(zip, 2, retiredHeaders, retiredWidths, rows -> {
            SimpleDateFormat dates = reportDates();
            for (Store.RetiredProduct item : inventory.retired()) {
                Object[] values = java.util.Arrays.copyOf(inventoryRow(item.product()), retiredHeaders.length);
                values[headers.length] = dates.format(new Date(item.date()));
                rows.add(values);
            }
        });
    }

    private static Object[] inventoryRow(Store.Product product) {
        Long purchase = product.purchasePrice();
        return new Object[]{product.name(), product.description(), product.barcode(), unit(product.bulk()),
            BigDecimal.valueOf(product.stock(), 3), money(purchase), money(product.price()),
            profit(product.price(), purchase),
            purchase == null ? null : money(Store.subtotal(purchase, product.stock()))};
    }

    private static SimpleDateFormat reportDates() {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT);
    }

    private static String unit(boolean bulk) {
        return bulk ? "kg" : "pieza";
    }

    private static BigDecimal profit(Long total, Long cost) {
        return total == null || cost == null ? null : money(total).subtract(money(cost));
    }

    private static void writeWorkbook(ZipOutputStream zip, String... sheetNames) throws IOException {
        StringBuilder types = new StringBuilder("""
            <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
              <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
              <Default Extension="xml" ContentType="application/xml"/>
              <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
            """);
        StringBuilder sheets = new StringBuilder();
        StringBuilder relationships = new StringBuilder("<Relationships xmlns=\"")
            .append(PACKAGE_RELS).append("\">");
        for (int i = 0; i < sheetNames.length; i++) {
            int id = i + 1;
            String part = "worksheets/sheet" + id + ".xml";
            types.append("<Override PartName=\"/xl/").append(part)
                .append("\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>");
            sheets.append("<sheet name=\"").append(sheetNames[i]).append("\" sheetId=\"").append(id)
                .append("\" r:id=\"rId").append(id).append("\"/>");
            relationships.append(relationship(id, "worksheet", part));
        }
        entry(zip, "[Content_Types].xml", types.append("</Types>").toString());
        entry(zip, "_rels/.rels", "<Relationships xmlns=\"" + PACKAGE_RELS + "\">"
            + relationship(1, "officeDocument", "xl/workbook.xml") + "</Relationships>");
        entry(zip, "xl/workbook.xml", "<workbook xmlns=\"" + SHEET_NS + "\" xmlns:r=\"" + DOCUMENT_RELS
            + "\"><bookViews><workbookView/></bookViews><sheets>" + sheets + "</sheets></workbook>");
        entry(zip, "xl/_rels/workbook.xml.rels", relationships.append("</Relationships>").toString());
    }

    private static String relationship(int id, String type, String target) {
        return "<Relationship Id=\"rId" + id + "\" Type=\"" + DOCUMENT_RELS + "/" + type
            + "\" Target=\"" + target + "\"/>";
    }

    private static void entry(ZipOutputStream zip, String name, String xml) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write((XML + xml).getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private interface SheetRows {
        void write(Rows rows) throws IOException;
    }

    private static final class Rows {
        final BufferedWriter writer;
        int count;

        Rows(BufferedWriter writer) {
            this.writer = writer;
        }

        void add(Object... cells) throws IOException {
            writeRow(writer, ++count, cells);
        }
    }

    private static void writeSheet(ZipOutputStream zip, int index, String[] headers, int[] widths,
                                   SheetRows content) throws IOException {
        zip.putNextEntry(new ZipEntry("xl/worksheets/sheet" + index + ".xml"));
        BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(zip, StandardCharsets.UTF_8));
        writer.write(XML + "<worksheet xmlns=\"" + SHEET_NS + "\">"
            + "<sheetViews><sheetView workbookViewId=\"0\"><pane ySplit=\"1\" topLeftCell=\"A2\""
            + " activePane=\"bottomLeft\" state=\"frozen\"/></sheetView></sheetViews><cols>");
        for (int i = 0; i < widths.length; i++) {
            int column = i + 1;
            writer.write("<col min=\"" + column + "\" max=\"" + column + "\" width=\"" + widths[i]
                + "\" customWidth=\"1\"/>");
        }
        writer.write("</cols><sheetData>");
        Rows rows = new Rows(writer);
        rows.add((Object[]) headers);
        content.write(rows);
        writer.write("</sheetData><autoFilter ref=\"A1:" + (char) ('A' + headers.length - 1) + rows.count
            + "\"/></worksheet>");
        writer.flush();
        zip.closeEntry();
    }

    private static BigDecimal money(Long cents) {
        return cents == null ? null : BigDecimal.valueOf(cents, 2);
    }

    private static void writeRow(BufferedWriter writer, int row, Object... cells) throws IOException {
        writer.write("<row r=\"" + row + "\">");
        for (int i = 0; i < cells.length; i++) {
            Object value = cells[i];
            if (value == null) continue;
            String position = String.valueOf((char) ('A' + i)) + row;
            if (value instanceof Number) {
                writer.write("<c r=\"" + position + "\"><v>" + value + "</v></c>");
            } else {
                writer.write("<c r=\"" + position + "\" t=\"inlineStr\"><is><t xml:space=\"preserve\">"
                    + xmlText(value.toString()) + "</t></is></c>");
            }
        }
        writer.write("</row>");
    }

    private static String xmlText(String text) {
        // Excel reserves _xHHHH_ in cell strings. Escape a literal occurrence.
        text = text.replaceAll("_(x[0-9A-Fa-f]{4}_)", "_x005F_$1");
        StringBuilder escaped = new StringBuilder(text.length());
        for (int i = 0; i < text.length();) {
            int code = text.codePointAt(i);
            i += Character.charCount(code);
            switch (code) {
                case '&' -> escaped.append("&amp;");
                case '<' -> escaped.append("&lt;");
                case '>' -> escaped.append("&gt;");
                default -> {
                    if (code == '\t' || code == '\n' || code == '\r' || (code >= 0x20 && code <= 0xd7ff)
                            || (code >= 0xe000 && code <= 0xfffd) || code >= 0x10000) {
                        escaped.appendCodePoint(code);
                    }
                }
            }
        }
        return escaped.toString();
    }
}
