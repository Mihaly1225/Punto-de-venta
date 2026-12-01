package mx.puntoventa;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.hardware.Camera;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.ReaderException;
import com.google.zxing.common.HybridBinarizer;
import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;

@SuppressWarnings("deprecation")
public final class ScannerActivity extends Activity implements SurfaceHolder.Callback {
    private static final long ATTEMPT_TIMEOUT_MS = 8_000;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final MultiFormatReader reader = new MultiFormatReader();
    private Camera camera;
    private SurfaceHolder surface;
    private int frameWidth, frameHeight;
    private boolean active;
    private FrameLayout previewContainer;
    private SurfaceView preview;
    private AlertDialog retryDialog;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        EnumMap<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
        hints.put(DecodeHintType.POSSIBLE_FORMATS, Arrays.asList(BarcodeFormat.EAN_13, BarcodeFormat.EAN_8,
            BarcodeFormat.UPC_A, BarcodeFormat.UPC_E, BarcodeFormat.CODE_128, BarcodeFormat.CODE_39,
            BarcodeFormat.ITF, BarcodeFormat.CODABAR, BarcodeFormat.QR_CODE, BarcodeFormat.DATA_MATRIX));
        hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
        reader.setHints(hints);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setBackgroundColor(0xff1a1d27);
        TextView title = new TextView(this);
        title.setGravity(Gravity.CENTER);
        title.setTextColor(0xfff2f1f8);
        title.setTextSize(18);
        title.setPadding(16, 24, 16, 24);
        title.setText("Coloca el código dentro de la vista");
        layout.addView(title);
        previewContainer = new FrameLayout(this);
        preview = new SurfaceView(this);
        preview.getHolder().addCallback(this);
        previewContainer.addView(preview, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        layout.addView(previewContainer, new LinearLayout.LayoutParams(-1, 0, 1));
        Button close = new Button(this);
        close.setText("Cancelar");
        close.setOnClickListener(view -> finish());
        layout.addView(close);
        setContentView(layout);
    }

    @Override protected void onResume() {
        super.onResume();
        active = true;
        startCamera();
    }

    @Override protected void onPause() {
        active = false;
        closeCamera();
        super.onPause();
    }

    @Override public void surfaceCreated(SurfaceHolder holder) {
        surface = holder;
        startCamera();
    }

    @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        fitPreview();
    }

    @Override public void surfaceDestroyed(SurfaceHolder holder) {
        surface = null;
        closeCamera();
    }

    private void startCamera() {
        if (!active || surface == null || camera != null || retryDialog != null || isFinishing()) return;
        try {
            int count = Camera.getNumberOfCameras();
            if (count == 0) {
                fail("No hay cámara disponible en este dispositivo.");
                return;
            }
            Camera.CameraInfo info = new Camera.CameraInfo();
            int cameraId = 0;
            for (int index = 0; index < count; index++) {
                Camera.getCameraInfo(index, info);
                if (info.facing == Camera.CameraInfo.CAMERA_FACING_BACK) {
                    cameraId = index;
                    break;
                }
            }
            Camera.getCameraInfo(cameraId, info);
            camera = Camera.open(cameraId);
            Camera.Parameters parameters = camera.getParameters();
            List<String> focus = parameters.getSupportedFocusModes();
            if (focus != null && focus.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE)) {
                parameters.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
            } else if (focus != null && focus.contains(Camera.Parameters.FOCUS_MODE_AUTO)) {
                parameters.setFocusMode(Camera.Parameters.FOCUS_MODE_AUTO);
            }
            List<Camera.Size> sizes = parameters.getSupportedPreviewSizes();
            if (sizes != null && !sizes.isEmpty()) {
                Camera.Size closest = Collections.min(sizes,
                    (a, b) -> Long.compare(Math.abs((long) a.width * a.height - 921600),
                                          Math.abs((long) b.width * b.height - 921600)));
                parameters.setPreviewSize(closest.width, closest.height);
            }
            camera.setParameters(parameters);
            Camera.Size size = camera.getParameters().getPreviewSize();
            frameWidth = size.width;
            frameHeight = size.height;
            int screenRotation = getWindowManager().getDefaultDisplay().getRotation() * 90;
            int orientation = info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT
                ? (720 - info.orientation - screenRotation) % 360
                : (360 + info.orientation - screenRotation) % 360;
            portraitFrame = orientation % 180 != 0;
            camera.setDisplayOrientation(orientation);
            camera.setPreviewDisplay(surface);
            camera.startPreview();
            fitPreview();
            handler.postDelayed(this::offerRetry, ATTEMPT_TIMEOUT_MS);
            requestFrame();
            if (Camera.Parameters.FOCUS_MODE_AUTO.equals(parameters.getFocusMode())) requestFocus();
        } catch (RuntimeException | IOException ex) {
            fail("No se pudo abrir la cámara. Puedes capturar el código manualmente.");
        }
    }

    private void offerRetry() {
        if (!active || camera == null || isFinishing()) return;
        closeCamera();
        retryDialog = new AlertDialog.Builder(this).setTitle("No se pudo leer el código")
            .setMessage("Revisa si el código está de cabeza. Gíralo, mantenlo dentro de la vista y evita reflejos o sombras.")
            .setNegativeButton("Cancelar", (dialog, which) -> finish())
            .setPositiveButton("Reintentar", (dialog, which) -> {
                retryDialog = null;
                startCamera();
            })
            .setOnCancelListener(dialog -> finish())
            .show();
    }

    private boolean portraitFrame;

    private void fitPreview() {
        int width = previewContainer.getWidth();
        int height = previewContainer.getHeight();
        if (width <= 0 || height <= 0 || frameWidth <= 0 || frameHeight <= 0) return;
        float ratio = portraitFrame ? (float) frameHeight / frameWidth : (float) frameWidth / frameHeight;
        int fittedWidth = Math.min(width, Math.round(height * ratio));
        int fittedHeight = Math.min(height, Math.round(width / ratio));
        if (preview.getWidth() != fittedWidth || preview.getHeight() != fittedHeight) {
            preview.setLayoutParams(new FrameLayout.LayoutParams(fittedWidth, fittedHeight, Gravity.CENTER));
        }
    }

    private void requestFocus() {
        if (camera == null || isFinishing()) return;
        try {
            camera.autoFocus((success, source) -> {
                if (source == camera && !isFinishing()) handler.postDelayed(this::requestFocus, 1500);
            });
        } catch (RuntimeException ignored) {
            // Preview and scan can continue when autofocus is temporarily unavailable.
        }
    }

    private void requestFrame() {
        if (camera != null && !isFinishing()) camera.setOneShotPreviewCallback(this::decodeFrame);
    }

    private void decodeFrame(byte[] data, Camera source) {
        if (source != camera || isFinishing()) return;
        String code = null;
        if (data != null && data.length >= frameWidth * frameHeight) {
            code = decode(data, frameWidth, frameHeight);
            if (code == null && portraitFrame) {
                byte[] rotated = new byte[frameWidth * frameHeight];
                for (int y = 0; y < frameHeight; y++) {
                    for (int x = 0; x < frameWidth; x++) {
                        rotated[x * frameHeight + frameHeight - 1 - y] = data[y * frameWidth + x];
                    }
                }
                code = decode(rotated, frameHeight, frameWidth);
            }
        }
        if (code == null) {
            handler.postDelayed(this::requestFrame, 160);
        } else {
            closeCamera();
            setResult(RESULT_OK, new Intent().putExtra("code", code));
            finish();
        }
    }

    private String decode(byte[] data, int width, int height) {
        PlanarYUVLuminanceSource image = new PlanarYUVLuminanceSource(data, width, height, 0, 0, width, height, false);
        try {
            return reader.decodeWithState(new BinaryBitmap(new HybridBinarizer(image))).getText();
        } catch (ReaderException ex) {
            return null;
        } finally {
            reader.reset();
        }
    }

    private void fail(String message) {
        closeCamera();
        setResult(RESULT_CANCELED, new Intent().putExtra("error", message));
        finish();
    }

    private void closeCamera() {
        handler.removeCallbacksAndMessages(null);
        if (camera != null) {
            Camera previous = camera;
            camera = null;
            previous.release();
        }
    }
}
