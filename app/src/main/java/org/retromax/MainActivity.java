package org.retromax;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

public class MainActivity extends Activity {
    private static final int REQ = 1;
    private String pending;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        float d = getResources().getDisplayMetrics().density;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setPadding((int) (28 * d), (int) (28 * d), (int) (28 * d), (int) (28 * d));
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF1B0B3A, 0xFF4B1F8F}));

        TextView t = new TextView(this);
        t.setText("RetroMax");
        t.setTextColor(Color.WHITE);
        t.setTextSize(38);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        root.addView(t);

        TextView s = new TextView(this);
        s.setText("Escolha o console e depois a ROM");
        s.setTextColor(0xFFD6C6FF);
        s.setTextSize(15);
        s.setGravity(Gravity.CENTER);
        s.setPadding(0, (int) (6 * d), 0, (int) (28 * d));
        root.addView(s);

        addBtn(root, "Game Boy Advance", "gba", d);
        addBtn(root, "Super Nintendo", "snes", d);
        addBtn(root, "Mega Drive / Genesis", "md", d);
        addBtn(root, "Nintendo 64", "n64", d);
        setContentView(root);
    }

    private void addBtn(LinearLayout root, String label, final String sys, float d) {
        Button bt = new Button(this);
        bt.setText(label);
        bt.setTextColor(Color.WHITE);
        bt.setTextSize(17);
        bt.setAllCaps(false);
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFF7C3AED);
        g.setCornerRadius(18 * d);
        bt.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, (int) (62 * d));
        lp.setMargins(0, 0, 0, (int) (14 * d));
        bt.setLayoutParams(lp);
        bt.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { pick(sys); }
        });
        root.addView(bt);
    }

    private void pick(String sys) {
        if (!new File(getApplicationInfo().nativeLibraryDir, "libcore_" + sys + ".so").exists()) {
            Toast.makeText(this, "Core desse console não está no APK", Toast.LENGTH_LONG).show();
            return;
        }
        pending = sys;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        startActivityForResult(i, REQ);
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ || res != RESULT_OK || data == null || data.getData() == null || pending == null) return;
        final Uri uri = data.getData();
        final String sys = pending;
        Toast.makeText(this, "Preparando ROM...", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    File dir = new File(getCacheDir(), "roms");
                    dir.mkdirs();
                    File[] old = dir.listFiles();
                    if (old != null) for (File f : old) f.delete();
                    File out = new File(dir, safeName(displayName(uri)));
                    InputStream in = getContentResolver().openInputStream(uri);
                    FileOutputStream os = new FileOutputStream(out);
                    byte[] buf = new byte[1 << 16];
                    int n;
                    while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                    os.close(); in.close();
                    final Intent g = new Intent(MainActivity.this, GameActivity.class);
                    g.putExtra("system", sys);
                    g.putExtra("rom", out.getAbsolutePath());
                    runOnUiThread(new Runnable() { @Override public void run() { startActivity(g); } });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() { @Override public void run() {
                        Toast.makeText(MainActivity.this, "Erro ao abrir ROM: " + e.getMessage(), Toast.LENGTH_LONG).show();
                    } });
                }
            }
        }).start();
    }

    private String displayName(Uri uri) {
        Cursor c = getContentResolver().query(uri, null, null, null, null);
        try {
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (i >= 0) return c.getString(i);
            }
        } finally { if (c != null) c.close(); }
        return "game.rom";
    }

    private String safeName(String n) {
        return n == null ? "game.rom" : n.replaceAll("[^A-Za-z0-9._ -]", "_");
    }
}
