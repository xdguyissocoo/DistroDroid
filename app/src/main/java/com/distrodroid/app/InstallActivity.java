package com.distrodroid.app;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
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

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.List;

public class InstallActivity extends Activity {
    private static final int REQ_PICK_FILE = 1001;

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
            if (installing) {
                Toast.makeText(this, "Installation already running", Toast.LENGTH_SHORT).show();
                return;
            }
            startInstall();
        });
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
        // custom option
        RadioButton custom = new RadioButton(this);
        custom.setId(idBase + distros.size());
        custom.setText("Import custom image (ISO / rootfs tar)\nPick your own .iso, .tar, .tar.gz, .tar.xz, .tar.zst");
        custom.setTextColor(0xFFE6EDF3);
        custom.setPadding(8, 20, 8, 20);
        custom.setTag("custom");
        group.addView(custom);

        group.check(idBase); // default debian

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
            runInstallCustom(id, finalName, pickedUri, pickedDisplayName);
        } else {
            Distro d = DistroCatalog.byId(tag);
            if (d == null) { Toast.makeText(this, "Unknown distro", Toast.LENGTH_SHORT).show(); return; }
            if (dm.isInstalled(d.id)) {
                Toast.makeText(this, d.name + " is already installed. Remove it first to reinstall.", Toast.LENGTH_LONG).show();
                return;
            }
            runInstallDistro(d);
        }
    }

    private void appendLog(String line) {
        runOnUiThread(() -> {
            CharSequence old = logText.getText();
            String s = (old == null ? "" : old.toString());
            if (s.length() > 12000) s = s.substring(s.length() - 8000);
            s = s + line + "\n";
            logText.setText(s);
        });
    }

    private void setProgressUi(int pct, String msg) {
        runOnUiThread(() -> {
            if (pct >= 0) {
                progress.setIndeterminate(false);
                progress.setProgress(Math.max(0, Math.min(100, pct)));
            } else {
                progress.setIndeterminate(true);
            }
            progressText.setText(msg);
        });
    }

    private DistroManager.LogCallback cb() {
        return new DistroManager.LogCallback() {
            @Override public void onLog(String line) { appendLog(line); }
            @Override public void onProgress(int percent, String msg) { setProgressUi(percent, msg); }
            @Override public void onDone(boolean ok, String msg) { appendLog(msg); }
        };
    }

    private void runInstallDistro(final Distro d) {
        installing = true;
        btnInstall.setEnabled(false);
        progress.setIndeterminate(true);
        progressText.setText("Starting...");
        logText.setText("");
        appendLog("==> Installing " + d.name);
        appendLog("Target: " + dm.rootfsDir(d.id).getAbsolutePath());

        new Thread(() -> {
            File archive = null;
            try {
                dm.ensureProotInstalled(cb());
                // clean target
                File root = dm.rootfsDir(d.id);
                if (root.exists()) dm.deleteRecursive(root);
                root.mkdirs();

                String url = d.installUrl;
                if ("GENTOO_LATEST".equals(url)) {
                    setProgressUi(-1, "Resolving latest Gentoo stage3...");
                    url = dm.resolveGentooUrl(cb());
                }
                appendLog("Source: " + url);

                String fileName = url.substring(url.lastIndexOf('/') + 1);
                if (fileName.isEmpty() || !fileName.contains(".")) fileName = d.id + ".tar.gz";
                archive = new File(dm.tmpDir(), fileName);
                if (archive.exists()) archive.delete();

                dm.downloadToFile(url, archive, cb());

                setProgressUi(-1, "Extracting rootfs...");
                dm.extractArchive(archive, root, cb());

                setProgressUi(-1, "Configuring...");
                dm.setupDistro(d.id, d.name, cb());

                // cleanup
                try { if (archive.exists()) archive.delete(); } catch (Throwable ignored) {}

                setProgressUi(100, "Installed!");
                appendLog("==> DONE. " + d.name + " is ready.");
                runOnUiThread(() -> {
                    installing = false;
                    btnInstall.setEnabled(true);
                    Toast.makeText(InstallActivity.this, d.name + " installed", Toast.LENGTH_LONG).show();
                });
            } catch (final Throwable t) {
                final String msg = (t.getMessage() != null && !t.getMessage().isEmpty()) ? t.getMessage() : t.toString();
                appendLog("ERROR: " + msg);
                try {
                    java.io.StringWriter sw = new java.io.StringWriter();
                    t.printStackTrace(new java.io.PrintWriter(sw));
                    String st = sw.toString();
                    if (st.length() > 2000) st = st.substring(0, 2000);
                    appendLog(st);
                } catch (Throwable ignored) {}
                try { if (archive != null && archive.exists()) archive.delete(); } catch (Throwable ignored) {}
                // cleanup partial install
                // keep partial dir only if we want debugging? no, clean up
        try { dm.deleteRecursive(dm.distroDir(d.id)); } catch (Throwable ignored) {}
                runOnUiThread(() -> {
                    installing = false;
                    btnInstall.setEnabled(true);
                    progress.setIndeterminate(false);
                    progressText.setText("Failed: " + t.getMessage());
                    Toast.makeText(InstallActivity.this, "Install failed: " + t.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        }, "installer").start();
    }

    private void runInstallCustom(final String id, final String name, final Uri uri, final String displayName) {
        if (dm.isInstalled(id)) {
            Toast.makeText(this, "A distro named '" + id + "' is already installed. Choose a different name or remove it first.", Toast.LENGTH_LONG).show();
            return;
        }
        installing = true;
        btnInstall.setEnabled(false);
        progress.setIndeterminate(true);
        progressText.setText("Importing...");
        logText.setText("");
        appendLog("==> Importing custom image: " + name);

        new Thread(() -> {
            File archive = null;
            try {
                dm.ensureProotInstalled(cb());
                File root = dm.rootfsDir(id);
                if (root.exists()) dm.deleteRecursive(root);
                root.mkdirs();

                String fname = displayName != null ? displayName : ("import-" + System.currentTimeMillis());
                archive = new File(dm.tmpDir(), fname);
                if (archive.exists()) archive.delete();

                appendLog("Copying file into app storage...");
                setProgressUi(-1, "Copying selected file...");
                InputStream in = getContentResolver().openInputStream(uri);
                if (in == null) throw new RuntimeException("Could not open selected file");
                FileOutputStream os = new FileOutputStream(archive);
                byte[] buf = new byte[65536];
                long got = 0;
                int n;
                long last = System.currentTimeMillis();
                while ((n = in.read(buf)) >= 0) {
                    os.write(buf, 0, n);
                    got += n;
                    long now = System.currentTimeMillis();
                    if (now - last > 800) {
                        last = now;
                        setProgressUi(-1, "Copying: " + DistroManager.humanSize(got));
                    }
                }
                os.close();
                in.close();
                appendLog("Copied: " + DistroManager.humanSize(got));

                setProgressUi(-1, "Extracting...");
                dm.extractArchive(archive, root, cb());

                setProgressUi(-1, "Configuring...");
                dm.setupDistro(id, name, cb());

                try { if (archive.exists()) archive.delete(); } catch (Throwable ignored) {}

                setProgressUi(100, "Imported!");
                appendLog("==> DONE. " + name + " is ready.");
                runOnUiThread(() -> {
                    installing = false;
                    btnInstall.setEnabled(true);
                    Toast.makeText(InstallActivity.this, name + " imported", Toast.LENGTH_LONG).show();
                });
            } catch (final Throwable t) {
                final String msg = (t.getMessage() != null && !t.getMessage().isEmpty()) ? t.getMessage() : t.toString();
                appendLog("ERROR: " + msg);
                try {
                    java.io.StringWriter sw = new java.io.StringWriter();
                    t.printStackTrace(new java.io.PrintWriter(sw));
                    String st = sw.toString();
                    if (st.length() > 2000) st = st.substring(0, 2000);
                    appendLog(st);
                } catch (Throwable ignored) {}
                try { if (archive != null && archive.exists()) archive.delete(); } catch (Throwable ignored) {}
                try { dm.deleteRecursive(dm.distroDir(id)); } catch (Throwable ignored) {}
                runOnUiThread(() -> {
                    installing = false;
                    btnInstall.setEnabled(true);
                    progress.setIndeterminate(false);
                    progressText.setText("Failed: " + t.getMessage());
                    Toast.makeText(InstallActivity.this, "Import failed: " + t.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        }, "importer").start();
    }
}
