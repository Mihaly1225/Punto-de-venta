package mx.puntoventa;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.List;
import java.util.Locale;

final class CatalogPdf {
    static final String MIME_TYPE = "application/pdf";
    private static final int WIDTH = 595, HEIGHT = 842;
    private static final int MARGIN = 28, GAP = 14, COLUMNS = 2, PER_PAGE = 6;
    private static final int CARD_WIDTH = (WIDTH - MARGIN * 2 - GAP) / COLUMNS;
    private static final int CARD_HEIGHT = (HEIGHT - MARGIN * 2 - GAP * 2) / 3;

    private CatalogPdf() {}

    static void write(OutputStream output, File photos, List<Store.Product> products) throws IOException {
        NumberFormat currency = NumberFormat.getCurrencyInstance(new Locale("es", "MX"));
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        PdfDocument document = new PdfDocument();
        try {
            int pages = Math.max(1, (products.size() + PER_PAGE - 1) / PER_PAGE);
            for (int index = 0; index < pages; index++) {
                PdfDocument.Page page = document.startPage(new PdfDocument.PageInfo.Builder(WIDTH, HEIGHT, index + 1).create());
                try {
                    Canvas canvas = page.getCanvas();
                    gradient(canvas, paint, new RectF(0, 0, WIDTH, HEIGHT), 0, 0xff292e40, 0xff1a1d27);
                    for (int slot = 0; slot < PER_PAGE && index * PER_PAGE + slot < products.size(); slot++) {
                        Store.Product product = products.get(index * PER_PAGE + slot);
                        float x = MARGIN + (slot % COLUMNS) * (CARD_WIDTH + GAP);
                        float y = MARGIN + (slot / COLUMNS) * (CARD_HEIGHT + GAP);
                        String price = currency.format(BigDecimal.valueOf(product.price(), 2))
                            + (product.bulk() ? " / kg" : " / pieza");
                        drawProduct(canvas, paint, photos, product, price, x, y);
                    }
                } finally {
                    document.finishPage(page);
                }
            }
            document.writeTo(output);
        } finally {
            document.close();
        }
    }

    private static void drawProduct(Canvas canvas, Paint paint, File photos, Store.Product product, String price,
                                    float x, float y) {
        RectF card = new RectF(x, y, x + CARD_WIDTH, y + CARD_HEIGHT);
        gradient(canvas, paint, card, 15, 0xff353a50, 0xff272b39);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(0.8f);
        paint.setColor(0xff555c75);
        canvas.drawRoundRect(card, 15, 15, paint);
        paint.setStyle(Paint.Style.FILL);

        RectF frame = new RectF(x + 12, y + 12, card.right - 12, card.bottom - 79);
        gradient(canvas, paint, frame, 10, 0xff353952, 0xff222633);
        String image = product.image();
        Bitmap photo = image == null ? null : BitmapFactory.decodeFile(new File(photos, image).getPath());
        if (photo != null) {
            try {
                Path clip = new Path();
                clip.addRoundRect(frame, 10, 10, Path.Direction.CW);
                canvas.save();
                canvas.clipPath(clip);
                float scale = Math.min(frame.width() / photo.getWidth(), frame.height() / photo.getHeight());
                float halfWidth = photo.getWidth() * scale / 2;
                float halfHeight = photo.getHeight() * scale / 2;
                canvas.drawBitmap(photo, null, new RectF(frame.centerX() - halfWidth, frame.centerY() - halfHeight,
                    frame.centerX() + halfWidth, frame.centerY() + halfHeight), paint);
                canvas.restore();
            } finally {
                photo.recycle();
            }
        } else {
            paint.setColor(0xff707697);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.5f);
            float centerX = frame.centerX(), centerY = frame.centerY();
            canvas.drawRoundRect(new RectF(centerX - 16, centerY - 12, centerX + 16, centerY + 12), 4, 4, paint);
            canvas.drawLine(centerX - 14, centerY + 10, centerX - 4, centerY, paint);
            canvas.drawLine(centerX - 4, centerY, centerX + 5, centerY + 10, paint);
            canvas.drawCircle(centerX + 7, centerY - 5, 2.5f, paint);
            paint.setStyle(Paint.Style.FILL);
        }

        String name = product.name().replaceAll("\\s+", " ").trim();
        TextPaint title = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        title.setColor(0xfff2f1f8);
        title.setTextSize(16);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        StaticLayout titleLayout = StaticLayout.Builder.obtain(name, 0, name.length(), title, (int) frame.width())
            .setAlignment(Layout.Alignment.ALIGN_CENTER).setIncludePad(false)
            .setMaxLines(2).setEllipsize(TextUtils.TruncateAt.END).build();
        canvas.save();
        canvas.translate(frame.left, frame.bottom + (47 - titleLayout.getHeight()) / 2f);
        titleLayout.draw(canvas);
        canvas.restore();

        paint.setColor(0xffe5e0ff);
        paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        paint.setTextSize(22);
        paint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(price, card.centerX(), card.bottom - 20, paint);
    }

    private static void gradient(Canvas canvas, Paint paint, RectF area, float radius, int start, int end) {
        paint.setShader(new LinearGradient(area.left, area.top, area.right, area.bottom,
            start, end, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(area, radius, radius, paint);
        paint.setShader(null);
    }
}
