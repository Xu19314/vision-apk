package com.vision.overlay;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.Toast;
import android.widget.LinearLayout;

public class MainActivity extends Activity {
    private static final int REQ_CAPTURE = 1001;
    private static final int REQ_OVERLAY = 1002;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(50, 50, 50, 50);

        Button btn = new Button(this);
        btn.setText("启动视觉辅助");
        btn.setOnClickListener(v -> checkPerms());
        layout.addView(btn);
        setContentView(layout);
    }

    private void checkPerms() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()));
            startActivityForResult(i, REQ_OVERLAY);
        } else {
            reqCapture();
        }
    }

    private void reqCapture() {
        MediaProjectionManager mgr = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        startActivityForResult(mgr.createScreenCaptureIntent(), REQ_CAPTURE);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_OVERLAY) {
            if (Settings.canDrawOverlays(this)) reqCapture();
            else Toast.makeText(this, "需要悬浮窗权限", Toast.LENGTH_SHORT).show();
        } else if (req == REQ_CAPTURE && res == RESULT_OK) {
            Intent s = new Intent(this, OverlayService.class);
            s.putExtra("code", res);
            s.putExtra("data", data);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(s);
            } else {
                startService(s);
            }
            Toast.makeText(this, "已启动，切回游戏吧", Toast.LENGTH_LONG).show();
            finish();
        }
    }
}

class OverlayService extends android.app.Service {
    private android.view.WindowManager wm;
    private android.view.View overlayView;
    private android.media.projection.MediaProjection mp;
    private android.hardware.display.VirtualDisplay vd;
    private android.media.ImageReader ir;
    private int w, h, dpi;
    private java.util.List<android.graphics.Point> enemies = new java.util.ArrayList<>();
    private android.graphics.Paint boxPaint, linePaint;
    private int ox, oy;

    @Override
    public void onCreate() {
        super.onCreate();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            android.app.NotificationChannel ch = new android.app.NotificationChannel("v_ov", "视觉服务", android.app.NotificationManager.IMPORTANCE_LOW);
            ((android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE)).createNotificationChannel(ch);
            android.app.Notification n = new android.app.Notification.Builder(this, "v_ov")
                    .setContentTitle("视觉辅助运行中")
                    .setContentText("正在捕获屏幕...")
                    .setSmallIcon(android.R.drawable.ic_menu_camera)
                    .build();
            startForeground(1, n);
        }

        wm = (android.view.WindowManager) getSystemService(WINDOW_SERVICE);
        android.util.DisplayMetrics dm = new android.util.DisplayMetrics();
        wm.getDefaultDisplay().getMetrics(dm);
        w = dm.widthPixels; h = dm.heightPixels; dpi = dm.densityDpi;
        ox = w / 2; oy = h - 100;

        boxPaint = new android.graphics.Paint(); boxPaint.setColor(android.graphics.Color.GREEN); boxPaint.setStyle(android.graphics.Paint.Style.STROKE); boxPaint.setStrokeWidth(4f);
        linePaint = new android.graphics.Paint(); linePaint.setColor(android.graphics.Color.GREEN); linePaint.setStrokeWidth(2f);

        overlayView = new android.view.View(this) {
            @Override
            protected void onDraw(android.graphics.Canvas c) {
                super.onDraw(c);
                for (android.graphics.Point p : enemies) {
                    c.drawRect(p.x - 8, p.y - 8, p.x + 8, p.y + 8, boxPaint);
                    c.drawLine(ox, oy, p.x, p.y, linePaint);
                }
            }
        };

        android.view.WindowManager.LayoutParams lp = new android.view.WindowManager.LayoutParams(
                android.view.WindowManager.LayoutParams.MATCH_PARENT, android.view.WindowManager.LayoutParams.MATCH_PARENT,
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : android.view.WindowManager.LayoutParams.TYPE_PHONE,
                android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                android.graphics.PixelFormat.TRANSLUCENT);
        wm.addView(overlayView, lp);
    }

    @Override
    public int onStartCommand(Intent i, int f, int s) {
        if (i != null && i.getParcelableExtra("data") != null) {
            mp = ((android.media.projection.MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE)).getMediaProjection(i.getIntExtra("code", 0), i.getParcelableExtra("data"));
            ir = android.media.ImageReader.newInstance(w, h, android.graphics.PixelFormat.RGBA_8888, 2);
            vd = mp.createVirtualDisplay("cap", w, h, dpi, android.hardware.display.DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, ir.getSurface(), null, null);

            ir.setOnImageAvailableListener(reader -> {
                android.media.Image img = reader.acquireLatestImage();
                if (img != null) {
                    android.media.Image.Plane[] planes = img.getPlanes();
                    java.nio.ByteBuffer buffer = planes[0].getBuffer();
                    int pixelStride = planes[0].getPixelStride();
                    int rowStride = planes[0].getRowStride();
                    int rowPadding = rowStride - pixelStride * w;
                    android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(w + rowPadding / pixelStride, h, android.graphics.Bitmap.Config.ARGB_8888);
                    bmp.copyPixelsFromBuffer(buffer);
                    img.close();

                    android.graphics.Bitmap small = android.graphics.Bitmap.createScaledBitmap(bmp, w / 4, h / 4, false);
                    findRed(small);
                    for (android.graphics.Point p : enemies) { p.x *= 4; p.y *= 4; }

                    new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> overlayView.invalidate());
                }
            }, new android.os.Handler(android.os.Looper.getMainLooper()));
        }
        return START_STICKY;
    }

    private void findRed(android.graphics.Bitmap bmp) {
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
                    int r = android.graphics.Color.red(c), g = android.graphics.Color.green(c), b = android.graphics.Color.blue(c);
                    if (r > 150 && g < 100 && b < 100) {
                        int minX = x, maxX = x, minY = y, maxY = y, count = 0;
                        java.util.List<Integer> q = new java.util.ArrayList<>();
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
                                        if (android.graphics.Color.red(nc) > 150 && android.graphics.Color.green(nc) < 100 && android.graphics.Color.blue(nc) < 100) {
                                            visited[nidx] = true; q.add(nidx);
                                        }
                                    }
                                }
                            }
                        }
                        int cw = maxX - minX, ch = maxY - minY;
                        float ratio = (float)cw / ch;
                        if (count >= 2 && count <= 5000 && ratio > 0.2 && ratio < 5.0) {
                            enemies.add(new android.graphics.Point((minX + maxX) / 2, (minY + maxY) / 2));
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
    @Override public android.os.IBinder onBind(Intent i) { return null; }
              }
