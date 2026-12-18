package org.retromax;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.view.DisplayCutout;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public class MainActivity extends Activity {
    private static final int REQ_FILES = 1, REQ_TREE = 2;
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private Lib lib;
    private float density;
    private TabBarView tabs;
    private CardsView cards;
    private BottomBarView bottom;
    private LinearLayout listPanel;
    private ListView list;
    private TextView listTitle, empty;
    private BaseAdapter adapter;
    private final List<Lib.Rom> shown = new ArrayList<Lib.Rom>();
    private int tab = 0, filter = -1, selIdx = -1, pendingSys = -1;

    private int dp(float v) { return (int) (v * density + 0.5f); }

    // ------------------------------------------------------------------ ciclo de vida
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        density = getResources().getDisplayMetrics().density;
        lib = new Lib(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().setBackgroundDrawable(new ColorDrawable(Color.BLACK));
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);

        ImageView hdr = new ImageView(this);
        hdr.setImageResource(R.drawable.hdr);
        hdr.setAdjustViewBounds(true);
        hdr.setScaleType(ImageView.ScaleType.FIT_XY);
        root.addView(hdr, new LinearLayout.LayoutParams(MATCH, WRAP));

        tabs = new TabBarView(this);
        tabs.setListener(new TabBarView.Listener() {
            @Override public void onTab(int i) { showTab(i, -1); }
        });
        root.addView(tabs, new LinearLayout.LayoutParams(MATCH, WRAP));

        FrameLayout content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(MATCH, 0, 1f));

        cards = new CardsView(this);
        cards.setListener(new CardsView.Listener() {
            @Override public void onSystem(int sys) { openSystem(sys); }
        });
        content.addView(cards, new FrameLayout.LayoutParams(MATCH, MATCH));

        listPanel = buildListPanel();
        listPanel.setVisibility(View.GONE);
        content.addView(listPanel, new FrameLayout.LayoutParams(MATCH, MATCH));

        bottom = new BottomBarView(this);
        bottom.setListener(new BottomBarView.Listener() {
            @Override public void onAction(int a) { bottomAction(a); }
        });
        root.addView(bottom, new LinearLayout.LayoutParams(MATCH, WRAP));

        setContentView(root);
        refresh();
    }

    @Override protected void onResume() {
        super.onResume();
        refresh();
        checkLastRun();
    }

    /** Se o último jogo deu erro ou fechou de repente, mostra o log (com botão Copiar). */
    private void checkLastRun() {
        File f = new File(getFilesDir(), "last_run.log");
        if (!f.exists()) return;
        String log;
        try {
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            byte[] b = new byte[(int) Math.min(f.length(), 6000)];
            int n = in.read(b);
            in.close();
            log = new String(b, 0, Math.max(n, 0), "UTF-8");
        } catch (Exception e) {
            return;
        }
        f.delete();
        boolean crashed = log.startsWith("INICIO") && !log.contains("FIM") && !log.contains("PAUSA");
        boolean err = log.contains("ERRO");
        if (!crashed && !err) return;
        final String text = log;
        dlg().setTitle(crashed ? "O jogo fechou de repente" : "Não foi possível iniciar o jogo")
                .setMessage(text)
                .setPositiveButton("Fechar", null)
                .setNeutralButton("Copiar", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                        cm.setPrimaryClip(ClipData.newPlainText("RetroMax log", text));
                        toast("Log copiado");
                    }
                }).show();
    }

    @Override public void onWindowFocusChanged(boolean f) {
        super.onWindowFocusChanged(f);
        if (f) getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    @Override public void onBackPressed() {
        if (tab != 0 || filter >= 0) showTab(0, -1);
        else super.onBackPressed();
    }

    // ------------------------------------------------------------------ painel de lista
    private LinearLayout buildListPanel() {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(20), dp(10), dp(16), dp(4));
        listTitle = new TextView(this);
        listTitle.setTextColor(Color.WHITE);
        listTitle.setTextSize(21);
        listTitle.setTypeface(null, Typeface.BOLD_ITALIC);
        head.addView(listTitle, new LinearLayout.LayoutParams(0, WRAP, 1f));
        TextView add = new TextView(this);
        add.setText("+ Adicionar");
        add.setTextColor(Color.WHITE);
        add.setTextSize(14);
        add.setTypeface(null, Typeface.BOLD);
        add.setPadding(dp(14), dp(8), dp(14), dp(8));
        GradientDrawable ab = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xFF8F3CFF, 0xFF4B1BD6});
        ab.setCornerRadius(dp(18));
        ab.setStroke(dp(1.5f), 0xFFC9A8FF);
        add.setBackground(ab);
        add.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showAddDialog(); }
        });
        head.addView(add, new LinearLayout.LayoutParams(WRAP, WRAP));
        p.addView(head, new LinearLayout.LayoutParams(MATCH, WRAP));

        FrameLayout wrap = new FrameLayout(this);
        list = new ListView(this);
        list.setDivider(null);
        list.setSelector(new ColorDrawable(Color.TRANSPARENT));
        list.setVerticalScrollBarEnabled(false);
        adapter = new RomAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            @Override public void onItemClick(android.widget.AdapterView<?> a, View v, int pos, long id) {
                if (pos < shown.size()) launch(shown.get(pos));
            }
        });
        list.setOnItemLongClickListener(new android.widget.AdapterView.OnItemLongClickListener() {
            @Override public boolean onItemLongClick(android.widget.AdapterView<?> a, View v, int pos, long id) {
                if (pos < shown.size()) confirmRemove(shown.get(pos));
                return true;
            }
        });
        wrap.addView(list, new FrameLayout.LayoutParams(MATCH, MATCH));
        empty = new TextView(this);
        empty.setTextColor(0xFF9C93C9);
        empty.setTextSize(16);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(dp(32), 0, dp(32), 0);
        wrap.addView(empty, new FrameLayout.LayoutParams(MATCH, MATCH));
        p.addView(wrap, new LinearLayout.LayoutParams(MATCH, 0, 1f));
        return p;
    }

    private class RomAdapter extends BaseAdapter {
        @Override public int getCount() { return shown.size(); }
        @Override public Object getItem(int i) { return shown.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override public View getView(final int pos, View cv, ViewGroup parent) {
            final Lib.Rom r = shown.get(pos);
            FrameLayout wrap = new FrameLayout(MainActivity.this);
            wrap.setPadding(dp(14), dp(5), dp(14), dp(5));

            LinearLayout row = new LinearLayout(MainActivity.this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(12), dp(12), dp(6), dp(12));
            boolean on = pos == selIdx;
            GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0xFF22104A, 0xFF0D0A24});
            bg.setCornerRadius(dp(16));
            bg.setStroke(dp(on ? 3 : 1.5f), on ? 0xFFFFFFFF : 0xFF6A35FF);
            row.setBackground(bg);

            TextView badge = new TextView(MainActivity.this);
            badge.setText(Lib.SHORT[r.sys]);
            badge.setTextColor(Color.WHITE);
            badge.setTextSize(12);
            badge.setTypeface(null, Typeface.BOLD);
            badge.setGravity(Gravity.CENTER);
            int[] colors = {0xFFD62839, 0xFF2A6BFF, 0xFF8A3DFF, 0xFFD6561F};
            GradientDrawable bb = new GradientDrawable();
            bb.setColor(colors[r.sys]);
            bb.setCornerRadius(dp(10));
            badge.setBackground(bb);
            row.addView(badge, new LinearLayout.LayoutParams(dp(48), dp(30)));

            LinearLayout col = new LinearLayout(MainActivity.this);
            col.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(0, WRAP, 1f);
            cl.leftMargin = dp(12);
            TextView name = new TextView(MainActivity.this);
            name.setText(Lib.title(r.name));
            name.setTextColor(Color.WHITE);
            name.setTextSize(16);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            TextView sub = new TextView(MainActivity.this);
            sub.setTextColor(0xFF9C93C9);
            sub.setTextSize(12);
            sub.setText(tab == 3
                    ? "Jogado " + DateUtils.getRelativeTimeSpanString(r.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
                    : Lib.LABEL[r.sys]);
            col.addView(name);
            col.addView(sub);
            row.addView(col, cl);

            TextView star = new TextView(MainActivity.this);
            boolean fav = lib.isFav(r.uri);
            star.setText(fav ? "★" : "☆");
            star.setTextColor(fav ? 0xFFFFC83D : 0xFF8F86B8);
            star.setTextSize(28);
            star.setGravity(Gravity.CENTER);
            star.setPadding(dp(10), 0, dp(10), 0);
            star.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    lib.toggleFav(r.uri);
                    refresh();
                }
            });
            row.addView(star, new LinearLayout.LayoutParams(WRAP, WRAP));

            wrap.addView(row, new FrameLayout.LayoutParams(MATCH, WRAP));
            return wrap;
        }
    }

    // ------------------------------------------------------------------ navegação
    private void showTab(int t, int f) {
        tab = t;
        filter = f;
        selIdx = -1;
        tabs.setSel(t);
        cards.setVisibility(t == 0 ? View.VISIBLE : View.GONE);
        listPanel.setVisibility(t == 0 ? View.GONE : View.VISIBLE);
        refresh();
    }

    private void openSystem(int sys) {
        if (lib.count(sys) == 0) {
            pendingSys = sys;
            pickFiles();
        } else showTab(1, sys);
    }

    private void refresh() {
        int[] c = new int[4];
        for (int i = 0; i < 4; i++) c[i] = lib.count(i);
        cards.setCounts(c);

        shown.clear();
        if (tab == 1) {
            for (Lib.Rom r : lib.roms) if (filter < 0 || r.sys == filter) shown.add(r);
        } else if (tab == 2) {
            for (Lib.Rom r : lib.roms) if (lib.isFav(r.uri)) shown.add(r);
        } else if (tab == 3) {
            shown.addAll(lib.hist);
        }
        if (selIdx >= shown.size()) selIdx = shown.size() - 1;
        int n = shown.size();
        if (tab == 1) listTitle.setText(filter >= 0 ? Lib.LABEL[filter] + " (" + n + ")" : "Roms (" + n + ")");
        else if (tab == 2) listTitle.setText("Favoritos (" + n + ")");
        else if (tab == 3) listTitle.setText("Histórico (" + n + ")");
        if (tab == 1) empty.setText("Nenhuma ROM aqui ainda.\nToque em + Adicionar ou use o Menu.");
        else if (tab == 2) empty.setText("Nenhum favorito.\nToque na estrela de uma ROM para favoritar.");
        else empty.setText("Você ainda não jogou nada.");
        empty.setVisibility(n == 0 ? View.VISIBLE : View.GONE);
        adapter.notifyDataSetChanged();
    }

    private void moveSel(int d) {
        int n = shown.size();
        if (n == 0) return;
        selIdx = selIdx < 0 ? 0 : (selIdx + d + n) % n;
        adapter.notifyDataSetChanged();
        list.smoothScrollToPosition(selIdx);
    }

    private void doSelect() {
        if (tab == 0) { cards.activateFocus(); return; }
        if (shown.isEmpty()) return;
        if (selIdx < 0) { selIdx = 0; adapter.notifyDataSetChanged(); return; }
        launch(shown.get(selIdx));
    }

    private void bottomAction(int a) {
        switch (a) {
            case BottomBarView.MOVE:
                if (tab == 0) cards.cycleFocus(); else moveSel(1);
                break;
            case BottomBarView.SELECT: doSelect(); break;
            case BottomBarView.BACK:
                if (tab != 0 || filter >= 0) showTab(0, -1);
                break;
            case BottomBarView.MENU: showMenu(); break;
        }
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            switch (e.getKeyCode()) {
                case KeyEvent.KEYCODE_DPAD_LEFT: if (tab == 0) cards.moveFocus(-1, 0); return true;
                case KeyEvent.KEYCODE_DPAD_RIGHT: if (tab == 0) cards.moveFocus(1, 0); return true;
                case KeyEvent.KEYCODE_DPAD_UP: if (tab == 0) cards.moveFocus(0, -1); else moveSel(-1); return true;
                case KeyEvent.KEYCODE_DPAD_DOWN: if (tab == 0) cards.moveFocus(0, 1); else moveSel(1); return true;
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                case KeyEvent.KEYCODE_BUTTON_A: doSelect(); return true;
                case KeyEvent.KEYCODE_BUTTON_B:
                case KeyEvent.KEYCODE_ESCAPE: bottomAction(BottomBarView.BACK); return true;
                case KeyEvent.KEYCODE_BUTTON_START:
                case KeyEvent.KEYCODE_MENU: showMenu(); return true;
                case KeyEvent.KEYCODE_BUTTON_L1: showTab((tab + 3) % 4, -1); return true;
                case KeyEvent.KEYCODE_BUTTON_R1: showTab((tab + 1) % 4, -1); return true;
            }
        }
        return super.dispatchKeyEvent(e);
    }

    // ------------------------------------------------------------------ diálogos
    private AlertDialog.Builder dlg() {
        return new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert);
    }

    private void showMenu() {
        final Dialog d = new Dialog(this, android.R.style.Theme_Translucent_NoTitleBar);
        final MenuPanelView mv = new MenuPanelView(this);
        mv.setListener(new MenuPanelView.Listener() {
            @Override public void onItem(int i) {
                d.dismiss();
                menuAction(i);
            }
        });
        FrameLayout box = new FrameLayout(this);
        int w = (int) (getResources().getDisplayMetrics().widthPixels * 0.94f);
        box.addView(mv, new FrameLayout.LayoutParams(w, WRAP, Gravity.CENTER));
        box.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { d.dismiss(); }
        });
        d.setContentView(box, new ViewGroup.LayoutParams(MATCH, MATCH));
        d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        d.getWindow().setDimAmount(0.65f);
        d.getWindow().setLayout(MATCH, MATCH);
        d.setOnKeyListener(new android.content.DialogInterface.OnKeyListener() {
            @Override public boolean onKey(android.content.DialogInterface dl, int code, KeyEvent ev) {
                if (ev.getAction() != KeyEvent.ACTION_DOWN) return false;
                switch (code) {
                    case KeyEvent.KEYCODE_DPAD_UP: mv.moveFocus(-1); return true;
                    case KeyEvent.KEYCODE_DPAD_DOWN: mv.moveFocus(1); return true;
                    case KeyEvent.KEYCODE_DPAD_CENTER:
                    case KeyEvent.KEYCODE_ENTER:
                    case KeyEvent.KEYCODE_BUTTON_A: mv.activate(); return true;
                    case KeyEvent.KEYCODE_BUTTON_B:
                    case KeyEvent.KEYCODE_BUTTON_START: d.dismiss(); return true;
                }
                return false;
            }
        });
        d.show();
        d.getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    private void menuAction(int which) {
        switch (which) {
            case 0: pickTree(); break;
            case 1: pendingSys = -1; pickFiles(); break;
            case 2: rescan(); break;
            case 3: lib.clearHistory(); refresh(); toast("Histórico limpo"); break;
            case 4:
                dlg().setTitle("RetroMax 1.0")
                        .setMessage("Emulador multiplataforma: GBA, SNES, Mega Drive e Nintendo 64.\n\n"
                                + "Cores libretro: mGBA, Snes9x, Genesis Plus GX e Mupen64Plus-Next.")
                        .setPositiveButton("OK", null).show();
                break;
        }
    }

    private void showAddDialog() {
        final String[] items = {"Adicionar arquivos de ROM", "Adicionar pasta de ROMs"};
        dlg().setTitle("Adicionar").setItems(items, new android.content.DialogInterface.OnClickListener() {
            @Override public void onClick(android.content.DialogInterface d, int which) {
                if (which == 0) { pendingSys = filter; pickFiles(); } else pickTree();
            }
        }).show();
    }

    private void confirmRemove(final Lib.Rom r) {
        dlg().setTitle("Remover da biblioteca?").setMessage(Lib.title(r.name))
                .setPositiveButton("Remover", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        lib.remove(r);
                        refresh();
                    }
                }).setNegativeButton("Cancelar", null).show();
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    // ------------------------------------------------------------------ adicionar ROMs
    private void pickFiles() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(i, REQ_FILES);
    }

    private void pickTree() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(i, REQ_TREE);
    }

    private void rescan() {
        if (lib.trees.isEmpty()) { toast("Nenhuma pasta adicionada ainda"); return; }
        toast("Atualizando biblioteca...");
        final List<String> trees = new ArrayList<String>(lib.trees);
        new Thread(new Runnable() {
            @Override public void run() {
                final List<Lib.Rom> found = Lib.scanTrees(MainActivity.this, trees);
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        lib.replaceTreeRoms(found);
                        refresh();
                        toast(found.size() + " ROMs nas pastas");
                    }
                });
            }
        }).start();
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null) return;

        if (req == REQ_TREE && data.getData() != null) {
            final Uri tree = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) { }
            lib.addTree(tree.toString());
            toast("Procurando ROMs...");
            final List<String> one = new ArrayList<String>();
            one.add(tree.toString());
            new Thread(new Runnable() {
                @Override public void run() {
                    final List<Lib.Rom> found = Lib.scanTrees(MainActivity.this, one);
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            lib.mergeFound(found);
                            refresh();
                            toast(found.size() + " ROMs encontradas");
                        }
                    });
                }
            }).start();
            return;
        }

        if (req == REQ_FILES) {
            final List<Uri> uris = new ArrayList<Uri>();
            ClipData cd = data.getClipData();
            if (cd != null) for (int i = 0; i < cd.getItemCount(); i++) uris.add(cd.getItemAt(i).getUri());
            else if (data.getData() != null) uris.add(data.getData());

            final int fb = pendingSys;
            final boolean fromCard = pendingSys >= 0 && tab == 0;
            pendingSys = -1;
            toast("Identificando ROMs...");
            new Thread(new Runnable() {
                @Override public void run() {
                    final List<Lib.Rom> found = new ArrayList<Lib.Rom>();
                    for (Uri u : uris) {
                        try {
                            getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        } catch (Exception ignored) { }
                        Lib.Rom r = Lib.identify(MainActivity.this, u, displayName(u), fb, false);
                        if (r != null) found.add(r);
                    }
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            int added = 0;
                            for (Lib.Rom r : found) if (lib.add(r)) added++;
                            refresh();
                            if (found.isEmpty()) toast("Formato de ROM não reconhecido");
                            else if (fromCard && uris.size() == 1) launch(found.get(0));
                            else toast(added + " ROMs adicionadas");
                        }
                    });
                }
            }).start();
        }
    }

    // ------------------------------------------------------------------ jogar
    private void launch(final Lib.Rom r) {
        final String fileName = r.inner != null ? r.inner : r.name;
        final String coreKey = Lib.ext(fileName).equals("32x") ? "32x" : Lib.SYS[r.sys];
        if (!new File(getApplicationInfo().nativeLibraryDir, "libcore_" + coreKey + ".so").exists()) {
            toast("Core desse console não está no APK");
            return;
        }
        toast("Preparando ROM...");
        final Uri uri = Uri.parse(r.uri);
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    File dir = new File(getCacheDir(), "roms");
                    dir.mkdirs();
                    File[] old = dir.listFiles();
                    if (old != null) for (File f : old) f.delete();
                    String base = fileName.substring(fileName.lastIndexOf('/') + 1);
                    File out = new File(dir, base.replaceAll("[^A-Za-z0-9._ -]", "_"));
                    InputStream in = getContentResolver().openInputStream(uri);
                    if (r.inner != null) {
                        ZipInputStream zis = new ZipInputStream(new BufferedInputStream(in));
                        ZipEntry ze;
                        boolean ok = false;
                        while ((ze = zis.getNextEntry()) != null) {
                            if (ze.getName().equals(r.inner)) { copy(zis, out); ok = true; break; }
                        }
                        zis.close();
                        if (!ok) throw new Exception("ROM não encontrada dentro do zip");
                    } else {
                        copy(in, out);
                        in.close();
                    }
                    final Intent g = new Intent(MainActivity.this, GameActivity.class);
                    g.putExtra("system", Lib.SYS[r.sys]);
                    g.putExtra("core", coreKey);
                    g.putExtra("rom", out.getAbsolutePath());
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            lib.pushHistory(r);
                            startActivity(g);
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            toast("Não consegui abrir a ROM (" + e.getMessage() + ")");
                        }
                    });
                }
            }
        }).start();
    }

    private static void copy(InputStream in, File out) throws java.io.IOException {
        FileOutputStream os = new FileOutputStream(out);
        try {
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
        } finally { os.close(); }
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
}
