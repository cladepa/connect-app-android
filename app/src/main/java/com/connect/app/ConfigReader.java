package com.connect.app;
import android.os.Environment;
import android.util.Log;
import java.io.*;
public class ConfigReader {
    private static final String TAG = "Connect.Config";
    public static File getConfigDir() {
        File dir = new File(Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_DOCUMENTS), "Connect");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }
    public static void ensureDefaultConfigs() {
        try {
            File dir = getConfigDir();
            File socks5 = new File(dir, "socks5.conf");
            if (!socks5.exists()) writeFile(socks5,
                "port=1080\nenabled=true\n");
            File sshd = new File(dir, "sshd.conf");
            if (!sshd.exists()) writeFile(sshd,
                "port=8022\nusername=connect\npassword=Myconnect\nshell=/system/bin/sh\nenabled=true\n");
            File hint = new File(dir, "frpc.toml.example");
            if (!hint.exists()) writeFile(hint,
                "serverAddr = \"your.server.com\"\nserverPort = 7000\n" +
                "auth.method = \"token\"\nauth.token = \"yourtoken\"\n\n" +
                "[[proxies]]\nname = \"phone-ssh\"\ntype = \"tcp\"\n" +
                "localIP = \"127.0.0.1\"\nlocalPort = 8022\nremotePort = 21822\n\n" +
                "[[proxies]]\nname = \"phone-socks5\"\ntype = \"tcp\"\n" +
                "localIP = \"127.0.0.1\"\nlocalPort = 1080\nremotePort = 21824\n");
        } catch (Exception e) { Log.e(TAG, "ensureDefaultConfigs: " + e); }
    }
    private static void writeFile(File f, String s) throws IOException {
        FileWriter fw = new FileWriter(f); fw.write(s); fw.close();
    }
    public static File getFrpcConfig() {
        File t = new File(getConfigDir(), "frpc.toml"); if (t.exists()) return t;
        File i = new File(getConfigDir(), "frpc.ini"); if (i.exists()) return i;
        return null;
    }
    public static File getFrpsConfig() {
        File t = new File(getConfigDir(), "frps.toml"); if (t.exists()) return t;
        File i = new File(getConfigDir(), "frps.ini"); if (i.exists()) return i;
        return null;
    }
    public static Socks5Config readSocks5Config() {
        Socks5Config cfg = new Socks5Config();
        File f = new File(getConfigDir(), "socks5.conf");
        if (!f.exists()) return cfg;
        try {
            BufferedReader br = new BufferedReader(new FileReader(f));
            String line;
            while ((line = br.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                String[] p = line.split("=", 2);
                if (p.length != 2) continue;
                String k = p[0].trim().toLowerCase(), v = p[1].trim();
                if ("port".equals(k)) cfg.port = Integer.parseInt(v);
                else if ("username".equals(k)) cfg.username = v;
                else if ("password".equals(k)) cfg.password = v;
                else if ("enabled".equals(k)) cfg.enabled = v.equalsIgnoreCase("true") || v.equals("1");
            }
            br.close();
        } catch (Exception e) { Log.e(TAG, "readSocks5Config: " + e); }
        return cfg;
    }
    public static class Socks5Config {
        public int port = 1080;
        public String username = "";
        public String password = "";
        public boolean enabled = true;
    }
}
