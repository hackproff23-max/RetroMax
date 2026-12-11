package org.retromax;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Biblioteca de ROMs, favoritos e histórico (SharedPreferences + JSON). */
public final class Lib {
    public static final String[] SYS = {"gba", "snes", "md", "n64"};
    public static final String[] LABEL = {"GBA", "SNES", "Mega Drive", "Nintendo 64"};
    public static final String[] SHORT = {"GBA", "SNES", "MD", "N64"};

    public static class Rom {
        public String uri, name;
        public int sys;
        public long time;
        public boolean tree;
    }

    private final SharedPreferences sp;
    public final List<Rom> roms = new ArrayList<Rom>();
    public final List<Rom> hist = new ArrayList<Rom>();
    public final Set<String> favs = new HashSet<String>();
    public final List<String> trees = new ArrayList<String>();

    public Lib(Context c) {
        sp = c.getSharedPreferences("lib", Context.MODE_PRIVATE);
        load();
    }

    private static Rom fromJson(JSONObject o) {
        Rom r = new Rom();
        r.uri = o.optString("u");
        r.name = o.optString("n");
        r.sys = o.optInt("s");
        r.time = o.optLong("t");
        r.tree = o.optBoolean("r");
        return r;
    }

    private static JSONObject toJson(Rom r) throws Exception {
        JSONObject o = new JSONObject();
        o.put("u", r.uri);
        o.put("n", r.name);
        o.put("s", r.sys);
        o.put("t", r.time);
        o.put("r", r.tree);
        return o;
    }

    private void load() {
        try {
            JSONArray a = new JSONArray(sp.getString("roms", "[]"));
            for (int i = 0; i < a.length(); i++) roms.add(fromJson(a.getJSONObject(i)));
            a = new JSONArray(sp.getString("hist", "[]"));
            for (int i = 0; i < a.length(); i++) hist.add(fromJson(a.getJSONObject(i)));
            a = new JSONArray(sp.getString("favs", "[]"));
            for (int i = 0; i < a.length(); i++) favs.add(a.getString(i));
            a = new JSONArray(sp.getString("trees", "[]"));
            for (int i = 0; i < a.length(); i++) trees.add(a.getString(i));
        } catch (Exception ignored) { }
    }

    public void save() {
        try {
            JSONArray a = new JSONArray();
            for (Rom r : roms) a.put(toJson(r));
            JSONArray h = new JSONArray();
            for (Rom r : hist) h.put(toJson(r));
            JSONArray f = new JSONArray();
            for (String s : favs) f.put(s);
            JSONArray t = new JSONArray();
            for (String s : trees) t.put(s);
            sp.edit().putString("roms", a.toString()).putString("hist", h.toString())
                    .putString("favs", f.toString()).putString("trees", t.toString()).apply();
        } catch (Exception ignored) { }
    }

    /** Detecta o console pela extensão; -1 se desconhecida. */
    public static int sysFromName(String name) {
        if (name == null) return -1;
        int d = name.lastIndexOf('.');
        if (d < 0) return -1;
        String e = name.substring(d + 1).toLowerCase(Locale.ROOT);
        if (e.equals("gba")) return 0;
        if (e.equals("sfc") || e.equals("smc") || e.equals("swc") || e.equals("fig")) return 1;
        if (e.equals("md") || e.equals("gen") || e.equals("smd") || e.equals("bin")) return 2;
        if (e.equals("n64") || e.equals("z64") || e.equals("v64")) return 3;
        return -1;
    }

    public static String title(String fileName) {
        int d = fileName.lastIndexOf('.');
        return d > 0 ? fileName.substring(0, d) : fileName;
    }

    public int count(int sys) {
        int n = 0;
        for (Rom r : roms) if (r.sys == sys) n++;
        return n;
    }

    private boolean has(String uri) {
        for (Rom r : roms) if (r.uri.equals(uri)) return true;
        return false;
    }

    public boolean add(Rom r) {
        if (has(r.uri)) return false;
        roms.add(r);
        Collections.sort(roms, (x, y) -> x.name.compareToIgnoreCase(y.name));
        save();
        return true;
    }

    public void remove(Rom r) {
        for (int i = roms.size() - 1; i >= 0; i--) if (roms.get(i).uri.equals(r.uri)) roms.remove(i);
        for (int i = hist.size() - 1; i >= 0; i--) if (hist.get(i).uri.equals(r.uri)) hist.remove(i);
        favs.remove(r.uri);
        save();
    }

    public boolean isFav(String uri) { return favs.contains(uri); }

    public void toggleFav(String uri) {
        if (!favs.remove(uri)) favs.add(uri);
        save();
    }

    public void pushHistory(Rom r) {
        for (int i = hist.size() - 1; i >= 0; i--) if (hist.get(i).uri.equals(r.uri)) hist.remove(i);
        Rom c = new Rom();
        c.uri = r.uri; c.name = r.name; c.sys = r.sys; c.tree = r.tree;
        c.time = System.currentTimeMillis();
        hist.add(0, c);
        while (hist.size() > 40) hist.remove(hist.size() - 1);
        save();
    }

    public void clearHistory() {
        hist.clear();
        save();
    }

    public void addTree(String t) {
        if (!trees.contains(t)) { trees.add(t); save(); }
    }

    /** Acrescenta ROMs achadas numa pasta (sem apagar as demais). */
    public int mergeFound(List<Rom> found) {
        int n = 0;
        for (Rom r : found) if (!has(r.uri)) { roms.add(r); n++; }
        Collections.sort(roms, (x, y) -> x.name.compareToIgnoreCase(y.name));
        save();
        return n;
    }

    /** Troca todas as ROMs vindas de pastas pelo resultado de uma nova varredura. */
    public void replaceTreeRoms(List<Rom> found) {
        for (int i = roms.size() - 1; i >= 0; i--) if (roms.get(i).tree) roms.remove(i);
        mergeFound(found);
    }

    // ---- varredura de pastas (rodar em thread de fundo) ----
    public static List<Rom> scanTrees(Context c, List<String> trees) {
        List<Rom> out = new ArrayList<Rom>();
        for (String t : trees) {
            try {
                Uri tu = Uri.parse(t);
                scan(c, tu, DocumentsContract.getTreeDocumentId(tu), 0, out);
            } catch (Exception ignored) { }
        }
        return out;
    }

    private static void scan(Context c, Uri tree, String docId, int depth, List<Rom> out) {
        Uri kids = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId);
        Cursor cur = c.getContentResolver().query(kids, new String[]{
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE}, null, null, null);
        if (cur == null) return;
        try {
            while (cur.moveToNext()) {
                String id = cur.getString(0), name = cur.getString(1), mime = cur.getString(2);
                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                    if (depth < 4) scan(c, tree, id, depth + 1, out);
                } else {
                    int s = sysFromName(name);
                    if (s >= 0) {
                        Rom r = new Rom();
                        r.uri = DocumentsContract.buildDocumentUriUsingTree(tree, id).toString();
                        r.name = name; r.sys = s; r.tree = true;
                        out.add(r);
                    }
                }
            }
        } finally { cur.close(); }
    }
}
