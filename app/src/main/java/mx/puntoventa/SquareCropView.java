package mx.puntoventa;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

final class SquareCropView extends View {
    private final Bitmap photo;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private float centerX, centerY, lastX, lastY;
    private float cropEdge;

    SquareCropView(Context context, Bitmap photo) {
        super(context);
        this.photo = photo;
        centerX = photo.getWidth() / 2f;
        centerY = photo.getHeight() / 2f;
        cropEdge = Math.min(photo.getWidth(), photo.getHeight());
        setContentDescription("Vista previa del recorte cuadrado");
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int desired = Math.round(260 * getResources().getDisplayMetrics().density);
        int size = Math.min(resolveSize(desired, widthSpec), resolveSize(desired, heightSpec));
        setMeasuredDimension(size, size);
    }

    void zoom(int progress) {
        cropEdge = Math.max(1f, Math.min(photo.getWidth(), photo.getHeight()) / (1f + progress / 40f));
        keepInsidePhoto();
    }

    private void keepInsidePhoto() {
        float half = cropEdge / 2;
        centerX = Math.max(half, Math.min(photo.getWidth() - half, centerX));
        centerY = Math.max(half, Math.min(photo.getHeight() - half, centerY));
        invalidate();
    }

    private Rect selection() {
        int size = Math.round(cropEdge);
        int left = Math.max(0, Math.min(photo.getWidth() - size, Math.round(centerX - cropEdge / 2)));
        int top = Math.max(0, Math.min(photo.getHeight() - size, Math.round(centerY - cropEdge / 2)));
        return new Rect(left, top, left + size, top + size);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawBitmap(photo, selection(), new RectF(0, 0, getWidth(), getHeight()), paint);
        paint.setColor(0x78ffffff);
        float third = getWidth() / 3f;
        for (int i = 1; i < 3; i++) {
            float line = i * third;
            canvas.drawLine(line, 0, line, getHeight(), paint);
            canvas.drawLine(0, line, getWidth(), line, paint);
        }
        paint.setAlpha(255);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                lastX = event.getX();
                lastY = event.getY();
                return true;
            case MotionEvent.ACTION_MOVE:
                float ratio = cropEdge / Math.max(1, getWidth());
                centerX -= (event.getX() - lastX) * ratio;
                centerY -= (event.getY() - lastY) * ratio;
                lastX = event.getX();
                lastY = event.getY();
                keepInsidePhoto();
                return true;
            case MotionEvent.ACTION_UP:
                performClick();
                return true;
            case MotionEvent.ACTION_CANCEL:
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }

    @Override public boolean performClick() {
        super.performClick();
        return true;
    }

    Bitmap crop() {
        Rect area = selection();
        Bitmap result = Bitmap.createBitmap(area.width(), area.height(), Bitmap.Config.ARGB_8888);
        new Canvas(result).drawBitmap(photo, area, new Rect(0, 0, result.getWidth(), result.getHeight()), paint);
        return result;
    }
}
