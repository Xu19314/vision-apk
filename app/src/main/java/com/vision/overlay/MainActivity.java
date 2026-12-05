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
