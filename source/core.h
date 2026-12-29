// AcidTunes portable core: audio analysis, scene director and the GPU render passes.
// The platform file must provide: GL 3.3 entry points under their normal names, die(), and SR.
#include "shaders.h"

#ifndef GL_RGBA16F
#define GL_FRAGMENT_SHADER 0x8B30
#define GL_VERTEX_SHADER 0x8B31
#define GL_COMPILE_STATUS 0x8B81
#define GL_LINK_STATUS 0x8B82
#define GL_FRAMEBUFFER 0x8D40
#define GL_COLOR_ATTACHMENT0 0x8CE0
#define GL_TEXTURE0 0x84C0
#define GL_RGBA16F 0x881A
#define GL_HALF_FLOAT 0x140B
#define GL_R8 0x8229
#define GL_MIRRORED_REPEAT 0x8370
#define GL_CLAMP_TO_EDGE 0x812F
#endif

// ------------------------------------------------------------------ GL helpers
static GLuint compileShader(GLenum type, const char* src){
  GLuint s = glCreateShader(type); glShaderSource(s, 1, &src, NULL); glCompileShader(s);
  GLint ok; glGetShaderiv(s, GL_COMPILE_STATUS, &ok);
  if(!ok){ static char log[8192]; glGetShaderInfoLog(s, sizeof log, NULL, log); die(log); }
  return s;
}
static GLuint program2(const char* vs, const char* fs){
  GLuint p = glCreateProgram();
  glAttachShader(p, compileShader(GL_VERTEX_SHADER, vs));
  glAttachShader(p, compileShader(GL_FRAGMENT_SHADER, fs));
  glLinkProgram(p);
  GLint ok; glGetProgramiv(p, GL_LINK_STATUS, &ok);
  if(!ok){ static char log[8192]; glGetProgramInfoLog(p, sizeof log, NULL, log); die(log); }
  return p;
}
static GLuint program(const char* fs){ return program2(SRC_VS, fs); }
static GLuint curProg;
static void U1(const char* n, float v){ glUniform1f(glGetUniformLocation(curProg, n), v); }
static void U2(const char* n, float a, float b){ glUniform2f(glGetUniformLocation(curProg, n), a, b); }
static void UT(const char* n, int unit, GLuint tex){
  glActiveTexture(GL_TEXTURE0+unit); glBindTexture(GL_TEXTURE_2D, tex);
  glUniform1i(glGetUniformLocation(curProg, n), unit);
}

typedef struct { GLuint tex, fb; int w, h, mips; } Target;
static Target mkTarget(int w, int h, int mips){
  Target t = {0}; t.w = w; t.h = h; t.mips = mips;
  glGenTextures(1, &t.tex); glBindTexture(GL_TEXTURE_2D, t.tex);
  glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA16F, w, h, 0, GL_RGBA, GL_HALF_FLOAT, NULL);
  glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, mips ? GL_LINEAR_MIPMAP_LINEAR : GL_LINEAR);
  glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
  glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_MIRRORED_REPEAT);
  glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_MIRRORED_REPEAT);
  if(mips) glGenerateMipmap(GL_TEXTURE_2D);
  glGenFramebuffers(1, &t.fb); glBindFramebuffer(GL_FRAMEBUFFER, t.fb);
  glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, t.tex, 0);
  glViewport(0,0,w,h); glClearColor(0,0,0,1); glClear(GL_COLOR_BUFFER_BIT);
  return t;
}
static void freeTarget(Target* t){ if(t->tex){ glDeleteTextures(1,&t->tex); glDeleteFramebuffers(1,&t->fb); } memset(t,0,sizeof *t); }

// ------------------------------------------------------------------ Audio ring (filled by the audio thread)
#define RING 16384
static float ring[RING];
static volatile long ringPos = 0;
static void pushRing(const float* st, unsigned n){
  long w = ringPos;
  for(unsigned i=0;i<n;i++) ring[(w+i)&(RING-1)] = (st[i*2]+st[i*2+1])*.5f;
  ringPos = (w+n)&(RING-1);
}

// ------------------------------------------------------------------ Analysis + director
#define FN 2048
#define SPEC_N 256
static float smag[FN/2];
static unsigned char specData[SPEC_N];
static float signalLvl = 0;

static void fft(float* re, float* im, int n){
  for(int i=1,j=0;i<n;i++){ int bit=n>>1; for(;j&bit;bit>>=1) j^=bit; j^=bit;
    if(i<j){ float t=re[i];re[i]=re[j];re[j]=t; t=im[i];im[i]=im[j];im[j]=t; } }
  for(int len=2;len<=n;len<<=1){
    float ang = -2.f*(float)M_PI/len, wr = cosf(ang), wi = sinf(ang);
    for(int i=0;i<n;i+=len){ float cr=1, ci=0;
      for(int k=0;k<len/2;k++){
        int a=i+k, b=i+k+len/2;
        float xr = re[b]*cr - im[b]*ci, xi = re[b]*ci + im[b]*cr;
        re[b]=re[a]-xr; im[b]=im[a]-xi; re[a]+=xr; im[a]+=xi;
        float t = cr*wr - ci*wi; ci = cr*wi + ci*wr; cr = t;
      } } }
}

typedef struct {
  float bass, mid, treb, level, beat, seed, dir, pk[4], bassAvg, lastBeat, lastShuffle, shortE, longE, lastDrop;
  float w[8], wt[8], fracAmt, fracAmtT, mirrorW, mirrorWT, mirrorN, spiral, spiralT, kind;
  float flash, invert, camZ, breathPh, ibi, drop, kick, kickAvg, kickPrev, roll, fracFull;
  int beats, lock, mode;   // 0 = Trip (patchwork), 1 = Tunnel, 2 = Dream (flames)
} Vis;
static Vis V;
static float frand(void){ return rand()/(float)RAND_MAX; }

// ---- TRIP mode: force-field regions, shockwaves and the song-long arc
typedef struct { float x, y, r, type, seed, str, rot, age, life, vx, vy, spin; } Region;
typedef struct { float x, y, age, seed; } Wave;
#define MAXR 20
#define NTYPES 20
#define MAXW 8
static Region regs[MAXR]; static int nRegs = 0;
static Wave waves[MAXW] = {{0,0,-1,0},{0,0,-1,0},{0,0,-1,0},{0,0,-1,0},{0,0,-1,0},{0,0,-1,0},{0,0,-1,0},{0,0,-1,0}};
static float vortex = 0.f, vAng = 0.f;
static float lastRegT = -10.f, endAmt = 0.f, loopClock = 0.f;
static float trackProgress = -1.f;   // 0..1 through the current song, -1 if unknown (live input)
static float trackSecs = 0.f;        // length of the current song in seconds, 0 if unknown
static int canvasClear = 1;
static long simFrames = 0;
// A scene is a random recipe: which patterns, how big, how many, mirrored or not, how it all moves, what colour.
typedef struct { int types[NTYPES], nt, want; float rmin, rmax, life, drift, rotV, zoomT, foldN, foldT, flow[4], warp[3], hue, vort, vcx, vcy, wave; } Scene;
static Scene S;
static float sceneT = 0.f, camR = 0.f, camZ = 1.f, foldW = 0.f, hueNow = 0.f, flowNow[4], warpNow[3] = {0.f,.5f,.13f}, vcx = 0.f, vcy = 0.f;
static float frnd(float a, float b){ return a + (b-a)*frand(); }
static void newScene(void){
  int bag[NTYPES]; for(int i=0;i<NTYPES;i++) bag[i] = i;
  for(int i=NTYPES-1;i>0;i--){ int j = rand()%(i+1), t = bag[i]; bag[i] = bag[j]; bag[j] = t; }
  S.nt = 2 + rand()%7; for(int i=0;i<S.nt;i++) S.types[i] = bag[i];
  float k = frand();                                   // few giant fields, a normal mix, or a crowd of small ones
  if(k < .3f){ S.want = 4 + rand()%4; S.rmin = .40f; S.rmax = .85f; }
  else if(k < .7f){ S.want = 12 + rand()%6; S.rmin = .16f; S.rmax = .42f; }
  else { S.want = 20; S.rmin = .07f; S.rmax = .25f; }
  S.life = frnd(3.f, 11.f); S.drift = frand() < .5f ? frnd(.02f,.06f) : frnd(.08f,.22f);
  S.rotV = frand() < .35f ? 0.f : frnd(-.45f,.45f); S.zoomT = frnd(.55f,1.7f);
  static const float ns[6] = {4,5,6,8,10,12}; S.foldT = frand() < .55f ? 1.f : 0.f; if(S.foldT > 0.f) S.foldN = ns[rand()%6];
  for(int i=0;i<4;i++) S.flow[i] = 0.f;
  if(frand() < .6f) S.flow[0] = frnd(-.022f,.034f);    // fly in or out
  if(frand() < .5f) S.flow[1] = frnd(-.03f,.03f);      // spin
  if(frand() < .35f){ float a = frnd(0.f,6.283f), v = frnd(.003f,.012f); S.flow[2] = cosf(a)*v; S.flow[3] = sinf(a)*v; }
  S.warp[0] = frand() < .5f ? 0.f : frnd(.03f,.16f); S.warp[1] = frnd(.3f,2.2f); S.warp[2] = frnd(.05f,.38f);
  S.hue += frnd(-2.6f,2.6f); S.vort = frand() < .22f ? (frand() < .5f ? 1.f : -1.f) : 0.f;
  if(S.vort != 0.f){ S.vcx = frnd(-.45f,.45f); S.vcy = frnd(-.25f,.25f); if(fabsf(vortex) < .1f){ vcx = S.vcx; vcy = S.vcy; } }
  S.wave = frnd(.1f,1.f); sceneT = frnd(4.f,13.f);
}
static void tripReset(void){ nRegs = 0; newScene(); camR = frnd(0.f,6.283f); camZ = S.zoomT; foldW = 0.f; hueNow = S.hue; vortex = vAng = endAmt = loopClock = 0.f; lastRegT = -10.f; canvasClear = 1; for(int i=0;i<MAXW;i++) waves[i].age = -1.f; }
static void spawnWave(float x, float y){
  int k = 0; for(int i=0;i<MAXW;i++){ if(waves[i].age < 0.f){ k = i; break; } if(waves[i].age > waves[k].age) k = i; }
  Wave w = {x, y, 0.f, frand()}; waves[k] = w;
}
static void spawnRegion(void){
  if(nRegs == MAXR) return;
  if(!S.nt) newScene();
  int ty = S.types[rand()%S.nt];
  Region g; memset(&g, 0, sizeof g); g.type = (float)ty; float bd = -9.f;
  for(int k=0;k<1+rand()%14;k++){                        // best candidate: go where the screen is emptiest
    float x = (frand()-.5f)*1.9f*S.zoomT, y = (frand()-.5f)*1.15f*S.zoomT, d = 9.f;
    for(int i=0;i<nRegs;i++){ float e = hypotf(x-regs[i].x, y-regs[i].y) - regs[i].r*.6f; if(e < d) d = e; }
    if(d > bd){ bd = d; g.x = x; g.y = y; } }
  g.r = frnd(S.rmin, S.rmax)*(.35f + .75f*S.zoomT); if(ty == 11) g.r *= 1.2f; if(ty == 13 || ty == 14 || ty == 17) g.r *= .85f;
  g.seed = frand(); g.life = S.life*frnd(.6f,1.5f); g.rot = (ty == 10 || ty == 14) ? 0.f : (ty == 19 ? (frand()-.5f)*.6f : frand()*6.283f);
  if(ty == 4 || ty == 5) g.rot = (frand()-.5f)*.5f;
  g.vx = frnd(-1.f,1.f)*S.drift; g.vy = frnd(-1.f,1.f)*S.drift; g.spin = (ty == 10 || ty == 14) ? 0.f : frnd(-.5f,.5f);
  regs[nRegs++] = g;
}

static void reshuffle(void){
  V.seed = frand()*10.f;
  if(frand() < .35f) V.dir *= -1;
  memset(V.wt, 0, sizeof V.wt);
  if(V.lock == 8){ V.fracAmtT = 1.f; V.mirrorWT = frand()<.3f ? .8f : 0; V.kind = frand()<.5f ? 0.f : 1.f; return; }
  if(V.lock >= 0){ V.wt[V.lock] = 1; V.fracAmtT = .25f; V.mirrorWT = 0; return; }
  int n = 3 + rand()%3, order[8] = {0,1,2,3,4,5,6,7};
  for(int i=7;i>0;i--){ int j = rand()%(i+1), t = order[i]; order[i] = order[j]; order[j] = t; }
  for(int i=0;i<n;i++) V.wt[order[i]] = .7f + frand()*.5f;
  float r = frand(); V.fracAmtT = r < .4f ? .95f : r < .8f ? .45f : 0.f;
  const float ns[4] = {4,6,8,12};
  if(frand() < .4f){ V.mirrorN = ns[rand()%4]; V.mirrorWT = .85f; } else V.mirrorWT = 0;
  V.spiralT = frand() < .5f ? (frand()*2.f-1.f) : 0.f;
  if(frand() < .4f) V.kind = 1.f - V.kind;
}
static void visInit(void){
  memset(&V, 0, sizeof V);
  V.dir = 1; V.lock = -1; V.ibi = .5f; V.lastDrop = -100.f; V.pk[0]=V.pk[1]=V.pk[2]=V.pk[3]=.2f;
  reshuffle(); memcpy(V.w, V.wt, sizeof V.w); V.fracAmt = V.fracAmtT; V.mirrorW = V.mirrorWT;
}

static float bandAvg(float lo, float hi){
  int a = (int)(lo/(SR/2.f)*(FN/2)); if(a < 1) a = 1;
  int b = (int)ceilf(hi/(SR/2.f)*(FN/2)); if(b > FN/2-1) b = FN/2-1;
  float s = 0; for(int i=a;i<=b;i++) s += smag[i]; return s/(b-a+1);
}
static float approach(float a, float b, float k, float dt){ float f = k*dt*60.f; if(f > 1) f = 1; return a + (b-a)*f; }

static void analyse(int live, float now, float dt, float trip){
  float bass=0, mid=0, treb=0, level=0;
  static float re[FN], im[FN];
  if(live){
    long w = ringPos;
    double rms = 0;
    for(int i=0;i<FN;i++){
      float s = ring[(w - FN + i + RING) & (RING-1)];
      rms += s*s;
      re[i] = s * (.5f - .5f*cosf(2.f*(float)M_PI*i/(FN-1))); im[i] = 0;
    }
    level = (float)sqrt(rms/FN);
    fft(re, im, FN);
    V.kickPrev = V.kick; V.kick = 0;
    for(int i=0;i<FN/2;i++){
      float m = sqrtf(re[i]*re[i]+im[i]*im[i])/(FN*.25f);
      if(i >= 1 && i <= 7) V.kick += m;
      float v = (20.f*log10f(m + 1e-9f) + 100.f)/70.f;      // -100..-30 dB -> 0..1
      v = v < 0 ? 0 : v > 1 ? 1 : v;
      smag[i] = smag[i]*.72f + v*.28f;
    }
    bass = bandAvg(25,160); mid = bandAvg(160,2200); treb = bandAvg(2200,11000);
    for(int i=0;i<SPEC_N;i++){
      float f0 = 30.f*powf(16000.f/30.f, (float)i/SPEC_N), f1 = 30.f*powf(16000.f/30.f, (float)(i+1)/SPEC_N);
      int a = (int)(f0/(SR/2.f)*(FN/2)), b = (int)(f1/(SR/2.f)*(FN/2)); if(b < a) b = a;
      float m = 0; for(int j=a;j<=b && j<FN/2;j++) if(smag[j] > m) m = smag[j];
      specData[i] = (unsigned char)(m*255.f);
    }
  } else { memset(specData, 0, sizeof specData); for(int i=0;i<FN/2;i++) smag[i] *= .9f; }

  float raw[4] = {bass, mid, treb, level};
  for(int i=0;i<4;i++){
    float d = V.pk[i]*powf(.92f, dt); if(raw[i] > d) d = raw[i]; if(d < .04f) d = .04f; V.pk[i] = d;
    raw[i] = raw[i]/V.pk[i]; if(raw[i] > 1) raw[i] = 1;
  }
  V.bass = approach(V.bass, raw[0], .35f, dt); V.mid = approach(V.mid, raw[1], .2f, dt);
  V.treb = approach(V.treb, raw[2], .25f, dt); V.level = approach(V.level, raw[3], .15f, dt);

  // beats
  // beats: linear kick-band energy jumping above its running average
  V.kickAvg = approach(V.kickAvg, V.kick, .05f, dt);
  V.beat *= powf(.02f, dt);
  if(live && V.kick > V.kickAvg*1.35f && V.kick > V.kickPrev && V.kick > .01f && now - V.lastBeat > .22f){
    float gap = now - V.lastBeat; if(gap > .3f && gap < 1.2f) V.ibi = V.ibi*.8f + gap*.2f;
    V.beat = 1; V.lastBeat = now; V.beats++; V.roll += .06f + .08f*frand();
    if(V.beats % 16 == 0 || now - V.lastShuffle > 14){ reshuffle(); V.lastShuffle = now; }
  }
  // drops: sudden surge of energy after something quieter
  V.shortE = approach(V.shortE, level, .08f, dt);
  V.longE  = approach(V.longE,  level, .004f, dt);
  V.drop *= powf(.05f, dt);
  if(live && V.shortE > V.longE*1.7f && V.shortE > .08f && now - V.lastDrop > 8){
    V.lastDrop = now; V.flash = .9f; V.invert = 1; V.drop = 1; reshuffle(); V.lastShuffle = now;
    V.roll += .5f; V.fracAmtT = .95f;
  }
  V.flash *= powf(.004f, dt); V.invert *= powf(.0005f, dt);

  // noise -> signal
  float target = live && level > .004f ? fminf(1.f, raw[3]*1.5f + .45f) : 0.f;
  if(endAmt > .6f) target *= .1f;   // song ending -> back to static
  signalLvl += (target - signalLvl) * fminf(1.f, dt * (target > signalLvl ? .45f : 1.4f));

  for(int i=0;i<8;i++) V.w[i] += (V.wt[i]-V.w[i])*fminf(1.f, dt*.8f);
  V.fracAmt += (V.fracAmtT - V.fracAmt)*fminf(1.f, dt*.6f);
  V.mirrorW += (V.mirrorWT - V.mirrorW)*fminf(1.f, dt*.7f);
  V.spiral  += (V.spiralT - V.spiral)*fminf(1.f, dt*.5f);
  V.roll += dt*(.01f + .04f*V.level)*trip;
  V.camZ += dt*(.5f + 2.6f*V.bass*V.bass + 3.f*V.beat + 6.f*V.drop)*trip;
  V.breathPh += dt*(float)M_PI/V.ibi;

  // regions grow in, drift, and let go; beats push shockwaves through everything
  for(int i=0;i<nRegs;i++){ Region* g = &regs[i]; g->age += dt; g->x += g->vx*dt; g->y += g->vy*dt; g->rot += g->spin*dt;
    float tg = g->age > g->life ? 0.f : 1.f; g->str += (tg - g->str)*fminf(1.f, dt*(tg > .5f ? 1.5f : .9f));
    if(g->age > g->life && g->str < .06f){ regs[i] = regs[--nRegs]; i--; } }
  for(int i=0;i<MAXW;i++) if(waves[i].age >= 0.f){ waves[i].age += dt; if(waves[i].age > 5.f) waves[i].age = -1.f; }
  if(live && signalLvl > .22f && endAmt <= 0.f){
    int want = signalLvl < .4f ? 3 : signalLvl < .55f ? S.want/2+1 : S.want;
    if(nRegs < want && now - lastRegT > .16f){ spawnRegion(); lastRegT = now; }
  }
  if(live && V.beat == 1.f && endAmt <= 0.f && (frand() < S.wave || signalLvl < .5f)) spawnWave((frand()-.5f)*1.6f, (frand()-.5f)*.9f);
  sceneT -= dt*(.6f + .8f*V.level);
  if(live && signalLvl > .5f && ((sceneT < 0.f && V.beat > .9f) || sceneT < -4.f || V.drop > .99f)){ newScene(); float cut = frand(); for(int i=0;i<nRegs;i++) if(frand() < cut) regs[i].life = regs[i].age; }
  if(V.drop > .99f){ for(int i=0;i<nRegs;i++) if(frand() < .6f) regs[i].life = regs[i].age; for(int i=0;i<3;i++) spawnWave((frand()-.5f)*1.2f, (frand()-.5f)*.7f); }
  // the arc: whirlpool late in the song, then static eats the picture from the middle
  float vt = 0.f, et = 0.f;
  if(trackProgress >= 0.f){
    vt = S.vort; float left = trackSecs > 0.f ? (1.f - trackProgress)*trackSecs : (1.f - trackProgress)*60.f;
    et = left < 5.5f ? fminf(1.f, (5.5f - left)/3.f) : 0.f;
  } else if(live){ loopClock += dt; float c = fmodf(loopClock, 100.f); (void)c; vt = S.vort; }
  vortex += (vt - vortex)*fminf(1.f, dt*.6f);
  vAng = vt != 0.f ? vAng + dt*vortex*(.7f + .8f*V.bass) : vAng*powf(.3f, dt);
  float e1 = fminf(1.f, dt*.7f);
  camR += dt*S.rotV*(.4f + V.level); camZ += (S.zoomT*(1.f - .10f*V.bass) - camZ)*e1; foldW += (S.foldT - foldW)*fminf(1.f, dt*1.1f);
  S.hue += dt*.12f; hueNow += (S.hue - hueNow)*e1;
  for(int i=0;i<4;i++) flowNow[i] += (S.flow[i] - flowNow[i])*e1;
  for(int i=0;i<3;i++) warpNow[i] += (S.warp[i] - warpNow[i])*e1;
  endAmt = et;
}

#include "dream.h"

// ------------------------------------------------------------------ Renderer
static GLuint pFrac, pSimT, pPreT, pSig, pTrip, pFlame, pWarp, pDream, specTex, waveTex, vao;
static Target sim[2], frac, flame[2]; static int dreamDots = 700000;
static int ping = 0, simW = 0, simH = 0; static Target* lastSim = NULL;

static void renderInit(void){
  pFrac = program(SRC_FRACTAL);
  pSimT = program(SRC_SIM_TUNNEL); pPreT = program(SRC_PRESENT_TUNNEL);
  pSig = program(SRC_SIM_FIELD);  pTrip = program(SRC_PRESENT_FIELD);
  pFlame = program2(SRC_FLAME_VERT, SRC_FLAME_DOT); pWarp = program(SRC_DREAM_WARP); pDream = program(SRC_PRESENT_DREAM);
  glGenVertexArrays(1, &vao); glBindVertexArray(vao);
  glGenTextures(1, &specTex); glBindTexture(GL_TEXTURE_2D, specTex);
  glPixelStorei(GL_UNPACK_ALIGNMENT, 1);
  glTexImage2D(GL_TEXTURE_2D, 0, GL_R8, SPEC_N, 1, 0, GL_RED, GL_UNSIGNED_BYTE, NULL);
  glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
  glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
  glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
  glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
  glGenTextures(1, &waveTex); glBindTexture(GL_TEXTURE_2D, waveTex);
  glPixelStorei(GL_UNPACK_ALIGNMENT, 1);
  glTexImage2D(GL_TEXTURE_2D, 0, GL_R8, 512, 1, 0, GL_RED, GL_UNSIGNED_BYTE, NULL);
  glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
  glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
  glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
  glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
}
static float modeScale(int hiQ){ if(V.mode == 2) dreamDots = hiQ ? 700000 : 250000; return V.mode ? (hiQ ? .75f : .5f) : (hiQ ? 1.f : .7f); }
static void renderResize(int W, int H, float scale){
  if(V.mode == 2 && H*scale > 960) scale = 960.f/H;   // Dream: enough for any monitor, keeps the grains dense
  if(!V.mode) scale *= 720.f/(H > 0 ? H : 720);   // Trip: fixed grain size on every monitor
  int w = (int)(W*scale), h = (int)(H*scale); if(w < 16) w = 16; if(h < 16) h = 16;
  freeTarget(&sim[0]); freeTarget(&sim[1]); freeTarget(&frac); freeTarget(&flame[0]); freeTarget(&flame[1]); lastSim = NULL; canvasClear = 1;
  if(V.mode == 2) for(int i=0;i<2;i++) flame[i] = mkTarget(w, h, 1);
  sim[0] = mkTarget(w, h, 1); sim[1] = mkTarget(w, h, 1); frac = mkTarget(w/2, h/2, 0);
  simW = w; simH = h;
}
#define SIM_DT (1.f/30.f)
static void dreamStepGL(float t, float dt, float trip){
  static unsigned char wv[512]; long w0 = ringPos;
  for(int i=0;i<512;i++){ float v = ring[(w0 - 1024 + i*2 + RING) & (RING-1)]*.5f/fmaxf(.05f, V.pk[3]*2.2f) + .5f; wv[i] = (unsigned char)(255*(v < 0 ? 0 : v > 1 ? 1 : v)); }
  if(getenv("ACID_DOTS")) dreamDots = atoi(getenv("ACID_DOTS"));
  glBindVertexArray(vao); glBindTexture(GL_TEXTURE_2D, waveTex); glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, 512, 1, GL_RED, GL_UNSIGNED_BYTE, wv);
  if(canvasClear){ glClearColor(0,0,0,0); for(int i=0;i<4;i++){ Target* c = i < 2 ? &sim[i] : &flame[i-2]; glBindFramebuffer(GL_FRAMEBUFFER, c->fb); glViewport(0,0,c->w,c->h); glClear(GL_COLOR_BUFFER_BIT); } canvasClear = 0; }
  dreamStep(dt, trip); simFrames++;
  int a = ping, b = 1-ping; float keep = .86f - .10f*V.beat; float wf[2][12]; const Warp* W2[2] = {&D.wa, &D.wb};
  for(int i=0;i<2;i++){ const Warp* w = W2[i]; float push = 1 + (.018f*V.bass*V.bass + .03f*V.beat + .06f*V.drop)*trip; float f[12] = {w->zoom*push, w->zexp, w->turn*(.4f+1.2f*V.mid)*trip, w->wob*(.6f+1.2f*V.treb)*trip, w->cx, w->cy, w->dx, w->dy, w->size, w->speed, w->swirl*(.3f+V.bass)*trip, w->rip*(.4f+1.6f*V.beat)*trip}; memcpy(wf[i], f, sizeof f); }
  for(int pass=0;pass<2;pass++){
    Target* set = pass ? sim : flame;
    if(pass){ glBindTexture(GL_TEXTURE_2D, flame[b].tex); glGenerateMipmap(GL_TEXTURE_2D); }
    glBindFramebuffer(GL_FRAMEBUFFER, set[b].fb); glViewport(0,0,set[b].w,set[b].h); glUseProgram(curProg = pWarp);
    UT("uPrev", 0, set[a].tex); UT("uFlame", 1, flame[pass ? b : a].tex); UT("uWave", 2, waveTex); U2("uRes", (float)set[b].w, (float)set[b].h);
    U1("uTime", t); U1("uBass", V.bass); U1("uMid", V.mid); U1("uTreb", V.treb); U1("uLevel", V.level); U1("uBeat", V.beat); U1("uSignal", signalLvl); U1("uTrip", trip); U1("uPass", (float)pass);
    U1("uBlend", D.blend); U1("uBlendKind", D.blendKind); U1("uKeep", keep); U1("uSeed", V.seed);
    glUniform4fv(glGetUniformLocation(curProg, "uWa"), 3, wf[0]); glUniform4fv(glGetUniformLocation(curProg, "uWb"), 3, wf[1]);
    glDrawArrays(GL_TRIANGLES, 0, 3);
    if(!pass && signalLvl > .02f){                 // the grains land on top of the warped light
      float A[NX*4], B[NX*4], v[NX*NV], tot = 0, c = 0; for(int i=0;i<NX;i++) tot += D.now.m[i].w;
      for(int i=0;i<NX;i++){ const Xf* m = &D.now.m[i]; axes(m, D.spin, A+i*4); c += m->w/tot; B[i*4] = m->x; B[i*4+1] = m->y; B[i*4+2] = m->c; B[i*4+3] = i == NX-1 ? 2.f : c; memcpy(v+i*NV, m->v, sizeof m->v); }
      glUseProgram(curProg = pFlame); U2("uRes", (float)flame[b].w, (float)flame[b].h); U1("uFrame", (float)(simFrames & 0xFFFFF)); U1("uFlSym", D.now.sym);
      U1("uGain", (float)flame[b].w*flame[b].h/dreamDots*(1-keep)*1.1f);
      glUniform4fv(glGetUniformLocation(curProg, "uXA"), NX, A); glUniform4fv(glGetUniformLocation(curProg, "uXB"), NX, B); glUniform1fv(glGetUniformLocation(curProg, "uXV"), NX*NV, v);
      glUniform4f(glGetUniformLocation(curProg, "uFlCam"), D.cx, D.cy, .98f/D.sc*(1 + .06f*V.beat), D.turn); glUniform3fv(glGetUniformLocation(curProg, "uPalette"), 8, &D.now.pal[0][0]);
      glEnable(GL_BLEND); glBlendFunc(GL_ONE, GL_ONE); glDrawArrays(GL_POINTS, 0, (int)(dreamDots*fminf(1.f, signalLvl*1.4f))); glDisable(GL_BLEND);
    }
  }
  glBindTexture(GL_TEXTURE_2D, sim[b].tex); glGenerateMipmap(GL_TEXTURE_2D); ping = b; lastSim = &sim[b];
}
// One fixed 30 Hz simulation step (fractal + feedback). Frame-rate independent by construction.
static void simStep(float t, float dt, float trip){
  if(V.mode == 2){ dreamStepGL(t, dt, trip); return; }
  glBindVertexArray(vao);
  glBindTexture(GL_TEXTURE_2D, specTex);
  glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, SPEC_N, 1, GL_RED, GL_UNSIGNED_BYTE, specData);

  // 1) 3D fractal flight
  if(V.mode && signalLvl > .01f){
    glBindFramebuffer(GL_FRAMEBUFFER, frac.fb); glViewport(0,0,frac.w,frac.h);
    glUseProgram(curProg = pFrac);
    U2("uRes", (float)frac.w, (float)frac.h); U1("uTime", t); U1("uCamZ", V.camZ);
    U1("uBass", V.bass); U1("uMid", V.mid); U1("uTreb", V.treb); U1("uBeat", V.beat);
    U1("uSeed", V.seed); U1("uKind", V.kind); U1("uTrip", trip);
    glDrawArrays(GL_TRIANGLES, 0, 3);
  }
  // 2) feedback
  if(canvasClear){ for(int i=0;i<2;i++){ glBindFramebuffer(GL_FRAMEBUFFER, sim[i].fb); glViewport(0,0,sim[i].w,sim[i].h); glClearColor(0,0,0,0); glClear(GL_COLOR_BUFFER_BIT); } canvasClear = 0; }
  simFrames++;
  Target* src = &sim[ping]; Target* dst = &sim[1-ping];
  glBindFramebuffer(GL_FRAMEBUFFER, dst->fb); glViewport(0,0,dst->w,dst->h);
  glUseProgram(curProg = V.mode ? pSimT : pSig);
  UT("uPrev", 0, src->tex); UT("uSpec", 1, specTex); UT("uFrac", 2, frac.tex);
  U2("uRes", (float)dst->w, (float)dst->h); U1("uTime", t); U1("uDt", dt);
  U1("uBass", V.bass); U1("uMid", V.mid); U1("uTreb", V.treb); U1("uLevel", V.level);
  U1("uBeat", V.beat); U1("uSignal", signalLvl); U1("uSeed", V.seed); U1("uDir", V.dir); U1("uTrip", trip);
  U1("uRoll", V.roll); U1("uDrop", V.drop); U1("uFracFull", V.fracFull); U1("uScale", 4.6f);
  U1("uFracAmt", V.fracAmt); U1("uMirrorN", V.mirrorN > 0 ? V.mirrorN : 6.f); U1("uMirrorW", V.mirrorW);
  U1("uSpiral", V.spiral); U1("uDir", V.dir); U1("uVortex", vortex);
  U1("uFrame", (float)(simFrames & 0xFFFF)); U1("uVAng", vAng); U1("uEnd", endAmt);
  glUniform4f(glGetUniformLocation(curProg, "uCam"), camR, camZ, S.foldN > 0.f ? S.foldN : 6.f, foldW); glUniform4f(glGetUniformLocation(curProg, "uFlow"), flowNow[0], flowNow[1], flowNow[2], flowNow[3]);
  glUniform4f(glGetUniformLocation(curProg, "uWarp"), warpNow[0], 1.f, warpNow[2], 0.f); U2("uVC", vcx, vcy);
  { float a[MAXR*4], b[MAXR*4], w[MAXW*4]; memset(a,0,sizeof a); memset(b,0,sizeof b);
    for(int i=0;i<nRegs;i++){ Region* g = &regs[i];
      a[i*4]=g->x; a[i*4+1]=g->y; a[i*4+2]=g->r; a[i*4+3]=g->type; b[i*4]=g->seed; b[i*4+1]=g->str; b[i*4+2]=g->rot; b[i*4+3]=g->age; }
    for(int i=0;i<MAXW;i++){ w[i*4]=waves[i].x; w[i*4+1]=waves[i].y; w[i*4+2]=waves[i].age; w[i*4+3]=waves[i].seed; }
    glUniform4fv(glGetUniformLocation(curProg, "uRA"), MAXR, a); glUniform4fv(glGetUniformLocation(curProg, "uRB"), MAXR, b);
    glUniform4fv(glGetUniformLocation(curProg, "uWv"), MAXW, w); glUniform1i(glGetUniformLocation(curProg, "uNR"), nRegs); }
  glUniform1fv(glGetUniformLocation(curProg, "uW"), 8, V.w);
  glDrawArrays(GL_TRIANGLES, 0, 3);
  glBindTexture(GL_TEXTURE_2D, dst->tex); glGenerateMipmap(GL_TEXTURE_2D);
  ping = 1-ping; lastSim = dst;
}
// Draws the latest simulation state to framebuffer `outFb` (every display frame).
static void presentFrame(GLuint outFb, int W, int H, float t, float trip){
  Target* dst = lastSim ? lastSim : &sim[ping];
  glBindVertexArray(vao);
  glBindFramebuffer(GL_FRAMEBUFFER, outFb); glViewport(0,0,W,H);
  glUseProgram(curProg = V.mode == 2 ? pDream : V.mode ? pPreT : pTrip);
  if(V.mode == 2){ UT("uFlame", 1, flame[ping].tex); U1("uFoldN", D.foldN); U1("uFoldA", D.fold); U1("uEcho", D.echo); }
  UT("uSim", 0, dst->tex); UT("uSig", 0, dst->tex);
  U1("uFrame", (float)simFrames); U1("uSignal", signalLvl); U1("uTreb", V.treb); U1("uVortex", vortex);
  U2("uRes", (float)W, (float)H); U1("uTime", t); U1("uBeat", V.beat); U1("uBass", V.bass); U1("uTrip", trip);
  U1("uFlash", V.flash); U1("uHue", hueNow); U1("uInvert", V.invert); U1("uBreath", sinf(V.breathPh)*(.4f+.6f*V.level));
  glDrawArrays(GL_TRIANGLES, 0, 3);
}
