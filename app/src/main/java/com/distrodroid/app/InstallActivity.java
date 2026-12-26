package com.distrodroid.app;

import android.Manifest;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

public class InstallActivity extends Activity {
    private static final int REQ_PICK_FILE = 1001;
    private static final int REQ_NOTIF = 1002;

    private DistroManager dm;
    private RadioGroup group;
    private LinearLayout customBox;
    private TextView customPath;
    private EditText customName;
    private Button btnInstall;
    private ProgressBar progress;
    private TextView progressText;
    private TextView logText;

    private Uri pickedUri = null;
    private String pickedDisplayName = null;
    private volatile boolean installing = false;

    private final BroadcastReceiver recv = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null) return;
            if (!InstallService.BROADCAST_PROGRESS.equals(intent.getAction())) return;
            String msg = intent.getStringExtra(InstallService.EXTRA_MSG);
            int pct = intent.getIntExtra(InstallService.EXTRA_PERCENT, -1);
            String log = intent.getStringExtra(InstallService.EXTRA_LOG);
            boolean done = intent.getBooleanExtra(InstallService.EXTRA_DONE, false);
            boolean ok = intent.getBooleanExtra(InstallService.EXTRA_OK, false);
            if (log != null) appendLogLocal(log);
            if (msg != null) {
                if (pct >= 0) {
                    progress.setIndeterminate(false);
                    progress.setProgress(Math.max(0, Math.min(100, pct)));
                } else {
                    progress.setIndeterminate(true);
                }
                progressText.setText(msg);
            }
            if (done) {
                installing = false;
                btnInstall.setEnabled(true);
                progress.setIndeterminate(false);
                if (ok) {
                    progress.setProgress(100);
                    Toast.makeText(InstallActivity.this, msg, Toast.LENGTH_LONG).show();
                } else {
                    Toast.makeText(InstallActivity.this, msg, Toast.LENGTH_LONG).show();
                }
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_install);
        dm = new DistroManager(this);

        group = findViewById(R.id.distro_group);
        customBox = findViewById(R.id.custom_box);
        customPath = findViewById(R.id.custom_path);
        customName = findViewById(R.id.custom_name);
        btnInstall = findViewById(R.id.btn_start_install);
        progress = findViewById(R.id.progress);
        progressText = findViewById(R.id.progress_text);
        logText = findViewById(R.id.log_text);

        findViewById(R.id.btn_back).setOnClickListener(v -> finish());
        findViewById(R.id.btn_pick_file).setOnClickListener(v -> pickFile());

        buildOptions();

        btnInstall.setOnClickListener(v -> {
            if (installing || InstallService.isRunning) {
                Toast.makeText(this, "Installation already running in background", Toast.LENGTH_SHORT).show();
                return;
            }
            startInstall();
        });

        restoreState();
        ensureNotifPermission();
    }

    @Override
    protected void onResume() {
        super.onResume();
        IntentFilter f = new IntentFilter(InstallService.BROADCAST_PROGRESS);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(recv, f, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(recv, f);
        }
        restoreState();
    }

    @Override
    protected void onPause() {
        super.onPause();
        try { unregisterReceiver(recv); } catch (Throwable ignored) {}
    }

    private void restoreState() {
        if (InstallService.isRunning) {
            installing = true;
            btnInstall.setEnabled(false);
            progressText.setText(InstallService.lastMsg != null ? InstallService.lastMsg : "Installing in background...");
            if (InstallService.lastPercent >= 0) {
                progress.setIndeterminate(false);
                progress.setProgress(InstallService.lastPercent);
            } else {
                progress.setIndeterminate(true);
            }
        } else {
            installing = false;
            btnInstall.setEnabled(true);
        }
        if (InstallService.lastLog != null && !InstallService.lastLog.isEmpty()) {
            logText.setText(InstallService.lastLog);
        }
    }

    private void ensureNotifPermission() {
        if (Build.VERSION.SDK_INT < 23) return;
        List<String> needed = new java.util.ArrayList<String>();
        if (Build.VERSION.SDK_INT >= 33) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) needed.add(Manifest.permission.POST_NOTIFICATIONS);
            if (checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) != PackageManager.PERMISSION_GRANTED) needed.add(Manifest.permission.READ_MEDIA_IMAGES);
            if (checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO) != PackageManager.PERMISSION_GRANTED) needed.add(Manifest.permission.READ_MEDIA_VIDEO);
            if (checkSelfPermission(Manifest.permission.READ_MEDIA_AUDIO) != PackageManager.PERMISSION_GRANTED) needed.add(Manifest.permission.READ_MEDIA_AUDIO);
        } else {
            if (checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) needed.add(Manifest.permission.READ_EXTERNAL_STORAGE);
        }
        if (!needed.isEmpty()) requestPermissions(needed.toArray(new String[0]), REQ_NOTIF);
    }

    private void buildOptions() {
        List<Distro> distros = DistroCatalog.all();
        int idBase = 1000;
        for (int i = 0; i < distros.size(); i++) {
            Distro d = distros.get(i);
            RadioButton rb = new RadioButton(this);
            rb.setId(idBase + i);
            rb.setText(d.name + "\n" + d.description + "  (~" + d.approxSizeMb + " MB)");
            rb.setTextColor(0xFFE6EDF3);
            rb.setPadding(8, 20, 8, 20);
            rb.setTag(d.id);
            group.addView(rb);
        }
        RadioButton custom = new RadioButton(this);
        custom.setId(idBase + distros.size());
        custom.setText("Import custom image (ISO / rootfs tar)\nPick your own .iso, .tar, .tar.gz, .tar.xz, .tar.zst");
        custom.setTextColor(0xFFE6EDF3);
        custom.setPadding(8, 20, 8, 20);
        custom.setTag("custom");
        group.addView(custom);

        group.check(idBase);

        group.setOnCheckedChangeListener((g, checkedId) -> {
            RadioButton rb = findViewById(checkedId);
            boolean isCustom = rb != null && "custom".equals(rb.getTag());
            customBox.setVisibility(isCustom ? View.VISIBLE : View.GONE);
        });
    }

    private void pickFile() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        String[] mimes = new String[] {
            "application/x-tar",
            "application/gzip",
            "application/x-gzip",
            "application/x-xz",
            "application/x-compressed-tar",
            "application/zstd",
            "application/octet-stream",
            "application/x-iso9660-image"
        };
        intent.putExtra(Intent.EXTRA_MIME_TYPES, mimes);
        startActivityForResult(intent, REQ_PICK_FILE);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_FILE && resultCode == RESULT_OK && data != null) {
            pickedUri = data.getData();
            try {
                // persist read permission so background service can read it
                final int takeFlags = data.getFlags() & (Intent.FLAG_GRANT_READ_URI_PERMISSION);
                if (pickedUri != null) getContentResolver().takePersistableUriPermission(pickedUri, takeFlags);
            } catch (Throwable ignored) {}
            pickedDisplayName = queryName(pickedUri);
            customPath.setText(pickedDisplayName != null ? pickedDisplayName : pickedUri.toString());
            if (customName.getText().toString().trim().isEmpty() && pickedDisplayName != null) {
                String n = pickedDisplayName.replaceAll("\\.(tar\\.gz|tar\\.xz|tar\\.zst|tgz|tar|iso)$", "");
                n = n.replaceAll("[^a-zA-Z0-9._-]", "-");
                customName.setText(n);
            }
        }
    }

    private String queryName(Uri uri) {
        Cursor cursor = null;
        try {
            cursor = getContentResolver().query(uri, null, null, null, null);
            if (cursor != null && cursor.moveToFirst()) {
                int idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) return cursor.getString(idx);
            }
        } catch (Throwable ignored) {
        } finally {
            try { if (cursor != null) cursor.close(); } catch (Throwable ignored) {}
        }
        return null;
    }

    private void startInstall() {
        int checked = group.getCheckedRadioButtonId();
        RadioButton rb = findViewById(checked);
        if (rb == null) { Toast.makeText(this, "Pick a distro", Toast.LENGTH_SHORT).show(); return; }
        String tag = String.valueOf(rb.getTag());

        if ("custom".equals(tag)) {
            if (pickedUri == null) { Toast.makeText(this, "Pick an ISO or rootfs file first", Toast.LENGTH_SHORT).show(); return; }
            String name = customName.getText().toString().trim();
            if (name.isEmpty()) name = (pickedDisplayName != null ? pickedDisplayName : "custom");
            final String finalName = name;
            final String id = DistroManager.sanitize(name.toLowerCase().replace(" ", "-"));
            if (dm.isInstalled(id)) {
                Toast.makeText(this, "A distro named '" + id + "' is already installed. Choose a different name or remove it first.", Toast.LENGTH_LONG).show();
                return;
            }
            Intent si = new Intent(this, InstallService.class);
            si.setAction(InstallService.ACTION_START_IMPORT);
            si.putExtra(InstallService.EXTRA_DISTRO_ID, id);
            si.putExtra(InstallService.EXTRA_NAME, finalName);
            si.putExtra(InstallService.EXTRA_URI, pickedUri.toString());
            si.putExtra(InstallService.EXTRA_DISPLAY, pickedDisplayName);
            startServiceCompat(si);
        } else {
            Distro d = DistroCatalog.byId(tag);
            if (d == null) { Toast.makeText(this, "Unknown distro", Toast.LENGTH_SHORT).show(); return; }
            if (dm.isInstalled(d.id)) {
                Toast.makeText(this, d.name + " is already installed. Remove it first to reinstall.", Toast.LENGTH_LONG).show();
                return;
            }
            Intent si = new Intent(this, InstallService.class);
            si.setAction(InstallService.ACTION_START_DISTRO);
            si.putExtra(InstallService.EXTRA_DISTRO_ID, d.id);
            startServiceCompat(si);
        }

        installing = true;
        btnInstall.setEnabled(false);
        progress.setIndeterminate(true);
        progressText.setText("Starting background install...");
        logText.setText("");
        InstallService.lastLog = "";
        InstallService.lastDone = false;
        Toast.makeText(this, "Install started in background. You can leave the app.", Toast.LENGTH_LONG).show();
    }

    private void startServiceCompat(Intent i) {
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
        else startService(i);
    }

    private void appendLogLocal(String line) {
        CharSequence old = logText.getText();
        String s = (old == null ? "" : old.toString());
        if (s.length() > 12000) s = s.substring(s.length() - 8000);
        s = s + line + "\n";
        logText.setText(s);
    }
}
