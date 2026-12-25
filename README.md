<div align="center">

<img src="docs/icon.svg" width="112" alt="">

# A7z-next

**The real 7-Zip File Manager for Android, with touch control and root explorer.**

[![APK](https://github.com/richardyusan/a7z-next/actions/workflows/android.yml/badge.svg)](https://github.com/richardyusan/a7z-next/actions/workflows/android.yml)
![Android 7+](https://img.shields.io/badge/Android-7.0%2B-3DDC84?logo=android&logoColor=white)
![7-Zip 26.06](https://img.shields.io/badge/7--Zip-26.06-E07800)
[![License: LGPL](https://img.shields.io/badge/license-LGPL--2.1--or--later-blue)](LICENSE)

[Install](#install) · [Termux version](#termux-version-try-it-without-the-apk) · [Use](#use) · [Root explorer](#root-explorer) · [Build](#build-from-source) · [Report a problem](https://github.com/richardyusan/a7z-next/issues)

<img src="docs/screenshots/main.png" width="200" alt="Files"> <img src="docs/screenshots/add.png" width="200" alt="Add to Archive"> <img src="docs/screenshots/notepad.png" width="200" alt="Notepad"> <img src="docs/screenshots/dark.png" width="200" alt="Dark theme">

</div>

A7z-next is the next step of [A7zLinux](https://github.com/richardyusan/a7zlinux): 7-Zip 26.06 for Android phones and tablets.
The archive engine is the original C/C++ code of 7-Zip, compiled for Android. The interface follows 7-Zip File Manager
window by window: the same menus, toolbar, columns, dialogs and options, but with sizes and gestures for fingers.

> [!NOTE]
> This is an unofficial port. It is not made or supported by Igor Pavlov, the author of 7-Zip.
> Please report problems of this port [here](https://github.com/richardyusan/a7z-next/issues), not at 7-zip.org.

## What it can do

| | |
| --- | --- |
| **Archives** | Creates 7z, zip, tar, gzip, bzip2, xz and wim. Opens these and rar, cab, iso, arj, cpio, deb, rpm, dmg, vhd, vmdk, ext, ntfs, squashfs and all other formats of 7-Zip. |
| **As in 7-Zip** | Add to Archive with method, dictionary, solid blocks, threads, volumes, encryption and SFX. Extract with all path and overwrite modes. Test, copy, move, rename, comment, split, combine, link, CRC / SHA, benchmark, flat view, two panels, favorites and folder history. |
| **Archives as folders** | Edit, rename, delete and add files inside of archives, also in archives that are in other archives. |
| **Root explorer** | Opens `/data`, `/system`, `/vendor` and all other folders of rooted devices. All commands work there. |
| **Notepad** | Highlighting for popular programming languages, line numbers, undo, find and replace, encodings, line ends. |
| **Image viewer** | Zoom, rotation, swipe to the next image, information about the photo. It also shows images from archives. |
| **Android** | Opens archives from other apps, adds shared files to an archive, long operations continue in background with a notification, three themes with light and dark mode, 90+ languages of 7-Zip and Indonesian. |

## Install

Android 7.0 or later: `arm64-v8a`, `armeabi-v7a`, `x86_64` and `x86`.

1. Open the latest successful run in [Actions](https://github.com/richardyusan/a7z-next/actions/workflows/android.yml) and download the
   artifact `a7z-next-apk`, or take the APK from [Releases](https://github.com/richardyusan/a7z-next/releases) if there is one.
2. Open the APK and allow the installation.
3. At the first start, allow access to all files. A file manager can't work without it.

The app has no ads and doesn't connect to the internet: it doesn't even have the permission for it.

## Termux version: try it without the APK

The folder [`termux`](termux) has a small version for [Termux](https://termux.dev) that uses the plugin
[Termux:GUI](https://github.com/termux/termux-gui). It has the same look, and it works with the program `7zip` from Termux.

<img src="docs/screenshots/termux.png" width="200" alt="Termux version"> <img src="docs/screenshots/termux-add.png" width="200" alt="Add to Archive in the Termux version">

1. Install **Termux** and **Termux:GUI** from the same source, for example both from F-Droid
   ([Termux](https://f-droid.org/packages/com.termux/), [Termux:GUI](https://f-droid.org/packages/com.termux.gui/)).
   Apps from different sources can't work together.
2. Run in Termux:

   ```sh
   curl -fsSL https://raw.githubusercontent.com/richardyusan/a7z-next/main/termux/install.sh | bash
   a7z
   ```

`a7z FOLDER` or `a7z FILE.7z` opens a folder or an archive. `bash install.sh --uninstall` removes the program.

It can browse files and archives, compress, extract, test, copy, move, rename, delete, change files in archives, calculate CRC / SHA, show images
and edit text, and it has a root mode. The APK can do more: highlighting and line numbers in the notepad, gestures in the image viewer, themes,
two panels, background operations and all options of 7-Zip, because the plugin has only simple controls.

## Use

| Action | Result |
| --- | --- |
| Tap | Opens a folder, archive, text or image |
| Hold | Selects a file. Then tap other files to select them too |
| ⋮ in the bottom bar | Context menu of the selected files |
| Back | Cancels the selection, then goes to the parent folder |
| Tap the path | Enter another path, or choose a place from the list |
| Toolbar | Add, Extract, Test, Copy, Move, Delete and Info, as in 7-Zip |

Files that aren't archives, texts or images are opened in other apps. **Tools → Options** has all settings.

## Root explorer

Choose **Tools → Root explorer** (settings: **Tools → Options → Root**). The device must have Magisk, KernelSU, APatch or a similar program that gives `su`.
<img src="docs/screenshots/root.png" width="200" align="right" alt="Root explorer">

Then A7z-next works with files of the system through a separate process with root access; without this option the app never asks for it.

- All commands work in protected folders: copy, move, delete, rename, edit, archive and extract.
- Permissions, owner and group can be changed, also for all files in a folder. The SELinux context is shown.
- A read-only partition can be remounted for writing. Many new devices have partitions that can't be changed at all.

> [!WARNING]
> Changes in system folders can make the device unusable. Make a backup first.

## Build from source

You need JDK 17 or later and Android SDK with platform 37.2, build tools 37.0.0, NDK 29.0.14206865 and CMake 3.31.6.

```sh
git clone https://github.com/richardyusan/a7z-next
cd a7z-next
./gradlew assembleRelease
```

The APK is in `app/build/outputs/apk/release`. For one processor type add `-Pabi=arm64-v8a`.
Without a file `keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`) the APK is signed with the debug key.

The tests run the real engine on Linux:

```sh
cmake -S app/src/main/cpp -B build/host -DCMAKE_BUILD_TYPE=Release && cmake --build build/host -j
./gradlew testDebugUnitTest -PhostEngine=$PWD/build/host/liba7z.so
python3 termux/tests/test_a7z.py
```

| Folder | Content |
| --- | --- |
| `app/src/main/cpp/7zip` | Source code of 7-Zip 26.06 |
| `app/src/main/cpp/bridge` | Bridge between 7-Zip and the app (JNI) |
| `app/src/main/java` | The app: Kotlin and Jetpack Compose |
| `app/src/main/assets` | Languages and help of 7-Zip |
| `termux` | Version for Termux:GUI |

## Copyright and licenses

- **A7z-next**: Copyright © 2026 [richardyusan](https://github.com/richardyusan), <https://github.com/richardyusan/a7z-next>.
  License: [GNU LGPL 2.1 or later](LICENSE), as in 7-Zip.
- **7-Zip**: Copyright © 1999-2026 Igor Pavlov, <https://www.7-zip.org>. GNU LGPL 2.1 or later. Some parts have the BSD licenses.
  The code for RAR has the unRAR license restriction: it can't be used to make an archiver that is compatible with RAR.
  See [License.txt](app/src/main/cpp/7zip/DOC/License.txt).
- **sora-editor**: Copyright © Rosemoe and contributors, GNU LGPL 2.1 or later. It is the text field of the notepad.
- **Jetpack Compose, AndroidX and Kotlin**: Apache License 2.0.

All license texts are also in the app: **Help → About A7z-next**.
