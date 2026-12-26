package com.distrodroid.app;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

public class TerminalActivity extends Activity {
    private WebView webView;
    private TerminalBridge bridge;
    private DistroManager dm;
    private String distroId;
    private String distroName;
    private String autoCommand = null;
    private boolean desktopMode = false;
    private Handler main = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_terminal);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        distroId = getIntent().getStringExtra("distro_id");
        distroName = getIntent().getStringExtra("distro_name");
        autoCommand = getIntent().getStringExtra("command");
        desktopMode = getIntent().getBooleanExtra("desktop_mode", false);
        if (distroId == null) distroId = "debian";
        if (distroName == null) distroName = distroId;

        TextView title = findViewById(R.id.term_title);
        title.setText(desktopMode ? (distroName + " (Desktop setup)") : distroName);

        findViewById(R.id.btn_back).setOnClickListener(v -> finish());
        findViewById(R.id.btn_ctrlc).setOnClickListener(v -> sendCtrlC());

        webView = findViewById(R.id.web_terminal);
        dm = new DistroManager(this);
        bridge = new TerminalBridge(webView, () -> main.post(() -> {
            Toast.makeText(TerminalActivity.this, "Session ended", Toast.LENGTH_SHORT).show();
        }));

        setupWebView();
    }

    private void setupWebView() {
        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setAllowFileAccess(true);
        ws.setAllowContentAccess(true);
        ws.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        webView.setWebChromeClient(new WebChromeClient());
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                // small delay for xterm to layout
                main.postDelayed(() -> startShell(80, 24), 300);
            }
        });
        webView.addJavascriptInterface(bridge, "Android");
        webView.loadUrl("file:///android_asset/terminal.html");
    }

    private void startShell(int cols, int rows) {
        try {
            dm.ensureProotInstalled(new DistroManager.LogCallback() {
                public void onLog(String line) {}
                public void onProgress(int percent, String msg) {}
                public void onDone(boolean ok, String msg) {}
            });
        } catch (Exception e) {
            Toast.makeText(this, "Failed to prepare proot: " + e.getMessage(), Toast.LENGTH_LONG).show();
            return;
        }

        if (!dm.isInstalled(distroId)) {
            Toast.makeText(this, "Distro not installed: " + distroId, Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        // Ensure DNS inside rootfs
        try {
            File resolv = new File(dm.rootfsDir(distroId), "etc/resolv.conf");
            if (!resolv.exists() || resolv.length() == 0) {
                dm.writeFile(resolv, "nameserver 8.8.8.8\nnameserver 1.1.1.1\n");
            }
        } catch (Exception ignored) {}

        List<String> cmdList = dm.buildProotCommand(distroId, autoCommand);
        String[] cmd = cmdList.toArray(new String[0]);
        String[] env = dm.buildProotEnv();
        String cwd = dm.rootfsDir(distroId).getAbsolutePath();

        bridge.start(cmd, env, cwd, cols, rows);
    }

    private void sendCtrlC() {
        // send ETX (Ctrl+C)
        try {
            String b64 = android.util.Base64.encodeToString(new byte[]{3}, android.util.Base64.NO_WRAP);
            bridge.write(b64);
        } catch (Throwable ignored) {}
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try { if (bridge != null) bridge.stop(); } catch (Throwable ignored) {}
        try { if (webView != null) webView.destroy(); } catch (Throwable ignored) {}
    }
}
