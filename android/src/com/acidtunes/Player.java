package com.acidtunes;

import android.content.Context;
import android.media.*;
import android.media.audiofx.Visualizer;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;

/** Decodes and plays one song at a time, or listens to whatever the phone is playing, and hands the visuals the sound being heard right now. */
public final class Player implements Engine.Source {
    public interface Events { void ended(); void failed(); void usingMic(); }
    static final int RING = 1 << 17;
    private final Context ctx; private final Events ev; private final Handler ui = new Handler(Looper.getMainLooper());
    private final Object lock = new Object();
    private final short[] ring = new short[RING];
    private long written; private int rate = 44100; private AudioTrack track;      // guarded by lock
    private long startUs, durUs;
    private Song song; private Mic mic; private Phone phone;
    private final float[] snap = new float[2048]; private int snapN;              // phone audio: the latest slice, guarded by lock
    private volatile boolean paused;

    public Player(Context c, Events e) { ctx = c.getApplicationContext(); ev = e; }
    public boolean hasSong() { return song != null; }
    public boolean playing() { return song != null && !paused; }
    /** Listening to the phone (or, where that isn't possible, the mic) rather than playing a song. */
    public boolean listening() { return mic != null || phone != null; }
    public boolean onMic() { return mic != null; }
    public void pause(boolean p) { paused = p; }
    public void seekBy(int sec) { Song s = song; if (s != null) s.seek = Math.max(0, posUs() + sec * 1000000L); }
    public void play(Uri u) { stopAll(); paused = false; song = new Song(u); song.start(); }
    public void startPhone() { stopAll(); phone = new Phone(); phone.start(); }
    void startMic() { stopAll(); mic = new Mic(); mic.start(); }
    public void stopAll() {
        if (song != null) { song.quit = true; song = null; }
        if (mic != null) { mic.quit = true; mic = null; }
        if (phone != null) { phone.quit = true; phone = null; }
        synchronized (lock) { written = 0; durUs = startUs = 0; snapN = 0; }
    }

    // ---- what the visuals see
    private long head() { if (track == null) return written; try { return Math.min(written, track.getPlaybackHeadPosition() & 0xFFFFFFFFL); } catch (IllegalStateException e) { return written; } }
    private long posUs() { synchronized (lock) { return startUs + head() * 1000000L / rate; } }
    public boolean live() { return listening() || playing(); }
    public int rate() { return rate; }
    public float progress() { synchronized (lock) { return listening() || durUs <= 0 ? -1 : Math.min(1f, (float) ((double) (startUs + head() * 1000000L / rate) / durUs)); } }
    public float secs() { return durUs / 1e6f; }
    public int read(float[] b) {
        synchronized (lock) {
            if (phone != null) { int n = Math.min(b.length, snapN); System.arraycopy(snap, 0, b, 0, n); return n; }
            long h = head(); int n = (int) Math.min(b.length, Math.min(h, RING - (written - h)));
            if (n <= 0) return 0;
            for (int i = 0; i < n; i++) b[i] = ring[(int) ((h - n + i) & (RING - 1))] / 32768f;
            return n;
        }
    }
    private void push(short[] s, int frames, int ch) {
        synchronized (lock) { for (int i = 0; i < frames; i++) ring[(int) ((written + i) & (RING - 1))] = ch == 1 ? s[i] : (short) ((s[i * 2] + s[i * 2 + 1]) / 2); written += frames; }
    }

    // ---- song
    private final class Song extends Thread {
        final Uri uri; volatile boolean quit; volatile long seek = -1; private AudioTrack out; private boolean started;
        Song(Uri u) { super("song"); uri = u; }
        @Override public void run() {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO);
            MediaExtractor ex = new MediaExtractor(); MediaCodec dec = null; boolean ok = false;
            try {
                ex.setDataSource(ctx, uri, null); MediaFormat f = null;
                for (int i = 0; i < ex.getTrackCount() && f == null; i++) { MediaFormat g = ex.getTrackFormat(i); String m = g.getString(MediaFormat.KEY_MIME); if (m != null && m.startsWith("audio/")) { ex.selectTrack(i); f = g; } }
                if (f == null) throw new java.io.IOException("no audio");
                long dur = f.containsKey(MediaFormat.KEY_DURATION) ? f.getLong(MediaFormat.KEY_DURATION) : 0;
                dec = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME)); dec.configure(f, null, null, 0); dec.start();
                loop(ex, dec, f, dur); ok = true;
            } catch (Exception e) { android.util.Log.w("AcidTunes", "can't play " + uri, e); }
            finally {
                try { if (dec != null) dec.release(); } catch (Exception e) { }
                ex.release();
                synchronized (lock) { if (track == out) track = null; }
                if (out != null) out.release();
            }
            if (quit) return;
            final boolean good = ok && started;
            ui.post(new Runnable() { public void run() { if (song != Song.this) return; if (good) ev.ended(); else ev.failed(); } });
        }
        private void loop(MediaExtractor ex, MediaCodec dec, MediaFormat f, long dur) throws Exception {
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo(); boolean inEnd = false, stopped = false;
            int sr = f.getInteger(MediaFormat.KEY_SAMPLE_RATE), ch = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT), enc = 2; short[] pcm = new short[0];
            while (!quit) {
                if (paused && seek < 0) { if (out != null && !stopped) { out.pause(); stopped = true; } Thread.sleep(20); continue; }
                if (stopped && !paused) { out.play(); stopped = false; }
                if (seek >= 0) {
                    long to = seek; seek = -1; if (dur > 0) to = Math.min(to, Math.max(0, dur - 1000000)); ex.seekTo(to, MediaExtractor.SEEK_TO_CLOSEST_SYNC); dec.flush(); inEnd = false;
                    long at = ex.getSampleTime();
                    synchronized (lock) { if (out != null) { out.pause(); out.flush(); } if (!quit) { written = 0; startUs = at < 0 ? to : at; } }
                    if (out != null && !paused) { out.play(); stopped = false; } else stopped = out != null;
                }
                if (!inEnd) { int i = dec.dequeueInputBuffer(5000); if (i >= 0) { int n = ex.readSampleData(dec.getInputBuffer(i), 0);
                    if (n < 0) { dec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inEnd = true; } else { dec.queueInputBuffer(i, 0, n, ex.getSampleTime(), 0); ex.advance(); } } }
                int o = dec.dequeueOutputBuffer(info, 5000);
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { MediaFormat g = dec.getOutputFormat(); int s2 = g.getInteger(MediaFormat.KEY_SAMPLE_RATE); ch = g.getInteger(MediaFormat.KEY_CHANNEL_COUNT); enc = g.containsKey("pcm-encoding") ? g.getInteger("pcm-encoding") : 2;
                    if (s2 != sr && out != null) { AudioTrack old = out; synchronized (lock) { startUs += written * 1000000L / rate; written = 0; track = null; } old.stop(); old.release(); out = null; } sr = s2; continue; }
                if (o < 0) continue;
                if (out == null && info.size > 0) open(sr, dur);
                ByteBuffer b = dec.getOutputBuffer(o); int frames = 0;
                if (b != null && info.size > 0) {
                    b.position(info.offset); b.limit(info.offset + info.size); b.order(ByteOrder.nativeOrder());
                    frames = info.size / ((enc == 4 ? 4 : 2) * ch); if (pcm.length < frames * 2) pcm = new short[frames * 2]; int r = ch > 1 ? 1 : 0;
                    if (enc == 4) { FloatBuffer x = b.asFloatBuffer(); for (int i = 0; i < frames; i++) { pcm[i * 2] = s16(x.get(i * ch)); pcm[i * 2 + 1] = s16(x.get(i * ch + r)); } }
                    else { ShortBuffer x = b.asShortBuffer(); for (int i = 0; i < frames; i++) { pcm[i * 2] = x.get(i * ch); pcm[i * 2 + 1] = x.get(i * ch + r); } }
                }
                boolean last = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0; dec.releaseOutputBuffer(o, false);
                for (int at = 0; at < frames && !quit && seek < 0; ) {
                    if (paused) { if (!stopped) { out.pause(); stopped = true; } Thread.sleep(20); continue; }
                    if (stopped) { out.play(); stopped = false; }
                    int n = Math.min(1024, frames - at); short[] part = new short[n * 2]; System.arraycopy(pcm, at * 2, part, 0, n * 2);
                    synchronized (lock) { if (quit) return; push(part, n, 2); }
                    int w = out.write(part, 0, n * 2); if (w < 0) throw new java.io.IOException("audio output " + w); started = true; at += n;
                }
                if (last && seek < 0) {                              // let the tail play out
                    if (out == null) return;
                    long left; synchronized (lock) { left = (written - head()) * 1000 / rate; } out.stop();
                    for (long t = 0; t < Math.min(left, 3000) && !quit; t += 20) Thread.sleep(20); return;
                }
            }
        }
        private short s16(float v) { return (short) (Math.max(-1f, Math.min(1f, v)) * 32767f); }
        @SuppressWarnings("deprecation") private void open(int sr, long dur) throws Exception {
            int min = AudioTrack.getMinBufferSize(sr, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
            out = new AudioTrack(AudioManager.STREAM_MUSIC, sr, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min * 2, sr * 4 / 5), AudioTrack.MODE_STREAM);
            if (out.getState() != AudioTrack.STATE_INITIALIZED) throw new java.io.IOException("no audio output");
            synchronized (lock) { if (quit) return; rate = sr; durUs = dur; written = 0; track = out; } out.play();
        }
    }

    // ---- phone audio: Android's own visualizer feed of the final output, so it covers every app
    private final class Phone extends Thread {
        volatile boolean quit; Phone() { super("phone"); }
        @Override public void run() {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE); Visualizer v = null; boolean heard = false; int dry = 0; long quiet = 0; float env = .05f;
            byte[] w = null; Visualizer.MeasurementPeakRms m = new Visualizer.MeasurementPeakRms();
            while (!quit) {
                try {
                    if (v == null) {
                        v = new Visualizer(0); v.setEnabled(false); int n = Math.min(2048, Visualizer.getCaptureSizeRange()[1]); v.setCaptureSize(n); w = new byte[v.getCaptureSize()];
                        try { v.setScalingMode(Visualizer.SCALING_MODE_NORMALIZED); v.setMeasurementMode(Visualizer.MEASUREMENT_MODE_PEAK_RMS); } catch (RuntimeException e) { }
                        if (v.setEnabled(true) != Visualizer.SUCCESS) throw new IllegalStateException("not enabled"); quiet = System.nanoTime();
                    }
                    if (v.getWaveForm(w) != Visualizer.SUCCESS) throw new IllegalStateException("no waveform");
                    double e = 0; int lo = 255, hi = 0; for (byte x : w) { int k = x & 255; lo = Math.min(lo, k); hi = Math.max(hi, k); float f = (k - 128) / 128f; e += f * f; }
                    float shape = (float) Math.sqrt(e / w.length); boolean sound = hi - lo > 2;
                    // the feed is stretched to full scale; put the real loudness back so drops and quiet parts still read
                    float real = shape; if (v.getMeasurementPeakRms(m) == Visualizer.SUCCESS && m.mRms > -9000) real = (float) Math.pow(10, m.mRms / 2000.0);
                    if (sound) env += (real - env) * (real > env ? .1f : .002f);
                    float g = sound ? Math.min(3f, .2f * real / Math.max(env, 1e-4f) / Math.max(shape, .01f)) : 0;
                    synchronized (lock) { if (quit) break; int sr = v.getSamplingRate() / 1000; rate = sr > 7000 ? sr : 44100; for (int i = 0; i < w.length; i++) snap[i] = Math.max(-1f, Math.min(1f, ((w[i] & 255) - 128) / 128f * g)); snapN = w.length; }
                    long now = System.nanoTime();
                    if (sound) { heard = true; dry = 0; quiet = now; } else if (!am.isMusicActive()) quiet = now;
                    else if (now - quiet > 2500000000L) throw new IllegalStateException("music is playing but the feed is empty");
                    Thread.sleep(14);
                } catch (Exception e) {
                    if (dry == 0) android.util.Log.w("AcidTunes", "phone audio", e);
                    if (v != null) { try { v.release(); } catch (RuntimeException x) { } v = null; }
                    if (++dry >= 3 && !heard) { ui.post(new Runnable() { public void run() { if (phone == Phone.this) { startMic(); ev.usingMic(); } } }); return; }
                    try { Thread.sleep(400); } catch (InterruptedException x) { }          // output switched (headphones, Bluetooth): attach again
                }
            }
            if (v != null) try { v.release(); } catch (RuntimeException x) { }
        }
    }

    // ---- microphone, the backup: nothing is recorded or kept, it only feeds the visuals
    private final class Mic extends Thread {
        volatile boolean quit; Mic() { super("mic"); }
        @Override public void run() {
            int sr = 44100, min = AudioRecord.getMinBufferSize(sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT); AudioRecord r = null; boolean bad = false;
            try {
                r = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, 8192)); r.startRecording();
                synchronized (lock) { if (!quit) { rate = sr; written = 0; durUs = 0; track = null; } }
                short[] b = new short[512]; float env = .02f;
                while (!quit) {
                    int n = r.read(b, 0, b.length); if (n < 0) throw new IllegalStateException("mic " + n); if (n == 0) continue;
                    double e = 0; for (int i = 0; i < n; i++) { float v = b[i] / 32768f; e += v * v; } float rms = (float) Math.sqrt(e / n);
                    env += (rms - env) * (rms > env ? .2f : .004f); float gain = rms < .0008f ? 1 : Math.max(1, Math.min(40, .2f / Math.max(env, .001f)));   // rooms are quiet: lift it
                    for (int i = 0; i < n; i++) b[i] = (short) Math.max(-32767, Math.min(32767, b[i] * gain));
                    synchronized (lock) { if (!quit) push(b, n, 1); }
                }
            } catch (Exception e) { bad = true; android.util.Log.w("AcidTunes", "mic", e); }
            finally { if (r != null) { try { r.stop(); } catch (Exception e) { } r.release(); } }
            if (bad) ui.post(new Runnable() { public void run() { if (mic == Mic.this) { stopAll(); ev.failed(); } } });
        }
    }
}
