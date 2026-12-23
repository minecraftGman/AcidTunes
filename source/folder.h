// Music folder: chosen by the user, never searched for. Picking it reads only the names directly
// inside it; a playlist (subfolder) is read when it is clicked.
#define COBJMACROS
#include <shlobj.h>
typedef struct { wchar_t* path; wchar_t name[40]; int empty, root; } Playlist;
static Playlist* pls = NULL; static int nPl = 0, capPl = 0, plSel = -1, plFirst = 0, plShown = 0;
static wchar_t musicDir[MAX_PATH*2] = L"";
static void plAdd(const wchar_t* path, int root){
  if(nPl == capPl){ capPl = capPl ? capPl*2 : 32; pls = realloc(pls, capPl*sizeof *pls); }
  Playlist p; memset(&p, 0, sizeof p); p.path = _wcsdup(path); p.root = root;
  const wchar_t* b = wcsrchr(path, L'\\'); b = b && b[1] ? b+1 : path;
  int n = 0; for(; b[n] && n < 28; n++) p.name[n] = b[n] >= 32 && b[n] < 0x250 ? b[n] : L'?';   // glyphs the font sheet has
  if(b[n]) wcscpy(p.name+n, L"..."); pls[nPl++] = p;
}
static int cmpPl(const void* a, const void* b){ const Playlist* x = a; const Playlist* y = b; return x->root != y->root ? y->root - x->root : StrCmpLogicalW(x->path, y->path); }
static void clearList(void){
  ma_mutex_lock(&mtx); if(decOK){ ma_decoder_uninit(&dec); decOK = 0; } ma_mutex_unlock(&mtx);
  while(nList) free(list[--nList]); idx = -1; InterlockedExchange(&playing, 0); InterlockedExchange(&ended, 0);
}
static int setMusicDir(const wchar_t* dir){                 // fills the playlist row; loads nothing
  DWORD at = GetFileAttributesW(dir); if(at == INVALID_FILE_ATTRIBUTES || !(at & FILE_ATTRIBUTE_DIRECTORY)) return 0;
  while(nPl) free(pls[--nPl].path); plSel = -1; plFirst = 0;
  wcsncpy(musicDir, dir, MAX_PATH*2-1); int loose = 0;
  wchar_t pat[MAX_PATH*2+4]; swprintf(pat, MAX_PATH*2+4, L"%ls\\*", dir); WIN32_FIND_DATAW fd; HANDLE h = FindFirstFileW(pat, &fd);
  if(h != INVALID_HANDLE_VALUE){ do {
      if(fd.cFileName[0] == L'.' || (fd.dwFileAttributes & (FILE_ATTRIBUTE_HIDDEN|FILE_ATTRIBUTE_SYSTEM))) continue;
      if(fd.dwFileAttributes & FILE_ATTRIBUTE_DIRECTORY){ wchar_t f[MAX_PATH*3]; swprintf(f, MAX_PATH*3, L"%ls\\%ls", dir, fd.cFileName); plAdd(f, 0); }
      else if(isAudio(fd.cFileName)) loose = 1;
    } while(FindNextFileW(h, &fd)); FindClose(h); }
  if(loose || !nPl){ plAdd(dir, 1); pls[nPl-1].empty = !loose; }
  qsort(pls, nPl, sizeof *pls, cmpPl); return 1;
}
static void playPlaylist(int i){
  if(i < 0 || i >= nPl) return;
  wchar_t** keep = list; int kn = nList, kc = capList; list = NULL; nList = capList = 0;
  addPath(pls[i].path, pls[i].root ? 5 : 0);                // the music folder itself: only the songs lying in it
  wchar_t** got = list; int gn = nList, gc = capList; list = keep; nList = kn; capList = kc;
  pls[i].empty = !gn; if(!gn){ free(got); return; }          // nothing in there: leave the music alone
  clearList(); free(list); list = got; nList = gn; capList = gc; plSel = i;
  loadTrack(shuffleOn ? rand()%nList : 0, 0);
}
static int settingsPath(wchar_t* p){ return SHGetFolderPathW(NULL, CSIDL_APPDATA, NULL, 0, p) == S_OK && wcslen(p) < MAX_PATH-32 && wcscat(p, L"\\AcidTunes folder.txt"); }
static void saveMusicDir(void){ wchar_t p[MAX_PATH]; FILE* f; if(settingsPath(p) && (f = _wfopen(p, L"wb"))){ fwrite(musicDir, 2, wcslen(musicDir), f); fclose(f); } }
static void loadMusicDir(void){ wchar_t p[MAX_PATH], d[MAX_PATH*2] = L""; FILE* f; if(settingsPath(p) && (f = _wfopen(p, L"rb"))){ size_t n = fread(d, 2, MAX_PATH*2-1, f); fclose(f); d[n] = 0; if(n) setMusicDir(d); } }

// the picker runs on its own thread so the visuals keep moving
static HANDLE pickTh = NULL; static wchar_t picked[MAX_PATH*2]; static int pickFull = 0;
static DWORD WINAPI pickThread(LPVOID u){
  (void)u; CoInitializeEx(NULL, COINIT_APARTMENTTHREADED); IFileOpenDialog* d = NULL;
  if(SUCCEEDED(CoCreateInstance(&CLSID_FileOpenDialog, NULL, CLSCTX_INPROC_SERVER, &IID_IFileOpenDialog, (void**)&d))){
    DWORD o = 0; IFileOpenDialog_GetOptions(d, &o); IFileOpenDialog_SetOptions(d, o|FOS_PICKFOLDERS|FOS_FORCEFILESYSTEM); IFileOpenDialog_SetTitle(d, L"Choose your music folder");
    IShellItem* it = NULL; LPWSTR s = NULL;
    if(SUCCEEDED(IFileOpenDialog_Show(d, hwnd)) && SUCCEEDED(IFileOpenDialog_GetResult(d, &it))){
      if(SUCCEEDED(IShellItem_GetDisplayName(it, SIGDN_FILESYSPATH, &s))){ wcsncpy(picked, s, MAX_PATH*2-1); CoTaskMemFree(s); } IShellItem_Release(it); }
    IFileOpenDialog_Release(d); }
  CoUninitialize(); return 0;
}
