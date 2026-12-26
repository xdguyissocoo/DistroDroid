package com.distrodroid.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

public class InstallService extends Service {
    public static final String ACTION_START_DISTRO = "com.distrodroid.action.INSTALL_DISTRO";
    public static final String ACTION_START_IMPORT = "com.distrodroid.action.IMPORT";
    public static final String ACTION_CANCEL = "com.distrodroid.action.CANCEL";
    public static final String EXTRA_DISTRO_ID = "distro_id";
    public static final String EXTRA_NAME = "name";
    public static final String EXTRA_URI = "uri";
    public static final String EXTRA_DISPLAY = "display";

    public static final String BROADCAST_PROGRESS = "com.distrodroid.INSTALL_PROGRESS";
    public static final String EXTRA_MSG = "msg";
    public static final String EXTRA_PERCENT = "percent";
    public static final String EXTRA_LOG = "log";
    public static final String EXTRA_DONE = "done";
    public static final String EXTRA_OK = "ok";

    private static final String CHANNEL_ID = "distrodroid_install";
    private static final int NOTIF_ID = 1001;

    private volatile boolean running = false;
    private volatile boolean cancelRequested = false;
    private PowerManager.WakeLock wakeLock;
    private WifiManager.WifiLock wifiLock;

    public static volatile String lastLog = "";
    public static volatile String lastMsg = "";
    public static volatile int lastPercent = -1;
    public static volatile boolean lastDone = false;
    public static volatile boolean lastOk = false;
    public static volatile boolean isRunning = false;

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) return START_NOT_STICKY;
        String action = intent.getAction();
        if (ACTION_CANCEL.equals(action)) {
            cancelRequested = true;
            appendLog("Cancel requested...");
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (running) {
            appendLog("Install already running.");
            return START_NOT_STICKY;
        }
        if (ACTION_START_DISTRO.equals(action)) {
            final String distroId = intent.getStringExtra(EXTRA_DISTRO_ID);
            startForegroundWithNotif("Preparing install...");
            running = true; isRunning = true; cancelRequested = false; lastDone = false;
            new Thread(() -> runDistroInstall(distroId), "dd-install").start();
        } else if (ACTION_START_IMPORT.equals(action)) {
            final String id = intent.getStringExtra(EXTRA_DISTRO_ID);
            final String name = intent.getStringExtra(EXTRA_NAME);
            final String uriStr = intent.getStringExtra(EXTRA_URI);
            final String display = intent.getStringExtra(EXTRA_DISPLAY);
            startForegroundWithNotif("Preparing import...");
            running = true; isRunning = true; cancelRequested = false; lastDone = false;
            new Thread(() -> runImport(id, name, uriStr, display), "dd-import").start();
        }
        return START_STICKY;
    }

    private void startForegroundWithNotif(String text) {
        Notification n = buildNotif(text, -1, true);
        startForeground(NOTIF_ID, n);
        acquireLocks();
    }

    private void acquireLocks() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "DistroDroid:Install");
            wakeLock.acquire(3 * 60 * 60 * 1000L); // 3h safety cap
        } catch (Throwable ignored) {}
        try {
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "DistroDroid:Install");
            wifiLock.acquire();
        } catch (Throwable ignored) {}
    }

    private void releaseLocks() {
        try { if (wakeLock != null && wakeLock.isHeld()) wakeLock.release(); } catch (Throwable ignored) {}
        try { if (wifiLock != null && wifiLock.isHeld()) wifiLock.release(); } catch (Throwable ignored) {}
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "Distro installs", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("Shows progress while installing a Linux distro");
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            nm.createNotificationChannel(ch);
        }
    }

    private Notification buildNotif(String text, int percent, boolean ongoing) {
        Intent open = new Intent(this, InstallActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));

        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) b = new Notification.Builder(this, CHANNEL_ID);
        else b = new Notification.Builder(this);
        b.setContentTitle("DistroDroid")
         .setContentText(text)
         .setSmallIcon(android.R.drawable.stat_sys_download)
         .setContentIntent(pi)
         .setOngoing(ongoing)
         .setOnlyAlertOnce(true);
        if (percent >= 0) b.setProgress(100, percent, false);
        else if (ongoing) b.setProgress(0, 0, true);
        return b.build();
    }

    private void updateNotif(String text, int percent, boolean ongoing) {
        lastMsg = text; lastPercent = percent;
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        nm.notify(NOTIF_ID, buildNotif(text, percent, ongoing));
        broadcast(text, percent, null, false, false);
    }

    private void appendLog(String line) {
        String s = lastLog;
        if (s == null) s = "";
        if (s.length() > 12000) s = s.substring(s.length() - 8000);
        lastLog = s + line + "\n";
        broadcast(lastMsg, lastPercent, line, false, false);
    }

    private void broadcast(String msg, int percent, String logLine, boolean done, boolean ok) {
        Intent i = new Intent(BROADCAST_PROGRESS);
        i.setPackage(getPackageName());
        i.putExtra(EXTRA_MSG, msg);
        i.putExtra(EXTRA_PERCENT, percent);
        if (logLine != null) i.putExtra(EXTRA_LOG, logLine);
        i.putExtra(EXTRA_DONE, done);
        i.putExtra(EXTRA_OK, ok);
        sendBroadcast(i);
    }

    private DistroManager.LogCallback cb() {
        return new DistroManager.LogCallback() {
            @Override public void onLog(String line) { appendLog(line); }
            @Override public void onProgress(int percent, String msg) { updateNotif(msg, percent, true); }
            @Override public void onDone(boolean ok, String msg) { appendLog(msg); }
        };
    }

    private void finishRun(boolean ok, String msg) {
        lastDone = true; lastOk = ok; lastMsg = msg; isRunning = false; running = false;
        releaseLocks();
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) b = new Notification.Builder(this, CHANNEL_ID);
        else b = new Notification.Builder(this);
        Intent open = new Intent(this, ok ? MainActivity.class : InstallActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 1, open, PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
        b.setContentTitle("DistroDroid")
         .setContentText(msg)
         .setSmallIcon(ok ? android.R.drawable.stat_sys_download_done : android.R.drawable.stat_notify_error)
         .setContentIntent(pi)
         .setAutoCancel(true)
         .setOngoing(false);
        nm.notify(NOTIF_ID + 1, b.build());
        broadcast(msg, 100, null, true, ok);
        stopForeground(true);
        stopSelf();
    }

    private void runDistroInstall(String distroId) {
        DistroManager dm = new DistroManager(this);
        Distro d = DistroCatalog.byId(distroId);
        if (d == null) { finishRun(false, "Unknown distro: " + distroId); return; }
        lastLog = "";
        appendLog("==> Installing " + d.name);
        appendLog("Target: " + dm.rootfsDir(d.id).getAbsolutePath());
        File archive = null;
        try {
            dm.ensureProotInstalled(cb());
            File root = dm.rootfsDir(d.id);
            if (root.exists()) dm.deleteRecursive(root);
            root.mkdirs();

            String url = d.installUrl;
            if ("GENTOO_LATEST".equals(url)) {
                updateNotif("Resolving latest Gentoo stage3...", -1, true);
                url = dm.resolveGentooUrl(cb());
            }
            appendLog("Source: " + url);

            String fileName = url.substring(url.lastIndexOf('/') + 1);
            if (fileName.isEmpty() || !fileName.contains(".")) fileName = d.id + ".tar.gz";
            archive = new File(dm.tmpDir(), fileName);
            if (archive.exists()) archive.delete();

            dm.downloadToFile(url, archive, cb());
            if (cancelRequested) throw new RuntimeException("Cancelled");

            updateNotif("Extracting rootfs...", -1, true);
            dm.extractArchive(archive, root, cb());

            updateNotif("Configuring...", -1, true);
            dm.setupDistro(d.id, d.name, cb());

            try { if (archive.exists()) archive.delete(); } catch (Throwable ignored) {}
            appendLog("==> DONE. " + d.name + " is ready.");
            finishRun(true, d.name + " installed");
        } catch (Throwable t) {
            final String msg = (t.getMessage() != null && !t.getMessage().isEmpty()) ? t.getMessage() : t.toString();
            appendLog("ERROR: " + msg);
            try { if (archive != null && archive.exists()) archive.delete(); } catch (Throwable ignored) {}
            try { dm.deleteRecursive(dm.distroDir(d.id)); } catch (Throwable ignored) {}
            finishRun(false, "Install failed: " + msg);
        }
    }

    private void runImport(String id, String name, String uriStr, String displayName) {
        DistroManager dm = new DistroManager(this);
        lastLog = "";
        appendLog("==> Importing custom image: " + name);
        File archive = null;
        try {
            dm.ensureProotInstalled(cb());
            File root = dm.rootfsDir(id);
            if (root.exists()) dm.deleteRecursive(root);
            root.mkdirs();

            Uri uri = Uri.parse(uriStr);
            String fname = displayName != null ? displayName : ("import-" + System.currentTimeMillis());
            archive = new File(dm.tmpDir(), fname);
            if (archive.exists()) archive.delete();

            appendLog("Copying file into app storage...");
            updateNotif("Copying selected file...", -1, true);
            InputStream in = getContentResolver().openInputStream(uri);
            if (in == null) throw new RuntimeException("Could not open selected file");
            FileOutputStream os = new FileOutputStream(archive);
            byte[] buf = new byte[65536];
            long got = 0; int n; long last = System.currentTimeMillis();
            while ((n = in.read(buf)) >= 0) {
                os.write(buf, 0, n);
                got += n;
                long now = System.currentTimeMillis();
                if (now - last > 800) { last = now; updateNotif("Copying: " + DistroManager.humanSize(got), -1, true); }
            }
            os.close(); in.close();
            appendLog("Copied: " + DistroManager.humanSize(got));

            updateNotif("Extracting...", -1, true);
            dm.extractArchive(archive, root, cb());

            updateNotif("Configuring...", -1, true);
            dm.setupDistro(id, name, cb());

            try { if (archive.exists()) archive.delete(); } catch (Throwable ignored) {}
            appendLog("==> DONE. " + name + " is ready.");
            finishRun(true, name + " imported");
        } catch (Throwable t) {
            final String msg = (t.getMessage() != null && !t.getMessage().isEmpty()) ? t.getMessage() : t.toString();
            appendLog("ERROR: " + msg);
            try { if (archive != null && archive.exists()) archive.delete(); } catch (Throwable ignored) {}
            try { dm.deleteRecursive(dm.distroDir(id)); } catch (Throwable ignored) {}
            finishRun(false, "Import failed: " + msg);
        }
    }
}
