package com.connect.app;
import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
public class ConnectAccessibilityService extends AccessibilityService {
    private static final String TAG = "Connect.A11y";
    private Handler h;
    private Runnable r;
    @Override public void onServiceConnected() {
        super.onServiceConnected();
        AccessibilityServiceInfo i = new AccessibilityServiceInfo();
        i.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED;
        i.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC;
        i.notificationTimeout = 100;
        setServiceInfo(i);
        h = new Handler(Looper.getMainLooper());
        r = new Runnable() { public void run() {
            check();
            h.postDelayed(this, 30000);
        }};
        h.postDelayed(r, 10000);
        Log.i(TAG, "Accessibility watchdog active");
    }
    private void check() {
        if (!FrpService.shouldRun(this)) return;
        if (!isRunning("com.connect.app.FrpService")) {
            try {
                Intent i = new Intent(this, FrpService.class);
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
                else startService(i);
                Log.w(TAG, "FrpService revived by accessibility");
            } catch (Exception e) { Log.e(TAG, "revive frp: " + e); }
        }
        if (SshdService.isRunning(this) && !isRunning("com.connect.app.SshdService")) {
            try {
                Intent i = new Intent(this, SshdService.class);
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
                else startService(i);
                Log.w(TAG, "SshdService revived by accessibility");
            } catch (Exception e) { Log.e(TAG, "revive sshd: " + e); }
        }
    }
    private boolean isRunning(String cls) {
        android.app.ActivityManager am =
            (android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE);
        if (am == null) return false;
        for (android.app.ActivityManager.RunningServiceInfo s :
                am.getRunningServices(Integer.MAX_VALUE)) {
            if (cls.equals(s.service.getClassName())) return true;
        }
        return false;
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent e) {}
    @Override public void onInterrupt() {}
    @Override public void onDestroy() {
        super.onDestroy();
        if (h != null && r != null) h.removeCallbacks(r);
    }
}
