package com.distrodroid.app;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.List;

public class DesktopActivity extends Activity {
    private WebView webView;
    private DistroManager dm;
    private String distroId;
    private String distroName;
    private final Handler main = new Handler(Looper.getMainLooper());
    private LocalHttpWsServer server;
    private TerminalBridge bridge;
    private TextView status;
    private final int vncPort = 5901;
    private final int httpPort = 6081;
    private int connectAttempts = 0;
    private boolean started = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_desktop);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        distroId = getIntent().getStringExtra("distro_id");
        distroName = getIntent().getStringExtra("distro_name");
        if (distroId == null) distroId = "debian";
        if (distroName == null) distroName = distroId;

        ((TextView) findViewById(R.id.desktop_title)).setText(distroName + " - Desktop");
        status = findViewById(R.id.desktop_status);
        findViewById(R.id.btn_back).setOnClickListener(v -> finish());
        findViewById(R.id.btn_help).setOnClickListener(v -> {
            Intent i = new Intent(this, TerminalActivity.class);
            i.putExtra("distro_id", distroId);
            i.putExtra("distro_name", distroName);
            i.putExtra("command", "export HOME=/root; /usr/local/bin/distrodroid-desktop");
            i.putExtra("desktop_mode", true);
            startActivity(i);
        });

        webView = findViewById(R.id.web_desktop);
        dm = new DistroManager(this);

        setupWebView();
        startDesktop();
    }

    private void setupWebView() {
        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setAllowFileAccess(true);
        ws.setAllowContentAccess(true);
        ws.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        webView.setWebChromeClient(new WebChromeClient());
        webView.setWebViewClient(new WebViewClient());
    }

    private void startDesktop() {
        if (started) return;
        started = true;
        status.setText("Preparing desktop session...");
        try {
            dm.ensureProotInstalled(new DistroManager.LogCallback() {
                public void onLog(String line) {}
                public void onProgress(int percent, String msg) {}
                public void onDone(boolean ok, String msg) {}
            });
        } catch (Exception e) {
            status.setText("proot error: " + e.getMessage());
            return;
        }

        if (!dm.isInstalled(distroId)) {
            status.setText("Distro not installed");
            return;
        }

        try { installDesktopHelper(); } catch (Throwable t) { /* ignore */ }

        // Start local HTTP server (serves noVNC + websocket proxy to VNC)
        try {
            if (server != null) server.stop();
            server = new LocalHttpWsServer(this, httpPort, "127.0.0.1", vncPort, "novnc");
            server.start();
        } catch (Exception e) {
            status.setText("Local server error: " + e.getMessage());
            return;
        }

        // Start VNC server inside proot via command
        String cmd = desktopCommand();
        List<String> cmdList = dm.buildProotCommand(distroId, cmd);
        String[] argv = cmdList.toArray(new String[0]);
        String[] env = dm.buildProotEnv();
        String cwd = dm.rootfsDir(distroId).getAbsolutePath();

        WebView hidden = new WebView(this);
        hidden.getSettings().setJavaScriptEnabled(true);
        hidden.loadData("<html><body>log</body></html>", "text/html", "utf-8");
        bridge = new TerminalBridge(hidden, () -> main.post(() -> status.setText("Desktop session exited. Tap 'Desktop Shell' to see logs / retry.")));
        bridge.start(argv, env, cwd, 100, 30);

        status.setText("Starting VNC desktop... First run installs XFCE + TigerVNC (can take several minutes).");
        main.postDelayed(this::tryConnectLoop, 5000);
    }

    private void tryConnectLoop() {
        connectAttempts++;
        if (isPortOpen("127.0.0.1", vncPort)) {
            status.setText("VNC is up. Connecting...");
            openNoVnc();
            return;
        }
        status.setText("Waiting for desktop... (" + connectAttempts + ") First run may take a while while packages install. Tap 'Desktop Shell' to watch progress.");
        if (connectAttempts < 180) { // ~15 minutes
            main.postDelayed(this::tryConnectLoop, 5000);
        } else {
            status.setText("Timed out waiting for VNC. Tap 'Desktop Shell' and run: distrodroid-desktop");
        }
    }

    private boolean isPortOpen(String host, int port) {
        java.net.Socket s = null;
        try {
            s = new java.net.Socket();
            s.connect(new java.net.InetSocketAddress(host, port), 800);
            return true;
        } catch (Throwable t) {
            return false;
        } finally {
            try { if (s != null) s.close(); } catch (Throwable ignored) {}
        }
    }

    private void openNoVnc() {
        String url = "http://127.0.0.1:" + httpPort + "/vnc_lite.html?host=127.0.0.1&port=" + httpPort + "&path=websockify&encrypt=0&autoconnect=1&resize=scale&password=distrodroid";
        webView.loadUrl(url);
    }

    private void installDesktopHelper() throws Exception {
        File root = dm.rootfsDir(distroId);
        File bin = new File(root, "usr/local/bin/distrodroid-desktop");
        File log = new File(root, "var/log");
        log.mkdirs();
        String script = "#!/bin/sh\n"
            + "set -e\n"
            + "export DISPLAY=:1\n"
            + "export HOME=/root\n"
            + "export USER=root\n"
            + "mkdir -p /root/.vnc /tmp /var/log\n"
            + "LOG=/var/log/distrodroid-desktop.log\n"
            + "echo '=== distrodroid-desktop start ===' | tee -a \"$LOG\"\n"
            + "if ! command -v vncserver >/dev/null 2>&1 && ! command -v Xtigervnc >/dev/null 2>&1; then\n"
            + "  echo 'Installing desktop packages (XFCE + VNC)...' | tee -a \"$LOG\"\n"
            + "  if command -v apt-get >/dev/null 2>&1; then\n"
            + "    apt-get update 2>&1 | tee -a \"$LOG\" || true\n"
            + "    DEBIAN_FRONTEND=noninteractive apt-get install -y tigervnc-standalone-server tigervnc-common dbus-x11 xfce4 xfce4-terminal xterm fonts-dejavu-core 2>&1 | tee -a \"$LOG\" || "
            + "    DEBIAN_FRONTEND=noninteractive apt-get install -y tightvncserver xfce4 xfce4-terminal xterm dbus-x11 2>&1 | tee -a \"$LOG\" || true\n"
            + "  elif command -v pacman >/dev/null 2>&1; then\n"
            + "    pacman -Sy --noconfirm tigervnc xfce4 xfce4-terminal xterm dbus 2>&1 | tee -a \"$LOG\" || true\n"
            + "  elif command -v apk >/dev/null 2>&1; then\n"
            + "    apk add --no-cache tigervnc xfce4 xfce4-terminal dbus-x11 xterm font-dejavu 2>&1 | tee -a \"$LOG\" || true\n"
            + "  elif command -v emerge >/dev/null 2>&1; then\n"
            + "    echo 'Gentoo detected: install desktop manually: emerge --ask net-misc/tigervnc xfce-base/xfce4-meta' | tee -a \"$LOG\"\n"
            + "  fi\n"
            + "fi\n"
            + "mkdir -p /root/.vnc\n"
            + "cat > /root/.vnc/xstartup << 'XST'\n"
            + "#!/bin/sh\n"
            + "unset SESSION_MANAGER\n"
            + "unset DBUS_SESSION_BUS_ADDRESS\n"
            + "export XKL_XMODMAP_DISABLE=1\n"
            + "if command -v startxfce4 >/dev/null 2>&1; then\n"
            + "  exec dbus-launch --exit-with-session startxfce4\n"
            + "elif command -v startlxde >/dev/null 2>&1; then\n"
            + "  exec startlxde\n"
            + "elif command -v mate-session >/dev/null 2>&1; then\n"
            + "  exec mate-session\n"
            + "else\n"
            + "  exec xterm\n"
            + "fi\n"
            + "XST\n"
            + "chmod +x /root/.vnc/xstartup\n"
            + "if command -v vncpasswd >/dev/null 2>&1; then\n"
            + "  printf 'distrodroid\\ndistrodroid\\n\\n' | vncpasswd /root/.vnc/passwd >/dev/null 2>&1 || true\n"
            + "fi\n"
            + "echo 'Starting VNC on 127.0.0.1:5901 (:1)...' | tee -a \"$LOG\"\n"
            + "vncserver -kill :1 >/dev/null 2>&1 || true\n"
            + "rm -f /tmp/.X1-lock /tmp/.X11-unix/X1 2>/dev/null || true\n"
            + "if command -v vncserver >/dev/null 2>&1; then\n"
            + "  vncserver :1 -geometry 1280x720 -depth 24 -localhost yes -SecurityTypes None --I-KNOW-THIS-IS-INSECURE 2>&1 | tee -a \"$LOG\" || "
            + "  vncserver :1 -geometry 1280x720 -depth 24 -localhost yes 2>&1 | tee -a \"$LOG\" || "
            + "  vncserver :1 -geometry 1280x720 -depth 24 2>&1 | tee -a \"$LOG\" || true\n"
            + "elif command -v Xtigervnc >/dev/null 2>&1; then\n"
            + "  Xtigervnc :1 -geometry 1280x720 -depth 24 -localhost -SecurityTypes None -rfbport 5901 >> \"$LOG\" 2>&1 &\n"
            + "  sleep 2\n"
            + "  DISPLAY=:1 dbus-launch --exit-with-session startxfce4 >> \"$LOG\" 2>&1 &\n"
            + "fi\n"
            + "echo 'VNC server started (or attempted). Password (if asked): distrodroid' | tee -a \"$LOG\"\n"
            + "tail -f /root/.vnc/*:1.log 2>/dev/null || tail -f /var/log/distrodroid-desktop.log 2>/dev/null || tail -f /dev/null\n";
        dm.writeFile(bin, script);
        bin.setExecutable(true, false);
    }

    private String desktopCommand() {
        return "export HOME=/root; export USER=root; chmod +x /usr/local/bin/distrodroid-desktop 2>/dev/null; /usr/local/bin/distrodroid-desktop";
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try { if (server != null) server.stop(); } catch (Throwable ignored) {}
        try { if (bridge != null) bridge.stop(); } catch (Throwable ignored) {}
        try { if (webView != null) webView.destroy(); } catch (Throwable ignored) {}
    }
}
