package com.vision.overlay;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.*;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.View;
import android.view.WindowManager;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

public class OverlayService extends Service {
    private WindowManager wm;
    private View overlayView;
    private MediaProjection mp;
    private VirtualDisplay vd;
    private ImageReader ir;
    private int w, h, dpi;
    private List<Point> enemies = new ArrayList<>();
    private Paint boxPaint, linePaint;
    private int ox, oy;

    @Override
    public void onCreate() {
        super.onCreate();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel("v_ov", "视觉服务", NotificationManager.IMPORTANCE_LOW);
            ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).createNotificationChannel(ch);
            Notification n = new Notification.Builder(this, "v_ov")
                    .setContentTitle("视觉辅助运行中")
                    .setContentText("正在捕获屏幕...")
                    .setSmallIcon(android.R.drawable.ic_menu_camera)
                    .build();
            startForeground(1, n);
        }

        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        DisplayMetrics dm = new DisplayMetrics();
        wm.getDefaultDisplay().getMetrics(dm);
        w = dm.widthPixels; h = dm.heightPixels; dpi = dm.densityDpi;
        ox = w / 2; oy = h - 100;

        boxPaint = new Paint(); boxPaint.setColor(Color.GREEN); boxPaint.setStyle(Paint.Style.STROKE); boxPaint.setStrokeWidth(4f);
        linePaint = new Paint(); linePaint.setColor(Color.GREEN); linePaint.setStrokeWidth(2f);

        overlayView = new View(this) {
            @Override
            protected void onDraw(Canvas c) {
                super.onDraw(c);
                for (Point p : enemies) {
                    c.drawRect(p.x - 8, p.y - 8, p.x + 8, p.y + 8, boxPaint);
                    c.drawLine(ox, oy, p.x, p.y, linePaint);
                }
            }
        };

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        wm.addView(overlayView, lp);
    }

    @Override
    public int onStartCommand(Intent i, int f, int s) {
        if (i != null && i.getParcelableExtra("data") != null) {
            mp = ((MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE)).getMediaProjection(i.getIntExtra("code", 0), i.getParcelableExtra("data"));
            ir = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2);
            vd = mp.createVirtualDisplay("cap", w, h, dpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, ir.getSurface(), null, null);

            ir.setOnImageAvailableListener(reader -> {
                Image img = reader.acquireLatestImage();
                if (img != null) {
                    Image.Plane[] planes = img.getPlanes();
                    ByteBuffer buffer = planes[0].getBuffer();
                    int pixelStride = planes[0].getPixelStride();
                    int rowStride = planes[0].getRowStride();
                    int rowPadding = rowStride - pixelStride * w;
                    Bitmap bmp = Bitmap.createBitmap(w + rowPadding / pixelStride, h, Bitmap.Config.ARGB_8888);
                    bmp.copyPixelsFromBuffer(buffer);
                    img.close();

                    Bitmap small = Bitmap.createScaledBitmap(bmp, w / 4, h / 4, false);
                    findRed(small);
                    for (Point p : enemies) { p.x *= 4; p.y *= 4; }

                    new Handler(Looper.getMainLooper()).post(() -> overlayView.invalidate());
                }
            }, new Handler(Looper.getMainLooper()));
        }
        return START_STICKY;
    }

    private void findRed(Bitmap bmp) {
        enemies.clear();
        int bw = bmp.getWidth(), bh = bmp.getHeight();
        int[] px = new int[bw * bh];
        bmp.getPixels(px, 0, bw, 0, 0, bw, bh);

        boolean[] visited = new boolean[px.length];
        for (int y = (int)(bh*0.15); y < (int)(bh*0.85); y++) {
            for (int x = (int)(bw*0.1); x < (int)(bw*0.9); x++) {
                int idx = y * bw + x;
                if (!visited[idx]) {
                    int c = px[idx];
                    int r = Color.red(c), g = Color.green(c), b = Color.blue(c);
                    if (r > 150 && g < 100 && b < 100) {
                        int minX = x, maxX = x, minY = y, maxY = y, count = 0;
                        List<Integer> q = new ArrayList<>();
                        q.add(idx); visited[idx] = true;
                        for (int head = 0; head < q.size(); head++) {
                            int cur = q.get(head);
                            int cx = cur % bw, cy = cur / bw;
                            if (cx < minX) minX = cx; if (cx > maxX) maxX = cx;
                            if (cy < minY) minY = cy; if (cy > maxY) maxY = cy;
                            count++;

                            int[] dx = {-1, 1, 0, 0}, dy = {0, 0, -1, 1};
                            for (int d = 0; d < 4; d++) {
                                int nx = cx + dx[d], ny = cy + dy[d];
                                if (nx >= 0 && nx < bw && ny >= 0 && ny < bh) {
                                    int nidx = ny * bw + nx;
                                    if (!visited[nidx]) {
                                        int nc = px[nidx];
                                        if (Color.red(nc) > 150 && Color.green(nc) < 100 && Color.blue(nc) < 100) {
                                            visited[nidx] = true; q.add(nidx);
                                        }
                                    }
                                }
                            }
                        }
                        int cw = maxX - minX, ch = maxY - minY;
                        float ratio = (float)cw / ch;
                        if (count >= 2 && count <= 5000 && ratio > 0.2 && ratio < 5.0) {
                            enemies.add(new Point((minX + maxX) / 2, (minY + maxY) / 2));
                        }
                    } else {
                        visited[idx] = true;
                    }
                }
            }
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (vd != null) vd.release(); if (ir != null) ir.close(); if (mp != null) mp.stop(); if (overlayView != null) wm.removeView(overlayView);
    }
    @Override public IBinder onBind(Intent i) { return null; }
                    }
