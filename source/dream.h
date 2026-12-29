// DREAM mode: breeds fractal flames, throws the dull ones away, and morphs from one to the next with the music.
#define NX 5
#define NV 14
typedef struct { float a1, l1, a2, l2, x, y, w, c, spin; float v[NV]; } Xf;     // a map: two axes (angle, length), offset, chance, colour, own turning speed
typedef struct { Xf m[NX]; float sym; float pal[8][3]; } Genome;
typedef struct { float zoom, zexp, turn, wob, cx, cy, dx, dy, size, speed, swirl, rip; } Warp;
static struct { Genome a, b, now; Warp wa, wb; float morph, dur, hold, blendKind, blend, spin, cx, cy, sc, turn, turnV, foldN, foldT, fold, echoT, echo, kick; int ready; unsigned rng; } D;
static float dr(float a, float b){ return a + (b-a)*frand(); }
static float qrnd(void){ D.rng = D.rng*1664525u + 1013904223u; return (D.rng >> 8)*(1.f/16777216.f); }

static void axes(const Xf* m, float spin, float* A){ float s = m->spin*spin; A[0] = cosf(m->a1+s)*m->l1; A[1] = sinf(m->a1+s)*m->l1; A[2] = cosf(m->a2+s)*m->l2; A[3] = sinf(m->a2+s)*m->l2; }
static void bend(const Xf* m, const float* A, float* px, float* py){
  float x = A[0]*px[0] + A[2]*py[0] + m->x, y = A[1]*px[0] + A[3]*py[0] + m->y, r2 = x*x+y*y+1e-6f, r = sqrtf(r2), a = atan2f(x,y), ox = 0, oy = 0; const float* v = m->v; const float P = (float)M_PI;
  if(v[0]){ ox += v[0]*x; oy += v[0]*y; }
  if(v[1]){ ox += v[1]*sinf(x); oy += v[1]*sinf(y); }
  if(v[2]){ ox += v[2]*x/r2; oy += v[2]*y/r2; }
  if(v[3]){ float s = sinf(r2), c = cosf(r2); ox += v[3]*(x*s-y*c); oy += v[3]*(x*c+y*s); }
  if(v[4]){ ox += v[4]*(x-y)*(x+y)/r; oy += v[4]*2*x*y/r; }
  if(v[5]){ ox += v[5]*a/P; oy += v[5]*(r-1); }
  if(v[6]){ ox += v[6]*r*sinf(a+r); oy += v[6]*r*cosf(a-r); }
  if(v[7]){ ox += v[7]*r*sinf(a*r); oy -= v[7]*r*cosf(a*r); }
  if(v[8]){ ox += v[8]*a/P*sinf(P*r); oy += v[8]*a/P*cosf(P*r); }
  if(v[9]){ ox += v[9]/r*(cosf(a)+sinf(r)); oy += v[9]/r*(sinf(a)-cosf(r)); }
  if(v[10]){ float t = a*.5f + (qrnd() < .5f ? 0 : P), k = v[10]*sqrtf(r); ox += k*cosf(t); oy += k*sinf(t); }
  if(v[11]){ ox += v[11]*sinf(a)*cosf(r); oy += v[11]*cosf(a)*sinf(r); }
  if(v[12]){ float k = v[12]*4/(r2+4); ox += k*x; oy += k*y; }
  if(v[13]){ float t = (atan2f(y,x) + 2*P*floorf(qrnd()*3))/3, k = v[13]*powf(r, .3333f); ox += k*cosf(t); oy += k*sinf(t); }
  *px = ox; *py = oy;
}
static int cmpF(const void* a, const void* b){ float x = *(const float*)a, y = *(const float*)b; return (x > y) - (x < y); }
// Plays the recipe with n grains. Fills the frame it needs, returns how much of it is filled (0..1), or -1 if it flies apart.
static float look(const Genome* g, float spin, int n, float* cx, float* cy, float* size){
  static float X[4096], Y[4096], sx[4096], sy[4096]; float A[NX][4], cum[NX], tot = 0; int lost = 0, k = 0;
  for(int i=0;i<NX;i++){ axes(&g->m[i], spin, A[i]); tot += g->m[i].w; cum[i] = tot; } if(tot <= 0) return -1;
  float x = .1f, y = .2f;
  for(int i=-30;i<n;i++){ float r = qrnd()*tot; int j = 0; while(j < NX-1 && r > cum[j]) j++; bend(&g->m[j], A[j], &x, &y);
    if(!(x*x+y*y < 1e6f)){ x = qrnd()*2-1; y = qrnd()*2-1; lost++; continue; }
    if(i >= 0){ float ux = x, uy = y; if(g->sym > 1.5f){ float t = 6.28318f/g->sym*floorf(qrnd()*g->sym), c = cosf(t), s = sinf(t); ux = c*x - s*y; uy = s*x + c*y; } X[k] = ux; Y[k++] = uy; } }
  if(k < n/2) return -1;
  memcpy(sx, X, k*4); memcpy(sy, Y, k*4); qsort(sx, k, 4, cmpF); qsort(sy, k, 4, cmpF);
  int lo = k*4/100, hi = k-1-lo; *cx = (sx[lo]+sx[hi])*.5f; *cy = (sy[lo]+sy[hi])*.5f; float w = sx[hi]-sx[lo], h = sy[hi]-sy[lo]; *size = fmaxf(h, w*.62f) + 1e-4f;
  if(lost > n/8) return -1; if(n < 2000) return 1;
  static unsigned char cell[48*48]; memset(cell, 0, sizeof cell); int used = 0;
  for(int i=0;i<k;i++){ int u = (int)(((X[i]-*cx)/ *size + .5f)*48), v = (int)(((Y[i]-*cy)/ *size + .5f)*48); if(u >= 0 && v >= 0 && u < 48 && v < 48 && !cell[v*48+u]){ cell[v*48+u] = 1; used++; } }
  return used/(48.f*48.f);
}
// Tries a few recipes at a time, so the next flame is ready before it is needed and nothing stutters.
static Genome best; static float bs = -1; static int tried = 0;
static void breedSome(int n0){
  for(int t=0;t<n0 && tried<60;t++,tried++){
    Genome g; memset(&g, 0, sizeof g); int n = 2 + rand()%3, fam = 1 + rand()%(NV-1), fam2 = rand()%NV;
    for(int i=0;i<NX;i++){ Xf* m = &g.m[i]; m->a1 = dr(0,6.283f); m->a2 = m->a1 + 1.5708f + (frand() < .6f ? 0 : dr(-.9f,.9f)); m->l1 = dr(.35f,1.05f); m->l2 = frand() < .5f ? m->l1 : dr(.3f,1.05f);
      m->x = dr(-1,1); m->y = dr(-1,1); m->w = i < n ? dr(.3f,1.f) : 0; m->c = i/(float)(n > 1 ? n-1 : 1); if(m->c > 1) m->c = frand(); m->spin = frand() < .7f ? (frand() < .5f ? 1.f : -1.f) : 0;
      float k = dr(.55f,1.05f); int f = frand() < .7f ? fam : fam2; m->v[f] = k; if(frand() < .5f){ float u = dr(.1f,.5f); m->v[f] = k*(1-u); m->v[rand()%NV] += k*u; } }
    g.sym = frand() < .5f ? (float)(2 + rand()%5) : 1;
    float x, y, s, o = look(&g, 0, 4000, &x, &y, &s), x2, y2, s2, o2 = o < 0 ? -1 : look(&g, .8f, 4000, &x2, &y2, &s2); if(o < 0 || o2 < 0 || s > 60 || s < .05f) continue;
    float q = 1.f - fabsf((o < o2 ? o : o2) - .42f)*2.4f + .15f*frand(); if(q > bs){ bs = q; best = g; }   // neither a speck nor a flat blob
  }
}
static void breed(Genome* out){
  if(tried < 25 || bs < 0) breedSome(25); while(bs < 0){ tried = 0; breedSome(20); }
  // palette: a few related colours with dark gaps, so strands separate
  float h = frand(), sp = dr(.15f,.6f)*(frand() < .5f ? -1 : 1);
  for(int i=0;i<8;i++){ float hh = h + sp*i/7.f + dr(-.05f,.05f) + (rand()%5 == 0 ? .5f : 0), val = dr(.45f,1.f), sat = frand() < .2f ? .25f : dr(.65f,1.f);
    for(int c=0;c<3;c++){ float q = hh + (c == 0 ? 0 : c == 1 ? .6667f : .3333f); q -= floorf(q); q = fabsf(q*6-3)-1; q = q < 0 ? 0 : q > 1 ? 1 : q; best.pal[i][c] = val*(1-sat + sat*q); } }
  *out = best; bs = -1; tried = 0;
}
static void newWarp(Warp* w){
  memset(w, 0, sizeof *w); w->zoom = dr(.985f,1.045f); w->zexp = frand() < .6f ? 1 : dr(.5f,2.4f); w->turn = frand() < .4f ? 0 : dr(-.035f,.035f); w->wob = frand() < .25f ? 0 : dr(.3f,1.6f);
  w->size = dr(.3f,1.6f); w->speed = dr(.4f,2.2f); if(frand() < .3f){ w->cx = dr(-.35f,.35f); w->cy = dr(-.2f,.2f); } if(frand() < .25f){ w->dx = dr(-.006f,.006f); w->dy = dr(-.006f,.006f); }
  if(frand() < .35f) w->swirl = dr(-.12f,.12f); if(frand() < .3f) w->rip = dr(.002f,.010f);
}
static float turnTo(float a, float b, float t){ float d = fmodf(b-a, 6.28319f); if(d > 3.14159f) d -= 6.28319f; if(d < -3.14159f) d += 6.28319f; return a + d*t; }
static void mixGenome(float t){
  for(int i=0;i<NX;i++){ const Xf *a = &D.a.m[i], *b = &D.b.m[i]; Xf* m = &D.now.m[i];
    m->a1 = turnTo(a->a1, b->a1, t); m->a2 = turnTo(a->a2, b->a2, t); m->l1 = a->l1+(b->l1-a->l1)*t; m->l2 = a->l2+(b->l2-a->l2)*t; m->x = a->x+(b->x-a->x)*t; m->y = a->y+(b->y-a->y)*t;
    m->w = a->w+(b->w-a->w)*t; m->c = a->c+(b->c-a->c)*t; m->spin = a->spin+(b->spin-a->spin)*t; for(int k=0;k<NV;k++) m->v[k] = a->v[k]+(b->v[k]-a->v[k])*t; }
  D.now.sym = t < .5f ? D.a.sym : D.b.sym; for(int i=0;i<8;i++) for(int c=0;c<3;c++) D.now.pal[i][c] = D.a.pal[i][c]+(D.b.pal[i][c]-D.a.pal[i][c])*t;
}
static void nextDream(float dur){
  if(D.morph < 1.f){ D.dur = fminf(D.dur, dur); return; }          // already on its way
  D.a = D.b; breed(&D.b); D.wa = D.wb; newWarp(&D.wb); D.morph = D.blend = 0; D.dur = dur; D.hold = dr(7,16); D.blendKind = (float)(rand()%4);
  D.turnV = dr(-.12f,.12f); D.foldT = frand() < .35f ? 1.f : 0.f; if(D.foldT > 0){ static const float n[4] = {4,6,8,10}; D.foldN = n[rand()%4]; } D.echoT = frand() < .4f ? dr(.3f,.8f) : 0;
}
static void dreamReset(void){ memset(&D, 0, sizeof D); D.rng = (unsigned)rand()*77u + 5u; breed(&D.b); newWarp(&D.wb); D.a = D.b; D.wa = D.wb; D.morph = D.blend = 1; D.hold = 8; D.foldN = 6; float x,y,s; mixGenome(1); look(&D.now, 0, 1500, &x, &y, &s); D.cx = x; D.cy = y; D.sc = s; D.ready = 1; }
static void dreamStep(float dt, float trip){
  if(!D.ready) dreamReset();
  D.hold -= dt*(.5f + V.level); if(D.hold < 0 && (V.beat > .85f || D.hold < -3)) nextDream(dr(3,7)); if(V.drop > .97f) nextDream(1.2f);
  if(D.morph < 1.f){ D.morph = fminf(1.f, D.morph + dt/D.dur*(.7f + .6f*V.level + .8f*V.beat)); D.blend = D.morph; }
  D.spin += dt*(.10f + .55f*V.mid*V.mid + 1.1f*V.beat)*trip*.55f; D.turn += dt*D.turnV*(.5f + V.level)*trip;
  breedSome(1); { float d = dt/1.2f; D.fold += D.foldT > D.fold ? d : -d; D.fold = D.fold < 0 || (D.foldT < .5f && D.fold < d) ? 0 : D.fold > 1 || (D.foldT > .5f && D.fold > 1-d) ? 1 : D.fold; } D.echo += (D.echoT-D.echo)*fminf(1,dt*.6f);
  float t = D.morph*D.morph*(3-2*D.morph); mixGenome(t);
  D.kick += ((V.beat*.5f + V.bass*V.bass*.5f) - D.kick)*fminf(1.f, dt*14);
  for(int i=0;i<NX;i++){ Xf* m = &D.now.m[i]; float k = 1 + .10f*trip*D.kick*((i&1) ? -1 : 1); m->l1 *= k; m->l2 *= k; m->x += .10f*trip*D.kick*cosf(i*2.4f); m->y += .10f*trip*D.kick*sinf(i*2.4f); }
  float x, y, s; if(look(&D.now, D.spin, 1500, &x, &y, &s) >= 0){ float e = fminf(1.f, dt*2.5f); D.cx += (x-D.cx)*e; D.cy += (y-D.cy)*e; D.sc *= powf(s/D.sc, e); }
}
