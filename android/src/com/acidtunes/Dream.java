package com.acidtunes;

import java.util.Arrays;
import java.util.Random;

/** Dream mode: breeds fractal flames, throws the dull ones away and morphs from one to the next with the music. A port of dream.h. */
final class Dream {
    static final int NX = 5, NV = 14, A1 = 0, L1 = 1, A2 = 2, L2 = 3, X = 4, Y = 5, CH = 6, COL = 7, SPIN = 8, V = 9, NF = V + NV;
    static final float P = 3.14159265f;
    /** A flame: five maps (two axes as angle + length, offset, chance, colour, own turning speed, bends), a symmetry and a palette. */
    static final class Genome { final float[][] m = new float[NX][NF]; float sym = 1; final float[] pal = new float[24]; }
    /** zoom, zoom curve, turn, wobble / centre, push / wobble size, wobble speed, swirl, ripple */
    static final int ZOOM = 0, ZEXP = 1, TURN = 2, WOB = 3, CX = 4, CY = 5, DX = 6, DY = 7, SIZE = 8, SPEED = 9, SWIRL = 10, RIP = 11;

    final Random rnd; int rng; boolean wide = true;
    Genome a, b; final Genome now = new Genome(); float[] wa, wb;
    float morph = 1, dur = 4, hold = 8, blendKind, blend = 1, spin, cx, cy, sc = 1, turn, turnV, foldN = 6, foldT, fold, echoT, echo, kick;
    Dream(Random r) { rnd = r; rng = r.nextInt(); b = breed(); a = b; wb = newWarp(); wa = wb; mix(1); look(now, 0, 1000); cx = lx; cy = ly; sc = ls; }

    float fr() { return rnd.nextFloat(); }
    float fr(float a, float b) { return a + (b - a) * rnd.nextFloat(); }
    float q() { rng = rng * 1664525 + 1013904223; return (rng >>> 8) * (1f / 16777216f); }
    static float sin(float a) { return (float) Math.sin(a); }
    static float cos(float a) { return (float) Math.cos(a); }

    static void axes(float[] m, float spin, float[] o, int j) {
        float s = m[SPIN] * spin; o[j] = cos(m[A1] + s) * m[L1]; o[j + 1] = sin(m[A1] + s) * m[L1]; o[j + 2] = cos(m[A2] + s) * m[L2]; o[j + 3] = sin(m[A2] + s) * m[L2];
    }
    float px, py;
    void bend(float[] m, float[] A, int j) {
        float x = A[j] * px + A[j + 2] * py + m[X], y = A[j + 1] * px + A[j + 3] * py + m[Y], r2 = x * x + y * y + 1e-6f, r = (float) Math.sqrt(r2), a = (float) Math.atan2(x, y), ox = 0, oy = 0, v;
        if ((v = m[V]) != 0) { ox += v * x; oy += v * y; }
        if ((v = m[V + 1]) != 0) { ox += v * sin(x); oy += v * sin(y); }
        if ((v = m[V + 2]) != 0) { ox += v * x / r2; oy += v * y / r2; }
        if ((v = m[V + 3]) != 0) { float s = sin(r2), c = cos(r2); ox += v * (x * s - y * c); oy += v * (x * c + y * s); }
        if ((v = m[V + 4]) != 0) { ox += v * (x - y) * (x + y) / r; oy += v * 2 * x * y / r; }
        if ((v = m[V + 5]) != 0) { ox += v * a / P; oy += v * (r - 1); }
        if ((v = m[V + 6]) != 0) { ox += v * r * sin(a + r); oy += v * r * cos(a - r); }
        if ((v = m[V + 7]) != 0) { ox += v * r * sin(a * r); oy -= v * r * cos(a * r); }
        if ((v = m[V + 8]) != 0) { ox += v * a / P * sin(P * r); oy += v * a / P * cos(P * r); }
        if ((v = m[V + 9]) != 0) { ox += v / r * (cos(a) + sin(r)); oy += v / r * (sin(a) - cos(r)); }
        if ((v = m[V + 10]) != 0) { float t = a * .5f + (q() < .5f ? 0 : P), k = v * (float) Math.sqrt(r); ox += k * cos(t); oy += k * sin(t); }
        if ((v = m[V + 11]) != 0) { ox += v * sin(a) * cos(r); oy += v * cos(a) * sin(r); }
        if ((v = m[V + 12]) != 0) { float k = v * 4 / (r2 + 4); ox += k * x; oy += k * y; }
        if ((v = m[V + 13]) != 0) { float t = ((float) Math.atan2(y, x) + 2 * P * (int) (q() * 3)) / 3, k = v * (float) Math.cbrt(r); ox += k * cos(t); oy += k * sin(t); }
        px = ox; py = oy;
    }
    final float[] gx = new float[4000], gy = new float[4000], sx = new float[4000], sy = new float[4000], ax = new float[NX * 4], cum = new float[NX]; final boolean[] cell = new boolean[48 * 48];
    float lx, ly, ls;       // the frame the last look() found
    /** Plays the recipe with n grains. Finds the frame it needs, returns how much of it is filled (0..1), or -1 if it flies apart. */
    float look(Genome g, float spin, int n) {
        float tot = 0; int lost = 0, k = 0; for (int i = 0; i < NX; i++) { axes(g.m[i], spin, ax, i * 4); tot += g.m[i][CH]; cum[i] = tot; } if (tot <= 0) return -1;
        px = .1f; py = .2f;
        for (int i = -30; i < n; i++) {
            float r = q() * tot; int j = 0; while (j < NX - 1 && r > cum[j]) j++; bend(g.m[j], ax, j * 4);
            if (!(px * px + py * py < 1e6f)) { px = q() * 2 - 1; py = q() * 2 - 1; lost++; continue; }
            if (i >= 0) { float ux = px, uy = py; if (g.sym > 1.5f) { float t = 2 * P / g.sym * (int) (q() * g.sym), c = cos(t), s = sin(t); ux = c * px - s * py; uy = s * px + c * py; } gx[k] = ux; gy[k++] = uy; }
        }
        if (k < n / 2) return -1;
        System.arraycopy(gx, 0, sx, 0, k); System.arraycopy(gy, 0, sy, 0, k); Arrays.sort(sx, 0, k); Arrays.sort(sy, 0, k);
        int lo = k * 4 / 100, hi = k - 1 - lo; lx = (sx[lo] + sx[hi]) * .5f; ly = (sy[lo] + sy[hi]) * .5f; float w = sx[hi] - sx[lo], h = sy[hi] - sy[lo];
        ls = (wide ? Math.max(h, w * .62f) : Math.max(w, h * .62f)) + 1e-4f;
        if (lost > n / 8) return -1; if (n < 2000) return 1;
        Arrays.fill(cell, false); int used = 0;
        for (int i = 0; i < k; i++) { int u = (int) (((gx[i] - lx) / ls + .5f) * 48), v = (int) (((gy[i] - ly) / ls + .5f) * 48); if (u >= 0 && v >= 0 && u < 48 && v < 48 && !cell[v * 48 + u]) { cell[v * 48 + u] = true; used++; } }
        return used / (48f * 48f);
    }
    // Tries one recipe at a time, so the next flame is ready before it is needed and nothing stutters.
    Genome best; float bestQ = -1; int tried, tick;
    Genome cand; float candO, candS;
    void breedSome(int n0) { for (int t = 0; t < n0 && tried < 60; t++) { cand = null; breedHalf(); breedHalf(); } }
    /** Half a try: make a recipe and look at it, or look again after it has turned a bit. Keeps each frame's work small. */
    void breedHalf() {
        if (tried >= 60) return;
        if (cand == null) {
            Genome g = new Genome(); int n = 2 + rnd.nextInt(3), fam = 1 + rnd.nextInt(NV - 1), fam2 = rnd.nextInt(NV);
            for (int i = 0; i < NX; i++) {
                float[] m = g.m[i]; m[A1] = fr(0, 6.283f); m[A2] = m[A1] + 1.5708f + (fr() < .6f ? 0 : fr(-.9f, .9f)); m[L1] = fr(.35f, 1.05f); m[L2] = fr() < .5f ? m[L1] : fr(.3f, 1.05f);
                m[X] = fr(-1, 1); m[Y] = fr(-1, 1); m[CH] = i < n ? fr(.3f, 1) : 0; m[COL] = i / (float) (n - 1); if (m[COL] > 1) m[COL] = fr(); m[SPIN] = fr() < .7f ? (fr() < .5f ? 1 : -1) : 0;
                float k = fr(.55f, 1.05f); int f = fr() < .7f ? fam : fam2; m[V + f] = k; if (fr() < .5f) { float u = fr(.1f, .5f); m[V + f] = k * (1 - u); m[V + rnd.nextInt(NV)] += k * u; }
            }
            g.sym = fr() < .5f ? 2 + rnd.nextInt(5) : 1;
            cand = g; candO = look(g, 0, 4000); candS = ls; return;
        }
        Genome g = cand; cand = null; tried++; float o2 = candO < 0 ? -1 : look(g, .8f, 4000); if (o2 < 0 || candS > 60 || candS < .05f) return;
        float v = 1 - Math.abs(Math.min(candO, o2) - .42f) * 2.4f + .15f * fr(); if (v > bestQ) { bestQ = v; best = g; }        // neither a speck nor a flat blob
    }
    Genome breed() {
        if (tried < 12) breedSome(12 - tried); while (bestQ < 0) { tried = 0; breedSome(6); }
        float h = fr(), sp = fr(.15f, .6f) * (fr() < .5f ? -1 : 1);      // a few related colours with dark gaps, so strands separate
        for (int i = 0; i < 8; i++) { float hh = h + sp * i / 7f + fr(-.05f, .05f) + (rnd.nextInt(5) == 0 ? .5f : 0), val = fr(.45f, 1), sat = fr() < .2f ? .25f : fr(.65f, 1);
            for (int c = 0; c < 3; c++) { float q = hh + (c == 0 ? 0 : c == 1 ? .6667f : .3333f); q -= (float) Math.floor(q); q = Math.max(0, Math.min(1, Math.abs(q * 6 - 3) - 1)); best.pal[i * 3 + c] = val * (1 - sat + sat * q); } }
        Genome g = best; best = null; bestQ = -1; tried = 0; return g;
    }
    float[] newWarp() {
        float[] w = new float[12]; w[ZOOM] = fr(.985f, 1.045f); w[ZEXP] = fr() < .6f ? 1 : fr(.5f, 2.4f); w[TURN] = fr() < .4f ? 0 : fr(-.035f, .035f); w[WOB] = fr() < .25f ? 0 : fr(.3f, 1.6f);
        w[SIZE] = fr(.3f, 1.6f); w[SPEED] = fr(.4f, 2.2f); if (fr() < .3f) { w[CX] = fr(-.35f, .35f); w[CY] = fr(-.2f, .2f); } if (fr() < .25f) { w[DX] = fr(-.006f, .006f); w[DY] = fr(-.006f, .006f); }
        if (fr() < .35f) w[SWIRL] = fr(-.12f, .12f); if (fr() < .3f) w[RIP] = fr(.002f, .010f); return w;
    }
    static float turnTo(float a, float b, float t) { float d = (b - a) % (2 * P); if (d > P) d -= 2 * P; if (d < -P) d += 2 * P; return a + d * t; }
    void mix(float t) {
        for (int i = 0; i < NX; i++) { float[] f = a.m[i], g = b.m[i], m = now.m[i]; for (int k = 0; k < NF; k++) m[k] = k == A1 || k == A2 ? turnTo(f[k], g[k], t) : f[k] + (g[k] - f[k]) * t; }
        now.sym = t < .5f ? a.sym : b.sym; for (int i = 0; i < 24; i++) now.pal[i] = a.pal[i] + (b.pal[i] - a.pal[i]) * t;
    }
    void next(float d) {
        if (morph < 1) { dur = Math.min(dur, d); return; }        // already on its way
        a = b; b = breed(); wa = wb; wb = newWarp(); morph = blend = 0; dur = d; hold = fr(7, 16); blendKind = rnd.nextInt(4);
        turnV = fr(-.12f, .12f); foldT = fr() < .35f ? 1 : 0; if (foldT > 0) foldN = 4 + 2 * rnd.nextInt(4); echoT = fr() < .4f ? fr(.3f, .8f) : 0;
    }
    void step(float dt, float trip, float bass, float mid, float level, float beat, float drop) {
        hold -= dt * (.5f + level); if (hold < 0 && (beat > .85f || hold < -3)) next(fr(3, 7)); if (drop > .97f) next(1.2f);
        if (morph < 1) { morph = Math.min(1, morph + dt / dur * (.7f + .6f * level + .8f * beat)); blend = morph; }
        spin += dt * (.10f + .55f * mid * mid + 1.1f * beat) * trip * .55f; turn += dt * turnV * (.5f + level) * trip;
        if (++tick % 2 == 0) breedHalf();
        float d = dt / 1.2f; fold = foldT > fold ? Math.min(1, fold + d) : Math.max(0, fold - d); if (foldT > .5f && fold > 1 - d) fold = 1; echo += (echoT - echo) * Math.min(1, dt * .6f);
        mix(morph * morph * (3 - 2 * morph)); kick += (beat * .5f + bass * bass * .5f - kick) * Math.min(1, dt * 14);
        for (int i = 0; i < NX; i++) { float[] m = now.m[i]; float k = 1 + .10f * trip * kick * ((i & 1) != 0 ? -1 : 1); m[L1] *= k; m[L2] *= k; m[X] += .10f * trip * kick * cos(i * 2.4f); m[Y] += .10f * trip * kick * sin(i * 2.4f); }
        if (look(now, spin, 1000) >= 0) { float e = Math.min(1, dt * 2.5f); cx += (lx - cx) * e; cy += (ly - cy) * e; sc *= (float) Math.pow(ls / sc, e); }
    }
}
