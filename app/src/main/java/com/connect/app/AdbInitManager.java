package com.connect.app;
import android.content.Context;
import android.provider.Settings;
public class AdbInitManager {
    private final Context ctx;
    public interface InitCallback { void onProgress(String m); void onSuccess(String m); void onError(String m); }
    public AdbInitManager(Context ctx) { this.ctx = ctx; }
    public void initialize(final InitCallback cb) {
        cb.onProgress("Запуск инициализации...");
        new SelfInit(ctx).run(new SelfInit.Callback() {
            public void onLog(String m) { cb.onProgress(m); }
            public void onSuccess() { cb.onSuccess("✓ Инициализация завершена!\n\n✓ WRITE_SECURE_SETTINGS выдано\n✓ ADB WiFi включён\n✓ Phantom Process Killer отключён"); }
            public void onError(String m) { cb.onError(m); }
        });
    }
    public boolean isInitialized() {
        try { Settings.Global.putInt(ctx.getContentResolver(),"_chk",1); return true; }
        catch(Exception e) { return false; }
    }
}
