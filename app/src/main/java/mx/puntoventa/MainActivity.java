package mx.puntoventa;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.database.sqlite.SQLiteException;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ArrayAdapter;
import android.widget.AdapterView;
import android.widget.FrameLayout;
import android.widget.Spinner;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.text.DateFormat;
import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public final class MainActivity extends Activity {
    private static final int INK = 0xfff2f1f8, MUTED = 0xffb7bacc, ACCENT = 0xffc6bfff;
    private static final int BACKGROUND = 0xff1a1d27, BORDER = 0xff3c4356;
    private static final int WARNING = 0xffffda7e;
    private static final int PROFIT = 0xff8ce0b2, LOSS = 0xffffaab4;
    private static final int PHOTO = 10, SCAN = 11, CAMERA_PERMISSION = 12, EXPORT = 13, EXPORT_INVENTORY = 14, EXPORT_CATALOG = 15, EXPORT_CASH_CUT = 16, EXPORT_BACKUP = 17, IMPORT_BACKUP = 18;
    private static final String[] PAGES = {"Inventario", "Venta", "Movimientos", "Notificaciones", "Caja", "Respaldo"};
    private final Map<Long, Long> cart = new LinkedHashMap<>();
    private Map<Long, Integer> alerts;
    private long activeTicket;
    private final NumberFormat currency = NumberFormat.getCurrencyInstance(new Locale("es", "MX"));
    private Store store;
    private LinearLayout root, body, results;
    private ScrollView scroll;
    private FrameLayout screen;
    private FrameLayout drawer;
    private View drawerTrigger;
    private String renderedPage;
    private String page = "Inventario";
    private String query = "";
    private long editingId;
    private String image;
    private AlertDialog editor;
    private Button newProductButton;
    private EditText barcodeInput;
    private ImageView imagePreview;
    private Button cropPhotoButton;
    private long[] exportRange;
    private boolean cutArchivesChecked;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        store = new Store(this);
        activeTicket = getPreferences(MODE_PRIVATE).getLong("ticket", 0);
        if (state != null) {
            page = state.getString("page", "Inventario");
            query = state.getString("query", "");
            exportRange = state.getLongArray("exportRange");
        }
        render();
        if (state != null) restoreScroll(state.getInt("scrollY"));
        if (state != null && state.containsKey("editId")) {
            long id = state.getLong("editId");
            Store.Product product = id == 0 ? null : store.product(id);
            if (id == 0 || product != null) openEditor(product, state);
        }
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("page", page);
        out.putString("query", query);
        if (scroll != null) out.putInt("scrollY", scroll.getScrollY());
        if (exportRange != null) out.putLongArray("exportRange", exportRange);
        if (editorState != null) editorState.save(out);
    }

    private int dp(float input) { return Math.round(input * getResources().getDisplayMetrics().density); }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout row() {
        LinearLayout layout = new LinearLayout(this);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    private void padding(View view, int x, int y) { view.setPadding(dp(x), dp(y), dp(x), dp(y)); }

    private GradientDrawable surface(int from, int to, int radius, int border) {
        GradientDrawable shape = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{from, to});
        shape.setCornerRadius(dp(radius));
        if (border != Color.TRANSPARENT) shape.setStroke(dp(1), border);
        return shape;
    }

    private TextView label(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private Button button(String text, boolean primary, Runnable action) {
        Button button = button(text, primary);
        button.setOnClickListener(view -> action.run());
        return button;
    }

    private Button button(String text, boolean primary) {
        Button button = new Button(this);
        int[] disabled = {-android.R.attr.state_enabled};
        button.setText(text);
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setTextColor(new ColorStateList(new int[][]{disabled, {}},
            new int[]{0xff989db0, primary ? 0xff24203a : INK}));
        button.setStateListAnimator(null);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setMinHeight(dp(44));
        button.setMinimumHeight(dp(44));
        padding(button, 12, 8);
        StateListDrawable surfaces = new StateListDrawable();
        surfaces.addState(disabled, surface(0xff2d3140, 0xff292d39, 12, BORDER));
        surfaces.addState(new int[]{}, primary
            ? surface(0xffded9ff, 0xffb9b0fa, 12, 0xffe2ddff)
            : surface(0xff303547, 0xff272d3c, 12, BORDER));
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(primary ? 0x302c215f : 0x31c6bfff),
            surfaces, null));
        return button;
    }

    private void weighted(LinearLayout row, View child) {
        row.addView(child, new LinearLayout.LayoutParams(0, -2, 1));
    }

    private void section(LinearLayout parent, String text) {
        TextView heading = label(text, 18, INK, true);
        padding(heading, 0, 8);
        parent.addView(heading);
    }

    private void gap(LinearLayout parent, int size) {
        boolean vertical = parent.getOrientation() == LinearLayout.VERTICAL;
        parent.addView(new View(this), vertical ? 0 : dp(size), vertical ? dp(size) : 0);
    }

    private LinearLayout card(LinearLayout parent) {
        LinearLayout card = column();
        padding(card, 16, 14);
        card.setBackground(surface(0xff282d3b, 0xff222733, 18, BORDER));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(12);
        parent.addView(card, params);
        return card;
    }

    private void render() {
        alerts = store.stockAlerts();
        int position = scroll != null && page.equals(renderedPage) ? scroll.getScrollY() : 0;
        renderedPage = page;
        newProductButton = null;
        root = column();
        root.setBackground(surface(0xff222735, BACKGROUND, 0, Color.TRANSPARENT));
        root.setFocusableInTouchMode(true);
        drawer = null;
        drawerTrigger = null;
        screen = new FrameLayout(this);
        screen.addView(root, new FrameLayout.LayoutParams(-1, -1));
        setContentView(screen);
        root.addView(appBar());

        scroll = new ScrollView(this) {
            @Override public void fling(int velocityY) {
                super.fling(Math.round(velocityY * 0.86f));
            }
        };
        scroll.setFillViewport(true);
        scroll.setSmoothScrollingEnabled(true);
        scroll.setVerticalScrollBarEnabled(false);
        body = column();
        padding(body, 16, 16);
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        switch (page) {
            case "Inventario" -> {
                List<Store.Product> products = store.products();
                hero("Inventario", products.size() == 1 ? "1 producto" : products.size() + " productos",
                    this::chooseInventoryExport);
                body.addView(button("Exportar como catálogo", false, this::chooseCatalogExport));
                gap(body, 10);
                renderCatalog(false, products);
            }
            case "Venta" -> renderSale();
            case "Caja" -> renderCash();
            case "Respaldo" -> renderBackup();
            case "Notificaciones" -> renderNotifications();
            default -> renderHistory();
        }
        root.requestFocus();
        restoreScroll(position);
    }

    private void restoreScroll(int position) {
        if (position <= 0) return;
        ScrollView target = scroll;
        if (target.isLaidOut()) {
            target.scrollTo(0, position);
            return;
        }
        target.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View view, int left, int top, int right, int bottom,
                                                 int oldLeft, int oldTop, int oldRight, int oldBottom) {
                target.removeOnLayoutChangeListener(this);
                target.scrollTo(0, position);
            }
        });
    }

    private LinearLayout appBar() {
        LinearLayout header = row();
        padding(header, 16, 5);
        header.setBackgroundColor(0xff202431);
        ImageButton menu = new ImageButton(this);
        menu.setImageResource(R.drawable.ic_menu);
        menu.setScaleType(ImageView.ScaleType.CENTER);
        menu.setContentDescription("Abrir menú");
        menu.setStateListAnimator(null);
        menu.setBackground(new RippleDrawable(ColorStateList.valueOf(0x34c6bfff),
            surface(0xff313649, 0xff252a38, 14, BORDER), null));
        menu.setOnClickListener(this::showDrawer);
        header.addView(menu, new LinearLayout.LayoutParams(dp(48), dp(48)));
        gap(header, 12);
        TextView brand = label("Punto de venta", 16, INK, true);
        brand.setLetterSpacing(0.015f);
        weighted(header, brand);
        return header;
    }

    private void showDrawer(View anchor) {
        if (drawer != null) return;
        drawerTrigger = anchor;
        drawer = new FrameLayout(this);
        drawer.setBackgroundColor(0x99000000);
        drawer.setOnClickListener(view -> closeDrawer());
        drawer.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        root.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        screen.addView(drawer, new FrameLayout.LayoutParams(-1, -1));

        ScrollView panel = new ScrollView(this);
        panel.setFillViewport(true);
        panel.setClickable(true);
        panel.setBackground(surface(0xff303649, BACKGROUND, 0, BORDER));
        int width = Math.min(dp(312), Math.max(dp(1), screen.getWidth() - dp(40)));
        drawer.addView(panel, new FrameLayout.LayoutParams(width, -1, Gravity.LEFT));
        LinearLayout entries = column();
        padding(entries, 16, 16);
        panel.addView(entries);
        LinearLayout heading = row();
        weighted(heading, label("Punto de venta", 21, INK, true));
        Button close = button("×", false, this::closeDrawer);
        close.setTextSize(21);
        close.setContentDescription("Cerrar menú");
        close.setFocusableInTouchMode(true);
        heading.addView(close, new LinearLayout.LayoutParams(dp(48), dp(48)));
        entries.addView(heading);
        gap(entries, 25);

        int[] icons = {R.drawable.ic_inventory, R.drawable.ic_sales, R.drawable.ic_movements,
            R.drawable.ic_bell, R.drawable.ic_cash, R.drawable.ic_backup};
        for (int i = 0; i < PAGES.length; i++) {
            String destination = PAGES[i];
            String title = "Venta".equals(destination) ? "Ventas" : destination;
            boolean selected = page.equals(destination);
            Button item = button(title, selected, () -> {
                closeDrawer();
                if (!page.equals(destination)) {
                    page = destination;
                    query = "";
                    render();
                }
            });
            item.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            item.setCompoundDrawablesRelativeWithIntrinsicBounds(icons[i], 0, 0, 0);
            item.setCompoundDrawablePadding(dp(14));
            item.setCompoundDrawableTintList(ColorStateList.valueOf(selected ? 0xff30274e : ACCENT));
            item.setSelected(selected);
            item.setTextSize(16);
            if ("Notificaciones".equals(destination)) {
                LinearLayout notification = row();
                weighted(notification, item);
                if (alerts.containsValue(1)) notification.addView(warningIcon(WARNING, "Existencias por terminarse"));
                if (alerts.containsValue(2)) notification.addView(warningIcon(LOSS, "Sin existencias"));
                entries.addView(notification);
                if (alerts.containsValue(1)) entries.addView(label("Existencias por terminarse", 13, WARNING, true));
                if (alerts.containsValue(2)) entries.addView(label("Sin existencias", 13, LOSS, true));
            } else {
                entries.addView(item, new LinearLayout.LayoutParams(-1, -2));
            }
            gap(entries, 8);
        }
        close.requestFocus();
        panel.setTranslationX(-width);
        panel.animate().translationX(0).setDuration(220).start();
    }

    private void closeDrawer() {
        if (drawer == null) return;
        screen.removeView(drawer);
        drawer = null;
        root.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        drawerTrigger.requestFocus();
        drawerTrigger = null;
    }

    @Override public void onBackPressed() {
        if (drawer != null) closeDrawer();
        else super.onBackPressed();
    }

    private void hero(String title, String summary, Runnable export) {
        LinearLayout panel = column();
        Drawable decoration = getDrawable(R.drawable.header_trace);
        panel.setBackground(new LayerDrawable(new Drawable[]{
            surface(0xff303749, 0xff262a3c, 20, 0xff484e66), decoration}));
        padding(panel, 17, 15);
        TextView heading = label(title, 30, INK, true);
        heading.setLetterSpacing(-0.032f);
        heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        panel.addView(heading);
        if (summary != null) panel.addView(label(summary, 14, MUTED, false));
        if (export != null) {
            gap(panel, 10);
            panel.addView(button("Exportar Excel", false, export), new LinearLayout.LayoutParams(-2, -2));
        }
        body.addView(panel);
        gap(body, 14);
    }

    private void renderCatalog(boolean sale, List<Store.Product> products) {
        LinearLayout actions = row();
        if (!sale) {
            newProductButton = button("Nuevo producto", true, () -> openEditor(null, null));
            newProductButton.setEnabled(editor == null);
            weighted(actions, newProductButton);
            gap(actions, 8);
        }
        weighted(actions, button("Escanear código", sale, this::scan));
        body.addView(actions);
        gap(body, 10);
        EditText search = field("Buscar por nombre o código", query, InputType.TYPE_CLASS_TEXT);
        search.setSingleLine(true);
        search.setTextSize(15);
        search.setEllipsize(TextUtils.TruncateAt.END);
        search.setBackground(surface(0xff222735, 0xff202431, 12, BORDER));
        search.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_search, 0, 0, 0);
        search.setCompoundDrawablePadding(dp(9));
        padding(search, 12, 8);
        body.addView(search);
        gap(body, 12);
        results = column();
        body.addView(results);
        watch(search, () -> {
            query = search.getText().toString();
            showProducts(sale, products);
        });
        showProducts(sale, products);
    }

    private void showProducts(boolean sale, List<Store.Product> products) {
        results.removeAllViews();
        String filter = query.trim().toLowerCase(Locale.ROOT);
        for (Store.Product product : products) {
            if (!product.name().toLowerCase(Locale.ROOT).contains(filter)
                    && (product.barcode() == null || !product.barcode().toLowerCase(Locale.ROOT).contains(filter))) continue;
            LinearLayout card = card(results);
            LinearLayout info = row();
            if (product.image() != null) {
                ImageView photo = new ImageView(this);
                displayImage(photo, product.image(), 4);
                photo.setContentDescription("Foto de " + product.name());
                photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
                photo.setBackground(surface(BACKGROUND, BACKGROUND, 10, Color.TRANSPARENT));
                photo.setClipToOutline(true);
                LinearLayout.LayoutParams dimensions = new LinearLayout.LayoutParams(dp(68), dp(68));
                dimensions.rightMargin = dp(12);
                info.addView(photo, dimensions);
            }
            LinearLayout details = column();
            details.addView(label(product.name(), 17, productNameColor(product), true));
            details.addView(label(money(product.price()) + (product.bulk() ? " / kg" : " / pieza")
                + " · " + amount(product.stock(), product.bulk()) + " disponibles", 14, MUTED, false));
            if (!sale && product.purchasePrice() != null) {
                TextView profit = label("", 14, MUTED, true);
                showProfit(profit, product.purchasePrice(), product.price(), product.bulk());
                details.addView(profit);
            }
            if (!product.description().isEmpty()) details.addView(label(product.description(), 14, MUTED, false));
            if (product.barcode() != null) details.addView(label(product.barcode(), 12, MUTED, false));
            weighted(info, details);
            card.addView(info);
            LinearLayout actions = row();
            if (sale) {
                Button add = button("Agregar", true, () -> addToCart(product));
                add.setEnabled(product.stock() - cartQuantity(product.id()) >= (product.bulk() ? 1 : 1000));
                weighted(actions, add);
            } else {
                weighted(actions, button("Editar", false, () -> openEditor(product, null)));
                gap(actions, 8);
                weighted(actions, button("Ajustar existencia", false, () -> adjust(product)));
            }
            gap(card, 12);
            card.addView(actions);
        }
        if (results.getChildCount() == 0) {
            TextView empty = label(filter.isEmpty() ? "Aún no hay productos." : "No se encontraron productos.", 15, MUTED, false);
            card(results).addView(empty);
        }
    }

    private void renderSale() {
        List<Store.Ticket> tickets = store.tickets();
        boolean exists = false;
        for (Store.Ticket ticket : tickets) if (ticket.id() == activeTicket) exists = true;
        if (!exists) {
            if (tickets.isEmpty()) {
                selectTicket(store.createTicket());
                tickets = store.tickets();
            } else {
                selectTicket(tickets.get(0).id());
            }
        }
        cart.clear();
        cart.putAll(store.ticketLines(activeTicket));
        hero("Ventas", "Ticket #" + activeTicket, null);
        LinearLayout ticketActions = row();
        List<Store.Ticket> options = tickets;
        weighted(ticketActions, button("Tickets (" + options.size() + ")", false, () -> chooseTicket(options)));
        gap(ticketActions, 8);
        weighted(ticketActions, button("Nuevo ticket", false, () -> {
            selectTicket(store.createTicket());
            render();
        }));
        body.addView(ticketActions);
        section(body, "Venta actual");
        long total = 0;
        if (cart.isEmpty()) {
            card(body).addView(label("El ticket está vacío.", 14, MUTED, false));
        } else {
            for (Map.Entry<Long, Long> line : cart.entrySet()) {
                Store.Product product = store.product(line.getKey());
                if (product == null) continue;
                long subtotal = Store.subtotal(product.price(), line.getValue());
                total += subtotal;
                renderSaleItem(product, line.getValue(), subtotal);
            }
        }
        if (tickets.size() > 1 || !cart.isEmpty()) {
            body.addView(button("Descartar ticket", false, this::confirmDiscardTicket));
        }
        section(body, "Productos");
        renderCatalog(true, store.products());
        LinearLayout checkout = row();
        padding(checkout, 16, 10);
        checkout.setBackground(surface(0xff2d3244, BACKGROUND, 0, BORDER));
        weighted(checkout, label("Total  " + money(total), 19, INK, true));
        Button pay = button("Registrar venta", true, this::confirmSale);
        pay.setEnabled(!cart.isEmpty());
        checkout.addView(pay);
        root.addView(checkout);
    }

    private void renderSaleItem(Store.Product product, long quantity, long subtotal) {
        LinearLayout item = card(body);
        item.addView(label(product.name(), 16, productNameColor(product), true));
        item.addView(label(amount(quantity, product.bulk()) + " · " + money(subtotal), 14, MUTED, false));
        gap(item, 8);
        LinearLayout controls = row();
        Button down = button("↓", false, () -> updateCart(product, Math.max(0, quantity - 1000)));
        down.setContentDescription("Restar uno de " + product.name());
        controls.addView(down, new LinearLayout.LayoutParams(dp(46), -2));
        gap(controls, 8);
        Button up = button("↑", false, () -> updateCart(product, quantity + 1000));
        up.setContentDescription("Sumar uno de " + product.name());
        up.setEnabled(quantity + 1000 <= product.stock());
        controls.addView(up, new LinearLayout.LayoutParams(dp(46), -2));
        gap(controls, 8);
        weighted(controls, button("Cambiar", false, () -> askQuantity(product, true)));
        if (product.stock() < quantity) item.addView(label("Revisa la existencia antes de cobrar.", 13, LOSS, true));
        item.addView(controls);
    }

    private void chooseTicket(List<Store.Ticket> tickets) {
        String[] choices = new String[tickets.size()];
        int current = 0;
        for (int i = 0; i < tickets.size(); i++) {
            Store.Ticket ticket = tickets.get(i);
            choices[i] = "Ticket #" + ticket.id() + " · " + ticket.lines()
                + (ticket.lines() == 1 ? " producto" : " productos");
            if (ticket.id() == activeTicket) current = i;
        }
        new AlertDialog.Builder(this).setTitle("Tickets guardados").setSingleChoiceItems(choices, current, (d, i) -> {
            selectTicket(tickets.get(i).id());
            d.dismiss();
            scroll.scrollTo(0, 0);
            render();
        }).setNegativeButton("Cerrar", null).show();
    }

    private void selectTicket(long id) {
        activeTicket = id;
        getPreferences(MODE_PRIVATE).edit().putLong("ticket", id).apply();
    }

    private void confirmDiscardTicket() {
        long ticket = activeTicket;
        new AlertDialog.Builder(this).setTitle("Descartar ticket #" + ticket)
            .setMessage("Se eliminarán los productos guardados en este ticket.")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Descartar", (d, w) -> {
                store.discardTicket(ticket);
                selectTicket(0);
                render();
            }).show();
    }

    private long cartQuantity(long productId) {
        Long quantity = cart.get(productId);
        return quantity == null ? 0 : quantity;
    }

    private void addToCart(Store.Product product) {
        if (product.bulk()) askQuantity(product, false);
        else updateCart(product, cartQuantity(product.id()) + 1000);
    }

    private void askQuantity(Store.Product product, boolean replace) {
        long previous = cartQuantity(product.id());
        EditText quantity = field(product.bulk() ? "Cantidad en kg" : "Cantidad en piezas",
            replace ? quantityText(previous) : "", numberType(product.bulk(), false));
        inputDialog(product.name(), quantity, "Aceptar", () -> {
            long entered = parseQuantity(quantity, product.bulk(), false);
            if (!replace && entered == 0) throw new IllegalArgumentException("La cantidad debe ser mayor que cero.");
            long next = replace ? entered : previous + entered;
            if (next > previous && next > product.stock()) throw new IllegalArgumentException("Existencia insuficiente.");
            long difference = next - previous;
            if (difference == 0) return;
            String changes = difference > 0 ? "Se agregarán " : "Se quitarán ";
            String quantityChange = product.bulk() ? quantityText(Math.abs(difference)) + " kg"
                : quantityText(Math.abs(difference)) + (Math.abs(difference) == 1000 ? " pieza" : " piezas");
            new AlertDialog.Builder(this).setTitle("Actualizar ticket #" + activeTicket)
                .setMessage(changes + quantityChange + " de " + product.name() + ".")
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Confirmar", (dialog, action) -> updateCart(product, next))
                .show();
        });
    }

    private void updateCart(Store.Product product, long newQuantity) {
        try {
            store.setTicketQuantity(activeTicket, product.id(), newQuantity);
            render();
        } catch (IllegalArgumentException ex) {
            toast(ex.getMessage());
        } catch (SQLiteException ex) {
            toast("No se pudo actualizar el ticket.");
        }
    }

    private void confirmSale() {
        long ticket = activeTicket;
        Map<Long, Long> review = new LinkedHashMap<>(cart);
        new AlertDialog.Builder(this).setTitle("Registrar venta")
            .setMessage("Se descontarán los productos del ticket #" + ticket + " y la venta se registrará como entrada de Caja.")
            .setNegativeButton("Cancelar", null).setPositiveButton("Confirmar", (d, w) -> {
                try {
                    long id = store.sellTicket(ticket, review);
                    selectTicket(0);
                    render();
                    toast("Venta #" + id + " registrada.");
                } catch (IllegalArgumentException ex) {
                    toast(ex.getMessage());
                    render();
                } catch (SQLiteException | ArithmeticException ex) {
                    toast("No se pudo registrar la venta.");
                }
            }).show();
    }

    private int productNameColor(Store.Product product) {
        Integer severity = alerts.get(product.id());
        return severity == null ? INK : severity == 2 ? LOSS : WARNING;
    }

    private ImageView warningIcon(int color, String description) {
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_warning);
        icon.setImageTintList(ColorStateList.valueOf(color));
        icon.setContentDescription(description);
        icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        icon.setLayoutParams(new LinearLayout.LayoutParams(dp(28), dp(28)));
        return icon;
    }

    private void renderNotifications() {
        hero("Notificaciones", null, null);
        if (alerts.isEmpty()) {
            card(body).addView(label("No hay alertas de existencias.", 14, MUTED, false));
            return;
        }
        List<Store.Product> products = store.products();
        for (int severity : new int[]{2, 1}) {
            if (!alerts.containsValue(severity)) continue;
            String title = severity == 2 ? "Sin existencias" : "Existencias por terminarse";
            int color = severity == 2 ? LOSS : WARNING;
            LinearLayout heading = row();
            heading.addView(warningIcon(color, title));
            gap(heading, 8);
            weighted(heading, label(title, 18, color, true));
            body.addView(heading);
            gap(body, 8);
            for (Store.Product product : products) {
                Integer productSeverity = alerts.get(product.id());
                if (productSeverity == null || productSeverity != severity) continue;
                LinearLayout item = card(body);
                item.addView(label(product.name(), 16, color, true));
                item.addView(label(amount(product.stock(), product.bulk()) + " disponibles", 14, MUTED, false));
                gap(item, 8);
                item.addView(button("Ignorar notificación", false, () -> {
                    store.ignoreStockAlert(product.id(), productSeverity);
                    render();
                }));
            }
        }
    }

    private void renderCash() {
        long balance = store.cashBalance();
        hero("Caja", "Saldo · " + money(balance), null);
        LinearLayout actions = row();
        weighted(actions, button("Nueva entrada", false, () -> cashMovement(true)));
        gap(actions, 8);
        weighted(actions, button("Nueva salida", false, () -> cashMovement(false)));
        body.addView(actions);
        gap(body, 8);
        body.addView(button("Corte de caja", true, () -> cashCut(balance)));
        DateFormat dates = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, new Locale("es", "MX"));
        List<Store.CashCut> cuts = store.cashCuts();
        if (!cutArchivesChecked) {
            cutArchivesChecked = true;
            if (!cuts.isEmpty()) archiveCashCuts(cuts);
        }
        if (!cuts.isEmpty()) {
            section(body, "Historial de cortes");
            for (Store.CashCut cut : cuts) {
                LinearLayout item = card(body);
                SimpleDateFormat period = CashCutArchive.dates(cut, "dd/MM/yyyy HH:mm");
                item.addView(label("Corte #" + cut.id(), 16, INK, true));
                item.addView(label(period.format(new Date(cut.start())) + " a " + period.format(new Date(cut.date())),
                    14, MUTED, false));
                item.addView(label("Esperado · " + money(cut.expected()) + "   Contado · " + money(cut.counted()),
                    14, MUTED, false));
                item.addView(label("Diferencia · " + money(cut.counted() - cut.expected()), 14,
                    cut.counted() == cut.expected() ? MUTED : WARNING, true));
                gap(item, 8);
                item.addView(button("Excel del corte", false, () -> chooseExportAction(
                    CashCutArchive.name(cut), ReportFiles.Kind.CASH_CUT, new long[]{cut.id()})));
            }
        }
        section(body, "Entradas y salidas");
        List<Store.CashEntry> movements = store.cashEntries();
        if (movements.isEmpty()) card(body).addView(label("Aún no hay movimientos de caja.", 14, MUTED, false));
        for (Store.CashEntry entry : movements) {
            LinearLayout item = card(body);
            item.addView(label(entry.concept(), 16, INK, true));
            if (!entry.description().isEmpty()) item.addView(label(entry.description(), 14, MUTED, false));
            boolean incoming = entry.amount() >= 0;
            item.addView(label((incoming ? "Entrada · +" : "Salida · ") + money(entry.amount()), 15,
                incoming ? PROFIT : LOSS, true));
            item.addView(label(dates.format(new Date(entry.date())), 13, MUTED, false));
        }
    }

    private void archiveCashCuts(List<Store.CashCut> cuts) {
        runExport(() -> {
            try (Store archiveStore = new Store(getApplicationContext())) {
                for (Store.CashCut cut : cuts) CashCutArchive.ensure(getApplicationContext(), archiveStore, cut);
            }
        });
    }

    private void cashMovement(boolean incoming) {
        LinearLayout form = column();
        padding(form, 20, 8);
        EditText concept = editorField(form, "Concepto", "", InputType.TYPE_CLASS_TEXT);
        EditText description = editorField(form, "Descripción", "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        EditText amount = editorField(form, "Importe (MXN)", "", numberType(true, false));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(incoming ? "Entrada de caja" : "Salida de caja")
            .setView(form).setNegativeButton("Cancelar", null).setPositiveButton("Registrar", null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            try {
                long cents = parse(amount, 2, false);
                store.recordCash(value(concept), value(description), incoming ? cents : -cents);
                dialog.dismiss();
                render();
            } catch (IllegalArgumentException ex) {
                toast(ex.getMessage());
            } catch (SQLiteException ex) {
                toast("No se pudo registrar el movimiento.");
            }
        });
    }

    private void cashCut(long balance) {
        LinearLayout form = column();
        padding(form, 20, 8);
        form.addView(label("Saldo esperado · " + money(balance), 16, INK, true));
        EditText counted = editorField(form, "Efectivo contado (MXN)", "", numberType(true, false));
        TextView difference = label("", 14, MUTED, false);
        form.addView(difference);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Corte de caja")
            .setView(form).setNegativeButton("Cancelar", null).setPositiveButton("Registrar corte", null).create();
        dialog.show();
        Button confirm = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        Runnable refresh = () -> {
            Long cents = priceOrNull(counted);
            difference.setText(cents == null ? "" : "Diferencia · " + money(cents - balance));
            confirm.setEnabled(cents != null);
        };
        watch(counted, refresh);
        refresh.run();
        confirm.setOnClickListener(view -> {
            try {
                Store.CashCut cut = store.cutCash(balance, parse(counted, 2, false));
                archiveCashCuts(java.util.Collections.singletonList(cut));
                dialog.dismiss();
                render();
                toast("Corte registrado.");
            } catch (IllegalArgumentException ex) {
                toast(ex.getMessage());
            } catch (SQLiteException ex) {
                toast("No se pudo registrar el corte.");
            }
        });
    }

    private void renderHistory() {
        List<Store.Movement> movements = store.movements();
        hero("Movimientos", movements.size() == 1 ? "1 movimiento" : movements.size() + " movimientos",
            this::chooseExportDates);
        DateFormat dates = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, new Locale("es", "MX"));
        HashSet<Long> voided = new HashSet<>();
        HashSet<Long> shownSales = new HashSet<>();
        for (Store.Movement movement : movements) {
            if (Store.REVERSAL.equals(movement.type())) voided.add(movement.sale());
        }
        for (Store.Movement movement : movements) {
            LinearLayout card = card(body);
            String type = movement.type() + (movement.sale() == null ? "" : " #" + movement.sale());
            card.addView(label(type + " · " + movement.name(), 17, INK, true));
            String quantity = (movement.quantity() > 0 ? "+" : "") + amount(movement.quantity(), movement.bulk());
            card.addView(label(quantity + (movement.total() == null ? "" : " · " + money(movement.total())), 15, ACCENT, true));
            card.addView(label(dates.format(new Date(movement.date())), 13, MUTED, false));
            if ("Venta".equals(movement.type()) && movement.sale() != null && shownSales.add(movement.sale())) {
                gap(card, 8);
                if (voided.contains(movement.sale())) {
                    card.addView(label("Venta anulada", 14, LOSS, true));
                } else {
                    card.addView(button("Deshacer venta", false, () -> confirmVoid(movement.sale())));
                }
            }
        }
        if (movements.isEmpty()) card(body).addView(label("Aún no hay movimientos de inventario.", 15, MUTED, false));
    }

    private void confirmVoid(long saleId) {
        List<Store.SaleLine> lines = store.saleLines(saleId);
        LinearLayout form = column();
        padding(form, 20, 10);
        form.addView(label("Se devolverá al inventario", 15, INK, true));
        Map<Long, Long> legacyProducts = new LinkedHashMap<>();
        List<Store.Product> catalog = store.products();
        int requiredSelections = 0;
        boolean canRestore = !lines.isEmpty();
        long total = 0;
        for (Store.SaleLine line : lines) {
            if (line.total() != null) total += line.total();
            gap(form, 10);
            Store.Product product = line.productId() == null ? null : store.product(line.productId());
            String name = product == null ? line.name() : product.name();
            form.addView(label(amount(line.quantity(), line.bulk()) + " · " + name, 15, INK, true));
            if (line.productId() != null) {
                if (product == null || product.bulk() != line.bulk()) {
                    canRestore = false;
                    form.addView(label("El producto fue retirado o su unidad de inventario cambió.", 13, LOSS, false));
                }
                continue;
            }
            requiredSelections++;
            List<Store.Product> compatible = new ArrayList<>();
            List<String> labels = new ArrayList<>();
            labels.add("Selecciona el producto del inventario");
            for (Store.Product candidate : catalog) {
                if (candidate.bulk() != line.bulk()) continue;
                compatible.add(candidate);
                labels.add(candidate.name() + " · " + (candidate.barcode() == null
                    ? "#" + candidate.id() : candidate.barcode()));
            }
            if (compatible.isEmpty()) {
                canRestore = false;
                form.addView(label("No hay productos con esta unidad.", 13, LOSS, false));
                continue;
            }
            form.addView(label("Esta venta anterior requiere identificar el producto.", 13, MUTED, false));
            Spinner picker = new Spinner(this);
            picker.setContentDescription("Producto que recibe " + amount(line.quantity(), line.bulk()) + " de " + line.name());
            ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, labels);
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            picker.setAdapter(adapter);
            form.addView(picker, new LinearLayout.LayoutParams(-1, dp(48)));
            picker.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                    if (position == 0) legacyProducts.remove(line.id());
                    else legacyProducts.put(line.id(), compatible.get(position - 1).id());
                    Runnable refresh = (Runnable) form.getTag();
                    if (refresh != null) refresh.run();
                }
                @Override public void onNothingSelected(AdapterView<?> parent) {}
            });
        }
        gap(form, 12);
        form.addView(label("Importe a revertir · " + money(total), 15, INK, true));
        form.addView(label("La anulación quedará registrada en Movimientos.", 13, MUTED, false));
        ScrollView list = new ScrollView(this);
        list.addView(form);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Deshacer venta #" + saleId)
            .setView(list).setNegativeButton("Cancelar", null).setPositiveButton("Anular venta", null).create();
        dialog.show();
        Button confirm = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        int required = requiredSelections;
        boolean compatible = canRestore;
        Runnable refresh = () -> confirm.setEnabled(compatible && legacyProducts.size() == required);
        form.setTag(refresh);
        refresh.run();
        confirm.setOnClickListener(view -> {
            try {
                store.voidSale(saleId, legacyProducts);
                dialog.dismiss();
                scroll.scrollTo(0, 0);
                render();
                toast("Venta #" + saleId + " anulada.");
            } catch (IllegalArgumentException ex) {
                toast(ex.getMessage());
            } catch (SQLiteException ex) {
                toast("No se pudo anular la venta.");
            }
        });
    }

    private void chooseExportDates() {
        Calendar end = Calendar.getInstance();
        setDay(end, end.get(Calendar.YEAR), end.get(Calendar.MONTH), end.get(Calendar.DAY_OF_MONTH));
        Calendar start = (Calendar) end.clone();
        start.set(Calendar.DAY_OF_MONTH, 1);
        DateFormat dates = DateFormat.getDateInstance(DateFormat.MEDIUM, new Locale("es", "MX"));
        LinearLayout form = column();
        padding(form, 20, 8);
        Button from = button("", false);
        Button to = button("", false);
        form.addView(from);
        form.addView(to);
        TextView note = label("", 14, MUTED, false);
        form.addView(note);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Exportar Excel")
            .setView(form).setNegativeButton("Cancelar", null).setPositiveButton("Continuar", null).create();
        dialog.show();
        Button next = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        Runnable refresh = () -> {
            from.setText("Desde · " + dates.format(start.getTime()));
            to.setText("Hasta · " + dates.format(end.getTime()));
            boolean valid = !start.after(end);
            next.setEnabled(valid);
            note.setText(valid ? "Incluye los movimientos y las ventas de ambos días." :
                "La fecha final debe ser igual o posterior a la inicial.");
            note.setTextColor(valid ? MUTED : LOSS);
        };
        from.setOnClickListener(view -> pickDay(start, refresh));
        to.setOnClickListener(view -> pickDay(end, refresh));
        next.setOnClickListener(view -> {
            SimpleDateFormat fileDate = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
            String fileName = "Punto-de-venta_" + fileDate.format(start.getTime()) + "_a_"
                + fileDate.format(end.getTime()) + ".xlsx";
            Calendar limit = (Calendar) end.clone();
            limit.add(Calendar.DAY_OF_MONTH, 1);
            setDay(limit, limit.get(Calendar.YEAR), limit.get(Calendar.MONTH), limit.get(Calendar.DAY_OF_MONTH));
            long[] range = {start.getTimeInMillis(), limit.getTimeInMillis()};
            dialog.dismiss();
            chooseExportAction(fileName, ReportFiles.Kind.MOVEMENTS, range);
        });
        refresh.run();
    }

    private void chooseInventoryExport() {
        String day = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date());
        chooseExportAction("Inventario_" + day + ".xlsx", ReportFiles.Kind.INVENTORY, null);
    }

    private void chooseCatalogExport() {
        if (store.products().isEmpty()) {
            toast("Agrega productos al inventario para generar el catálogo.");
            return;
        }
        String day = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date());
        chooseExportAction("Catalogo_" + day + ".pdf", ReportFiles.Kind.CATALOG, null);
    }

    private void renderBackup() {
        hero("Respaldo", null, null);
        LinearLayout options = card(body);
        options.addView(button("Exportar inventario y caja", true, () -> {
            String date = new SimpleDateFormat("yyyy-MM-dd_HHmmss", Locale.ROOT).format(new Date());
            chooseExportAction("Punto-de-venta_" + date + ".pdvpack", ReportFiles.Kind.BACKUP, null);
        }));
        gap(options, 8);
        options.addView(button("Importar respaldo", false, this::pickBackup));
    }

    private void pickBackup() {
        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        startInDownloads(pick);
        try {
            startActivityForResult(pick, IMPORT_BACKUP);
        } catch (ActivityNotFoundException ex) {
            toast("No hay un selector de archivos disponible.");
        }
    }

    private void confirmBackupImport(Uri source) {
        new AlertDialog.Builder(this).setTitle("Sobrescribir inventario y caja")
            .setMessage("Se sobrescribirán el inventario y la caja de este dispositivo. También se reemplazarán "
                + "las fotos, las ventas, los movimientos, los cortes y los tickets guardados con los del respaldo.")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Sobrescribir", (dialog, which) -> restoreBackup(source))
            .show();
    }

    private void restoreBackup(Uri source) {
        AlertDialog progress = new AlertDialog.Builder(this).setTitle("Importando respaldo")
            .setMessage("Validando y cargando el inventario y la caja.")
            .setCancelable(false).show();
        new Thread(() -> {
            String failure = null;
            try {
                BackupPack.restore(getApplicationContext(), source);
            } catch (IOException | SQLiteException | SecurityException | IllegalArgumentException ex) {
                failure = "No se pudo importar el respaldo. Revisa el archivo y vuelve a intentarlo.";
            }
            String message = failure;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                progress.dismiss();
                if (message != null) {
                    new AlertDialog.Builder(this).setTitle("Respaldo no importado").setMessage(message)
                        .setPositiveButton("Aceptar", null).show();
                    return;
                }
                selectTicket(0);
                cart.clear();
                cutArchivesChecked = false;
                query = "";
                page = "Inventario";
                render();
                toast("Inventario y caja importados.");
            });
        }, "importar-respaldo").start();
    }

    private void chooseExportAction(String fileName, ReportFiles.Kind kind, long[] range) {
        String format = switch (kind) {
            case CATALOG -> "PDF";
            case BACKUP -> "respaldo";
            default -> "Excel";
        };
        String[] choices = {kind == ReportFiles.Kind.CATALOG ? "Descargar en este dispositivo" :
            "Guardar en este dispositivo (Descargas)", "Compartir por…"};
        new AlertDialog.Builder(this).setTitle("Exportar " + format).setItems(choices, (dialog, option) -> {
            if (option == 1) {
                runExport(() -> {
                    Uri file = ReportFiles.forSharing(getApplicationContext(), fileName, kind, range);
                    runOnUiThread(() -> shareReport(file, kind, format));
                });
            } else if (Build.VERSION.SDK_INT >= 29) {
                runExport(() -> {
                    ReportFiles.saveDownload(getApplicationContext(), fileName, kind, range);
                    runOnUiThread(() -> toast(format + " guardado en Descargas."));
                });
            } else {
                chooseReportFile(fileName, kind, range);
            }
        }).setNegativeButton("Cancelar", null).show();
    }

    private void chooseReportFile(String fileName, ReportFiles.Kind kind, long[] range) {
        Intent destination = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType(kind.mime).putExtra(Intent.EXTRA_TITLE, fileName);
        startInDownloads(destination);
        exportRange = range;
        int request = switch (kind) {
            case CATALOG -> EXPORT_CATALOG;
            case INVENTORY -> EXPORT_INVENTORY;
            case CASH_CUT -> EXPORT_CASH_CUT;
            case BACKUP -> EXPORT_BACKUP;
            default -> EXPORT;
        };
        try {
            startActivityForResult(destination, request);
        } catch (ActivityNotFoundException ex) {
            exportRange = null;
            toast("No hay un selector de archivos disponible.");
        }
    }

    private static void startInDownloads(Intent intent) {
        if (Build.VERSION.SDK_INT >= 26) {
            intent.putExtra(android.provider.DocumentsContract.EXTRA_INITIAL_URI,
                Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADownload"));
        }
    }

    private void shareReport(Uri file, ReportFiles.Kind kind, String format) {
        if (isFinishing() || isDestroyed()) return;
        Intent send = new Intent(Intent.ACTION_SEND).setType(kind.mime)
            .putExtra(Intent.EXTRA_STREAM, file)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(ClipData.newUri(getContentResolver(), format, file));
        try {
            startActivity(Intent.createChooser(send, "Compartir " + format + " por"));
        } catch (ActivityNotFoundException ex) {
            toast("No hay aplicaciones disponibles para compartir el archivo.");
        }
    }

    private static void setDay(Calendar date, int year, int month, int day) {
        date.clear();
        date.set(year, month, day);
    }

    private void pickDay(Calendar day, Runnable refresh) {
        new DatePickerDialog(this, (view, year, month, date) -> {
            setDay(day, year, month, date);
            refresh.run();
        }, day.get(Calendar.YEAR), day.get(Calendar.MONTH), day.get(Calendar.DAY_OF_MONTH)).show();
    }

    private interface ReportTask { void run() throws IOException; }

    private void runExport(ReportTask task) {
        new Thread(() -> {
            try {
                task.run();
            } catch (IOException | SecurityException | SQLiteException | IllegalArgumentException ex) {
                runOnUiThread(() -> toast("No se pudo preparar el archivo."));
            }
        }, "exportar-excel").start();
    }

    private void adjust(Store.Product product) {
        boolean bulk = product.bulk();
        String unit = bulk ? "kg" : "pieza";
        LinearLayout form = column();
        padding(form, 20, 8);
        form.addView(label("Existencia actual · " + amount(product.stock(), bulk), 15, INK, true));
        form.addView(label("Cantidad a sumar o restar (" + (bulk ? "kg" : "piezas") + ")", 14, MUTED, true));
        LinearLayout controls = row();
        EditText change = field("0", "0", numberType(bulk, true));
        change.setSelectAllOnFocus(true);
        change.setGravity(Gravity.CENTER);
        Button down = stockArrow("↓", "Restar 1 " + unit, () -> stepStock(change, bulk, -1000));
        Button up = stockArrow("↑", "Sumar 1 " + unit, () -> stepStock(change, bulk, 1000));
        controls.addView(down);
        weighted(controls, change);
        controls.addView(up);
        form.addView(controls);
        form.addView(label("Escribe un número negativo para restar. Mantén presionada una flecha para repetir.", 13, MUTED, false));
        TextView preview = label("", 15, INK, true);
        padding(preview, 0, 8);
        form.addView(preview);

        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Ajustar " + product.name())
            .setView(form).setNegativeButton("Cancelar", null).setPositiveButton("Aplicar", null).create();
        form.setFocusableInTouchMode(true);
        form.requestFocus();
        dialog.show();
        Button apply = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        Runnable refresh = () -> {
            Long adjustment = adjustment(change, bulk);
            long stock = adjustment == null ? -1 : product.stock() + adjustment;
            boolean valid = Store.validStock(stock, bulk);
            down.setEnabled(adjustment != null && Store.validStock(stock - 1000, bulk));
            up.setEnabled(adjustment != null && Store.validStock(stock + 1000, bulk));
            apply.setEnabled(valid && adjustment != 0);
            preview.setText(valid ? "Existencia final · " + amount(stock, bulk) : "Ingresa un ajuste válido.");
            preview.setTextColor(valid ? INK : LOSS);
        };
        watch(change, refresh);
        refresh.run();
        apply.setOnClickListener(view -> {
            try {
                store.adjust(product.id(), parseQuantity(change, bulk, true));
                dialog.dismiss();
                render();
            } catch (IllegalArgumentException ex) {
                change.setError(ex.getMessage());
            }
        });
    }

    private static Long adjustment(EditText input, boolean bulk) {
        if (value(input).isEmpty()) return 0L;
        try {
            return parseQuantity(input, bulk, true);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static void stepStock(EditText input, boolean bulk, long step) {
        Long current = adjustment(input, bulk);
        if (current == null) return;
        input.setText(quantityText(current + step));
        input.setSelection(input.length());
    }

    private Button stockArrow(String icon, String description, Runnable step) {
        Button arrow = button(icon, false, step);
        arrow.setContentDescription(description);
        arrow.setTextSize(22);
        boolean[] touchHeld = {false};
        Handler handler = new Handler(Looper.getMainLooper());
        Runnable repeat = new Runnable() {
            @Override public void run() {
                if (!touchHeld[0] || !arrow.isEnabled() || !arrow.isShown() || !arrow.hasWindowFocus()) return;
                step.run();
                if (arrow.isEnabled()) handler.postDelayed(this, 95);
            }
        };
        arrow.setOnLongClickListener(view -> {
            handler.removeCallbacks(repeat);
            if (touchHeld[0]) repeat.run();
            else step.run();
            return true;
        });
        arrow.setOnTouchListener((view, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) touchHeld[0] = true;
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL
                    || (action == MotionEvent.ACTION_MOVE && (event.getX() < 0 || event.getX() > arrow.getWidth()
                        || event.getY() < 0 || event.getY() > arrow.getHeight()))) {
                touchHeld[0] = false;
                handler.removeCallbacks(repeat);
            }
            return false;
        });
        return arrow;
    }

    private EditText field(String hint, String value, int type) {
        EditText field = new EditText(this);
        field.setHint(hint);
        field.setText(value);
        field.setTextSize(16);
        field.setTextColor(INK);
        field.setHintTextColor(MUTED);
        field.setInputType(type);
        field.setMinHeight(dp(48));
        return field;
    }

    private EditText editorField(LinearLayout form, String title, String value, int type) {
        form.addView(label(title, 14, MUTED, true));
        EditText field = field(title, value, type);
        form.addView(field);
        return field;
    }

    private void confirmRetirement(Store.Product product) {
        new AlertDialog.Builder(this).setTitle("Quitar producto")
            .setMessage("«" + product.name() + "» saldrá del catálogo con toda su existencia de "
                + amount(product.stock(), product.bulk())
                + ". Su ficha quedará en Productos retirados del Excel de inventario.")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Quitar producto", (dialog, choice) -> {
                try {
                    store.retire(product.id());
                    cart.remove(product.id());
                    editor.dismiss();
                    render();
                    toast("Producto retirado del catálogo.");
                } catch (IllegalArgumentException ex) {
                    toast(ex.getMessage());
                } catch (SQLiteException ex) {
                    toast("No se pudo quitar el producto.");
                }
            }).show();
    }

    private void openEditor(Store.Product product, Bundle draft) {
        if (editor != null) return;
        int text = InputType.TYPE_CLASS_TEXT;
        editingId = product == null ? 0 : product.id();
        image = draft != null ? draft.getString("image") : product == null ? null : product.image();
        LinearLayout form = column();
        padding(form, 20, 12);
        if (product != null) {
            Button retire = button("Quitar producto", false, () -> confirmRetirement(product));
            retire.setTextColor(LOSS);
            form.addView(retire);
            gap(form, 8);
        }
        EditText name = editorField(form, "Nombre", product == null ? "" : product.name(),
            text | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        EditText description = editorField(form, "Descripción", product == null ? "" : product.description(),
            text | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        form.addView(label("Unidad de venta", 14, MUTED, true));
        Button unit = button("", false);
        form.addView(unit);

        TextView purchaseLabel = label("", 14, MUTED, true);
        TextView priceLabel = label("", 14, MUTED, true);
        TextView profit = label("", 15, MUTED, true);
        EditText purchase = field("", "", numberType(true, false));
        EditText price = field("", "", numberType(true, false));
        form.addView(purchaseLabel);
        form.addView(purchase);
        form.addView(priceLabel);
        form.addView(price);
        padding(profit, 0, 8);
        form.addView(profit);

        LinearLayout stockFields = column();
        TextView stockLabel = label("", 14, MUTED, true);
        EditText stock = field("", "", numberType(false, false));
        TextView conversionNote = label("", 13, MUTED, false);
        stockFields.addView(stockLabel);
        stockFields.addView(stock);
        stockFields.addView(conversionNote);
        form.addView(stockFields);

        barcodeInput = editorField(form, "Código de barras", product == null ? "" : product.barcode(), text);
        form.addView(button("Escanear código", false, this::scan));
        imagePreview = new ImageView(this);
        imagePreview.setContentDescription("Foto del producto");
        imagePreview.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        form.addView(imagePreview, new LinearLayout.LayoutParams(-1, dp(126)));
        LinearLayout photos = row();
        weighted(photos, button("Elegir imagen", false, this::choosePhoto));
        weighted(photos, button("Quitar imagen", false, () -> {
            discardPendingImage(product);
            image = null;
            refreshEditorPhoto();
        }));
        form.addView(photos);
        gap(form, 8);
        cropPhotoButton = button("Cuadrar imagen", false, () -> cropPhoto(product));
        form.addView(cropPhotoButton);
        refreshEditorPhoto();

        String[] types = {"Por pieza", "A granel (kg)"};
        int originalType = product != null && product.bulk() ? 1 : 0;
        int[] selected = {originalType};
        String[][] fieldsByType = {{"", "", ""}, {"", "", ""}};
        if (product != null) {
            fieldsByType[originalType] = new String[]{priceText(product.purchasePrice()), priceText(product.price()), ""};
        }
        if (draft != null) {
            name.setText(draft.getString("name"));
            description.setText(draft.getString("description"));
            barcodeInput.setText(draft.getString("barcode"));
            selected[0] = draft.getBoolean("bulk") ? 1 : 0;
            String[] pieceFields = draft.getStringArray("pieceFields");
            String[] bulkFields = draft.getStringArray("bulkFields");
            if (pieceFields != null) fieldsByType[0] = pieceFields;
            if (bulkFields != null) fieldsByType[1] = bulkFields;
        }

        ScrollView scroll = new ScrollView(this);
        scroll.addView(form);
        editor = new AlertDialog.Builder(this).setTitle(product == null ? "Nuevo producto" : "Editar producto")
            .setView(scroll).setNegativeButton("Cancelar", null).setPositiveButton("Guardar", null).create();
        editor.setOnDismissListener(dialog -> {
            discardPendingImage(product);
            editor = null;
            editorState = null;
            if (newProductButton != null) newProductButton.setEnabled(true);
        });
        editor.show();
        if (newProductButton != null) newProductButton.setEnabled(false);
        Button save = editor.getButton(AlertDialog.BUTTON_POSITIVE);
        Runnable refresh = () -> {
            boolean bulk = selected[0] == 1;
            boolean converting = product != null && selected[0] != originalType;
            boolean purchaseOptional = product != null && !converting && product.purchasePrice() == null;
            Long buyPrice = priceOrNull(purchase);
            Long sellPrice = priceOrNull(price);
            boolean validPurchase = buyPrice != null || (purchaseOptional && value(purchase).isEmpty());
            showProfit(profit, buyPrice, sellPrice, bulk);
            save.setEnabled(!value(name).isEmpty() && validPurchase && sellPrice != null
                && validEditorStock(stock, bulk, product == null, converting));
        };
        Runnable updateUnitFields = () -> {
            boolean bulk = selected[0] == 1;
            boolean converting = product != null && selected[0] != originalType;
            String unitName = bulk ? "kg" : "pieza";
            String stockUnit = bulk ? "kg" : "piezas";
            unit.setText(types[selected[0]] + " ▾");
            purchaseLabel.setText("Precio de compra por " + unitName + " (MXN)");
            priceLabel.setText("Precio de venta al público por " + unitName + " (MXN)");
            boolean purchaseOptional = product != null && !converting && product.purchasePrice() == null;
            purchase.setHint(purchaseOptional ? "Sin costo registrado" : "0.00");
            price.setHint("0.00");
            stockLabel.setText((converting ? "Existencia en la nueva unidad" : "Existencia inicial") + " (" + stockUnit + ")");
            stockFields.setVisibility(product == null || converting ? View.VISIBLE : View.GONE);
            conversionNote.setVisibility(converting ? View.VISIBLE : View.GONE);
            if (converting) {
                conversionNote.setText("Existencia actual: " + amount(product.stock(), product.bulk())
                    + ". Ingresa la cantidad y los precios en la nueva unidad.");
            }
            stock.setInputType(numberType(bulk, false));
            String[] inputs = fieldsByType[selected[0]];
            purchase.setText(inputs[0]);
            price.setText(inputs[1]);
            stock.setText(inputs[2]);
            refresh.run();
        };
        unit.setOnClickListener(view -> new AlertDialog.Builder(this).setTitle("Unidad de venta")
            .setSingleChoiceItems(types, selected[0], (dialog, choice) -> {
                if (choice != selected[0]) {
                    fieldsByType[selected[0]] = new String[]{value(purchase), value(price), value(stock)};
                    selected[0] = choice;
                    updateUnitFields.run();
                }
                dialog.dismiss();
            }).setNegativeButton("Cancelar", null).show());
        for (EditText field : new EditText[]{name, purchase, price, stock}) watch(field, refresh);
        updateUnitFields.run();

        save.setOnClickListener(view -> {
            try {
                String title = value(name);
                String code = value(barcodeInput);
                boolean bulk = selected[0] == 1;
                boolean converting = product != null && selected[0] != originalType;
                long units = (product == null || converting) && !value(stock).isEmpty()
                    ? parseQuantity(stock, bulk, false) : 0;
                Long purchasePrice = value(purchase).isEmpty() ? null : parse(purchase, 2, false);
                store.save(new Store.Product(editingId, title, value(description), code.isEmpty() ? null : code,
                    image, bulk, parse(price, 2, false), units, purchasePrice), converting ? product.stock() : null);
                if (product != null && product.image() != null && !product.image().equals(image)) {
                    new File(getFilesDir(), product.image()).delete();
                }
                image = null;
                if (converting && cart.remove(product.id()) != null) {
                    toast("Unidad actualizada. Agrega el producto de nuevo a la venta.");
                }
                editor.dismiss();
                render();
            } catch (IllegalArgumentException ex) {
                toast(ex.getMessage());
            }
        });
        editorState = out -> {
            out.putLong("editId", editingId);
            out.putString("image", image);
            out.putString("name", value(name));
            out.putString("description", value(description));
            out.putString("barcode", value(barcodeInput));
            out.putBoolean("bulk", selected[0] == 1);
            fieldsByType[selected[0]] = new String[]{value(purchase), value(price), value(stock)};
            out.putStringArray("pieceFields", fieldsByType[0]);
            out.putStringArray("bulkFields", fieldsByType[1]);
        };
    }

    private static boolean validEditorStock(EditText stock, boolean bulk, boolean creating, boolean converting) {
        if (!creating && !converting) return true;
        if (value(stock).isEmpty()) return !converting;
        try {
            return Store.validStock(parseQuantity(stock, bulk, false), bulk);
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private static String priceText(Long price) {
        return price == null ? "" : BigDecimal.valueOf(price, 2).toPlainString();
    }

    private static Long priceOrNull(EditText input) {
        try {
            return parse(input, 2, false);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private void showProfit(TextView preview, Long purchase, Long price, boolean bulk) {
        if (purchase == null || price == null) {
            preview.setText("Ingresa ambos precios para ver la ganancia.");
            preview.setTextColor(MUTED);
            return;
        }
        long difference = price - purchase;
        String unit = bulk ? "kg" : "pieza";
        String title = difference < 0 ? "Pérdida por " : "Ganancia bruta por ";
        preview.setText(title + unit + " · " + money(difference));
        preview.setTextColor(difference > 0 ? PROFIT : difference < 0 ? LOSS : MUTED);
    }

    private interface EditorState { void save(Bundle state); }
    private EditorState editorState;

    private void discardPendingImage(Store.Product product) {
        if (image != null && (product == null || !image.equals(product.image()))) {
            new File(getFilesDir(), image).delete();
        }
    }

    private void refreshEditorPhoto() {
        displayImage(imagePreview, image);
        cropPhotoButton.setEnabled(imagePreview.getVisibility() == View.VISIBLE);
    }

    private void cropPhoto(Store.Product product) {
        if (image == null) return;
        Bitmap photo = BitmapFactory.decodeFile(new File(getFilesDir(), image).getPath());
        if (photo == null) {
            toast("No se pudo abrir la imagen.");
            return;
        }
        LinearLayout form = column();
        padding(form, 20, 8);
        form.addView(label("Arrastra la foto dentro del cuadro. Usa el control para acercarla.", 14, MUTED, false));
        gap(form, 8);
        SquareCropView crop = new SquareCropView(this, photo);
        LinearLayout.LayoutParams frame = new LinearLayout.LayoutParams(-2, -2);
        frame.gravity = Gravity.CENTER_HORIZONTAL;
        form.addView(crop, frame);
        gap(form, 6);
        form.addView(label("Zoom", 14, INK, true));
        SeekBar zoom = new SeekBar(this);
        zoom.setMax(120);
        zoom.setContentDescription("Zoom de la foto");
        zoom.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) { crop.zoom(value); }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        form.addView(zoom);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Cuadrar imagen").setView(form)
            .setNegativeButton("Cancelar", null).setPositiveButton("Aplicar recorte", null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            Bitmap result = crop.crop();
            try {
                String next = savePhoto(result);
                discardPendingImage(product);
                image = next;
                refreshEditorPhoto();
                dialog.dismiss();
            } catch (IOException ex) {
                toast("No se pudo guardar el recorte.");
            } finally {
                result.recycle();
            }
        });
    }

    private void choosePhoto() {
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(picker, PHOTO);
    }

    private void displayImage(ImageView preview, String file) {
        displayImage(preview, file, 1);
    }

    private void displayImage(ImageView preview, String file, int sampleSize) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sampleSize;
        Bitmap bitmap = file == null ? null : BitmapFactory.decodeFile(new File(getFilesDir(), file).getPath(), options);
        preview.setImageBitmap(bitmap);
        preview.setVisibility(bitmap == null ? View.GONE : View.VISIBLE);
    }

    private String copyPhoto(Uri uri) throws IOException {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        try (InputStream input = getContentResolver().openInputStream(uri)) {
            BitmapFactory.decodeStream(input, null, options);
        }
        if (options.outWidth <= 0 || options.outHeight <= 0) throw new IOException("Imagen no compatible.");
        options.inSampleSize = 1;
        while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > 768) options.inSampleSize *= 2;
        options.inJustDecodeBounds = false;
        Bitmap bitmap;
        try (InputStream input = getContentResolver().openInputStream(uri)) {
            bitmap = BitmapFactory.decodeStream(input, null, options);
        }
        if (bitmap == null) throw new IOException("No se pudo abrir la imagen.");
        try {
            return savePhoto(bitmap);
        } finally {
            bitmap.recycle();
        }
    }

    private String savePhoto(Bitmap bitmap) throws IOException {
        String file = "producto-" + UUID.randomUUID() + ".jpg";
        File destination = new File(getFilesDir(), file);
        try (FileOutputStream out = new FileOutputStream(destination)) {
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out)) throw new IOException("No se pudo guardar la imagen.");
        } catch (IOException ex) {
            destination.delete();
            throw ex;
        }
        return file;
    }

    private void scan() {
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startActivityForResult(new Intent(this, ScannerActivity.class), SCAN);
        } else {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, CAMERA_PERMISSION);
        }
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request != CAMERA_PERMISSION) return;
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) scan();
        else toast("Para escanear, permite el acceso a la cámara. También puedes escribir el código.");
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == IMPORT_BACKUP) {
            if (result == RESULT_OK && data != null && data.getData() != null) confirmBackupImport(data.getData());
            return;
        }
        if (request == EXPORT || request == EXPORT_INVENTORY || request == EXPORT_CATALOG
                || request == EXPORT_CASH_CUT || request == EXPORT_BACKUP) {
            ReportFiles.Kind kind = switch (request) {
                case EXPORT_CATALOG -> ReportFiles.Kind.CATALOG;
                case EXPORT_INVENTORY -> ReportFiles.Kind.INVENTORY;
                case EXPORT_CASH_CUT -> ReportFiles.Kind.CASH_CUT;
                case EXPORT_BACKUP -> ReportFiles.Kind.BACKUP;
                default -> ReportFiles.Kind.MOVEMENTS;
            };
            long[] range = exportRange;
            exportRange = null;
            if (result == RESULT_OK && data != null && data.getData() != null && ((request != EXPORT && request != EXPORT_CASH_CUT) || range != null)) {
                Uri destination = data.getData();
                runExport(() -> {
                    ReportFiles.saveDocument(getApplicationContext(), destination, kind, range);
                    runOnUiThread(() -> toast("Archivo guardado."));
                });
            }
            return;
        }
        if (data == null) return;
        if (request == SCAN && data.hasExtra("error")) {
            toast(data.getStringExtra("error"));
            return;
        }
        if (result != RESULT_OK) return;
        if (request == PHOTO && editor != null && data.getData() != null) {
            try {
                String next = copyPhoto(data.getData());
                discardPendingImage(editingId == 0 ? null : store.product(editingId));
                image = next;
                refreshEditorPhoto();
            } catch (IOException | SecurityException ex) {
                toast("No se pudo guardar la imagen.");
            }
        }
        if (request == SCAN) {
            String code = data.getStringExtra("code");
            if (code == null) return;
            if (editor != null) {
                barcodeInput.setText(code);
                return;
            }
            Store.Product product = store.barcode(code);
            if ("Venta".equals(page) && product != null) {
                try { addToCart(product); }
                catch (IllegalArgumentException ex) { toast(ex.getMessage()); }
            } else {
                query = code;
                scroll.scrollTo(0, 0);
                render();
                if (product == null) toast("Código sin producto registrado.");
            }
        }
    }

    private void inputDialog(String title, EditText input, String action, Runnable operation) {
        LinearLayout container = column();
        padding(container, 20, 8);
        container.addView(input);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(title).setView(container)
            .setNegativeButton("Cancelar", null).setPositiveButton(action, null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            try {
                operation.run();
                dialog.dismiss();
            } catch (IllegalArgumentException ex) {
                input.setError(ex.getMessage());
            }
        });
    }

    private static int numberType(boolean decimal, boolean signed) {
        return InputType.TYPE_CLASS_NUMBER | (decimal ? InputType.TYPE_NUMBER_FLAG_DECIMAL : 0)
            | (signed ? InputType.TYPE_NUMBER_FLAG_SIGNED : 0);
    }

    private static String value(EditText input) { return input.getText().toString().trim(); }

    private static void watch(EditText input, Runnable changed) {
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable text) { changed.run(); }
        });
    }

    private static long parseQuantity(EditText input, boolean bulk, boolean signed) {
        return parse(input, bulk ? 3 : 0, signed) * (bulk ? 1 : 1000);
    }

    private static long parse(EditText input, int scale, boolean signed) {
        String raw = value(input).replace(',', '.');
        if (!raw.matches("[+-]?[0-9]{1,9}(\\.[0-9]{1,3})?")) {
            throw new IllegalArgumentException("Ingresa una cantidad válida.");
        }
        BigDecimal decimal = new BigDecimal(raw);
        if ((!signed && decimal.signum() < 0) || decimal.scale() > scale) {
            throw new IllegalArgumentException(scale == 0 ? "Ingresa un número entero válido." :
                "Usa como máximo " + scale + " decimales.");
        }
        return decimal.movePointRight(scale).longValueExact();
    }

    private static String quantityText(long amount) {
        return BigDecimal.valueOf(amount, 3).stripTrailingZeros().toPlainString();
    }

    private static String amount(long units, boolean bulk) { return quantityText(units) + (bulk ? " kg" : " pzas"); }
    private String money(long amount) { return currency.format(BigDecimal.valueOf(amount, 2)); }
    private void toast(String message) { Toast.makeText(this, message, Toast.LENGTH_SHORT).show(); }
}
