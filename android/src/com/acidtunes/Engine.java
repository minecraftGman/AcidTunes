package com.acidtunes;

import android.opengl.GLES30;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Random;

/** The visuals: audio analysis, scene director and render passes. A straight port of core.h. GL thread only. */
public final class Engine {
    /** Where the sound comes from. */
    public interface Source {
        boolean live();
        int rate();
        int read(float[] buf);      // newest samples (at most 2048), returns how many
        float progress();           // 0..1 through the song, -1 if unknown
        float secs();
    }
    static final int FN = 2048, SPEC = 256, MAXR = 20, TYPES = 20, MAXW = 8;
    static final float DT = 1f / 30f, PI = 3.14159265f;

    public int mode = 0;            // 0 Trip, 1 Tunnel, 2 Dream
    public float trip = 1f;
    /** Picture size per mode, found by itself and remembered between runs. Starts low and climbs, so it never starts laggy. */
    public final float[] quality = {.65f, .6f, .6f}; final float[] cap = {1, 1, 1};
    /** Set if this phone can't run Dream; the other two still work. */
    public volatile boolean noDream;
    Dream dream;
    final Random rnd;
    public Engine(long seed) { rnd = new Random(seed); init(); }
    float fr() { return rnd.nextFloat(); }
    float fr(float a, float b) { return a + (b - a) * rnd.nextFloat(); }
    static float sin(float a) { return (float) Math.sin(a); }
    static float cos(float a) { return (float) Math.cos(a); }
    static float pow(float a, float b) { return (float) Math.pow(a, b); }
    static float min(float a, float b) { return Math.min(a, b); }

    // ---- shared state
    float bass, mid, treb, level, beat, seed, dir = 1, bassPk = .2f, lastBeat, lastShuffle, shortE, longE, lastDrop = -100;
    final float[] pk = {.2f, .2f, .2f, .2f}, w = new float[8], wt = new float[8];
    float fracAmt, fracAmtT, mirrorW, mirrorWT, mirrorN, spiral, spiralT, kind;
    float flash, invert, camFly, breathPh, ibi = .5f, drop, kick, kickAvg, kickPrev, roll, signal;
    int beats;
    // ---- Trip state
    static final class Region { float x, y, r, seed, str, rot, age, life, vx, vy, spin; int type; }
    final Region[] regs = new Region[MAXR]; int nRegs;
    final float[] wx = new float[MAXW], wy = new float[MAXW], wAge = new float[MAXW], wSeed = new float[MAXW];
    float vortex, vAng, lastReg = -10, endAmt;
    boolean clear = true; int frames;
    final int[] sTypes = new int[TYPES]; int sNt, sWant;
    float sRmin, sRmax, sLife, sDrift, sRotV, sZoom = 1, sFoldN = 6, sFoldT, sHue, sVort, sVcx, sVcy, sWave;
    final float[] sFlow = new float[4], sWarp = new float[3], flowNow = new float[4], warpNow = {0, .5f, .13f};
    float sceneT, camR, camZ = 1, foldW, hueNow, vcx, vcy;
    float ax = 1.78f, ay = 1;       // screen size in units of its short side

    void init() {
        reshuffle(); System.arraycopy(wt, 0, w, 0, 8); fracAmt = fracAmtT; mirrorW = mirrorWT; resetTrip();
    }
    void newScene() {
        int[] bag = new int[TYPES]; for (int i = 0; i < TYPES; i++) bag[i] = i;
        for (int i = TYPES - 1; i > 0; i--) { int j = rnd.nextInt(i + 1), t = bag[i]; bag[i] = bag[j]; bag[j] = t; }
        sNt = 2 + rnd.nextInt(7); System.arraycopy(bag, 0, sTypes, 0, sNt);
        float k = fr();
        if (k < .3f) { sWant = 4 + rnd.nextInt(4); sRmin = .40f; sRmax = .85f; }
        else if (k < .7f) { sWant = 12 + rnd.nextInt(6); sRmin = .16f; sRmax = .42f; }
        else { sWant = 20; sRmin = .07f; sRmax = .25f; }
        sLife = fr(3, 11); sDrift = fr() < .5f ? fr(.02f, .06f) : fr(.08f, .22f);
        sRotV = fr() < .35f ? 0 : fr(-.45f, .45f); sZoom = fr(.55f, 1.7f);
        int[] ns = {4, 5, 6, 8, 10, 12}; sFoldT = fr() < .55f ? 1 : 0; if (sFoldT > 0) sFoldN = ns[rnd.nextInt(6)];
        for (int i = 0; i < 4; i++) sFlow[i] = 0;
        if (fr() < .6f) sFlow[0] = fr(-.022f, .034f);
        if (fr() < .5f) sFlow[1] = fr(-.03f, .03f);
        if (fr() < .35f) { float a = fr(0, 6.283f), v = fr(.003f, .012f); sFlow[2] = cos(a) * v; sFlow[3] = sin(a) * v; }
        sWarp[0] = fr() < .5f ? 0 : fr(.03f, .16f); sWarp[1] = fr(.3f, 2.2f); sWarp[2] = fr(.05f, .38f);
        sHue += fr(-2.6f, 2.6f); sVort = fr() < .22f ? (fr() < .5f ? 1 : -1) : 0;
        if (sVort != 0) { sVcx = fr(-.25f, .25f) * ax; sVcy = fr(-.25f, .25f) * ay; if (Math.abs(vortex) < .1f) { vcx = sVcx; vcy = sVcy; } }
        sWave = fr(.1f, 1); sceneT = fr(4, 13);
    }
    void resetTrip() {
        nRegs = 0; newScene(); camR = fr(0, 6.283f); camZ = sZoom; foldW = 0; hueNow = sHue; vortex = vAng = endAmt = 0; lastReg = -10; clear = true;
        for (int i = 0; i < MAXW; i++) wAge[i] = -1;
    }
    /** Every song is born from static. */
    public void newSong() { signal = 0; resetTrip(); }
    public void reform() { reshuffle(); roll = (float) Math.floor(roll) + 1; if (mode == 2 && dream != null) dream.next(1.5f); if (mode == 0) { newScene(); for (int i = 0; i < nRegs; i++) regs[i].life = regs[i].age; } }

    void wave(float x, float y) {
        int k = 0; for (int i = 0; i < MAXW; i++) { if (wAge[i] < 0) { k = i; break; } if (wAge[i] > wAge[k]) k = i; }
        wx[k] = x; wy[k] = y; wAge[k] = 0; wSeed[k] = fr();
    }
    void spawn() {
        if (nRegs == MAXR) return;
        int ty = sTypes[rnd.nextInt(sNt)]; Region g = new Region(); g.type = ty; float bd = -9;
        for (int k = 0, n = 1 + rnd.nextInt(7); k < n; k++) {
            float x = (fr() - .5f) * 1.1f * ax * sZoom, y = (fr() - .5f) * 1.1f * ay * sZoom, d = 9;
            for (int i = 0; i < nRegs; i++) d = min(d, (float) Math.hypot(x - regs[i].x, y - regs[i].y) - regs[i].r * .6f);
            if (d > bd) { bd = d; g.x = x; g.y = y; }
        }
        g.r = fr(sRmin, sRmax) * (.35f + .75f * sZoom); if (ty == 11) g.r *= 1.2f; if (ty == 13 || ty == 14 || ty == 17) g.r *= .85f;
        g.seed = fr(); g.life = sLife * fr(.6f, 1.5f); g.rot = (ty == 10 || ty == 14) ? 0 : ty == 19 ? (fr() - .5f) * .6f : fr() * 6.283f;
        if (ty == 4 || ty == 5) g.rot = (fr() - .5f) * .5f;
        g.vx = fr(-1, 1) * sDrift; g.vy = fr(-1, 1) * sDrift; g.spin = (ty == 10 || ty == 14) ? 0 : fr(-.5f, .5f);
        regs[nRegs++] = g;
    }
    void reshuffle() {
        seed = fr() * 10; if (fr() < .35f) dir *= -1;
        int n = 3 + rnd.nextInt(3); int[] o = {0, 1, 2, 3, 4, 5, 6, 7};
        for (int i = 0; i < 8; i++) wt[i] = 0;
        for (int i = 7; i > 0; i--) { int j = rnd.nextInt(i + 1), t = o[i]; o[i] = o[j]; o[j] = t; }
        for (int i = 0; i < n; i++) wt[o[i]] = .7f + fr() * .5f;
        float r = fr(); fracAmtT = r < .4f ? .95f : r < .8f ? .45f : 0;
        int[] ns = {4, 6, 8, 12}; if (fr() < .4f) { mirrorN = ns[rnd.nextInt(4)]; mirrorWT = .85f; } else mirrorWT = 0;
        spiralT = fr() < .5f ? fr() * 2 - 1 : 0; if (fr() < .4f) kind = 1 - kind;
    }

    // ---- analysis
    final float[] in = new float[FN], re = new float[FN], im = new float[FN], smag = new float[FN / 2];
    final byte[] spec = new byte[SPEC]; int sr = 44100;
    static void fft(float[] re, float[] im, int n) {
        for (int i = 1, j = 0; i < n; i++) { int bit = n >> 1; for (; (j & bit) != 0; bit >>= 1) j ^= bit; j ^= bit;
            if (i < j) { float t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t; } }
        for (int len = 2; len <= n; len <<= 1) {
            float ang = -2 * PI / len, wr = cos(ang), wi = sin(ang);
            for (int i = 0; i < n; i += len) { float cr = 1, ci = 0;
                for (int k = 0; k < len / 2; k++) { int a = i + k, b = a + len / 2;
                    float xr = re[b] * cr - im[b] * ci, xi = re[b] * ci + im[b] * cr;
                    re[b] = re[a] - xr; im[b] = im[a] - xi; re[a] += xr; im[a] += xi;
                    float t = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = t; } } }
    }
    float band(float lo, float hi) {
        int a = Math.max(1, (int) (lo / sr * FN)), b = Math.min(FN / 2 - 1, (int) Math.ceil(hi / sr * FN));
        float s = 0; for (int i = a; i <= b; i++) s += smag[i]; return s / (b - a + 1);
    }
    static float near(float a, float b, float k, float dt) { return a + (b - a) * min(1, k * dt * 60); }

    void analyse(Source src, float now, float dt) {
        float bs = 0, md = 0, tr = 0, lv = 0; boolean live = src != null && src.live(); int n = live ? src.read(in) : 0;
        if (n < 256) live = false;
        if (live) {
            sr = Math.max(8000, src.rate()); double rms = 0;
            for (int i = 0; i < FN; i++) { float s = i < n ? in[i] : 0; rms += s * s; re[i] = i < n ? s * (.5f - .5f * cos(2 * PI * i / (n - 1))) : 0; im[i] = 0; }
            lv = (float) Math.sqrt(rms / n); fft(re, im, FN);
            kickPrev = kick; kick = 0; int kHi = Math.max(2, Math.round(164f / sr * FN));
            for (int i = 0; i < FN / 2; i++) {
                float m = (float) Math.sqrt(re[i] * re[i] + im[i] * im[i]) / (n * .25f);
                if (i >= 1 && i <= kHi) kick += m;
                float v = (20 * (float) Math.log10(m + 1e-9f) + 100) / 70; v = v < 0 ? 0 : v > 1 ? 1 : v;
                smag[i] = smag[i] * .72f + v * .28f;
            }
            bs = band(25, 160); md = band(160, 2200); tr = band(2200, 11000);
            for (int i = 0; i < SPEC; i++) {
                float f0 = 30 * pow(16000f / 30, (float) i / SPEC), f1 = 30 * pow(16000f / 30, (i + 1f) / SPEC);
                int a = (int) (f0 / sr * FN), b = Math.max(a, (int) (f1 / sr * FN)); float m = 0;
                for (int j = a; j <= b && j < FN / 2; j++) m = Math.max(m, smag[j]); spec[i] = (byte) (int) (m * 255);
            }
        } else { for (int i = 0; i < SPEC; i++) spec[i] = 0; for (int i = 0; i < FN / 2; i++) smag[i] *= .9f; }
        float[] raw = {bs, md, tr, lv};
        for (int i = 0; i < 4; i++) { pk[i] = Math.max(.04f, Math.max(raw[i], pk[i] * pow(.92f, dt))); raw[i] = min(1, raw[i] / pk[i]); }
        bass = near(bass, raw[0], .35f, dt); mid = near(mid, raw[1], .2f, dt); treb = near(treb, raw[2], .25f, dt); level = near(level, raw[3], .15f, dt);

        kickAvg = near(kickAvg, kick, .05f, dt); beat *= pow(.02f, dt); boolean hit = false;
        if (live && kick > kickAvg * 1.35f && kick > kickPrev && kick > .01f && now - lastBeat > .22f) {
            float gap = now - lastBeat; if (gap > .3f && gap < 1.2f) ibi = ibi * .8f + gap * .2f;
            beat = 1; hit = true; lastBeat = now; beats++; roll += .06f + .08f * fr();
            if (beats % 16 == 0 || now - lastShuffle > 14) { reshuffle(); lastShuffle = now; }
        }
        shortE = near(shortE, lv, .08f, dt); longE = near(longE, lv, .004f, dt); drop *= pow(.05f, dt); boolean dropped = false;
        if (live && shortE > longE * 1.7f && shortE > .08f && now - lastDrop > 8) {
            lastDrop = now; flash = .9f; invert = 1; drop = 1; dropped = true; reshuffle(); lastShuffle = now; roll += .5f; fracAmtT = .95f;
        }
        flash *= pow(.004f, dt); invert *= pow(.0005f, dt);
        float target = live && lv > .004f ? min(1, raw[3] * 1.5f + .45f) : 0; if (endAmt > .6f) target *= .1f;
        signal += (target - signal) * min(1, dt * (target > signal ? .45f : 1.4f));

        for (int i = 0; i < 8; i++) w[i] += (wt[i] - w[i]) * min(1, dt * .8f);
        fracAmt += (fracAmtT - fracAmt) * min(1, dt * .6f); mirrorW += (mirrorWT - mirrorW) * min(1, dt * .7f); spiral += (spiralT - spiral) * min(1, dt * .5f);
        roll += dt * (.01f + .04f * level) * trip; camFly += dt * (.5f + 2.6f * bass * bass + 3 * beat + 6 * drop) * trip; breathPh += dt * PI / ibi;

        for (int i = 0; i < nRegs; i++) { Region g = regs[i]; g.age += dt; g.x += g.vx * dt; g.y += g.vy * dt; g.rot += g.spin * dt;
            boolean on = g.age <= g.life; g.str += ((on ? 1 : 0) - g.str) * min(1, dt * (on ? 1.5f : .9f));
            if (!on && g.str < .06f) { regs[i] = regs[--nRegs]; i--; } }
        for (int i = 0; i < MAXW; i++) if (wAge[i] >= 0) { wAge[i] += dt; if (wAge[i] > 5) wAge[i] = -1; }
        if (live && signal > .22f && endAmt <= 0) { int want = signal < .4f ? 3 : signal < .55f ? sWant / 2 + 1 : sWant; if (nRegs < want && now - lastReg > .16f) { spawn(); lastReg = now; } }
        if (hit && endAmt <= 0 && (fr() < sWave || signal < .5f)) wave((fr() - .5f) * .9f * ax, (fr() - .5f) * .9f * ay);
        sceneT -= dt * (.6f + .8f * level);
        if (live && signal > .5f && ((sceneT < 0 && beat > .9f) || sceneT < -4 || dropped)) { newScene(); float cut = fr(); for (int i = 0; i < nRegs; i++) if (fr() < cut) regs[i].life = regs[i].age; }
        if (dropped) { for (int i = 0; i < nRegs; i++) if (fr() < .6f) regs[i].life = regs[i].age; for (int i = 0; i < 3; i++) wave((fr() - .5f) * .7f * ax, (fr() - .5f) * .7f * ay); }
        float vt = live ? sVort : 0, p = src == null ? -1 : src.progress(), left = p < 0 ? 99 : (1 - p) * src.secs();
        endAmt = p >= 0 && src.secs() > 12 && left < 5.5f ? min(1, (5.5f - left) / 3) : 0;
        vortex += (vt - vortex) * min(1, dt * .6f); vAng = vt != 0 ? vAng + dt * vortex * (.7f + .8f * bass) : vAng * pow(.3f, dt);
        float e = min(1, dt * .7f);
        camR += dt * sRotV * (.4f + level); camZ += (sZoom * (1 - .1f * bass) - camZ) * e; foldW += (sFoldT - foldW) * min(1, dt * 1.1f);
        sHue += dt * .12f; hueNow += (sHue - hueNow) * e;
        for (int i = 0; i < 4; i++) flowNow[i] += (sFlow[i] - flowNow[i]) * e; for (int i = 0; i < 3; i++) warpNow[i] += (sWarp[i] - warpNow[i]) * e;
    }

    // ---- renderer
    static final String VS = "#version 300 es\nvoid main(){ vec2 v = vec2(float((gl_VertexID<<1)&2), float(gl_VertexID&2)); gl_Position = vec4(v*2.-1., 0., 1.); }\n";
    int pFrac, pSimT, pPreT, pSimF, pPreF, pFlame, pWarp, pDream, waveTex, specTex, vao, cur, W = 1, H = 1; boolean half;
    final int[] tex = new int[5], fb = new int[5], tw = new int[5], th = new int[5];    // picture x2, fractal, flame light x2
    int ping; int builtMode = -1;
    final HashMap<Integer, Integer> locs = new HashMap<Integer, Integer>(); final ByteBuffer specBuf = ByteBuffer.allocateDirect(SPEC), waveBuf = ByteBuffer.allocateDirect(512);
    final int[] one = new int[1];

    int shader(int type, String s) {
        int h = GLES30.glCreateShader(type); GLES30.glShaderSource(h, s); GLES30.glCompileShader(h); GLES30.glGetShaderiv(h, GLES30.GL_COMPILE_STATUS, one, 0);
        if (one[0] == 0) throw new RuntimeException("shader: " + GLES30.glGetShaderInfoLog(h)); return h;
    }
    int program(String fs) { return program(VS, fs); }
    int program(String vs, String fs) {
        int p = GLES30.glCreateProgram(); GLES30.glAttachShader(p, shader(GLES30.GL_VERTEX_SHADER, vs)); GLES30.glAttachShader(p, shader(GLES30.GL_FRAGMENT_SHADER, fs));
        GLES30.glLinkProgram(p); GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, one, 0);
        if (one[0] == 0) throw new RuntimeException("link: " + GLES30.glGetProgramInfoLog(p)); return p;
    }
    int loc(String n) { int k = cur * 31337 + n.hashCode(); Integer v = locs.get(k); if (v == null) { v = GLES30.glGetUniformLocation(cur, n); locs.put(k, v); } return v; }
    void u(String n, float v) { GLES30.glUniform1f(loc(n), v); }
    void u(String n, float a, float b) { GLES30.glUniform2f(loc(n), a, b); }
    void u(String n, float a, float b, float c, float d) { GLES30.glUniform4f(loc(n), a, b, c, d); }
    void tex(String n, int unit, int t) { GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, t); GLES30.glUniform1i(loc(n), unit); }
    void param(int k, int v) { GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, k, v); }

    /** New GL context. Shader order: fractal, sim_tunnel, present_tunnel, sim_field, present_field, flame.vert, flame_dot, dream_warp, present_dream. */
    public void create(String[] fs) {
        locs.clear(); cur = 0; builtMode = -1; for (int i = 0; i < 5; i++) tex[i] = fb[i] = 0;
        String ext = GLES30.glGetString(GLES30.GL_EXTENSIONS); half = ext != null && (ext.contains("EXT_color_buffer_half_float") || ext.contains("EXT_color_buffer_float"));
        pFrac = program(fs[0]); pSimT = program(fs[1]); pPreT = program(fs[2]); pSimF = program(fs[3]); pPreF = program(fs[4]);
        noDream = false; try { pFlame = program(fs[5], fs[6]); pWarp = program(fs[7]); pDream = program(fs[8]); if (dream == null) dream = new Dream(rnd); } catch (RuntimeException e) { noDream = true; }
        GLES30.glGenVertexArrays(1, one, 0); vao = one[0]; GLES30.glBindVertexArray(vao); GLES30.glDisable(GLES30.GL_DITHER);
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1); specTex = strip(SPEC); waveTex = strip(512);
        warm();
    }
    int strip(int n) {
        GLES30.glGenTextures(1, one, 0); int t = one[0]; GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, t);
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_R8, n, 1, 0, GLES30.GL_RED, GLES30.GL_UNSIGNED_BYTE, null);
        param(GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR); param(GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
        param(GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE); param(GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE); return t;
    }
    public void size(int w, int h) { W = Math.max(1, w); H = Math.max(1, h); float s = Math.min(W, H); ax = W / s; ay = H / s; if (dream != null) dream.wide = W >= H; builtMode = -1; }
    void target(int i, int w, int h, boolean mips) {
        GLES30.glGenTextures(1, one, 0); tex[i] = one[0]; tw[i] = w; th[i] = h; GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex[i]);
        if (half) GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA16F, w, h, 0, GLES30.GL_RGBA, GLES30.GL_HALF_FLOAT, null);
        else GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, w, h, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null);
        param(GLES30.GL_TEXTURE_MIN_FILTER, mips ? GLES30.GL_LINEAR_MIPMAP_LINEAR : GLES30.GL_LINEAR); param(GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
        param(GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_MIRRORED_REPEAT); param(GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_MIRRORED_REPEAT);
        if (mips) GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D);
        GLES30.glGenFramebuffers(1, one, 0); fb[i] = one[0]; GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fb[i]);
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, tex[i], 0);
    }
    void free(int t, int f) { if (t != 0) { one[0] = t; GLES30.glDeleteTextures(1, one, 0); one[0] = f; GLES30.glDeleteFramebuffers(1, one, 0); } }
    void build() {
        int[] ot = tex.clone(), of = fb.clone(); int ow = tw[ping], oh = th[ping]; boolean keep = builtMode == mode && ot[0] != 0 && !clear;
        float k = Math.min(1, (mode == 1 ? 600f : 720f) / Math.min(W, H) * quality[mode]);      // short side in pixels
        int w = Math.max(16, Math.round(W * k)), h = Math.max(16, Math.round(H * k));
        target(0, w, h, true); target(1, w, h, true); target(2, Math.max(8, w / 2), Math.max(8, h / 2), false);
        for (int i = 3; i < 5; i++) if (mode == 2) target(i, w, h, true); else tex[i] = fb[i] = 0;
        dots = Math.max(60000, Math.min(240000, (int) (w * (float) h * .42f)));
        if (keep) {                                                                             // only the size changed: carry the picture over
            for (int i = ping; i < (mode == 2 ? 5 : 2); i += 3) {
                GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, of[i]); GLES30.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, fb[i]);
                GLES30.glBlitFramebuffer(0, 0, ow, oh, 0, 0, w, h, GLES30.GL_COLOR_BUFFER_BIT, GLES30.GL_LINEAR);
                GLES30.glActiveTexture(GLES30.GL_TEXTURE0); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex[i]); GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D);
            }
        } else clear = true;
        for (int i = 0; i < 5; i++) free(ot[i], of[i]);
        builtMode = mode; resized = false; settle = Math.max(settle, 6); slow = 0; slowN = 0;
    }
    /** Phones finish compiling a shader the first time it draws. Do that now, tiny and unseen, instead of mid-song. */
    void warm() {
        int m = mode, w0 = W, h0 = H; float s0 = signal; W = H = 16; signal = 1;
        for (mode = 0; mode < (noDream ? 2 : 3); mode++) { build(); step(0); step(0); present(fb[1 - ping], 0); }
        GLES30.glFinish(); mode = m; W = w0; H = h0; signal = s0; builtMode = -1; clear = true; settle = 40;
    }
    void step(float t) {
        GLES30.glBindVertexArray(vao); GLES30.glActiveTexture(GLES30.GL_TEXTURE0); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, specTex);
        specBuf.clear(); specBuf.put(spec); specBuf.position(0);
        GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, SPEC, 1, GLES30.GL_RED, GLES30.GL_UNSIGNED_BYTE, specBuf);
        if (clear) { GLES30.glClearColor(0, 0, 0, 0); for (int i = 0; i < 5; i++) if (fb[i] != 0) { GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fb[i]); GLES30.glViewport(0, 0, tw[i], th[i]); GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT); } clear = false; }
        if (mode == 2) { dreamStep(t); return; }
        if (mode == 1 && signal > .01f) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fb[2]); GLES30.glViewport(0, 0, tw[2], th[2]); GLES30.glUseProgram(cur = pFrac);
            u("uRes", tw[2], th[2]); u("uTime", t); u("uCamZ", camFly); u("uBass", bass); u("uMid", mid); u("uTreb", treb); u("uBeat", beat); u("uSeed", seed); u("uKind", kind); u("uTrip", trip);
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3);
        }
        frames++; int s = ping, d = 1 - ping;
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fb[d]); GLES30.glViewport(0, 0, tw[d], th[d]); GLES30.glUseProgram(cur = mode == 1 ? pSimT : pSimF);
        tex("uPrev", 0, tex[s]); tex("uSpec", 1, specTex); tex("uFrac", 2, tex[2]);
        u("uRes", tw[d], th[d]); u("uTime", t); u("uDt", DT); u("uBass", bass); u("uMid", mid); u("uTreb", treb); u("uLevel", level); u("uBeat", beat);
        u("uSignal", signal); u("uSeed", seed); u("uDir", dir); u("uTrip", trip); u("uDrop", drop); u("uFracAmt", fracAmt); u("uMirrorN", mirrorN > 0 ? mirrorN : 6); u("uMirrorW", mirrorW); u("uSpiral", spiral);
        if (mode == 0) {
            u("uVortex", vortex); u("uFrame", frames & 0xFFFF); u("uVAng", vAng); u("uEnd", endAmt); u("uCam", camR, camZ, sFoldN, foldW);
            u("uFlow", flowNow[0], flowNow[1], flowNow[2], flowNow[3]); u("uWarp", warpNow[0], 1, warpNow[2], 0); u("uVC", vcx, vcy);
            float[] a = new float[MAXR * 4], b = new float[MAXR * 4], v = new float[MAXW * 4];
            for (int i = 0; i < nRegs; i++) { Region g = regs[i]; int j = i * 4; a[j] = g.x; a[j + 1] = g.y; a[j + 2] = g.r; a[j + 3] = g.type; b[j] = g.seed; b[j + 1] = g.str; b[j + 2] = g.rot; b[j + 3] = g.age; }
            for (int i = 0; i < MAXW; i++) { int j = i * 4; v[j] = wx[i]; v[j + 1] = wy[i]; v[j + 2] = wAge[i]; v[j + 3] = wSeed[i]; }
            GLES30.glUniform4fv(loc("uRA"), MAXR, a, 0); GLES30.glUniform4fv(loc("uRB"), MAXR, b, 0); GLES30.glUniform4fv(loc("uWv"), MAXW, v, 0); GLES30.glUniform1i(loc("uNR"), nRegs);
        } else GLES30.glUniform1fv(loc("uW"), 8, w, 0);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex[d]); GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D); ping = d;
    }
    int dots = 120000; final float[] xa = new float[20], xb = new float[20], xv = new float[70], wf = new float[12];
    void warpTo(String n, float[] w) {
        System.arraycopy(w, 0, wf, 0, 12); wf[Dream.ZOOM] *= 1 + (.018f * bass * bass + .03f * beat + .06f * drop) * trip; wf[Dream.TURN] *= (.4f + 1.2f * mid) * trip; wf[Dream.WOB] *= (.6f + 1.2f * treb) * trip;
        wf[Dream.SWIRL] *= (.3f + bass) * trip; wf[Dream.RIP] *= (.4f + 1.6f * beat) * trip; GLES30.glUniform4fv(loc(n), 3, wf, 0);
    }
    /** Dream: warp the flame's light and drop fresh grains on it, then warp the smoke it leaves behind. */
    void dreamStep(float t) {
        Dream D = dream; waveBuf.clear(); float g = .5f / Math.max(.05f, pk[3] * 2.2f);
        for (int i = 0; i < 512; i++) waveBuf.put((byte) (int) (255 * Math.max(0, Math.min(1, in[FN - 1024 + i * 2] * g + .5f)))); waveBuf.position(0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, waveTex); GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, 512, 1, GLES30.GL_RED, GLES30.GL_UNSIGNED_BYTE, waveBuf);
        D.step(DT, trip, bass, mid, level, beat, drop); frames++; int s = ping, d = 1 - ping; float keep = .86f - .10f * beat;
        for (int pass = 0; pass < 2; pass++) {
            int o = pass == 0 ? 3 : 0;
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fb[o + d]); GLES30.glViewport(0, 0, tw[d], th[d]); GLES30.glUseProgram(cur = pWarp);
            tex("uPrev", 0, tex[o + s]); tex("uFlame", 1, tex[3 + (pass == 0 ? s : d)]); tex("uWave", 2, waveTex); u("uRes", tw[d], th[d]);
            u("uTime", t); u("uMid", mid); u("uTreb", treb); u("uLevel", level); u("uBeat", beat); u("uSignal", signal); u("uPass", pass);
            u("uBlend", D.blend); u("uBlendKind", D.blendKind); u("uKeep", keep); u("uSeed", seed); warpTo("uWa", D.wa); warpTo("uWb", D.wb);
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3);
            if (pass == 0 && signal > .02f) {
                float tot = 0, c = 0; for (int i = 0; i < Dream.NX; i++) tot += D.now.m[i][Dream.CH];
                for (int i = 0; i < Dream.NX; i++) { float[] m = D.now.m[i]; Dream.axes(m, D.spin, xa, i * 4); c += m[Dream.CH] / tot; xb[i * 4] = m[Dream.X]; xb[i * 4 + 1] = m[Dream.Y]; xb[i * 4 + 2] = m[Dream.COL]; xb[i * 4 + 3] = i == Dream.NX - 1 ? 2 : c; System.arraycopy(m, Dream.V, xv, i * Dream.NV, Dream.NV); }
                GLES30.glUseProgram(cur = pFlame); u("uRes", tw[d], th[d]); u("uFrame", frames & 0xFFFFF); u("uFlSym", D.now.sym); u("uGain", tw[d] * (float) th[d] / dots * (1 - keep) * 1.1f);
                GLES30.glUniform4fv(loc("uXA"), 5, xa, 0); GLES30.glUniform4fv(loc("uXB"), 5, xb, 0); GLES30.glUniform1fv(loc("uXV"), 70, xv, 0); GLES30.glUniform3fv(loc("uPalette"), 8, D.now.pal, 0);
                u("uFlCam", D.cx, D.cy, .98f / D.sc * (1 + .06f * beat), D.turn);
                GLES30.glEnable(GLES30.GL_BLEND); GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE); GLES30.glDrawArrays(GLES30.GL_POINTS, 0, (int) (dots * min(1, signal * 1.4f))); GLES30.glDisable(GLES30.GL_BLEND);
            }
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex[o + d]); GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D);
        }
        ping = d;
    }
    void present(int out, float t) {
        GLES30.glBindVertexArray(vao); GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, out); GLES30.glViewport(0, 0, W, H); GLES30.glUseProgram(cur = mode == 2 ? pDream : mode == 1 ? pPreT : pPreF);
        if (mode == 2) { tex("uFlame", 1, tex[3 + ping]); u("uFoldN", dream.foldN); u("uFoldA", dream.fold); u("uEcho", dream.echo); }
        tex(mode > 0 ? "uSim" : "uSig", 0, tex[ping]); u("uFrame", frames & 0xFFFF); u("uSignal", signal); u("uTreb", treb); u("uVortex", vortex); u("uRes", W, H); u("uTime", t);
        u("uBeat", beat); u("uBass", bass); u("uTrip", trip); u("uFlash", flash); u("uHue", hueNow); u("uInvert", invert); u("uBreath", sin(breathPh) * (.4f + .6f * level));
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3);
    }

    float now, simT, acc, slow, probeT; int slowN, settle, easy; boolean resized;
    void resize(float q) { quality[mode] = Math.max(.4f, Math.min(cap[mode], q)); resized = true; }
    /** One display frame. dt is the real time since the last one. */
    public void frame(Source src, float dt, int out) {
        if (dt > .1f) dt = .1f; now += dt;
        if (settle > 0) settle--; else { slow += dt; slowN++; }
        if (slowN == 24) {                                      // under a second: too slow, make the picture smaller
            float avg = slow / 24; slow = 0; slowN = 0;
            if (avg > .0215f && quality[mode] > .4f) { cap[mode] = Math.max(.4f, quality[mode] * .95f); easy = 0; resize(quality[mode] * Math.max(.6f, Math.min(.9f, (float) Math.sqrt(.016f / avg)))); }
        }
        if (mode == 2 && noDream) mode = 0; analyse(src, now, dt);
        if (builtMode != mode || resized) build();
        acc = Math.min(acc + dt, 1.5f * DT); if (acc >= DT) {   // never two steps in one frame: catching up only makes a slow phone slower
            acc -= DT; simT += DT; probeT += DT; boolean probe = probeT > 2 && signal > .6f && quality[mode] < cap[mode] * .98f; long t0 = 0;
            if (probe) { probeT = 0; GLES30.glFinish(); t0 = System.nanoTime(); }
            step(simT);
            if (probe) { GLES30.glFinish(); headroom((System.nanoTime() - t0) / 1e6f); }
        }
        present(out, now);
    }
    /** Plenty of time to spare, three checks in a row: make the picture sharper. */
    void headroom(float ms) { if (ms < 5.5f) { if (++easy >= 3) { easy = 0; resize(quality[mode] * 1.18f); } } else easy = 0; }
}
