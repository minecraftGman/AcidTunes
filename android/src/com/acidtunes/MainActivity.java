package com.acidtunes;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.media.AudioManager;
import android.net.Uri;
import android.opengl.GLSurfaceView;
import android.os.Build;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

public final class MainActivity extends Activity implements Player.Events, AudioManager.OnAudioFocusChangeListener {
    static final int PICK_FOLDER = 1, PICK_SONGS = 2, ASK_LISTEN = 3;
    static final class Song { final Uri uri; final String name; Song(Uri u, String n) { uri = u; name = n; } }
    static final class Playlist { String id, name; boolean root; Ui.Item view; }

    GLSurfaceView gl; Engine engine; Player player; SharedPreferences prefs; final Random rnd = new Random();
    final ExecutorService io = Executors.newSingleThreadExecutor();
    List<Song> songs = new ArrayList<Song>(); int idx = -1, failures; boolean shuffle, repeat, wasListening; int mode; float trip = 1;
    final List<Playlist> lists = new ArrayList<Playlist>(); Playlist current; Uri tree;
    LinearLayout panel, listRow; HorizontalScrollView listScroll; Ui.Item play, shuf, rep, phoneB, modeB, title; final Handler2 ui = new Handler2();
    static final class Handler2 extends android.os.Handler { Handler2() { super(android.os.Looper.getMainLooper()); } }
    final Runnable hideTitle = new Runnable() { public void run() { title.setVisibility(View.GONE); } };
    final BroadcastReceiver unplugged = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) { player.pause(true); sync(); } };   // headphones pulled out

    // ------------------------------------------------------------ start
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b); final File crash = new File(getFilesDir(), "crash.txt"); final Thread.UncaughtExceptionHandler old = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() { public void uncaughtException(Thread t, Throwable e) { save(crash, e); if (old != null) old.uncaughtException(t, e); } });
        prefs = getSharedPreferences("acidtunes", 0); mode = prefs.getInt("mode", 0); setVolumeControlStream(AudioManager.STREAM_MUSIC);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        WindowManager.LayoutParams rate = getWindow().getAttributes(); rate.preferredRefreshRate = 60; getWindow().setAttributes(rate);      // the visuals run at 30, so 120 Hz is wasted work
        if (Build.VERSION.SDK_INT >= 28) try { WindowManager.LayoutParams lp = getWindow().getAttributes(); WindowManager.LayoutParams.class.getField("layoutInDisplayCutoutMode").setInt(lp, 1); getWindow().setAttributes(lp); } catch (Exception e) { }
        player = new Player(this, this); engine = new Engine(System.nanoTime()); engine.mode = mode; for (int i = 0; i < engine.quality.length; i++) engine.quality[i] = prefs.getFloat("quality" + i, engine.quality[i]);
        gl = new GLSurfaceView(this); gl.setEGLContextClientVersion(3); gl.setEGLConfigChooser(8, 8, 8, 0, 0, 0); gl.setPreserveEGLContextOnPause(true); gl.setRenderer(new Draw());
        gl.addOnLayoutChangeListener(new View.OnLayoutChangeListener() { public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {      // no need to fill a 1440p screen with noise
            int w = r - l, h = b - t; if (w <= 0 || h <= 0 || (w == or - ol && h == ob - ot)) return; float k = Math.min(1, 900f / Math.min(w, h)); gl.getHolder().setFixedSize(Math.round(w * k), Math.round(h * k)); } });
        gl.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { panel.setVisibility(panel.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE); immersive(); } });
        FrameLayout root = new FrameLayout(this); root.addView(gl); root.addView(controls(), new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM)); setContentView(root);
        registerReceiver(unplugged, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
        String saved = prefs.getString("tree", null); if (saved != null) loadTree(Uri.parse(saved), false);
        if (prefs.getBoolean("phone", false) && (Build.VERSION.SDK_INT < 23 || checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)) player.startPhone();   // picks up where you left it
        sync(); if (crash.exists()) showCrash(crash);
    }
    float dp(float v) { return v * getResources().getDisplayMetrics().density; }
    interface Do { void go(); }
    Ui.Item item(ViewGroup to, String t, final Do a) {
        Ui.Item i = new Ui.Item(this, t, 13); i.setClickable(true); i.setFocusable(true); i.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.go(); sync(); } }); to.addView(i, new ViewGroup.LayoutParams(-2, -2)); return i;
    }
    View controls() {
        panel = new LinearLayout(this); panel.setOrientation(LinearLayout.VERTICAL); panel.setGravity(Gravity.CENTER_HORIZONTAL); panel.setPadding((int) dp(14), 0, (int) dp(14), (int) dp(12));
        LinearLayout all = new LinearLayout(this); all.setOrientation(LinearLayout.VERTICAL); all.setGravity(Gravity.CENTER_HORIZONTAL);
        title = new Ui.Item(this, "", 20); title.on(true); title.setVisibility(View.GONE); all.addView(title, new LinearLayout.LayoutParams(-2, -2));
        listRow = new LinearLayout(this); listRow.setGravity(Gravity.CENTER); listScroll = new HorizontalScrollView(this); listScroll.setHorizontalScrollBarEnabled(false); listScroll.setFillViewport(true); listScroll.setHorizontalFadingEdgeEnabled(true); listScroll.setFadingEdgeLength((int) dp(24)); listScroll.addView(listRow, new FrameLayout.LayoutParams(-2, -2)); panel.addView(listScroll, new LinearLayout.LayoutParams(-1, -2));
        Ui.Flow f = new Ui.Flow(this); panel.addView(f, new LinearLayout.LayoutParams(-1, -2));
        item(f, "Prev", new Do() { public void go() { if (!media(KeyEvent.KEYCODE_MEDIA_PREVIOUS)) prev(); } });
        play = item(f, "Play", new Do() { public void go() { if (!media(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)) playPause(); } });
        item(f, "Next", new Do() { public void go() { if (!media(KeyEvent.KEYCODE_MEDIA_NEXT)) next(); } });
        item(f, "-10s", new Do() { public void go() { player.seekBy(-10); } });
        item(f, "+10s", new Do() { public void go() { player.seekBy(10); } });
        shuf = item(f, "Shuffle", new Do() { public void go() { shuffle = !shuffle; } }); shuf.box = true;
        rep = item(f, "Repeat", new Do() { public void go() { repeat = !repeat; } }); rep.box = true;
        item(f, "Music folder", new Do() { public void go() { pick(PICK_FOLDER); } });
        item(f, "Open songs", new Do() { public void go() { pick(PICK_SONGS); } });
        phoneB = item(f, "Phone audio", new Do() { public void go() { listen(); } }); phoneB.box = true;
        modeB = item(f, "Trip", new Do() { public void go() { mode = (mode + 1) % (engine.noDream ? 2 : 3); prefs.edit().putInt("mode", mode).apply(); final int m = mode; gl.queueEvent(new Runnable() { public void run() { engine.mode = m; } }); } });
        item(f, "Re-form", new Do() { public void go() { gl.queueEvent(new Runnable() { public void run() { engine.reform(); } }); } });
        item(f, "Intensity -", new Do() { public void go() { intensity(-.15f); } });
        item(f, "Intensity +", new Do() { public void go() { intensity(.15f); } });
        item(f, "Song name", new Do() { public void go() { if (title.getVisibility() == View.VISIBLE) hideTitle.run(); else if (idx >= 0 && !player.listening()) { title.set(songs.get(idx).name); title.setVisibility(View.VISIBLE); ui.removeCallbacks(hideTitle); ui.postDelayed(hideTitle, 6000); } } });
        item(f, "Hide", new Do() { public void go() { panel.setVisibility(View.GONE); } }).frame = true;
        all.addView(panel, new LinearLayout.LayoutParams(-1, -2)); return all;
    }
    void intensity(float d) { trip = Math.max(.2f, Math.min(2.5f, trip + d)); final float t = trip; gl.queueEvent(new Runnable() { public void run() { engine.trip = t; } }); }
    void sync() {
        play.set(player.listening() ? "Play / pause" : player.playing() ? "Pause" : "Play"); shuf.on(shuffle); rep.on(repeat); phoneB.on(player.listening()); phoneB.set(player.onMic() ? "Phone audio (mic)" : "Phone audio"); modeB.set(mode == 2 ? "Dream mode" : mode == 1 ? "Tunnel mode" : "Trip mode");
        for (Playlist p : lists) if (p.view != null) p.view.on(p == current && !player.listening());
        listScroll.setVisibility(lists.isEmpty() ? View.GONE : View.VISIBLE);
    }
    @SuppressWarnings("deprecation") void immersive() { getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY); }
    @Override public void onWindowFocusChanged(boolean f) { super.onWindowFocusChanged(f); if (f) immersive(); }
    @Override protected void onResume() { super.onResume(); gl.onResume(); }
    @Override protected void onPause() { SharedPreferences.Editor ed = prefs.edit(); for (int i = 0; i < engine.quality.length; i++) ed.putFloat("quality" + i, engine.quality[i]); ed.apply(); gl.onPause(); super.onPause(); }
    @Override protected void onStart() { super.onStart(); if (wasListening) { wasListening = false; player.startPhone(); } sync(); }
    @Override protected void onStop() { if (player.listening()) { wasListening = true; player.stopAll(); idx = -1; } else player.pause(true); super.onStop(); }
    @Override protected void onDestroy() { player.stopAll(); unregisterReceiver(unplugged); io.shutdownNow(); super.onDestroy(); }

    // ------------------------------------------------------------ playing
    @SuppressWarnings("deprecation") void focus() { ((AudioManager) getSystemService(AUDIO_SERVICE)).requestAudioFocus(this, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN); }
    @Override public void onAudioFocusChange(int c) { if (c == AudioManager.AUDIOFOCUS_LOSS || c == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) { player.pause(true); sync(); } }
    void start(int i) {
        if (songs.isEmpty()) return; idx = ((i % songs.size()) + songs.size()) % songs.size(); focus(); phoneMode(false); player.play(songs.get(idx).uri);
        gl.queueEvent(new Runnable() { public void run() { engine.newSong(); } }); sync();
    }
    void phoneMode(boolean on) { prefs.edit().putBoolean("phone", on).apply(); }
    @SuppressWarnings("deprecation") void quietFocus() { ((AudioManager) getSystemService(AUDIO_SERVICE)).abandonAudioFocus(this); }
    @Override public void usingMic() { say("This phone won't share its sound, so I'm using the mic"); sync(); }
    /** While listening, the transport buttons drive the app that is playing (Spotify, YouTube Music...). */
    boolean media(int key) {
        if (!player.listening()) return false; AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key)); am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, key)); return true;
    }
    void next() { start(shuffle && songs.size() > 1 ? other() : idx + 1); }
    int other() { int k = rnd.nextInt(songs.size() - 1); return k >= idx ? k + 1 : k; }
    void prev() { if (player.hasSong() && player.progress() * player.secs() > 3) start(idx); else start(idx - 1); }
    void playPause() {
        if (player.hasSong()) { boolean p = player.playing(); if (!p) focus(); player.pause(p); }
        else if (!songs.isEmpty()) start(Math.max(0, idx));
        else if (!lists.isEmpty()) playList(lists.get(0));
        else pick(PICK_FOLDER);
    }
    @Override public void ended() { failures = 0; if (repeat) start(idx); else next(); }
    @Override public void failed() { if (songs.isEmpty() || ++failures >= songs.size()) { failures = 0; player.stopAll(); say("Couldn't play that"); sync(); } else start(idx + 1); }
    void listen() {
        if (player.listening()) { player.stopAll(); idx = -1; phoneMode(false); return; }
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, ASK_LISTEN); return; }
        phoneMode(true); quietFocus(); player.startPhone(); gl.queueEvent(new Runnable() { public void run() { engine.newSong(); } });
    }
    @Override public void onRequestPermissionsResult(int r, String[] p, int[] g) { if (r == ASK_LISTEN && g.length > 0 && g[0] == PackageManager.PERMISSION_GRANTED) { listen(); sync(); } else if (r == ASK_LISTEN) say("Android needs the microphone permission for this. You can allow it in the app's settings."); }
    void say(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    // ------------------------------------------------------------ songs: only what was picked, never searched for
    void pick(int what) {
        Intent i = new Intent(what == PICK_FOLDER ? Intent.ACTION_OPEN_DOCUMENT_TREE : Intent.ACTION_OPEN_DOCUMENT);
        if (what == PICK_SONGS) { i.addCategory(Intent.CATEGORY_OPENABLE); i.setType("audio/*"); i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true); }
        try { startActivityForResult(i, what); } catch (ActivityNotFoundException e) { say("This phone has no file picker"); }
    }
    @Override protected void onActivityResult(int r, int res, Intent d) {
        if (res != RESULT_OK || d == null) return;
        if (r == PICK_FOLDER && d.getData() != null) { Uri u = d.getData(); try { getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION); } catch (SecurityException e) { } prefs.edit().putString("tree", u.toString()).apply(); loadTree(u, true); }
        if (r == PICK_SONGS) {
            final List<Uri> us = new ArrayList<Uri>(); ClipData c = d.getClipData(); if (c != null) for (int i = 0; i < c.getItemCount(); i++) us.add(c.getItemAt(i).getUri()); else if (d.getData() != null) us.add(d.getData());
            io.execute(new Runnable() { public void run() { final List<Song> got = new ArrayList<Song>(); for (Uri u : us) got.add(new Song(u, nameOf(u))); runOnUiThread(new Runnable() { public void run() { if (!got.isEmpty()) { current = null; songs = got; idx = -1; start(shuffle ? rnd.nextInt(got.size()) : 0); } } }); } });
        }
    }
    String nameOf(Uri u) { String n = null; try { Cursor c = getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null); if (c != null) { if (c.moveToFirst()) n = c.getString(0); c.close(); } } catch (Exception e) { } return nice(n == null ? "Song" : n); }
    static String nice(String n) { int k = n.lastIndexOf('.'); if (k > 0) n = n.substring(0, k); return n.replace('_', ' '); }
    static boolean audio(String mime, String name) { if (mime != null && mime.startsWith("audio/")) return !mime.contains("mpegurl") && !mime.contains("midi"); String n = name.toLowerCase(Locale.US); return n.endsWith(".mp3") || n.endsWith(".flac") || n.endsWith(".wav") || n.endsWith(".ogg") || n.endsWith(".m4a") || n.endsWith(".opus") || n.endsWith(".aac"); }
    /** Names directly inside one folder. */
    List<String[]> children(Uri t, String id) {
        List<String[]> out = new ArrayList<String[]>(); Cursor c = getContentResolver().query(DocumentsContract.buildChildDocumentsUriUsingTree(t, id), new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE}, null, null, null);
        if (c != null) { while (c.moveToNext()) { String n = c.getString(1); if (n != null && !n.startsWith(".")) out.add(new String[]{c.getString(0), n, c.getString(2)}); } c.close(); }
        Collections.sort(out, new Comparator<String[]>() { public int compare(String[] a, String[] b) { return natural(a[1], b[1]); } }); return out;
    }
    static int natural(String a, String b) {                    // "2" before "10"
        int i = 0, j = 0; while (i < a.length() && j < b.length()) { char x = a.charAt(i), y = b.charAt(j);
            if (x >= '0' && x <= '9' && y >= '0' && y <= '9') { int p = i, q = j; while (i < a.length() && a.charAt(i) >= '0' && a.charAt(i) <= '9') i++; while (j < b.length() && b.charAt(j) >= '0' && b.charAt(j) <= '9') j++; int r = new java.math.BigInteger(a.substring(p, i)).compareTo(new java.math.BigInteger(b.substring(q, j))); if (r != 0) return r; }
            else { int r = Character.toLowerCase(x) - Character.toLowerCase(y); if (r != 0) return r; i++; j++; } }
        return (a.length() - i) - (b.length() - j);
    }
    static boolean dir(String[] e) { return DocumentsContract.Document.MIME_TYPE_DIR.equals(e[2]); }
    void loadTree(final Uri t, final boolean picked) {
        io.execute(new Runnable() { public void run() {
            final List<Playlist> got = new ArrayList<Playlist>(); boolean loose = false; final boolean[] bad = {false};
            try { String id = DocumentsContract.getTreeDocumentId(t);
                for (String[] e : children(t, id)) if (dir(e)) { Playlist p = new Playlist(); p.id = e[0]; p.name = e[1]; got.add(p); } else if (audio(e[2], e[1])) loose = true;
                if (loose) { Playlist p = new Playlist(); p.id = id; p.root = true; String n = id.substring(id.lastIndexOf('/') + 1); n = n.substring(n.indexOf(':') + 1); p.name = n.isEmpty() ? "Music" : n; got.add(0, p); }
            } catch (Exception e) { bad[0] = true; }
            runOnUiThread(new Runnable() { public void run() {
                if (bad[0]) { if (picked) say("Couldn't open that folder"); return; }
                tree = t; current = null; lists.clear(); lists.addAll(got); listRow.removeAllViews(); listScroll.scrollTo(0, 0);
                for (final Playlist p : lists) p.view = item(listRow, p.name.length() > 28 ? p.name.substring(0, 27) + "\u2026" : p.name, new Do() { public void go() { playList(p); } });
                if (picked) { panel.setVisibility(View.VISIBLE); if (got.isEmpty()) say("No songs in there"); else if (got.get(0).root) playList(got.get(0)); } sync();
            } });
        } });
    }
    void collect(Uri t, String id, int depth, List<Song> out) {
        List<String[]> es = children(t, id); for (String[] e : es) if (!dir(e) && audio(e[2], e[1])) out.add(new Song(DocumentsContract.buildDocumentUriUsingTree(t, e[0]), nice(e[1])));
        if (depth > 0) for (String[] e : es) if (dir(e)) collect(t, e[0], depth - 1, out);
    }
    void playList(final Playlist p) {
        final Uri t = tree; io.execute(new Runnable() { public void run() {
            final List<Song> got = new ArrayList<Song>(); try { collect(t, p.id, p.root ? 0 : 5, got); } catch (Exception e) { }
            runOnUiThread(new Runnable() { public void run() { if (got.isEmpty()) { p.view.set(p.name + " (empty)"); p.view.dim = true; return; } current = p; songs = got; idx = -1; failures = 0; start(shuffle ? rnd.nextInt(got.size()) : 0); } });
        } });
    }

    // ------------------------------------------------------------ drawing
    final class Draw implements GLSurfaceView.Renderer {
        long last; boolean bad;
        String asset(String n) throws IOException { InputStream i = getAssets().open(n + ".glsl"); ByteArrayOutputStream o = new ByteArrayOutputStream(); byte[] b = new byte[8192]; for (int k; (k = i.read(b)) > 0; ) o.write(b, 0, k); i.close(); return o.toString("UTF-8"); }
        public void onSurfaceCreated(GL10 g, EGLConfig c) {
            bad = false; try { engine.create(new String[]{asset("fractal"), asset("sim_tunnel"), asset("present_tunnel"), asset("sim_field"), asset("present_field"), asset("flame.vert"), asset("flame_dot"), asset("dream_warp"), asset("present_dream")}); }
            catch (final Exception e) { bad = true; final File f = new File(getFilesDir(), "crash.txt"); save(f, e); runOnUiThread(new Runnable() { public void run() { showCrash(f); } }); }
        }
        public void onSurfaceChanged(GL10 g, int w, int h) { engine.size(w, h); last = 0; }
        public void onDrawFrame(GL10 g) { if (bad) return; long n = System.nanoTime(); float dt = last == 0 ? 1 / 60f : (n - last) / 1e9f; last = n; engine.frame(player, dt, 0); }
    }

    // ------------------------------------------------------------ if something breaks, show it so it can be reported
    static void save(File f, Throwable e) { try { PrintWriter w = new PrintWriter(f, "UTF-8"); w.println(Build.MANUFACTURER + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE); e.printStackTrace(w); w.close(); } catch (Exception x) { } }
    void showCrash(File f) {
        if (isFinishing()) return; final StringBuilder s = new StringBuilder(); try { BufferedReader r = new BufferedReader(new FileReader(f)); for (String l; (l = r.readLine()) != null && s.length() < 4000; ) s.append(l).append('\n'); r.close(); } catch (IOException e) { } f.delete();
        new AlertDialog.Builder(this).setTitle("AcidTunes hit an error").setMessage(s).setPositiveButton("Copy", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) { ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("AcidTunes error", s)); } }).setNegativeButton("Close", null).show();
    }
}
