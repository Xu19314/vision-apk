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
    private List<Rect> enemies = new ArrayList<>();
    private Paint boxPaint, linePaint;
    private int ox, oy;

    @Override
    public void onCreate() {
        super.onCreate();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel("v_ov", "视觉服务", NotificationManager.IMPORTANCE_LOW);
            ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).createNotificationChannel(ch);
            Notification n = new Notification.Builder(this, "v_ov")
                    .setContentTitle("边缘识别运行中")
                    .setContentText("正在扫描轮廓...")
                    .setSmallIcon(android.R.drawable.ic_menu_camera)
                    .build();
            startForeground(1, n);
        }

        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        DisplayMetrics dm = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        w = dm.widthPixels; h = dm.heightPixels; dpi = dm.densityDpi;
        ox = w / 2; oy = h - 100;

        boxPaint = new Paint(); boxPaint.setColor(Color.GREEN); boxPaint.setStyle(Paint.Style.STROKE); boxPaint.setStrokeWidth(4f);
        linePaint = new Paint(); linePaint.setColor(Color.GREEN); linePaint.setStrokeWidth(2f);

        overlayView = new View(this) {
            @Override
            protected void onDraw(Canvas c) {
                super.onDraw(c);
                for (Rect r : enemies) {
                    int cx = r.centerX();
                    int cy = r.centerY();
                    int halfW = Math.max(12, r.width() / 2); // 保底宽度
                    int halfH = Math.max(24, r.height() / 2); // 保底高度（人形通常比宽高）
                    
                    c.drawRect(cx - halfW, cy - halfH, cx + halfW, cy + halfH, boxPaint);
                    c.drawLine(ox, oy, cx, cy, linePaint);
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

                    // 缩放 1/2 保证边缘像素不丢失
                    Bitmap small = Bitmap.createScaledBitmap(bmp, w / 2, h / 2, false);
                    findEdges(small);
                    for (Rect r : enemies) { r.left *= 2; r.top *= 2; r.right *= 2; r.bottom *= 2; }

                    new Handler(Looper.getMainLooper()).post(() -> overlayView.invalidate());
                }
            }, new Handler(Looper.getMainLooper()));
        }
        return START_STICKY;
    }

    private void findEdges(Bitmap bmp) {
        enemies.clear();
        int bw = bmp.getWidth(), bh = bmp.getHeight();
        int[] px = new int[bw * bh];
        bmp.getPixels(px, 0, bw, 0, 0, bw, bh);
        
        boolean[] edge = new boolean[px.length];

        // 1. 灰度化 + Sobel 边缘检测 (手写为了性能)
        for (int y = 1; y < bh - 1; y++) {
            for (int x = 1; x < bw - 1; x++) {
                int idx = y * bw + x;
                int c = px[idx];
                int gray = (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000;
                
                // 简单的局部对比度计算（模拟梯度）
                int cLeft = px[idx - 1];
                int cRight = px[idx + 1];
                int cTop = px[idx - bw];
                int cBottom = px[idx + bw];
                
                int gLeft = (Color.red(cLeft) * 299 + Color.green(cLeft) * 587 + Color.blue(cLeft) * 114) / 1000;
                int gRight = (Color.red(cRight) * 299 + Color.green(cRight) * 587 + Color.blue(cRight) * 114) / 1000;
                int gTop = (Color.red(cTop) * 299 + Color.green(cTop) * 587 + Color.blue(cTop) * 114) / 1000;
                int gBottom = (Color.red(cBottom) * 299 + Color.green(cBottom) * 587 + Color.blue(cBottom) * 114) / 1000;

                int dx = Math.abs(gLeft - gRight);
                int dy = Math.abs(gTop - gBottom);
                int gradient = dx + dy;

                // 阈值 60，提取锐利边缘
                if (gradient > 60) {
                    edge[idx] = true;
                }
            }
        }

        // 2. 形态学膨胀，把断开的边缘连起来
        boolean[] dilated = new boolean[px.length];
        for (int y = 1; y < bh - 1; y++) {
            for (int x = 1; x < bw - 1; x++) {
                int idx = y * bw + x;
                if (edge[idx]) {
                    dilated[idx] = true;
                    dilated[idx-1] = true; dilated[idx+1] = true;
                    dilated[idx-bw] = true; dilated[idx+bw] = true;
                }
            }
        }

        // 3. BFS 找连通块
        boolean[] visited = new boolean[px.length];
        for (int y = (int)(bh*0.1); y < (int)(bh*0.9); y++) {
            for (int x = (int)(bw*0.1); x < (int)(bw*0.9); x++) {
                int idx = y * bw + x;
                if (dilated[idx] && !visited[idx]) {
                    int minX = x, maxX = x, minY = y, maxY = y, count = 0;
                    List<Integer> q = new ArrayList<>();
                    q.add(idx); visited[idx] = true;
                    
                    for (int head = 0; head < q.size(); head++) {
                        int cur = q.get(head);
                        int cx = cur % bw, cy = cur / bw;
                        if (cx < minX) minX = cx; if (cx > maxX) maxX = cx;
                        if (cy < minY) minY = cy; if (cy > maxY) maxY = cy;
                        count++;

                        int[] dxs = {-1, 1, 0, 0}, dys = {0, 0, -1, 1};
                        for (int d = 0; d < 4; d++) {
                            int nx = cx + dxs[d], ny = cy + dys[d];
                            if (nx >= 0 && nx < bw && ny >= 0 && ny < bh) {
                                int nidx = ny * bw + nx;
                                if (dilated[nidx] && !visited[nidx]) {
                                    visited[nidx] = true; q.add(nidx);
                                }
                            }
                        }
                    }
                    
                    // 4. 过滤长宽比 (只保留竖长条的人形)
                    int cw = maxX - minX, ch = maxY - minY;
                    float ratio = (float)ch / cw;
                    
                    // 过滤掉过小的噪点、过大的背景、以及不规则的横向物体
                    if (count > 50 && count < 15000 && ch > 20 && ratio > 1.5 && ratio < 5.0) {
                        enemies.add(new Rect(minX, minY, maxX, maxY));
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
