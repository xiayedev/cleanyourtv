package com.gathin.tvhome;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/**
 * Task manager: lists recently active / background apps and lets the owner stop their background processes.
 * Uses UsageStatsManager (Android 11 hides other apps' processes from ActivityManager) and the standard
 * ActivityManager.killBackgroundProcesses API. Protected casting/system packages are never listed.
 */
public class RunningAppsActivity extends Activity {
    private LinearLayout list;
    private TextView summary;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_running_apps);
        list = findViewById(R.id.appList);
        summary = findViewById(R.id.runningSummary);
        findViewById(R.id.stopAll).setOnClickListener(v -> stopAll());
        load();
    }

    @Override
    protected void onResume() {
        super.onResume();
        load();
    }

    private List<String> candidates() {
        if (!SystemMonitor.hasUsageAccess(this)) return java.util.Collections.emptyList();
        return SystemMonitor.recentApps(this);
    }

    private void load() {
        list.removeAllViews();
        if (!SystemMonitor.hasUsageAccess(this)) {
            summary.setText("未授予使用情况访问权限，无法显示应用列表");
            return;
        }
        List<String> apps = candidates();
        summary.setText(apps.isEmpty() ? "当前没有运行中的第三方应用" : "最近 30 分钟活跃 " + apps.size() + " 个应用 · 选中后按确定停止");
        findViewById(R.id.stopAll).setEnabled(!apps.isEmpty());
        PackageManager pm = getPackageManager();
        for (String pkg : apps) {
            list.addView(row(pm, pkg));
        }
    }

    private View row(PackageManager pm, String pkg) {
        String label = pkg;
        Drawable icon = pm.getDefaultActivityIcon();
        try {
            ApplicationInfo info = pm.getApplicationInfo(pkg, 0);
            CharSequence name = pm.getApplicationLabel(info);
            if (name != null && name.length() > 0) label = name.toString();
            icon = pm.getApplicationIcon(info);
        } catch (Exception ignored) { }

        final String appLabel = label;
        long last = SystemMonitor.lastUsed(this, pkg);
        String ago = last > 0 ? relativeTime(System.currentTimeMillis() - last) : "最近";

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(Math.round(76 * getResources().getDisplayMetrics().density));
        row.setPadding(dp(18), dp(10), dp(18), dp(10));
        int pad = dp(10);
        row.setBackgroundResource(R.drawable.settings_choice_bg);
        row.setFocusable(true);
        row.setClickable(true);
        row.setOnClickListener(v -> stop(pkg, appLabel));

        ImageView iv = new ImageView(this);
        LinearLayout.LayoutParams ivLp = new LinearLayout.LayoutParams(dp(44), dp(44));
        ivLp.rightMargin = pad;
        iv.setImageDrawable(icon);
        row.addView(iv, ivLp);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        TextView name = new TextView(this);
        name.setText(label);
        name.setTextColor(0xFFFFFFFF);
        name.setTextSize(18f);
        name.setSingleLine(true);
        texts.addView(name);
        TextView sub = new TextView(this);
        sub.setText(pkg + "  ·  " + ago);
        sub.setTextColor(0x99FFFFFF);
        sub.setTextSize(12f);
        sub.setSingleLine(true);
        texts.addView(sub);
        row.addView(texts, tLp);

        TextView action = new TextView(this);
        action.setText("停止");
        action.setTextColor(0xFF8FD3FF);
        action.setTextSize(16f);
        action.setPadding(dp(16), dp(6), dp(6), dp(6));
        row.addView(action);
        return row;
    }

    private void stop(String pkg, String label) {
        if (SystemMonitor.PROTECTED.contains(pkg)) {
            Toast.makeText(this, "系统核心应用不可停止", Toast.LENGTH_SHORT).show();
            return;
        }
        ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        if (am != null) am.killBackgroundProcesses(pkg);
        SystemMonitor.markStopped(pkg, System.currentTimeMillis());
        Toast.makeText(this, "已停止 " + label, Toast.LENGTH_SHORT).show();
        load();
    }

    private void stopAll() {
        ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        List<String> apps = candidates();
        java.util.List<String> stopped = new java.util.ArrayList<>();
        for (String pkg : apps) {
            if (SystemMonitor.PROTECTED.contains(pkg)) continue;
            if (am != null) am.killBackgroundProcesses(pkg);
            stopped.add(pkg);
        }
        SystemMonitor.markStoppedAll(stopped, System.currentTimeMillis());
        int n = stopped.size();
        Toast.makeText(this, "已停止 " + n + " 个应用", Toast.LENGTH_SHORT).show();
        load();
    }

    private static String relativeTime(long ms) {
        long min = Math.max(0, ms / 60_000L);
        if (min < 1) return "刚刚";
        if (min < 60) return min + " 分钟前";
        return (min / 60) + " 小时前";
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
