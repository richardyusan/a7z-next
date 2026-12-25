<div align="center">

<img src="docs/banner.png" alt="A7z-next: the real 7-Zip engine and file manager, made for touch">

<br>

[![Latest version](https://img.shields.io/github/v/release/richardyusan/a7z-next?label=download&color=FF8F1F)](https://github.com/richardyusan/a7z-next/releases/latest)
[![Build](https://github.com/richardyusan/a7z-next/actions/workflows/android.yml/badge.svg?branch=main)](https://github.com/richardyusan/a7z-next/actions/workflows/android.yml)
![Android 7.0+](https://img.shields.io/badge/Android-7.0%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white)
![7-Zip 26.06](https://img.shields.io/badge/7--Zip-26.06-E07800)
[![License: LGPL](https://img.shields.io/badge/license-LGPL--2.1--or--later-blue)](LICENSE)

**[Download](https://github.com/richardyusan/a7z-next/releases/latest)** · **[Install](#-install)** · **[Termux version](#-termux-version)** · **[Use](#-use)** · **[Root explorer](#-root-explorer)** · **[Build](#-build-from-source)** · **[Report a problem](https://github.com/richardyusan/a7z-next/issues)**

</div>

A7z-next brings 7-Zip 26.06 to Android phones and tablets. The archive engine is the original C/C++ code of 7-Zip, compiled for Android.
The interface follows 7-Zip File Manager window by window: the same menus, toolbar, columns, dialogs and options, but with sizes and
gestures for fingers. It is the next step of [A7zLinux](https://github.com/richardyusan/a7zlinux).

**No ads, no tracking, no internet:** the app doesn't even have the permission to connect.

## ✨ Features

<table>
<tr>
<td width="50%" valign="top">

### 📦 The real 7-Zip
Creates **7z, zip, tar, gzip, bzip2, xz** and **wim**. Opens these and **rar, cab, iso, deb, rpm, dmg, vhd, vmdk** and all other formats of 7-Zip.
Method, dictionary, solid blocks, threads, volumes, encryption and SFX are in the same dialog as in Windows.

</td>
<td width="50%" valign="top">

### 🗂️ Archives work as folders
Browse, edit, rename, delete and add files inside of an archive without extracting it, also in an archive that is in another archive.

</td>
</tr>
<tr>
<td valign="top">

### 🔐 Files of the system with root
Opens `/data`, `/system`, `/vendor` and all other folders of rooted devices. Copy, edit, archive, change permissions and owner there.

</td>
<td valign="top">

### 📝 Notepad for small code
Highlighting, line numbers, undo, find and replace, encodings and line ends. It saves files in archives too.

</td>
</tr>
<tr>
<td valign="top">

### 🖼️ Image viewer
Zoom, rotation, swipe to the next image and information about the photo, also for images in archives.

</td>
<td valign="top">

### 📱 At home on Android
Opens and receives files from other apps, works in background with a notification, has three themes with light and dark mode, two panels and 90+ languages.

</td>
</tr>
</table>

## 📸 Screenshots

<div align="center">

| Files | Add to Archive | Inside of an archive | Extract |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/main.png" width="200" alt="List of files"> | <img src="docs/screenshots/add.png" width="200" alt="Dialog Add to Archive"> | <img src="docs/screenshots/archive.png" width="200" alt="Files in an archive"> | <img src="docs/screenshots/extract.png" width="200" alt="Dialog Extract"> |
| **Notepad** | **Image viewer** | **Root explorer** | **Dark theme** |
| <img src="docs/screenshots/notepad.png" width="200" alt="Notepad with highlighted code"> | <img src="docs/screenshots/viewer.png" width="200" alt="Image viewer"> | <img src="docs/screenshots/root.png" width="200" alt="Root explorer"> | <img src="docs/screenshots/dark.png" width="200" alt="Dark theme"> |

**Two panels on a tablet**

<img src="docs/screenshots/tablet.png" width="830" alt="Two panels with pictures and folders on a tablet">

</div>

## 📥 Install

Android 7.0 or later: `arm64-v8a`, `armeabi-v7a`, `x86_64` and `x86`.

1. Download the APK from the [latest release](https://github.com/richardyusan/a7z-next/releases/latest).
2. Open the APK and allow the installation.
3. At the first start, allow access to all files. A file manager can't work without it.

> [!NOTE]
> This is an unofficial port. It is not made or supported by Igor Pavlov, the author of 7-Zip.
> Please report problems of this port [here](https://github.com/richardyusan/a7z-next/issues), not at 7-zip.org.

## 🐧 Termux version

Do you want to try it without the APK? The folder [`termux`](termux) has a small version for [Termux](https://termux.dev) with the plugin
[Termux:GUI](https://github.com/termux/termux-gui). It has the same look, and it works with the program `7zip` from Termux.

1. Install **Termux** and **Termux:GUI** from the same source, for example both from F-Droid
   ([Termux](https://f-droid.org/packages/com.termux/), [Termux:GUI](https://f-droid.org/packages/com.termux.gui/)).
   Apps from different sources can't work together.
2. Run in Termux:

   ```sh
   curl -fsSL https://raw.githubusercontent.com/richardyusan/a7z-next/main/termux/install.sh | bash
   a7z
   ```

`a7z FOLDER` or `a7z FILE.7z` opens a folder or an archive. `bash install.sh --uninstall` removes the program.

It can browse files and archives, compress, extract, test, copy, move, rename, delete, change files in archives, calculate CRC / SHA,
show images and edit text, and it has a root mode.

The APK can do more: highlighting and line numbers in the notepad, gestures in the image viewer, themes, two panels,
background operations and all options of 7-Zip, because the plugin has only simple controls.

<div align="center">

<img src="docs/screenshots/termux.png" width="220" alt="Termux version"> &nbsp;&nbsp; <img src="docs/screenshots/termux-add.png" width="220" alt="Add to Archive in the Termux version">

</div>

## 👆 Use

| Action | Result |
| --- | --- |
| **Tap** | Opens a folder, archive, text or image |
| **Hold** | Selects a file. Then tap other files to select them too |
| **⋮** in the bottom bar | Context menu of the selected files |
| **Back** | Cancels the selection, then goes to the parent folder |
| **Tap the path** | Enter another path, or choose a place from the list |
| **Toolbar** | Add, Extract, Test, Copy, Move, Delete and Info, as in 7-Zip |

Files that aren't archives, texts or images are opened in other apps. **Tools → Options** has all settings.

<details>
<summary><b>All commands that are same as in 7-Zip</b></summary>
<br>

- **Archives:** add, update, extract with all path and overwrite modes, test, comment, split and combine, benchmark.
- **Files:** copy, move, rename, delete, create folder and file, link, properties, CRC / SHA checksums.
- **View:** large and small icons, list, details, sort, flat view, two panels, folder history, 10 favorites.
- **Options:** file types, context menu, working folder, editor, memory limit, language.

</details>

## 🔐 Root explorer

Choose **Tools → Root explorer** (settings: **Tools → Options → Root**). The device must have Magisk, KernelSU, APatch or a similar program that gives `su`.
A separate process with root access works with the files of the system. Without this option the app never asks for root.

- All commands work in protected folders: copy, move, delete, rename, edit, archive and extract.
- Permissions, owner and group can be changed, also for all files in a folder. The SELinux context is shown.
- A read-only partition can be remounted for writing. Many new devices have partitions that can't be changed at all.

> [!WARNING]
> Changes in system folders can make the device unusable. Make a backup first.

## 🔧 Build from source

You need JDK 17 or later and Android SDK with platform 37.2, build tools 37.0.0, NDK 29.0.14206865 and CMake 3.31.6.

```sh
git clone https://github.com/richardyusan/a7z-next
cd a7z-next
./gradlew assembleRelease
```

The APK is in `app/build/outputs/apk/release`. For one processor type add `-Pabi=arm64-v8a`.
Without a file `keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`) the APK is signed with the debug key.

<details>
<summary><b>Tests and folders</b></summary>
<br>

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
| `docs` | Banner and screenshots |

</details>

## ©️ Copyright and licenses

- **A7z-next**: Copyright © 2026 [richardyusan](https://github.com/richardyusan), <https://github.com/richardyusan/a7z-next>.
  License: [GNU LGPL 2.1 or later](LICENSE), as in 7-Zip.
- **7-Zip**: Copyright © 1999-2026 Igor Pavlov, <https://www.7-zip.org>. GNU LGPL 2.1 or later. Some parts have the BSD licenses.
  The code for RAR has the unRAR license restriction: it can't be used to make an archiver that is compatible with RAR.
  See [License.txt](app/src/main/cpp/7zip/DOC/License.txt).
- **sora-editor**: Copyright © Rosemoe and contributors, GNU LGPL 2.1 or later. It is the text field of the notepad.
- **Jetpack Compose, AndroidX and Kotlin**: Apache License 2.0.

All license texts are also in the app: **Help → About A7z-next**.
