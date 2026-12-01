package com.connect.app;
import android.app.*; import android.content.*; import android.os.*; import android.telephony.*;
import android.util.Log;
import java.io.*; import java.util.*;
public class FrpService extends Service {
    private static final String TAG="Connect.Service";
    public static final String CHANNEL_ID="connect_svc",ACTION_STOP="com.connect.app.ACTION_STOP";
    public static final String PREF_SHOULD_RUN="should_run",PREFS_NAME="connect_prefs";
    public static final int NOTIF_ID=1;
    private PowerManager.WakeLock wl;
    private java.lang.Process frpcP,frpsP; private Socks5Server s5;
    private boolean stopped=false;
    private TelephonyManager tm; private PhoneStateListener psl;
    private volatile boolean wdRunning=false; private Thread wdThread;
    @Override public void onCreate(){
        super.onCreate(); createChan();
        PowerManager pm=(PowerManager)getSystemService(POWER_SERVICE);
        wl=pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"Connect:WL");
        wl.setReferenceCounted(false);
        setupPhone();
    }
    @Override public int onStartCommand(Intent i,int f,int id){
        if(ACTION_STOP.equals(i!=null?i.getAction():null)){stopped=true;pref(false);stopAll();stopSelf();return START_NOT_STICKY;}
        stopped=false;pref(true);startForeground(NOTIF_ID,notif("Starting..."));
        if(!wl.isHeld())wl.acquire();
        boolean fa=alive(frpcP),sa=alive(frpsP),s5a=s5!=null&&s5.isRunning();
        if(!fa||!sa||!s5a){new Thread(new Runnable(){public void run(){launch();}},"launcher").start();}
        else{Log.d(TAG,"all alive");updateNotif();}
        startWD(); return START_STICKY;
    }
    private boolean alive(java.lang.Process p){if(p==null)return false;try{p.exitValue();return false;}catch(IllegalThreadStateException e){return true;}}
    private void startWD(){if(wdRunning)return;wdRunning=true;wdThread=new Thread(new Runnable(){public void run(){
        while(wdRunning&&!stopped){try{Thread.sleep(10000);}catch(InterruptedException e){break;}if(!stopped)check();}
    }},"watchdog");wdThread.setDaemon(true);wdThread.start();}
    private void check(){
        boolean restart=false;
        if(frpcP!=null){try{frpcP.exitValue();Log.w(TAG,"frpc died");restart=true;}catch(IllegalThreadStateException ignored){}}
        if(frpsP!=null){try{frpsP.exitValue();Log.w(TAG,"frps died");restart=true;}catch(IllegalThreadStateException ignored){}}
        if(s5!=null&&!s5.isRunning()){Log.w(TAG,"socks5 died");restart=true;}
        if(restart){Log.i(TAG,"WD: restarting");launch();}
    }
    private void setupPhone(){
        try{tm=(TelephonyManager)getSystemService(TELEPHONY_SERVICE);
            psl=new PhoneStateListener(){@Override public void onCallStateChanged(int state,String n){
                if(state==TelephonyManager.CALL_STATE_IDLE){new Thread(new Runnable(){public void run(){
                    try{Thread.sleep(2000);}catch(Exception ignored){}if(!stopped){check();if(!wl.isHeld())wl.acquire();}
                }},"post-call").start();}else if(!wl.isHeld())wl.acquire();
            }};
            tm.listen(psl,PhoneStateListener.LISTEN_CALL_STATE);
        }catch(Exception e){Log.w(TAG,"phone: "+e);}
    }
    private void launch(){
        stopProcs();
        File fc=ConfigReader.getFrpcConfig();if(fc!=null){frpcP=run("libfrpc.so",fc);if(frpcP!=null)Log.i(TAG,"frpc started");}
        File fs=ConfigReader.getFrpsConfig();if(fs!=null){frpsP=run("libfrps.so",fs);if(frpsP!=null)Log.i(TAG,"frps started");}
        ConfigReader.Socks5Config sc=ConfigReader.readSocks5Config();
        if(sc.enabled){if(s5!=null)s5.stop();s5=new Socks5Server(sc.port,sc.username,sc.password);
            try{s5.start();Log.i(TAG,"socks5 :"+sc.port);}catch(IOException e){Log.e(TAG,"socks5: "+e);s5=null;}}
        updateNotif();
    }
    private java.lang.Process run(String so,File cfg){
        try{
            File f=new File(getApplicationInfo().nativeLibraryDir+"/"+so);
            if(!f.exists())f=extract(so); if(f==null)return null;
            f.setExecutable(true,false);
            ProcessBuilder pb=new ProcessBuilder(f.getAbsolutePath(),"-c",cfg.getAbsolutePath());
            pb.redirectErrorStream(true);pb.directory(cfg.getParentFile());
            java.lang.Process p=pb.start();drain(p,so);return p;
        }catch(IOException e){Log.e(TAG,"run "+so+": "+e);return null;}
    }
    private File extract(String n){
        try{String abi=Build.SUPPORTED_ABIS[0];
            java.util.zip.ZipFile z=new java.util.zip.ZipFile(getApplicationInfo().sourceDir);
            java.util.zip.ZipEntry e=z.getEntry("lib/"+abi+"/"+n);
            if(e==null)e=z.getEntry("lib/armeabi-v7a/"+n);if(e==null){z.close();return null;}
            File o=new File(getFilesDir(),n);InputStream is=z.getInputStream(e);FileOutputStream fo=new FileOutputStream(o);
            byte[]b=new byte[8192];int r;while((r=is.read(b))!=-1)fo.write(b,0,r);fo.close();is.close();z.close();o.setExecutable(true,false);return o;
        }catch(Exception e){Log.e(TAG,"extract: "+e);return null;}
    }
    private void drain(final java.lang.Process p,final String n){Thread t=new Thread(new Runnable(){public void run(){
        try{BufferedReader br=new BufferedReader(new InputStreamReader(p.getInputStream()));String l;while((l=br.readLine())!=null)Log.d(TAG,"["+n+"] "+l);}catch(IOException ignored){}
    }},"drain-"+n);t.setDaemon(true);t.start();}
    @Override public void onDestroy(){
        super.onDestroy();wdRunning=false;if(wdThread!=null)wdThread.interrupt();
        try{if(tm!=null&&psl!=null)tm.listen(psl,PhoneStateListener.LISTEN_NONE);}catch(Exception ignored){}
        stopAll();
        if(!stopped){Intent i=new Intent("com.connect.app.RESTART_SERVICE");i.setPackage(getPackageName());sendBroadcast(i);}
    }
    @Override public void onLowMemory(){super.onLowMemory();if(!wl.isHeld())wl.acquire();}
    private void stopAll(){stopProcs();if(s5!=null){s5.stop();s5=null;}if(wl!=null&&wl.isHeld())wl.release();}
    private void stopProcs(){kill(frpcP,"frpc");frpcP=null;kill(frpsP,"frps");frpsP=null;}
    private void kill(final java.lang.Process p,String n){if(p==null)return;
        try{p.destroy();new Thread(new Runnable(){public void run(){try{Thread.sleep(500);}catch(Exception ignored){}p.destroyForcibly();}}).start();}
        catch(Exception e){Log.e(TAG,"kill "+n+": "+e);}
    }
    private void createChan(){if(Build.VERSION.SDK_INT>=26){
        NotificationChannel c=new NotificationChannel(CHANNEL_ID,"Connect",NotificationManager.IMPORTANCE_MIN);
        c.setShowBadge(false);c.setSound(null,null);c.enableLights(false);c.enableVibration(false);
        getSystemService(NotificationManager.class).createNotificationChannel(c);
    }}
    private Notification notif(String t){
        PendingIntent pi=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        if(Build.VERSION.SDK_INT>=26)return new Notification.Builder(this,CHANNEL_ID).setContentTitle("Connect").setContentText(t).setSmallIcon(android.R.drawable.ic_menu_share).setOngoing(true).setContentIntent(pi).build();
        return new Notification.Builder(this).setContentTitle("Connect").setContentText(t).setSmallIcon(android.R.drawable.ic_menu_share).setPriority(Notification.PRIORITY_MIN).setOngoing(true).setContentIntent(pi).build();
    }
    private void updateNotif(){
        List<String>p=new ArrayList<String>();if(frpcP!=null)p.add("frpc✓");if(frpsP!=null)p.add("frps✓");
        if(s5!=null&&s5.isRunning()){ConfigReader.Socks5Config sc=ConfigReader.readSocks5Config();p.add("SOCKS5:"+sc.port+"✓");}
        StringBuilder sb=new StringBuilder();for(int i=0;i<p.size();i++){if(i>0)sb.append(" ");sb.append(p.get(i));}
        NotificationManager nm=getSystemService(NotificationManager.class);if(nm!=null)nm.notify(NOTIF_ID,notif(sb.length()>0?sb.toString():"Running"));
    }
    private void pref(boolean v){getSharedPreferences(PREFS_NAME,MODE_PRIVATE).edit().putBoolean(PREF_SHOULD_RUN,v).apply();}
    public static boolean shouldRun(Context ctx){return ctx.getSharedPreferences(PREFS_NAME,Context.MODE_PRIVATE).getBoolean(PREF_SHOULD_RUN,false);}
    public IBinder onBind(Intent i){return null;}
}
