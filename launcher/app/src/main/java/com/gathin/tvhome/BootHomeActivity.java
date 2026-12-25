package com.gathin.tvhome;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.os.UserManager;
import android.view.ViewGroup;
import android.widget.ImageView;

/**
 * Direct-boot-aware HOME entry for Hisense JuUI firmware.
 *
 * On some Hisense builds the early systemReady Home start runs before user 0 is unlocked,
 * so only direct-boot-aware HOME activities are candidates and persisting
 * persist.vt.use_home_pkg does not take effect until after unlock. This activity reads
 * no credential-encrypted storage; it simply waits for unlock and forwards to MainActivity.
 */
public final class BootHomeActivity extends Activity {
    private final BroadcastReceiver unlockReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            forward();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Paint the device-protected copy of the active wallpaper before unlock so the transition
        // from the boot animation to Home has no black flash. DE storage is readable here.
        ImageView backdrop = new ImageView(this);
        backdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        backdrop.setImageDrawable(BootBackdrop.load(this));
        setContentView(backdrop, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        UserManager um = (UserManager) getSystemService(USER_SERVICE);
        if (um == null || um.isUserUnlocked()) {
            forward();
        } else {
            registerReceiver(unlockReceiver, new IntentFilter(Intent.ACTION_USER_UNLOCKED));
        }
    }

    private void forward() {
        try {
            unregisterReceiver(unlockReceiver);
        } catch (IllegalArgumentException ignored) {
        }
        startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        finish();
    }

    @Override
    protected void onDestroy() {
        try {
            unregisterReceiver(unlockReceiver);
        } catch (IllegalArgumentException ignored) {
        }
        super.onDestroy();
    }
}
