package com.distrodroid.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {
    private DistroManager dm;
    private ListView listView;
    private View emptyState;
    private TextView statusText;
    private final List<InstalledDistro> items = new ArrayList<InstalledDistro>();
    private BaseAdapter adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        dm = new DistroManager(this);

        listView = findViewById(R.id.distro_list);
        emptyState = findViewById(R.id.empty_state);
        statusText = findViewById(R.id.status_text);

        findViewById(R.id.btn_install).setOnClickListener(v -> {
            startActivity(new Intent(MainActivity.this, InstallActivity.class));
        });

        adapter = new BaseAdapter() {
            @Override public int getCount() { return items.size(); }
            @Override public Object getItem(int position) { return items.get(position); }
            @Override public long getItemId(int position) { return position; }
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                if (convertView == null) {
                    convertView = LayoutInflater.from(MainActivity.this).inflate(R.layout.item_distro, parent, false);
                }
                InstalledDistro d = items.get(position);
                TextView icon = convertView.findViewById(R.id.distro_icon);
                TextView name = convertView.findViewById(R.id.distro_name);
                TextView meta = convertView.findViewById(R.id.distro_meta);
                Button open = convertView.findViewById(R.id.btn_open);
                Button desktop = convertView.findViewById(R.id.btn_desktop);
                Button remove = convertView.findViewById(R.id.btn_remove);

                icon.setText(iconFor(d.id));
                name.setText(d.name != null ? d.name : d.id);
                String size = DistroManager.humanSize(d.sizeBytes);
                meta.setText(size + " • " + d.id + " • no root");

                open.setOnClickListener(v -> openDistro(d));
                desktop.setOnClickListener(v -> openDesktop(d));
                remove.setOnClickListener(v -> confirmRemove(d));
                convertView.setOnClickListener(v -> openDistro(d));
                return convertView;
            }
        };
        listView.setAdapter(adapter);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        items.clear();
        items.addAll(dm.listInstalled());
        adapter.notifyDataSetChanged();
        emptyState.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
        listView.setVisibility(items.isEmpty() ? View.GONE : View.VISIBLE);
        statusText.setText(items.isEmpty() ? "No distros installed" : "Your installed distros (" + items.size() + ")");
    }

    private String iconFor(String id) {
        if (id == null) return "🐧";
        String l = id.toLowerCase();
        if (l.contains("debian")) return "🌀";
        if (l.contains("arch")) return "🏹";
        if (l.contains("kali")) return "🐉";
        if (l.contains("gentoo")) return "🧬";
        if (l.contains("mint")) return "🌿";
        if (l.contains("ubuntu")) return "🟠";
        return "🐧";
    }

    private void openDistro(InstalledDistro d) {
        Intent i = new Intent(this, TerminalActivity.class);
        i.putExtra("distro_id", d.id);
        i.putExtra("distro_name", d.name);
        startActivity(i);
    }

    private void openDesktop(InstalledDistro d) {
        Intent i = new Intent(this, DesktopActivity.class);
        i.putExtra("distro_id", d.id);
        i.putExtra("distro_name", d.name);
        startActivity(i);
    }

    private void confirmRemove(InstalledDistro d) {
        new AlertDialog.Builder(this)
            .setTitle("Remove " + d.name + "?")
            .setMessage("This will delete the installed rootfs and all files inside it. This cannot be undone.")
            .setPositiveButton("Remove", (dialog, which) -> {
                Toast.makeText(this, "Removing " + d.name + "...", Toast.LENGTH_SHORT).show();
                new Thread(() -> {
                    dm.deleteRecursive(dm.distroDir(d.id));
                    runOnUiThread(() -> {
                        Toast.makeText(this, "Removed", Toast.LENGTH_SHORT).show();
                        refresh();
                    });
                }).start();
            })
            .setNegativeButton("Cancel", null)
            .show();
    }
}
