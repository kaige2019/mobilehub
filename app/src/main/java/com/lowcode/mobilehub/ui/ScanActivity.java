package com.lowcode.mobilehub.ui;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Size;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.widget.ImageButton;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.HybridBinarizer;
import com.lowcode.mobilehub.R;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * 扫码页：Camera2 预览 + ZXing 解码，自绘取景框。
 */
public class ScanActivity extends AppCompatActivity {

    public static final String EXTRA_RESULT = "scan_result";
    private static final int REQ_CAMERA = 5001;
    private static final long DECODE_INTERVAL_MS = 180L;

    private TextureView textureView;
    private ScanOverlayView overlay;
    private ImageButton btnFlash;

    private CameraManager cameraManager;
    private CameraDevice cameraDevice;
    private CameraCaptureSession captureSession;
    private ImageReader imageReader;
    private CaptureRequest.Builder previewBuilder;

    private String cameraId;
    private Size previewSize;
    private Size analyzeSize;
    private HandlerThread backgroundThread;
    private Handler backgroundHandler;

    private final MultiFormatReader reader = new MultiFormatReader();
    private volatile boolean decoding;
    private volatile boolean torchOn;
    private long lastDecodeAt;
    private boolean finished;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_scan);

        textureView = findViewById(R.id.texture);
        overlay = findViewById(R.id.overlay);
        btnFlash = findViewById(R.id.btn_flash);

        findViewById(R.id.ll_scan_header).setPadding(0, com.lowcode.mobilehub.util.UiUtil.statusBarHeight(this), 0, 0);
        findViewById(R.id.btn_close).setOnClickListener(v -> finish());
        btnFlash.setOnClickListener(v -> toggleTorch());

        Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
        hints.put(DecodeHintType.POSSIBLE_FORMATS, Arrays.asList(
                BarcodeFormat.QR_CODE,
                BarcodeFormat.CODE_128,
                BarcodeFormat.CODE_39,
                BarcodeFormat.EAN_13,
                BarcodeFormat.DATA_MATRIX));
        hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
        reader.setHints(hints);

        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
        }

        FloatingMenuHelper.Options fabOpts = new FloatingMenuHelper.Options();
        fabOpts.showSettings = false;
        FloatingMenuHelper.attach(this, fabOpts, new FloatingMenuHelper.Actions(this) {
        });
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_CAMERA) {
            if (grantResults.length == 0 || grantResults[0] != PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(this, R.string.scan_permission, Toast.LENGTH_SHORT).show();
                finish();
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        overlay.start();
        startBackgroundThread();
        if (textureView.isAvailable()) {
            openCamera();
        } else {
            textureView.setSurfaceTextureListener(textureListener);
        }
    }

    @Override
    protected void onPause() {
        overlay.stop();
        closeCamera();
        stopBackgroundThread();
        super.onPause();
    }

    private final TextureView.SurfaceTextureListener textureListener = new TextureView.SurfaceTextureListener() {
        @Override
        public void onSurfaceTextureAvailable(@NonNull SurfaceTexture surface, int width, int height) {
            openCamera();
        }

        @Override
        public void onSurfaceTextureSizeChanged(@NonNull SurfaceTexture surface, int width, int height) {
            configureTransform(width, height);
        }

        @Override
        public boolean onSurfaceTextureDestroyed(@NonNull SurfaceTexture surface) {
            return true;
        }

        @Override
        public void onSurfaceTextureUpdated(@NonNull SurfaceTexture surface) {
        }
    };

    private void startBackgroundThread() {
        backgroundThread = new HandlerThread("scan-decode");
        backgroundThread.start();
        backgroundHandler = new Handler(backgroundThread.getLooper());
    }

    private void stopBackgroundThread() {
        if (backgroundThread != null) {
            backgroundThread.quitSafely();
            try {
                backgroundThread.join(300);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            backgroundThread = null;
            backgroundHandler = null;
        }
    }

    private void openCamera() {
        if (cameraDevice != null) return;
        cameraManager = (CameraManager) getSystemService(CAMERA_SERVICE);
        if (cameraManager == null) {
            toast("相机服务不可用");
            finish();
            return;
        }
        try {
            cameraId = pickBackCamera();
            if (cameraId == null) {
                toast("未找到可用摄像头");
                finish();
                return;
            }
            CameraCharacteristics chars = cameraManager.getCameraCharacteristics(cameraId);
            StreamConfigurationMap map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            if (map == null) {
                toast("摄像头不支持预览");
                finish();
                return;
            }

            previewSize = choosePreviewSize(map.getOutputSizes(SurfaceTexture.class),
                    textureView.getWidth(), textureView.getHeight());
            analyzeSize = chooseAnalyzeSize(map.getOutputSizes(ImageFormat.YUV_420_888));
            configureTransform(textureView.getWidth(), textureView.getHeight());

            imageReader = ImageReader.newInstance(analyzeSize.getWidth(), analyzeSize.getHeight(),
                    ImageFormat.YUV_420_888, 2);
            imageReader.setOnImageAvailableListener(this::onImageAvailable, backgroundHandler);

            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                    != PackageManager.PERMISSION_GRANTED) {
                return;
            }
            cameraManager.openCamera(cameraId, stateCallback, backgroundHandler);
        } catch (CameraAccessException | SecurityException e) {
            toast("相机打开失败：" + e.getMessage());
            finish();
        }
    }

    private String pickBackCamera() throws CameraAccessException {
        for (String id : cameraManager.getCameraIdList()) {
            CameraCharacteristics c = cameraManager.getCameraCharacteristics(id);
            Integer facing = c.get(CameraCharacteristics.LENS_FACING);
            if (facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) {
                return id;
            }
        }
        String[] ids = cameraManager.getCameraIdList();
        return ids.length > 0 ? ids[0] : null;
    }

    private Size choosePreviewSize(Size[] sizes, int viewW, int viewH) {
        if (sizes == null) return new Size(1280, 720);
        List<Size> list = new ArrayList<>(Arrays.asList(sizes));
        final double target = viewW > 0 && viewH > 0 ? (double) Math.max(viewW, viewH) / Math.min(viewW, viewH) : 1.78;
        Collections.sort(list, Comparator.comparingDouble(s ->
                Math.abs((double) Math.max(s.getWidth(), s.getHeight()) / Math.min(s.getWidth(), s.getHeight()) - target)));
        for (Size s : list) {
            if (s.getWidth() <= 1920 && s.getHeight() <= 1080) return s;
        }
        return list.get(0);
    }

    private Size chooseAnalyzeSize(Size[] sizes) {
        if (sizes == null) return new Size(1280, 720);
        Size best = null;
        for (Size s : sizes) {
            int longSide = Math.max(s.getWidth(), s.getHeight());
            if (longSide <= 1280) {
                if (best == null || longSide > Math.max(best.getWidth(), best.getHeight())) {
                    best = s;
                }
            }
        }
        return best != null ? best : sizes[0];
    }

    private final CameraDevice.StateCallback stateCallback = new CameraDevice.StateCallback() {
        @Override
        public void onOpened(@NonNull CameraDevice camera) {
            cameraDevice = camera;
            createSession();
        }

        @Override
        public void onDisconnected(@NonNull CameraDevice camera) {
            camera.close();
            cameraDevice = null;
        }

        @Override
        public void onError(@NonNull CameraDevice camera, int error) {
            camera.close();
            cameraDevice = null;
        }
    };

    private void createSession() {
        try {
            SurfaceTexture texture = textureView.getSurfaceTexture();
            if (texture == null) return;
            texture.setDefaultBufferSize(previewSize.getWidth(), previewSize.getHeight());
            Surface previewSurface = new Surface(texture);

            previewBuilder = cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            previewBuilder.addTarget(previewSurface);
            previewBuilder.addTarget(imageReader.getSurface());
            previewBuilder.set(CaptureRequest.CONTROL_AF_MODE,
                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);

            cameraDevice.createCaptureSession(
                    Arrays.asList(previewSurface, imageReader.getSurface()),
                    new CameraCaptureSession.StateCallback() {
                        @Override
                        public void onConfigured(@NonNull CameraCaptureSession session) {
                            captureSession = session;
                            try {
                                session.setRepeatingRequest(previewBuilder.build(), null, backgroundHandler);
                            } catch (CameraAccessException ignored) {
                            }
                        }

                        @Override
                        public void onConfigureFailed(@NonNull CameraCaptureSession session) {
                            toast("相机会话配置失败");
                        }
                    }, backgroundHandler);
        } catch (CameraAccessException e) {
            toast("相机会话异常");
        }
    }

    private void onImageAvailable(ImageReader reader0) {
        Image image = null;
        try {
            image = reader0.acquireNextImage();
            if (image == null || finished) return;
            long now = System.currentTimeMillis();
            if (decoding || now - lastDecodeAt < DECODE_INTERVAL_MS) return;
            lastDecodeAt = now;
            decoding = true;

            int w = image.getWidth();
            int h = image.getHeight();
            Image.Plane plane = image.getPlanes()[0];
            ByteBuffer buffer = plane.getBuffer();
            int rowStride = plane.getRowStride();
            int pixelStride = plane.getPixelStride();
            byte[] yuv = new byte[w * h];

            if (pixelStride == 1 && rowStride == w) {
                buffer.get(yuv, 0, Math.min(buffer.remaining(), w * h));
            } else {
                byte[] row = new byte[rowStride];
                for (int r = 0; r < h; r++) {
                    int len = Math.min(rowStride, buffer.remaining());
                    if (len <= 0) break;
                    buffer.get(row, 0, len);
                    System.arraycopy(row, 0, yuv, r * w, Math.min(w, len));
                }
            }

            String text = decode(yuv, w, h);
            if (text != null) {
                deliverResult(text);
            }
        } catch (Exception ignored) {
        } finally {
            if (image != null) image.close();
            decoding = false;
        }
    }

    private String decode(byte[] data, int w, int h) {
        try {
            PlanarYUVLuminanceSource source = new PlanarYUVLuminanceSource(data, w, h, 0, 0, w, h, false);
            BinaryBitmap bitmap = new BinaryBitmap(new HybridBinarizer(source));
            Result result = reader.decodeWithState(bitmap);
            reader.reset();
            return result == null ? null : result.getText();
        } catch (Exception e) {
            reader.reset();
            return null;
        }
    }

    private void deliverResult(final String text) {
        runOnUiThread(() -> {
            if (finished) return;
            finished = true;
            Intent data = new Intent();
            data.putExtra(EXTRA_RESULT, text);
            setResult(RESULT_OK, data);
            finish();
        });
    }

    private void toggleTorch() {
        if (captureSession == null || previewBuilder == null) return;
        torchOn = !torchOn;
        previewBuilder.set(CaptureRequest.FLASH_MODE,
                torchOn ? CaptureRequest.FLASH_MODE_TORCH : CaptureRequest.FLASH_MODE_OFF);
        try {
            captureSession.setRepeatingRequest(previewBuilder.build(), null, backgroundHandler);
        } catch (CameraAccessException ignored) {
        }
        btnFlash.setImageResource(torchOn ? R.drawable.ic_flash_on : R.drawable.ic_flash_off);
        btnFlash.setContentDescription(getString(torchOn ? R.string.scan_flash_off : R.string.scan_flash_on));
    }

    private void configureTransform(int viewWidth, int viewHeight) {
        if (previewSize == null || viewWidth == 0 || viewHeight == 0) return;
        int rotation = getWindowManager().getDefaultDisplay().getRotation();
        Matrix matrix = new Matrix();
        RectF viewRect = new RectF(0, 0, viewWidth, viewHeight);
        RectF bufferRect = new RectF(0, 0, previewSize.getHeight(), previewSize.getWidth());
        float centerX = viewRect.centerX();
        float centerY = viewRect.centerY();
        if (Surface.ROTATION_90 == rotation || Surface.ROTATION_270 == rotation) {
            bufferRect.offset(centerX - bufferRect.centerX(), centerY - bufferRect.centerY());
            matrix.setRectToRect(viewRect, bufferRect, Matrix.ScaleToFit.FILL);
            float scale = Math.max((float) viewHeight / previewSize.getHeight(),
                    (float) viewWidth / previewSize.getWidth());
            matrix.postScale(scale, scale, centerX, centerY);
            matrix.postRotate(90 * (rotation - 2), centerX, centerY);
        } else if (Surface.ROTATION_180 == rotation) {
            matrix.postRotate(180, centerX, centerY);
        } else {
            float scale = Math.max((float) viewHeight / previewSize.getHeight(),
                    (float) viewWidth / previewSize.getWidth());
            matrix.postScale(scale, scale, centerX, centerY);
        }
        textureView.setTransform(matrix);
    }

    private void closeCamera() {
        try {
            if (captureSession != null) {
                captureSession.close();
                captureSession = null;
            }
            if (cameraDevice != null) {
                cameraDevice.close();
                cameraDevice = null;
            }
            if (imageReader != null) {
                imageReader.close();
                imageReader = null;
            }
        } catch (Exception ignored) {
        }
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }
}