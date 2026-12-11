package com.sobep.ui.splash;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import com.sobep.databinding.ActivitySplashBinding;
import com.sobep.ui.BaseActivity;
import com.sobep.ui.main.MainActivity;

/** Màn 1 · Splash: hiện logo ~1,2 giây rồi mở màn chính. */
public class SplashActivity extends BaseActivity {

    private static final long SPLASH_DELAY_MS = 1200L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable openMainScreen = () -> {
        startActivity(new Intent(this, MainActivity.class));
        finish();
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ActivitySplashBinding binding = ActivitySplashBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        applySystemBarInsets(binding.getRoot());

        handler.postDelayed(openMainScreen, SPLASH_DELAY_MS);
    }

    @Override
    protected boolean hasDarkBackground() {
        return true;
    }

    @Override
    protected void onDestroy() {
        // Thoát giữa chừng thì huỷ lệnh mở màn chính
        handler.removeCallbacks(openMainScreen);
        super.onDestroy();
    }
}
