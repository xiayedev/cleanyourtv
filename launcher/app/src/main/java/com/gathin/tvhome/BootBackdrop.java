package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;

/**
 * Device-protected (DE) copy of the active wallpaper for the direct-boot-aware Home bridge.
 *
 * Credential-encrypted storage (where the theme and wallpapers live) is unavailable until user 0
 * unlocks. MainActivity refreshes this small DE cache whenever a wallpaper is shown, so
 * BootHomeActivity can paint the same backdrop before unlock instead of flashing a black screen.
 * Only ever written on the TV itself; never bundled with the APK.
 */
final class BootBackdrop {
    private static final String TAG = "TvHome.BootBackdrop";
    private static final String DIR = "boot";
    private static final String FILE = "bg.jpg";
    private static final int MAX_WIDTH = 1280;
    private static final int MAX_HEIGHT = 720;

    private static File cacheFile(Context context) {
        return new File(context.createDeviceProtectedStorageContext().getDir(DIR, Context.MODE_PRIVATE), FILE);
    }

    /** Best-effort synchronous refresh; callers should invoke from a background thread. */
    static void refresh(Context context, File source, int dimPercent) {
        if (source == null || !source.isFile()) return;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(source.getPath(), bounds);
            int w = bounds.outWidth, h = bounds.outHeight;
            if (w <= 0 || h <= 0) return;
            int scale = Math.max(1, Math.max((w + MAX_WIDTH - 1) / MAX_WIDTH, (h + MAX_HEIGHT - 1) / MAX_HEIGHT));
            bounds.inJustDecodeBounds = false;
            bounds.inSampleSize = scale;
            bounds.inMutable = true;
            Bitmap bitmap = BitmapFactory.decodeFile(source.getPath(), bounds);
            if (bitmap == null) return;
            if (!bitmap.isMutable()) {
                Bitmap copy = bitmap.copy(Bitmap.Config.ARGB_8888, true);
                bitmap.recycle();
                bitmap = copy;
            }
            if (bitmap == null) return;
            if (dimPercent > 0) {
                new Canvas(bitmap).drawColor((dimPercent * 255 / 100) << 24);
            }
            File out = cacheFile(context);
            FileOutputStream stream = new FileOutputStream(out);
            try {
                bitmap.compress(Bitmap.CompressFormat.JPEG, 72, stream);
            } finally {
                stream.close();
            }
            bitmap.recycle();
        } catch (Exception | OutOfMemoryError failure) {
            Log.w(TAG, "Could not refresh boot backdrop: " + failure);
        }
    }

    /** Loads the DE cache; safe to call before user 0 is unlocked. */
    static Drawable load(Context context) {
        try {
            File file = cacheFile(context);
            if (file.isFile() && file.length() > 0) {
                Bitmap bitmap = BitmapFactory.decodeFile(file.getPath());
                if (bitmap != null) return new BitmapDrawable(context.getResources(), bitmap);
            }
        } catch (Exception ignored) {
        }
        return new ColorDrawable(Color.parseColor("#0E0F12"));
    }
}
