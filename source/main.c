// AcidTunes - noise into signal. A native Windows MP3 player + GPU trip visualizer.
// Build: x86_64-w64-mingw32-gcc -O2 main.c -o AcidTunes.exe -mwindows -municode -lopengl32 -lgdi32 -lcomdlg32 -lshell32 -lshlwapi -lole32 -lwinmm
#define WIN32_LEAN_AND_MEAN
#ifndef UNICODE
#define UNICODE
#endif
#include <windows.h>
#include <shellapi.h>
#include <commdlg.h>
#include <shlwapi.h>
#include <GL/gl.h>
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <wchar.h>
#include <time.h>

#define MINIAUDIO_IMPLEMENTATION
#define MA_NO_ENCODING
#define MA_NO_GENERATION
#include "miniaudio.h"

// ------------------------------------------------------------------ GL loader
typedef char GLchar;
#define SR 48000
#define GLFUNCS \
X(GLuint, glCreateShader, (GLenum)) \
X(void, glShaderSource, (GLuint, GLsizei, const GLchar* const*, const GLint*)) \
X(void, glCompileShader, (GLuint)) \
X(void, glGetShaderiv, (GLuint, GLenum, GLint*)) \
X(void, glGetShaderInfoLog, (GLuint, GLsizei, GLsizei*, GLchar*)) \
X(GLuint, glCreateProgram, (void)) \
X(void, glAttachShader, (GLuint, GLuint)) \
X(void, glLinkProgram, (GLuint)) \
X(void, glGetProgramiv, (GLuint, GLenum, GLint*)) \
X(void, glGetProgramInfoLog, (GLuint, GLsizei, GLsizei*, GLchar*)) \
X(void, glUseProgram, (GLuint)) \
X(GLint, glGetUniformLocation, (GLuint, const GLchar*)) \
X(void, glUniform1f, (GLint, GLfloat)) \
X(void, glUniform2f, (GLint, GLfloat, GLfloat)) \
X(void, glUniform1i, (GLint, GLint)) \
X(void, glUniform1fv, (GLint, GLsizei, const GLfloat*)) \
X(void, glUniform4f, (GLint, GLfloat, GLfloat, GLfloat, GLfloat)) \
X(void, glUniform3fv, (GLint, GLsizei, const GLfloat*)) \
X(void, glUniform4fv, (GLint, GLsizei, const GLfloat*)) \
X(void, glGenFramebuffers, (GLsizei, GLuint*)) \
X(void, glDeleteFramebuffers, (GLsizei, const GLuint*)) \
X(void, glBindFramebuffer, (GLenum, GLuint)) \
X(void, glFramebufferTexture2D, (GLenum, GLenum, GLenum, GLuint, GLint)) \
X(void, glGenVertexArrays, (GLsizei, GLuint*)) \
X(void, glBindVertexArray, (GLuint)) \
X(void, glActiveTexture, (GLenum)) \
X(void, glGenerateMipmap, (GLenum))

#define X(r,n,a) typedef r (APIENTRY *PFN_##n) a; static PFN_##n p_##n;
GLFUNCS
#undef X
#define glCreateShader p_glCreateShader
#define glShaderSource p_glShaderSource
#define glCompileShader p_glCompileShader
#define glGetShaderiv p_glGetShaderiv
#define glGetShaderInfoLog p_glGetShaderInfoLog
#define glCreateProgram p_glCreateProgram
#define glAttachShader p_glAttachShader
#define glLinkProgram p_glLinkProgram
#define glGetProgramiv p_glGetProgramiv
#define glGetProgramInfoLog p_glGetProgramInfoLog
#define glUseProgram p_glUseProgram
#define glGetUniformLocation p_glGetUniformLocation
#define glUniform1f p_glUniform1f
#define glUniform2f p_glUniform2f
#define glUniform1i p_glUniform1i
#define glUniform1fv p_glUniform1fv
#define glUniform3fv p_glUniform3fv
#define glUniform4fv p_glUniform4fv
#define glUniform4f p_glUniform4f
#define glGenFramebuffers p_glGenFramebuffers
#define glDeleteFramebuffers p_glDeleteFramebuffers
#define glBindFramebuffer p_glBindFramebuffer
#define glFramebufferTexture2D p_glFramebufferTexture2D
#define glGenVertexArrays p_glGenVertexArrays
#define glBindVertexArray p_glBindVertexArray
#define glActiveTexture p_glActiveTexture
#define glGenerateMipmap p_glGenerateMipmap

#define TLOG(x) do{ if(getenv("ACID_TEST")){ fprintf(stderr,"[acid] %s\n",x); fflush(stderr);} }while(0)
static void die(const char* msg){ TLOG(msg); MessageBoxA(NULL, msg, "AcidTunes", MB_ICONERROR); ExitProcess(1); }

static int loadGL(void){
#define X(r,n,a) p_##n = (PFN_##n)wglGetProcAddress(#n); if(!p_##n) return 0;
  GLFUNCS
#undef X
  return 1;
}

#include "core.h"

// ------------------------------------------------------------------ Audio
static ma_device dev, loopDev;
static int devOK = 0, loopOK = 0, loopMode = 0;
static ma_decoder dec; static int decOK = 0;
static ma_mutex mtx;
static volatile LONG playing = 0, ended = 0;
static float volume = .85f;
static void playCB(ma_device* d, void* out, const void* in, ma_uint32 n){
  (void)d; (void)in;
  float* o = (float*)out; ma_uint64 got = 0;
  ma_mutex_lock(&mtx);
  if(decOK && playing){ ma_decoder_read_pcm_frames(&dec, o, n, &got); if(got < n) InterlockedExchange(&ended, 1); }
  ma_mutex_unlock(&mtx);
  for(ma_uint64 i=got;i<n;i++) o[i*2] = o[i*2+1] = 0;
  if(!loopMode) pushRing(o, (unsigned)n);
  for(ma_uint32 i=0;i<n*2;i++) o[i] *= volume;
}
static void loopCB(ma_device* d, void* out, const void* in, ma_uint32 n){
  (void)d; (void)out;
  if(loopMode && in) pushRing((const float*)in, (unsigned)n);
}

// ------------------------------------------------------------------ Playlist
static wchar_t** list = NULL; static int nList = 0, capList = 0, idx = -1, shuffleOn = 0;
static wchar_t title[512] = L"";
static double titleT = 0;
static ma_uint64 trackLen = 0;

static int isAudio(const wchar_t* p){
  const wchar_t* e = wcsrchr(p, L'.'); if(!e) return 0;
  return !_wcsicmp(e, L".mp3") || !_wcsicmp(e, L".wav") || !_wcsicmp(e, L".flac");
}
static int cmpPath(const void* a, const void* b){ return StrCmpLogicalW(*(wchar_t**)a, *(wchar_t**)b); }
static void pushPath(const wchar_t* p){
  if(nList == capList){ capList = capList ? capList*2 : 64; list = realloc(list, capList*sizeof *list); }
  list[nList++] = _wcsdup(p);
}
static void addPath(const wchar_t* path, int depth){
  DWORD at = GetFileAttributesW(path);
  if(at == INVALID_FILE_ATTRIBUTES) return;
  if(at & FILE_ATTRIBUTE_DIRECTORY){
    if(depth > 5) return;
    int start = nList;
    wchar_t pat[MAX_PATH*2]; swprintf(pat, MAX_PATH*2, L"%ls\\*", path);
    WIN32_FIND_DATAW fd; HANDLE h = FindFirstFileW(pat, &fd);
    if(h == INVALID_HANDLE_VALUE) return;
    do{
      if(!wcscmp(fd.cFileName, L".") || !wcscmp(fd.cFileName, L"..")) continue;
      wchar_t full[MAX_PATH*2]; swprintf(full, MAX_PATH*2, L"%ls\\%ls", path, fd.cFileName);
      if(fd.dwFileAttributes & FILE_ATTRIBUTE_DIRECTORY) addPath(full, depth+1);
      else if(isAudio(full)) pushPath(full);
    } while(FindNextFileW(h, &fd));
    FindClose(h);
    qsort(list+start, nList-start, sizeof *list, cmpPath);
  } else if(isAudio(path)) pushPath(path);
}

static HWND hwnd;
static void setTitleFromPath(const wchar_t* p){
  const wchar_t* b = wcsrchr(p, L'\\'); b = b ? b+1 : p;
  wcsncpy(title, b, 511); title[511] = 0;
  wchar_t* e = wcsrchr(title, L'.'); if(e) *e = 0;
  for(wchar_t* c = title; *c; c++) if(*c == L'_') *c = L' ';
  wchar_t wt[600]; swprintf(wt, 600, L"%ls - AcidTunes", title); SetWindowTextW(hwnd, wt);
}
static void loadTrack(int i, int tries){
  if(!nList) return;
  for(;; i++, tries++){                 // skip files that turn out not to be playable
    if(tries >= nList){ InterlockedExchange(&playing, 0); return; }
    idx = ((i % nList) + nList) % nList;
    ma_mutex_lock(&mtx);
    if(decOK){ ma_decoder_uninit(&dec); decOK = 0; }
    ma_decoder_config cfg = ma_decoder_config_init(ma_format_f32, 2, SR);
    if(ma_decoder_init_file_w(list[idx], &cfg, &dec) == MA_SUCCESS){ decOK = 1; trackLen = 0; ma_decoder_get_length_in_pcm_frames(&dec, &trackLen); }
    ma_mutex_unlock(&mtx);
    if(decOK) break;
  }
  InterlockedExchange(&ended, 0); InterlockedExchange(&playing, 1);
  if(loopMode) loopMode = 0;
  setTitleFromPath(list[idx]); titleT = 0;
  signalLvl = 0; tripReset();   // every track is born from static
}
#include "folder.h"
static void nextTrack(void){ if(!nList) return; loadTrack(shuffleOn ? rand()%nList : idx+1, 0); }
static void prevTrack(void){
  if(!nList) return;
  ma_uint64 cur = 0; ma_mutex_lock(&mtx); if(decOK) ma_decoder_get_cursor_in_pcm_frames(&dec, &cur); ma_mutex_unlock(&mtx);
  if(cur > SR*3){ ma_mutex_lock(&mtx); ma_decoder_seek_to_pcm_frame(&dec, 0); ma_mutex_unlock(&mtx); }
  else loadTrack(idx-1, 0);
}
static void seekBy(double sec){
  ma_mutex_lock(&mtx);
  if(decOK){
    ma_uint64 cur = 0; ma_decoder_get_cursor_in_pcm_frames(&dec, &cur);
    double nc = (double)cur + sec*SR; if(nc < 0) nc = 0;
    if(trackLen && nc > trackLen - SR) nc = (double)(trackLen > SR ? trackLen - SR : 0);
    ma_decoder_seek_to_pcm_frame(&dec, (ma_uint64)nc);
  }
  ma_mutex_unlock(&mtx);
}
static void addAndMaybePlay(const wchar_t* p){
  int before = nList; addPath(p, 0);
  if(nList > before && (idx < 0 || !playing)) loadTrack(before, 0);
}

// ------------------------------------------------------------------ Window
static int fullscreen = 0, quit = 0, resized = 1, showHelp = 0, hiQ = 1;
static float trip = 1.f;
static RECT winRect;
static void setFullscreen(int on){
  if(on == fullscreen) return;
  if(on){
    GetWindowRect(hwnd, &winRect);
    MONITORINFO mi = { sizeof mi }; GetMonitorInfoW(MonitorFromWindow(hwnd, MONITOR_DEFAULTTONEAREST), &mi);
    SetWindowLongPtrW(hwnd, GWL_STYLE, WS_POPUP | WS_VISIBLE);
    SetWindowPos(hwnd, HWND_TOP, mi.rcMonitor.left, mi.rcMonitor.top, mi.rcMonitor.right-mi.rcMonitor.left,
                 mi.rcMonitor.bottom-mi.rcMonitor.top, SWP_FRAMECHANGED);
  } else {
    SetWindowLongPtrW(hwnd, GWL_STYLE, WS_OVERLAPPEDWINDOW | WS_VISIBLE);
    SetWindowPos(hwnd, NULL, winRect.left, winRect.top, winRect.right-winRect.left, winRect.bottom-winRect.top, SWP_FRAMECHANGED|SWP_NOZORDER);
  }
  fullscreen = on; SetForegroundWindow(hwnd); SetFocus(hwnd);
}
static void openDialog(void){
  static wchar_t buf[65536]; buf[0] = 0;
  OPENFILENAMEW of = { sizeof of };
  of.hwndOwner = hwnd; of.lpstrFile = buf; of.nMaxFile = 65536;
  of.lpstrFilter = L"Music (*.mp3;*.wav;*.flac)\0*.mp3;*.wav;*.flac\0All files\0*.*\0";
  of.Flags = OFN_ALLOWMULTISELECT | OFN_EXPLORER | OFN_FILEMUSTEXIST;
  int wasFull = fullscreen; if(wasFull) setFullscreen(0);
  if(GetOpenFileNameW(&of)){
    wchar_t* dir = buf; wchar_t* f = buf + wcslen(buf) + 1;
    int before = nList;
    if(!*f) addPath(dir, 0);
    else for(; *f; f += wcslen(f)+1){ wchar_t full[MAX_PATH*2]; swprintf(full, MAX_PATH*2, L"%ls\\%ls", dir, f); addPath(full, 0); }
    if(nList > before){ plSel = -1; loadTrack(before, 0); }
  }
  if(wasFull) setFullscreen(1);
}
static void toggleLoopback(void){
  if(!loopOK){ SetWindowTextW(hwnd, L"AcidTunes - can't capture PC audio"); return; }
  loopMode = !loopMode; titleT = 0;
  InterlockedExchange(&playing, loopMode ? 0 : decOK);
  if(!loopMode && idx >= 0) setTitleFromPath(list[idx]); else SetWindowTextW(hwnd, L"AcidTunes");
}

static RECT hideBtn;   // the "Hide controls" button, in window pixels
static int onHideBtn(void){ POINT p; GetCursorPos(&p); ScreenToClient(hwnd, &p); return showHelp && PtInRect(&hideBtn, p); }
static int repeatOn = 0; static RECT repBtn;
static RECT dirBtn, plRow, plHit[64], plLeft, plRight; static int plHitN = 0;
static int over(const RECT* r){ POINT p; GetCursorPos(&p); ScreenToClient(hwnd, &p); return showHelp && PtInRect(r, p); }
static void scrollPl(int d){ int mx = nPl - plShown; if(d > 0 && plFirst + plShown >= nPl) return; plFirst += d; if(plFirst > mx) plFirst = mx; if(plFirst < 0) plFirst = 0; }
static void pickFolder(void){ if(pickTh) return; pickFull = fullscreen; if(fullscreen) setFullscreen(0); picked[0] = 0; pickTh = CreateThread(NULL, 0, pickThread, NULL, 0, NULL); }
static void pickDone(void){
  if(!pickTh || WaitForSingleObject(pickTh, 0) != WAIT_OBJECT_0) return;
  CloseHandle(pickTh); pickTh = NULL; if(pickFull) setFullscreen(1);
  if(picked[0] && setMusicDir(picked)){ saveMusicDir(); showHelp = 1; if(pls[0].root && !pls[0].empty) playPlaylist(0); }
}
static int hotPl(void){ int h = over(&dirBtn) || over(&repBtn) || over(&plLeft) || over(&plRight); for(int i=0;i<plHitN;i++) h |= over(&plHit[i]); return h; }
static LRESULT CALLBACK wndProc(HWND h, UINT m, WPARAM w, LPARAM l){
  switch(m){
  case WM_CLOSE: case WM_DESTROY: quit = 1; return 0;
  case WM_SIZE: resized = 1; return 0;
  case WM_SETCURSOR: if(LOWORD(l) == HTCLIENT){ SetCursor(onHideBtn() || hotPl() ? LoadCursor(NULL, IDC_HAND) : fullscreen && !showHelp ? NULL : LoadCursor(NULL, IDC_ARROW)); return TRUE; } break;
  case WM_LBUTTONDOWN: { POINT p = {(short)LOWORD(l), (short)HIWORD(l)}; if(showHelp && PtInRect(&hideBtn, p)){ showHelp = 0; if(fullscreen) SetCursor(NULL); }
    else if(over(&dirBtn)) pickFolder(); else if(over(&repBtn)) repeatOn = !repeatOn;
    else if(over(&plLeft)) scrollPl(-(plShown > 1 ? plShown-1 : 1)); else if(over(&plRight)) scrollPl(plShown > 1 ? plShown-1 : 1);
    else for(int i=0;i<plHitN;i++) if(over(&plHit[i])){ playPlaylist(plFirst+i); break; }
    return 0; }
  case WM_MOUSEWHEEL: if(over(&plRow)) scrollPl((short)HIWORD(w) > 0 ? -1 : 1); return 0;
  case WM_DROPFILES: {
    HDROP d = (HDROP)w; UINT n = DragQueryFileW(d, 0xFFFFFFFF, NULL, 0); int before = nList;
    for(UINT i=0;i<n;i++){ wchar_t p[MAX_PATH*2]; DragQueryFileW(d, i, p, MAX_PATH*2); addPath(p, 0); }
    DragFinish(d);
    if(nList > before){ plSel = -1; loadTrack(before, 0); }
    return 0; }
  case WM_SYSKEYDOWN:
    if(w == VK_RETURN){ setFullscreen(!fullscreen); return 0; }
    break;
  case WM_KEYDOWN: {
    int ctrl = GetKeyState(VK_CONTROL) < 0, shift = GetKeyState(VK_SHIFT) < 0;
    switch(w){
    case VK_ESCAPE: if(showHelp) showHelp = 0; else quit = 1; break;
    case 'P': pickFolder(); break;
    case 'E': repeatOn = !repeatOn; break;
    case VK_SPACE: if(!decOK && !loopMode && nPl) playPlaylist(plSel < 0 ? 0 : plSel); else if(decOK && !loopMode) InterlockedExchange(&playing, !playing); break;
    case VK_RIGHT: if(shift) seekBy(10); else nextTrack(); break;
    case VK_LEFT:  if(shift) seekBy(-10); else prevTrack(); break;
    case VK_UP: volume = fminf(1.f, volume+.05f); break;
    case VK_DOWN: volume = fmaxf(0.f, volume-.05f); break;
    case VK_F11: case 'F': setFullscreen(!fullscreen); break;
    case VK_F1: case 'H': showHelp = !showHelp; break;
    case 'O': if(ctrl) openDialog(); break;
    case 'S': shuffleOn = !shuffleOn; break;
    case 'L': toggleLoopback(); break;
    case 'Q': hiQ = !hiQ; resized = 1; break;
    case 'T': if(idx >= 0 && !loopMode){ setTitleFromPath(list[idx]); titleT = 6; } break;
    case VK_OEM_PLUS: case VK_ADD: trip = fminf(2.5f, trip+.15f); break;
    case VK_OEM_MINUS: case VK_SUBTRACT: trip = fmaxf(.2f, trip-.15f); break;
    case 'R': V.roll = floorf(V.roll) + 1.f; V.seed = frand()*10.f; if(V.mode == 2) nextDream(1.5f); if(!V.mode) for(int i=0;i<nRegs;i++) regs[i].life = regs[i].age; break;
    case 'M': case VK_TAB: V.mode = (V.mode+1)%3; resized = 1; break;
    }
    return 0; }
  }
  return DefWindowProcW(h, m, w, l);
}

// ------------------------------------------------------------------ Text overlay
static GLuint fontBig, fontSmall, fontTiny; static float ctlH = 0;   // height of the controls strip
static int textW(HDC dc, HFONT f, const wchar_t* s){ SIZE sz; HGDIOBJ o = SelectObject(dc, f); GetTextExtentPoint32W(dc, s, (int)wcslen(s), &sz); SelectObject(dc, o); return sz.cx; }
static void drawText(GLuint base, float x, float y, const wchar_t* s, float r, float g, float b, float a, int W, int H){
  float nx = x/W*2.f-1.f, ny = 1.f-y/H*2.f;
  glListBase(base - 32); glColor4f(0,0,0,a);                       // black outline
  int o = base == fontTiny ? 2 : 3;
  for(int oy=-o;oy<=o;oy++) for(int ox=-o;ox<=o;ox++) if((ox || oy) && ox*ox+oy*oy <= o*o+1){
    glRasterPos2f(nx+ox*2.f/W, ny+oy*2.f/H); glCallLists((GLsizei)wcslen(s), GL_UNSIGNED_SHORT, s); }
  glColor4f(r,g,b,a); glRasterPos2f(nx, ny);
  glCallLists((GLsizei)wcslen(s), GL_UNSIGNED_SHORT, s);
}

static void saveBMP(const char* path, int W, int H){
  unsigned char* px = malloc((size_t)W*H*3);
  glPixelStorei(GL_PACK_ALIGNMENT, 1);
  glReadPixels(0,0,W,H,GL_BGR_EXT,GL_UNSIGNED_BYTE,px);
  int row = (W*3+3)&~3; FILE* f = fopen(path, "wb"); if(!f){ free(px); return; }
  unsigned int size = 54 + row*H;
  unsigned char hd[54] = {'B','M'}; memcpy(hd+2,&size,4); hd[10]=54; hd[14]=40;
  memcpy(hd+18,&W,4); memcpy(hd+22,&H,4); hd[26]=1; hd[28]=24;
  fwrite(hd,1,54,f); unsigned char pad[3]={0};
  for(int y=0;y<H;y++){ fwrite(px+(size_t)y*W*3,1,W*3,f); fwrite(pad,1,row-W*3,f); }
  fclose(f); free(px);
}

// ------------------------------------------------------------------ Main
int WINAPI wWinMain(HINSTANCE hi, HINSTANCE hp, LPWSTR cmd, int show){
  (void)hp; (void)cmd; (void)show;
  srand((unsigned)time(NULL) ^ GetCurrentProcessId());
  char testDir[MAX_PATH] = ""; GetEnvironmentVariableA("ACID_TEST", testDir, MAX_PATH);
  int test = testDir[0] != 0;

  WNDCLASSW wc = {0};
  wc.style = CS_OWNDC; wc.lpfnWndProc = wndProc; wc.hInstance = hi;
  wc.hCursor = LoadCursor(NULL, IDC_ARROW); wc.lpszClassName = L"AcidTunes";
  wc.hIcon = LoadIcon(NULL, IDI_APPLICATION);
  RegisterClassW(&wc);
  int sw = GetSystemMetrics(SM_CXSCREEN), sh = GetSystemMetrics(SM_CYSCREEN);
  int ww = test ? 960 : sw*2/3, wh = test ? 540 : sh*2/3;
  RECT r = {0,0,ww,wh}; AdjustWindowRect(&r, WS_OVERLAPPEDWINDOW, FALSE);
  hwnd = CreateWindowExW(WS_EX_ACCEPTFILES, L"AcidTunes", L"AcidTunes", WS_OVERLAPPEDWINDOW | WS_VISIBLE,
    (sw-(r.right-r.left))/2, (sh-(r.bottom-r.top))/2, r.right-r.left, r.bottom-r.top, NULL, NULL, hi, NULL);
  DragAcceptFiles(hwnd, TRUE);
  TLOG("window"); HDC dc = GetDC(hwnd);
  PIXELFORMATDESCRIPTOR pfd = { sizeof pfd, 1, PFD_DRAW_TO_WINDOW|PFD_SUPPORT_OPENGL|PFD_DOUBLEBUFFER, PFD_TYPE_RGBA, 32 };
  pfd.cDepthBits = 0; pfd.iLayerType = PFD_MAIN_PLANE;
  SetPixelFormat(dc, ChoosePixelFormat(dc, &pfd), &pfd);
  TLOG("pf"); HGLRC rc = wglCreateContext(dc); wglMakeCurrent(dc, rc); TLOG("ctx");
  if(!loadGL()) die("This needs a graphics card with OpenGL 3.3. Update your GPU drivers and try again.");
  typedef BOOL (WINAPI *PFNSWAP)(int); PFNSWAP swapInt = (PFNSWAP)wglGetProcAddress("wglSwapIntervalEXT");
  if(swapInt) swapInt(test ? 0 : 1);

  TLOG("gl loaded"); HFONT fb = CreateFontW(-34,0,0,0,FW_SEMIBOLD,0,0,0,DEFAULT_CHARSET,0,0,ANTIALIASED_QUALITY,0,L"Segoe UI");
  HFONT fs = CreateFontW(-20,0,0,0,FW_SEMIBOLD,0,0,0,DEFAULT_CHARSET,0,0,ANTIALIASED_QUALITY,0,L"Segoe UI");
  fontBig = glGenLists(0x250-32); SelectObject(dc, fb); wglUseFontBitmapsW(dc, 32, 0x250-32, fontBig);
  HFONT ft = CreateFontW(-14,0,0,0,FW_SEMIBOLD,0,0,0,DEFAULT_CHARSET,0,0,ANTIALIASED_QUALITY,0,L"Segoe UI");
  fontTiny = glGenLists(0x250-32); SelectObject(dc, ft); wglUseFontBitmapsW(dc, 32, 0x250-32, fontTiny);
  fontSmall = glGenLists(0x250-32); SelectObject(dc, fs); wglUseFontBitmapsW(dc, 32, 0x250-32, fontSmall);

  TLOG("fonts"); renderInit();
  TLOG("programs");
  ma_mutex_init(&mtx);
  if(!test){
    ma_device_config dc2 = ma_device_config_init(ma_device_type_playback);
    dc2.playback.format = ma_format_f32; dc2.playback.channels = 2; dc2.sampleRate = SR; dc2.dataCallback = playCB;
    if(ma_device_init(NULL, &dc2, &dev) == MA_SUCCESS && ma_device_start(&dev) == MA_SUCCESS) devOK = 1;
    ma_backend wasapi = ma_backend_wasapi;
    ma_device_config lc = ma_device_config_init(ma_device_type_loopback);
    lc.capture.format = ma_format_f32; lc.capture.channels = 2; lc.sampleRate = SR; lc.dataCallback = loopCB;
    if(ma_device_init_ex(&wasapi, 1, NULL, &lc, &loopDev) == MA_SUCCESS && ma_device_start(&loopDev) == MA_SUCCESS) loopOK = 1;
    if(!devOK) { SetWindowTextW(hwnd, L"AcidTunes - no audio output found"); }
  }

  // playlist: command-line args (files dragged onto the .exe), else the .exe's own folder
  visInit();
  int argc; wchar_t** argv = CommandLineToArgvW(GetCommandLineW(), &argc);
  for(int i=1;i<argc;i++) addPath(argv[i], 0);
  loadMusicDir();
  TLOG("playlist"); if(nList) loadTrack(0, 0); if(!decOK) showHelp = 1; TLOG("track");

  int W = 0, H = 0;
  LARGE_INTEGER freq, t0, tn; QueryPerformanceFrequency(&freq); QueryPerformanceCounter(&t0);
  double last = 0, helpT = 0; int frameNo = 0;
  static float tbuf[SR*2];

  while(!quit){
    MSG msg;
    while(PeekMessageW(&msg, NULL, 0, 0, PM_REMOVE)){ TranslateMessage(&msg); DispatchMessageW(&msg); }
    if(quit) break;
    pickDone();
    QueryPerformanceCounter(&tn);
    double now = (double)(tn.QuadPart - t0.QuadPart)/freq.QuadPart;
    float dt = (float)(now - last); if(dt > .1f) dt = .1f; last = now;
    if(test){ now = frameNo/30.0; dt = 1.f/30.f; int n = SR/30; playCB(NULL, tbuf, NULL, n); }
    if(ended){ InterlockedExchange(&ended, 0); if(repeatOn && idx >= 0) loadTrack(idx, 0); else nextTrack(); }

    RECT cr; GetClientRect(hwnd, &cr);
    if(resized || cr.right != W || cr.bottom != H){
      W = cr.right > 16 ? cr.right : 16; H = cr.bottom > 16 ? cr.bottom : 16; resized = 0;
      renderResize(W, H, modeScale(hiQ));
    }

    int live = loopMode ? loopOK : (decOK && playing);
    if(!loopMode && decOK && trackLen){ ma_uint64 cur = 0; ma_mutex_lock(&mtx); ma_decoder_get_cursor_in_pcm_frames(&dec, &cur); ma_mutex_unlock(&mtx); trackProgress = (float)cur/(float)trackLen; trackSecs = (float)trackLen/SR; } else trackProgress = -1.f;
    analyse(live, (float)now, dt, trip);
    static double simAcc = 0; static float simT = 0;
    simAcc += dt; int steps = 0;
    while(simAcc >= SIM_DT && steps < 3){ simT += SIM_DT; simStep(simT, SIM_DT, trip); simAcc -= SIM_DT; steps++; }
    if(simAcc > SIM_DT) simAcc = 0;
    presentFrame(0, W, H, (float)now, trip);

    // 4) overlay text
    glUseProgram(0); glBindVertexArray(0);
    glEnable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
    titleT -= dt;
    if(titleT > 0 && title[0]){
      float a = titleT > 1 ? 1.f : titleT;
      float up = showHelp ? ctlH : 0.f;   // sit above the controls when they are showing
      drawText(fontBig, 40, H-60.f-up, title, .75f, 1.f, .55f, a, W, H);
      if(idx >= 0 && !loopMode){ wchar_t s[64]; swprintf(s, 64, L"track %d of %d%ls", idx+1, nList, shuffleOn ? L" \x00b7 shuffle" : L"");
        drawText(fontSmall, 42, H-30.f-up, s, 1, 1, 1, a*.7f, W, H); }
    }
    if(showHelp){
      helpT += dt;
      static const wchar_t* it[] = { L"P  music folder", L"Ctrl+O  open songs", L"L  PC audio", L"Space  play / pause", L"Left / Right  prev / next", L"Shift+Left / Right  seek", L"Up / Down  volume",
        L"F  fullscreen", L"M  Trip / Tunnel / Dream", L"+ / -  intensity", L"R  re-form", L"S  shuffle", L"E  repeat", L"Q  quality", L"T  song name", L"H  show / hide", L"Esc  quit", L"Hide controls" };
      enum { NI = 18, REP = 12 }; const float gap = 22, lh = 22; float iw[NI], total = 0;
      for(int i=0;i<NI;i++){ iw[i] = (float)textW(dc, ft, it[i]) + (i == NI-1 ? 16 : i == REP ? 19 : 0); total += iw[i] + gap; }
      int rows = 1; while(rows < 8 && total/rows > (W-40)*.92f) rows++; if(rows < 2) rows = 2;       // even rows that fit the window
      int st[NI+1], n = 0; { float x = 0, want = total/rows; st[n++] = 0; for(int i=0;i<NI;i++){ if(x > 0 && (x+iw[i]*.5f > want || x+iw[i] > W-40)){ st[n++] = i; x = 0; } x += iw[i]+gap; } st[n] = NI; }
      ctlH = (n + (nPl > 0))*lh + 8; float x0 = 0, x1 = 0, y0 = 0, y1 = 0, tx = 0, ty = 0;
      for(int j=0;j<n;j++){ float w = -gap; for(int i=st[j];i<st[j+1];i++) w += iw[i]+gap; float x = (W-w)*.5f, y = H-13.f-(n-1-j)*lh;
        for(int i=st[j];i<st[j+1];i++){ if(i == NI-1){ x0 = x; x1 = x+iw[i]; y0 = y-15; y1 = y+5; tx = x+8; ty = y; } else { int hv = 0; if(i == 0){ SetRect(&dirBtn, (int)x-6, (int)y-15, (int)(x+iw[i])+6, (int)y+5); hv = over(&dirBtn); }
          float ox = 0; if(i == REP){                        // checkbox
            SetRect(&repBtn, (int)x-6, (int)y-15, (int)(x+iw[i])+6, (int)y+5); hv = over(&repBtn); ox = 19;
            for(int p=0;p<4;p++){ if(p == 3 && !repeatOn) break; static const float in[4] = {-2,0,1,3}; float a = in[p], l = (x+a)*2/W-1, rr = (x+13-a)*2/W-1, u = 1-(y-11+a)*2/H, d = 1-(y+2-a)*2/H;
              if(p == 0 || p == 2) glColor4f(0,0,0,1); else glColor4f(hv || p == 3 ? .75f : 1.f, 1, hv || p == 3 ? .55f : 1.f, 1);
              glBegin(GL_QUADS); glVertex2f(l,u); glVertex2f(rr,u); glVertex2f(rr,d); glVertex2f(l,d); glEnd(); } }
          drawText(fontTiny, x+ox, y, it[i], hv ? .75f : 1.f,1,hv ? .55f : 1.f,1, W, H); } x += iw[i]+gap; } }
      // playlists: one scrolling row above the keys
      plHitN = 0; SetRectEmpty(&plLeft); SetRectEmpty(&plRight); SetRectEmpty(&plRow);
      if(nPl){
        float y = H-13.f-n*lh, room = (W-120.f < 900.f ? W-120.f : 900.f), w = 0; int c = 0; wchar_t nm[56];
        #define PLNAME(i) (swprintf(nm, 56, L"%ls%ls", pls[i].name, pls[i].empty ? L" (empty)" : L""), nm)
        if(plFirst > 0){ float back = 0; int f = nPl; while(f > 0){ float a = textW(dc, ft, PLNAME(f-1))+gap; if(back+a-gap > room) break; back += a; f--; } if(plFirst > f) plFirst = f; }   // no blank space at the end
        for(int i=plFirst;i<nPl && c<64;i++){ float a = textW(dc, ft, PLNAME(i))+gap; if(c && w+a-gap > room) break; w += a; c++; }
        w -= gap; plShown = c; float x = (W-w)*.5f; int more = plFirst > 0 || plFirst+c < nPl; float l = (W-room)*.5f-30, rr = (W+room)*.5f+18;
        SetRect(&plRow, (int)l-10, (int)y-17, (int)rr+22, (int)y+7);
        if(more){ if(plFirst > 0){ SetRect(&plLeft, (int)l-8, (int)y-16, (int)l+18, (int)y+6); int hv = over(&plLeft); drawText(fontTiny, l, y, L"<", hv ? .75f : 1.f, 1, hv ? .55f : 1.f, 1, W, H); }
          if(plFirst+c < nPl){ SetRect(&plRight, (int)rr-8, (int)y-16, (int)rr+18, (int)y+6); int hv = over(&plRight); drawText(fontTiny, rr, y, L">", hv ? .75f : 1.f, 1, hv ? .55f : 1.f, 1, W, H); } }
        for(int i=0;i<c;i++){ int k = plFirst+i; float a = (float)textW(dc, ft, PLNAME(k)); SetRect(&plHit[i], (int)(x-gap/2), (int)y-16, (int)(x+a+gap/2), (int)y+6); plHitN = i+1;
          int hv = (k == plSel && !loopMode) || over(&plHit[i]); float g = pls[k].empty ? .72f : 1.f; drawText(fontTiny, x, y, nm, hv && !pls[k].empty ? .75f : g, g, hv && !pls[k].empty ? .55f : g, 1, W, H); x += a+gap; }
      }
      SetRect(&hideBtn, (int)x0, (int)y0, (int)x1, (int)y1); int hot = onHideBtn();
      for(int p=0;p<2;p++){ float g = p ? 0.f : 1.f, t = p ? 1.f : 3.f;      // black edge first, then the light line
        glColor4f(p ? (hot ? .75f : 1.f) : 0, p ? 1.f : 0, p ? (hot ? .55f : 1.f) : 0, 1);
        float q[4][4] = {{x0-g,y0-g,x1+g,y0-g+t},{x0-g,y1+g-t,x1+g,y1+g},{x0-g,y0-g,x0-g+t,y1+g},{x1+g-t,y0-g,x1+g,y1+g}};
        glBegin(GL_QUADS); for(int i=0;i<4;i++){ float l = q[i][0]*2/W-1, u = 1-q[i][1]*2/H, r = q[i][2]*2/W-1, d = 1-q[i][3]*2/H; glVertex2f(l,u); glVertex2f(r,u); glVertex2f(r,d); glVertex2f(l,d); } glEnd(); }
      drawText(fontTiny, tx, ty, it[NI-1], hot ? .75f : 1.f, 1.f, hot ? .55f : 1.f, 1, W, H);
    } else helpT = 0;
    glDisable(GL_BLEND); glBindVertexArray(vao);

    if(test){ if(frameNo<3) TLOG("frame");
      if(frameNo % 30 == 29){ char p[MAX_PATH+32]; snprintf(p, sizeof p, "%s\\f%03d.bmp", testDir, frameNo/30); glFinish(); saveBMP(p, W, H); }
      if(++frameNo >= 30*20) quit = 1;
    }
    SwapBuffers(dc);
  }
  if(devOK) ma_device_uninit(&dev);
  if(loopOK) ma_device_uninit(&loopDev);
  ma_mutex_lock(&mtx); if(decOK) ma_decoder_uninit(&dec); decOK = 0; ma_mutex_unlock(&mtx);
  return 0;
}
