package com.lowcode.mobilehub.ui;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.lowcode.mobilehub.BuildConfig;
import com.lowcode.mobilehub.R;
import com.lowcode.mobilehub.util.Prefs;
import com.lowcode.mobilehub.util.UiUtil;

/**
 * 品牌启动页。只做两件事：展示品牌，决定进入配置页还是主容器。
 */
public class SplashActivity extends AppCompatActivity {

    private static final long MIN_SPLASH_MS = 900L;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean navigated;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        UiUtil.immersive(this, false);
        setContentView(R.layout.activity_splash);

        TextView version = findViewById(R.id.tv_version);
        version.setText("v" + BuildConfig.VERSION_NAME);

        handler.postDelayed(this::decideNext, MIN_SPLASH_MS);
    }

    private void decideNext() {
        if (isFinishing() || navigated) return;
        navigated = true;
        Intent next = new Intent(this, HomeActivity.class);
        startActivity(next);
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
        finish();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}