package mx.puntoventa;

import android.content.Context;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.zip.ZipOutputStream;

final class CashCutArchive {
    private CashCutArchive() {}

    static SimpleDateFormat dates(Store.CashCut cut, String pattern) {
        SimpleDateFormat dates = new SimpleDateFormat(pattern, Locale.ROOT);
        dates.setTimeZone(TimeZone.getTimeZone(cut.zone()));
        return dates;
    }

    static String name(Store.CashCut cut) {
        SimpleDateFormat dates = dates(cut, "yyyy-MM-dd");
        return "Corte_" + dates.format(new Date(cut.start())) + "_a_" + dates.format(new Date(cut.date()))
            + "_" + cut.id() + ".xlsx";
    }

    static synchronized File ensure(Context context, Store store, Store.CashCut cut) throws IOException {
        if (!cut.equals(store.cashCut(cut.id()))) throw new IOException("El historial de caja cambió.");
        File history = new File(context.getFilesDir(), "cash-cuts");
        String key = store.archiveKey();
        if (!key.isEmpty()) history = new File(history, key);
        if (!history.isDirectory() && !history.mkdirs()) throw new IOException("No se puede abrir el historial");
        File archive = new File(history, name(cut));
        if (archive.isFile() && archive.length() > 0) return archive;
        File temporary = new File(history, archive.getName() + ".tmp");
        try {
            try (FileOutputStream output = new FileOutputStream(temporary);
                 ZipOutputStream zip = new ZipOutputStream(output)) {
                ExcelReport.writeCashCut(zip, cut, store.cashEntriesForCut(cut.id()));
                zip.finish();
                output.getFD().sync();
            }
            if (!temporary.renameTo(archive)) throw new IOException("No se pudo archivar el corte");
            return archive;
        } finally {
            if (temporary.exists()) temporary.delete();
        }
    }
}
