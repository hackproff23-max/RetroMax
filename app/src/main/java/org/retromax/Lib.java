package org.retromax;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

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
        public String inner;   // arquivo dentro do .zip (null se não for zip)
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
        String in = o.optString("i");
        r.inner = in.isEmpty() ? null : in;
        return r;
    }

    private static JSONObject toJson(Rom r) throws Exception {
        JSONObject o = new JSONObject();
        o.put("u", r.uri);
        o.put("n", r.name);
        o.put("s", r.sys);
        o.put("t", r.time);
        o.put("r", r.tree);
        if (r.inner != null) o.put("i", r.inner);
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

    public static String ext(String name) {
        if (name == null) return "";
        int d = name.lastIndexOf('.');
        return d < 0 ? "" : name.substring(d + 1).toLowerCase(Locale.ROOT);
    }

    /**
     * Console pela extensão (sem olhar o conteúdo); -1 se desconhecida.
     * N64: z64 n64 v64 | GBA: gba agb (bin) | SNES: sfc smc swc fig bs | Mega Drive: md gen smd bin 32x.
     * ".bin" sozinho vale Mega Drive; use sniffBin() para separar de GBA.
     */
    public static int sysFromName(String name) {
        String e = ext(name);
        if (e.equals("gba") || e.equals("agb")) return 0;
        if (e.equals("sfc") || e.equals("smc") || e.equals("swc") || e.equals("fig") || e.equals("bs")) return 1;
        if (e.equals("md") || e.equals("gen") || e.equals("smd") || e.equals("bin") || e.equals("32x")) return 2;
        if (e.equals("n64") || e.equals("z64") || e.equals("v64")) return 3;
        return -1;
    }

    /** ".bin": GBA se o cabeçalho tiver o logo Nintendo (0x04) e o byte fixo 0x96 em 0xB2; senão Mega Drive. */
    static int binSys(byte[] h, int n) {
        if (n >= 0xB3 && (h[4] & 0xFF) == 0x24 && (h[5] & 0xFF) == 0xFF && (h[6] & 0xFF) == 0xAE
                && (h[7] & 0xFF) == 0x51 && (h[0xB2] & 0xFF) == 0x96) return 0;
        return 2;
    }

    private static int readHeader(InputStream in, byte[] buf) {
        int n = 0;
        try {
            while (n < buf.length) {
                int k = in.read(buf, n, buf.length - n);
                if (k <= 0) break;
                n += k;
            }
        } catch (Exception ignored) { }
        return n;
    }

    static int sniffBin(Context c, Uri uri) {
        InputStream in = null;
        try {
            in = c.getContentResolver().openInputStream(uri);
            byte[] h = new byte[0xC0];
            return binSys(h, readHeader(in, h));
        } catch (Exception e) {
            return 2;
        } finally {
            if (in != null) try { in.close(); } catch (Exception ignored) { }
        }
    }

    /** Lê o .zip e acha a primeira ROM conhecida. Retorna {nomeInterno, console} ou null. */
    static String[] sniffZip(Context c, Uri uri, boolean acceptAny) {
        ZipInputStream zis = null;
        try {
            zis = new ZipInputStream(new BufferedInputStream(c.getContentResolver().openInputStream(uri)));
            String first = null;
            ZipEntry ze;
            while ((ze = zis.getNextEntry()) != null) {
                if (ze.isDirectory()) continue;
                String n = ze.getName();
                if (first == null) first = n;
                int s;
                if (ext(n).equals("bin")) {
                    byte[] h = new byte[0xC0];
                    s = binSys(h, readHeader(zis, h));
                } else s = sysFromName(n);
                if (s >= 0) return new String[]{n, String.valueOf(s)};
            }
            if (acceptAny && first != null) return new String[]{first, "-1"};
        } catch (Exception ignored) {
        } finally {
            if (zis != null) try { zis.close(); } catch (Exception ignored) { }
        }
        return null;
    }

    /** Identifica um arquivo (ROM solta, .bin ou .zip). null se não for uma ROM conhecida. */
    public static Rom identify(Context c, Uri uri, String name, int fallbackSys, boolean tree) {
        String e = ext(name);
        int sys = -1;
        String inner = null;
        if (e.equals("zip")) {
            String[] z = sniffZip(c, uri, fallbackSys >= 0);
            if (z != null) { inner = z[0]; sys = Integer.parseInt(z[1]); }
        } else if (e.equals("bin")) {
            sys = sniffBin(c, uri);
        } else {
            sys = sysFromName(name);
        }
        if (sys < 0) sys = fallbackSys;
        if (sys < 0) return null;
        Rom r = new Rom();
        r.uri = uri.toString(); r.name = name; r.sys = sys; r.inner = inner; r.tree = tree;
        return r;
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
        c.uri = r.uri; c.name = r.name; c.sys = r.sys; c.tree = r.tree; c.inner = r.inner;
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
                    Rom r = identify(c, DocumentsContract.buildDocumentUriUsingTree(tree, id), name, -1, true);
                    if (r != null) out.add(r);
                }
            }
        } finally { cur.close(); }
    }
}
