package com.remote.control;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.util.DisplayMetrics;
import android.view.WindowManager;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;

public class ScreenCaptureService extends Service {
    private static final String CHANNEL_ID = "PcRemoteControlChannel";

    private MediaProjection mediaProjection;
    private VirtualDisplay virtualDisplay;
    private ImageReader imageReader;
    private HandlerThread captureThread;
    private Handler captureHandler;
    private OkHttpClient httpClient;
    private WebSocket webSocket;

    private int captureWidth = 360;
    private int captureHeight = 720;
    private int densityDpi;
    private long lastFrameSentMs = 0L;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        createNotificationChannel();
        startForeground(101, buildForegroundNotification());

        if (intent == null) {
            return START_NOT_STICKY;
        }

        String pcIp = intent.getStringExtra("PC_IP");
        int resultCode = intent.getIntExtra("RESULT_CODE", -1);
        Intent projectionData = intent.getParcelableExtra("DATA");

        DisplayMetrics metrics = new DisplayMetrics();
        WindowManager wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        if (wm != null) {
            wm.getDefaultDisplay().getRealMetrics(metrics);
        } else {
            metrics = getResources().getDisplayMetrics();
        }

        densityDpi = metrics.densityDpi;
        float ratio = (metrics.widthPixels > 0) ? ((float) metrics.heightPixels / metrics.widthPixels) : 2.0f;
        captureWidth = 360;
        captureHeight = Math.max(240, (int) (captureWidth * ratio));
        if (captureWidth % 2 != 0) captureWidth++;
        if (captureHeight % 2 != 0) captureHeight++;

        if (pcIp != null && !pcIp.isEmpty()) {
            connectSocket(pcIp);
        }

        MediaProjectionManager projectionManager =
                (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        if (projectionManager != null && projectionData != null && resultCode != -1) {
            mediaProjection = projectionManager.getMediaProjection(resultCode, projectionData);
            if (mediaProjection != null) {
                startScreenCapture();
            }
        }

        return START_NOT_STICKY;
    }

    private Notification buildForegroundNotification() {
        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder = new Notification.Builder(this, CHANNEL_ID);
        } else {
            builder = new Notification.Builder(this);
        }
        return builder
                .setContentTitle("PC Remote Control")
                .setContentText("ওয়াই-ফাই দিয়ে পিসি থেকে ফোন কন্ট্রোল সক্রিয় আছে")
                .setSmallIcon(android.R.drawable.ic_menu_share)
                .build();
    }

    private void connectSocket(String ip) {
        if (webSocket != null) {
            webSocket.close(1000, "Reconnecting");
            webSocket = null;
        }
        httpClient = new OkHttpClient();
        Request request = new Request.Builder()
                .url("ws://" + ip + ":8765")
                .build();

        webSocket = httpClient.newWebSocket(request, new WebSocketListener() {
            @Override
            public void onOpen(WebSocket ws, Response response) {
                webSocket = ws;
                ws.send("PHONE_CONNECTED");
            }

            @Override
            public void onMessage(WebSocket ws, String text) {
                try {
                    JSONObject obj = new JSONObject(text);
                    String type = obj.optString("type", "");
                    RemoteAccessibilityService service = RemoteAccessibilityService.instance;
                    if (service == null) {
                        return;
                    }

                    if ("TAP".equals(type)) {
                        float x = (float) obj.optDouble("x", 0.5);
                        float y = (float) obj.optDouble("y", 0.5);
                        service.performTap(x, y);
                    } else if ("SWIPE".equals(type)) {
                        float x1 = (float) obj.optDouble("x1", 0.5);
                        float y1 = (float) obj.optDouble("y1", 0.7);
                        float x2 = (float) obj.optDouble("x2", 0.5);
                        float y2 = (float) obj.optDouble("y2", 0.3);
                        service.performSwipe(x1, y1, x2, y2);
                    } else if ("GLOBAL".equals(type)) {
                        service.triggerGlobalAction(obj.optString("action", ""));
                    }
                } catch (Exception ignored) {
                }
            }

            @Override
            public void onClosed(WebSocket ws, int code, String reason) {
                if (webSocket == ws) {
                    webSocket = null;
                }
            }

            @Override
            public void onFailure(WebSocket ws, Throwable t, Response response) {
                if (webSocket == ws) {
                    webSocket = null;
                }
            }
        });
    }

    private void startScreenCapture() {
        captureThread = new HandlerThread("ScreenCaptureThread");
        captureThread.start();
        captureHandler = new Handler(captureThread.getLooper());

        mediaProjection.registerCallback(new MediaProjection.Callback() {
            @Override
            public void onStop() {
                stopSelf();
            }
        }, captureHandler);

        imageReader = ImageReader.newInstance(captureWidth, captureHeight, PixelFormat.RGBA_8888, 2);
        virtualDisplay = mediaProjection.createVirtualDisplay(
                "RemoteControlDisplay",
                captureWidth,
                captureHeight,
                densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                imageReader.getSurface(),
                null,
                captureHandler
        );

        imageReader.setOnImageAvailableListener(reader -> {
            Image image = null;
            Bitmap paddedBitmap = null;
            Bitmap cleanBitmap = null;
            try {
                image = reader.acquireLatestImage();
                if (image == null) {
                    return;
                }

                long now = System.currentTimeMillis();
                if (now - lastFrameSentMs < 100L) {
                    return;
                }
                lastFrameSentMs = now;

                WebSocket activeWs = webSocket;
                if (activeWs == null) {
                    return;
                }

                Image.Plane[] planes = image.getPlanes();
                if (planes == null || planes.length == 0) {
                    return;
                }

                ByteBuffer buffer = planes[0].getBuffer();
                int pixelStride = planes[0].getPixelStride();
                int rowStride = planes[0].getRowStride();
                int strideWidth = Math.max(captureWidth, rowStride / pixelStride);

                buffer.rewind();
                paddedBitmap = Bitmap.createBitmap(strideWidth, captureHeight, Bitmap.Config.ARGB_8888);
                paddedBitmap.copyPixelsFromBuffer(buffer);
                cleanBitmap = Bitmap.createBitmap(paddedBitmap, 0, 0, captureWidth, captureHeight);

                ByteArrayOutputStream out = new ByteArrayOutputStream();
                cleanBitmap.compress(Bitmap.CompressFormat.JPEG, 55, out);
                activeWs.send(ByteString.of(out.toByteArray()));
            } catch (Exception ignored) {
            } finally {
                if (cleanBitmap != null && !cleanBitmap.isRecycled()) {
                    cleanBitmap.recycle();
                }
                if (paddedBitmap != null && !paddedBitmap.isRecycled()) {
                    paddedBitmap.recycle();
                }
                if (image != null) {
                    image.close();
                }
            }
        }, captureHandler);
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "PC Remote Control Service",
                    NotificationManager.IMPORTANCE_LOW
            );
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (virtualDisplay != null) {
            virtualDisplay.release();
        }
        if (imageReader != null) {
            imageReader.close();
        }
        if (mediaProjection != null) {
            mediaProjection.stop();
        }
        if (captureThread != null) {
            captureThread.quitSafely();
        }
        if (webSocket != null) {
            webSocket.close(1000, "Service stopped");
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
