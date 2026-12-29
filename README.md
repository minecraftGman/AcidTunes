# AcidTunes

A music visualizer for Windows and Android that turns TV static into an acid trip. It plays your MP3s, or reacts to whatever your PC is playing (Spotify, YouTube, games).

> **Photosensitivity warning:** this flickers heavily, and Tunnel mode strobes. Don't use it if you or anyone nearby has photosensitive epilepsy.

## Visuals

- **Trip**: patches of static that swirl, crawl and melt into each other.
- **Tunnel**: a flight through a 3D fractal.
- **Dream**: glowing fractal flames that morph into new ones on the beat and leave trails of smoke.

## Windows

Download [`AcidTunes.exe`](https://github.com/minecraftGman/AcidTunes/releases/latest/download/AcidTunes.exe) and double-click it. There is nothing to install.

You need 64-bit Windows and a graphics card with OpenGL 3.3. The file isn't signed, so Windows may show a blue warning: click **More info**, then **Run anyway**.

**Quickest start:** play something on Spotify or YouTube, press **L**, then **F** for fullscreen.

### Playing music

- **P** picks your music folder. Its subfolders show up as playlists at the bottom of the window.
- **Ctrl+O** opens songs (.mp3, .wav, .flac). You can also drop songs or folders on the window.
- **L** listens to your PC's audio.

AcidTunes never searches your PC. It only reads what you choose, and it remembers your music folder in `%APPDATA%\AcidTunes folder.txt`.

### Keys

| Key | Does |
|---|---|
| F or Alt+Enter | Fullscreen |
| M or Tab | Switch between Trip, Tunnel and Dream visuals |
| Space | Play / pause |
| Left / Right | Previous / next song |
| Shift + Left / Right | Skip 10 seconds |
| Up / Down | Volume |
| + / - | Intensity |
| R | Dissolve and re-form |
| S | Shuffle |
| E | Repeat this song |
| Q | Quality: high / fast |
| T | Show the song name |
| H | Show / hide the controls |
| Esc | Quit |

## Android

Download [`AcidTunes.apk`](https://github.com/minecraftGman/AcidTunes/releases/latest/download/AcidTunes.apk) on your phone and tap it to install. You need Android 5 or newer. Android will ask you to allow installs from your browser, because the app isn't from the Play Store.

- **Phone audio** reacts to whatever your phone is playing. Start a song in Spotify or another app, open AcidTunes and tap it. Prev, Play / pause and Next then control that app. Android requires the microphone permission for this, but nothing is recorded or saved. On phones that don't share their sound, it uses the mic instead.
- **Music folder** and **Open songs** play your own files. Subfolders show up as playlists.
- **Trip mode** (or Tunnel / Dream) switches the visuals.
- **Tap the picture** to show or hide the controls.

The app picks the picture quality your phone can handle and remembers it.

## Build it

### Windows

Written in C with OpenGL 3.3. You need Python 3 and MinGW-w64. From the `source` folder:

```
python3 gen.py
x86_64-w64-mingw32-gcc -O2 main.c -o AcidTunes.exe -mwindows -municode -lopengl32 -lgdi32 -lcomdlg32 -lshell32 -lshlwapi -lole32 -luuid -lwinmm -static -s
```

`gen.py` packs the `.glsl` shaders into `shaders.h`. On Windows, with MinGW on your PATH, use `python` and `gcc` instead.

### Android

Plain Java and OpenGL ES 3.0, using the same shaders as the Windows version. On Ubuntu:

```
sudo apt install aapt apksigner zipalign dalvik-exchange libandroid-23-java openjdk-17-jdk-headless
sh android/build.sh
```

The first build makes its own signing key, so uninstall the released app before installing yours.

## Credits

- Sound: [miniaudio](https://miniaud.io) by David Reid
- Look inspired by a clip by [@cammakingminds](https://x.com/cammakingminds)
- Dream mode's ideas come from [Electric Sheep](https://electricsheep.org) and [MilkDrop](https://github.com/milkdrop2077/MilkDrop3); the code is original
- Built with Claude
