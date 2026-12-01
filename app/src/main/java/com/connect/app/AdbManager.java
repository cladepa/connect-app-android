package com.connect.app;
import android.content.Context;
import android.provider.Settings;
import android.util.Log;
import java.io.*;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * Управляет ADB daemon через Binder reflection.
 * Требует WRITE_SECURE_SETTINGS (выдаётся через ⚡ ИНИЦИАЛИЗАЦИЯ).
 */
public class AdbManager {
    private static final String TAG = "Connect.AdbMgr";
    public interface Callback {
        void onLog(String msg);
        void onSuccess(int port);
        void onError(String msg);
    }
    private final Context ctx;
    public AdbManager(Context ctx) { this.ctx = ctx; }

    public void enableAndGetPort(Callback cb) {
        cb.onLog("Включаем Wireless ADB через Binder...");
        try {
            Settings.Global.putInt(ctx.getContentResolver(), "adb_wifi_enabled", 1);
            cb.onLog("✓ adb_wifi_enabled = 1");
        } catch (Exception e) {
            cb.onError("Нет WRITE_SECURE_SETTINGS: " + e.getMessage() +
                "\nВыполни ⚡ ИНИЦИАЛИЗАЦИЯ сначала!");
            return;
        }
        boolean binderOk = tryEnableViaIAdbManager(cb);
        if (!binderOk) cb.onLog("IAdbManager недоступен, пробуем через Settings...");

        cb.onLog("Ожидаем запуска ADB daemon...");
        int port = waitForAdbPort(cb, 15000);

        if (port > 0) {
            cb.onLog("✓ ADB слушает на порту " + port);
            cb.onSuccess(port);
        } else {
            cb.onLog("Daemon не стартовал, пробуем системные методы...");
            if (trySetpropFallback(cb)) {
                port = waitForAdbPort(cb, 8000);
                if (port > 0) { cb.onSuccess(port); return; }
            }
            cb.onError(
                "ADB daemon не запустился.\n\n" +
                "Включи вручную:\n" +
                "Настройки → Для разработчиков\n" +
                "→ Беспроводная отладка → ВКЛ\n\n" +
                "После этого нажми кнопку снова."
            );
        }
    }

    private boolean tryEnableViaIAdbManager(Callback cb) {
        try {
            Class<?> smClass = Class.forName("android.os.ServiceManager");
            android.os.IBinder binder = (android.os.IBinder)
                smClass.getMethod("getService", String.class).invoke(null, "adb");
            if (binder == null) { cb.onLog("  adb service: not found via ServiceManager"); return false; }
            cb.onLog("  adb binder found: " + binder.getInterfaceDescriptor());

            android.os.Parcel data  = android.os.Parcel.obtain();
            android.os.Parcel reply = android.os.Parcel.obtain();
            try {
                data.writeInterfaceToken("android.debug.IAdbManager");
                data.writeInt(1);
                binder.transact(7, data, reply, 0); // TRANSACTION_setWifiEnabled
                reply.readException();
                cb.onLog("✓ IAdbManager.setWifiEnabled(true) — OK");
                return true;
            } finally { data.recycle(); reply.recycle(); }
        } catch (Exception e) {
            cb.onLog("  IAdbManager: " + e.getMessage());
            return false;
        }
    }

    private boolean trySetpropFallback(Callback cb) {
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            java.lang.reflect.Method set = sp.getMethod("set", String.class, String.class);
            set.invoke(null, "service.adb.tcp.port", "5555");
            set.invoke(null, "ctl.restart", "adbd");
            cb.onLog("  SystemProperties.set: service.adb.tcp.port=5555");
            return true;
        } catch (Exception e) {
            cb.onLog("  SystemProperties fallback: " + e.getMessage());
            return false;
        }
    }

    private int waitForAdbPort(Callback cb, long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        int attempt = 0;
        while (System.currentTimeMillis() < deadline) {
            attempt++;
            if (isPortOpen(5555)) return 5555;
            for (int port = 37000; port <= 44000; port++) {
                if (isPortOpen(port)) return port;
            }
            if (attempt % 3 == 0) cb.onLog("  Поиск порта ADB... попытка " + attempt);
            try { Thread.sleep(1000); } catch (InterruptedException ignored) { break; }
        }
        return -1;
    }

    private boolean isPortOpen(int port) {
        try {
            Socket s = new Socket();
            s.connect(new InetSocketAddress("127.0.0.1", port), 100);
            s.close();
            return true;
        } catch (IOException e) { return false; }
    }

    public int getCurrentAdbPort() {
        if (isPortOpen(5555)) return 5555;
        for (int port = 37000; port <= 44000; port++) if (isPortOpen(port)) return port;
        return -1;
    }
}
