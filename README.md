# myMind

**myMind** is a passive background wallpaper app for **macOS** and **Android** (tailored for Xiaomi 13T / HyperOS) that turns your saved sentences, idioms, and song lyrics into a quiet, lower-left editorial wallpaper.

- **Minimal editorial canvas:** Fixed `#1E1F22` dark gray background with `#ECEEF2` **Lora Regular** serif typography positioned in the lower-left safe zone so desktop icons, docks, and lock screen clocks stay unobstructed.
- **Unicode & Turkish support:** Verified **Lora Regular** glyph coverage including Turkish characters (`ş, ı, ğ, ç, ü, ö, İ, Ş, Ğ, Ç, Ü, Ö`).
- **Category-agnostic rotation:** Organize entries under **Sentences**, **Idioms**, **Lyrics**, or custom categories; wallpapers shuffle across all active entries using a non-repeating deck.
- **Automatic passive advance:** macOS rotates on display sleep, system sleep, or screen lock; Android rotates when the screen turns off (`ACTION_SCREEN_OFF`) so a fresh line awaits each unlock.
- **Local-first with private GitHub Gist sync:** Works offline and syncs across Mac and Android via a private GitHub Gist (`mymind-data.json`) using last-write-wins merge with delete tombstones.

---

## Installation & First Run

### macOS (`dist/myMind.app`)

**Requirements:** macOS 14.0 (Sonoma) or newer.

1. Copy `dist/myMind.app` into `/Applications`.
2. **First run (ad-hoc signed):** Right-click `myMind.app` in `/Applications`, choose **Open**, and click **Open** in the Gatekeeper dialog (only required on first launch).
3. Click the quote icon in the macOS menu bar to open the popover:
   - Add single entries (`Cmd+Enter`) or use **Bulk Paste** (one line per entry or blank-line-separated paragraphs).
   - Filter by category, search entries, or click **Next Wallpaper** to advance immediately.
4. Open **Settings** to connect GitHub Sync or toggle **Launch at Login** (available when running from the `.app` bundle).

### Android / Xiaomi 13T (`dist/myMind.apk`)

**Requirements:** Android 8.0+ (API 26+).

1. Install `dist/myMind.apk`:
   - **Via USB / ADB:**
     ```bash
     adb install dist/myMind.apk
     ```
   - **Direct install:** Copy `dist/myMind.apk` to your phone and open it from the Files app (allow installing from that source if prompted).
2. **Xiaomi 13T / HyperOS wallpaper setup:**
   1. Open **myMind** and tap **Set as Wallpaper** on the status banner (or inside **Settings**).
   2. In the system live wallpaper preview, tap **Apply** and choose **Apply to both** (**Home & Lock Screen**).
   3. *(Optional)* If a custom HyperOS theme overrides live wallpapers on your lock screen, open **Settings** in myMind and enable **HyperOS Lock Screen Fallback** so the static lock screen wallpaper is also updated whenever the deck advances.

---

## GitHub Gist Sync & QR Pairing (3 Steps)

Both platforms store your personal Access Token locally in secure platform storage (macOS Keychain / Android `EncryptedSharedPreferences`) and sync with a private GitHub Gist.

1. **Connect on Mac:** Open myMind in the menu bar → **Settings** → click **Create GitHub Token** (opens GitHub with the `gist` scope pre-selected for a classic Personal Access Token). Generate and copy the token, paste it into the token field, and click **Connect**.
2. **Reveal the QR Code:** In macOS **Settings**, click **Show QR Code** (kept hidden by default until you are ready to scan).
3. **Scan on Android:** Open **myMind** on Android → **Settings** → tap **Scan QR Code from Mac** and scan the QR code on your Mac screen.

You can also paste a token manually on Android in **Settings**. Android schedules periodic background sync every 6 hours via `WorkManager`, and both apps sync automatically on changes and offer a manual **Sync Now** button.

---

## Building & Running Tests from Source

### Prerequisites

- **Shared verification:** Python 3
- **macOS:** macOS 14+, Xcode / Swift 6 toolchain
- **Android:** Android Studio JDK 17 (`JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"`), Android SDK (`ANDROID_HOME="$HOME/Library/Android/sdk"`) with `cmdline-tools` (`apkanalyzer`)

### Verification & Packaging Commands

1. **Verify shared assets, Turkish glyphs, and sync merge fixtures:**
   ```bash
   python3 shared/scripts/verify-shared-assets.py
   ```
2. **Run macOS XCTests, build release binary, assemble & verify `dist/myMind.app`:**
   ```bash
   bash macos/scripts/build-app.sh && bash macos/scripts/verify-app-bundle.sh
   ```
3. **Run Android unit tests, build debug APK, verify with `apkanalyzer`, and output `dist/myMind.apk`:**
   ```bash
   bash android/scripts/build-apk.sh
   ```

Both packaged artifacts are written to `dist/` (`dist/myMind.app` and `dist/myMind.apk`), which is gitignored.

---

## Repository Layout

```text
myMind/
├── shared/
│   ├── fonts/                     # Lora-Regular.ttf and SIL OFL 1.1 license (OFL.txt)
│   ├── fixtures/                  # Cross-platform sync-merge-fixtures.json
│   └── scripts/                   # verify-shared-assets.py
├── macos/
│   ├── Package.swift              # Swift 6 package (MyMindCore, MyMindApp, MyMindCoreTests)
│   ├── Sources/
│   │   ├── MyMindCore/            # Models, LocalStore, SyncEngine, DeckRotator, WallpaperRenderer, QRPairingPayload
│   │   └── MyMindApp/             # SwiftUI menu bar app, AppState, WallpaperController, SettingsView
│   ├── Tests/MyMindCoreTests/     # Swift XCTest suite
│   └── scripts/                   # build-app.sh, verify-app-bundle.sh
├── android/
│   ├── app/src/main/java/com/mymind/app/
│   │   ├── core/                  # Models, LocalStore, SyncEngine, DeckRotator, BulkPasteParser, QRPairingPayload
│   │   ├── sync/                  # EncryptedTokenStore, WorkManager SyncWorker
│   │   ├── ui/                    # Compose MainActivity, MainScreen, SettingsScreen, QrScannerScreen
│   │   └── wallpaper/             # MyMindWallpaperService, WallpaperCanvasRenderer, WallpaperTextLayout
│   ├── app/src/test/              # JUnit unit tests
│   └── scripts/                   # build-apk.sh
└── dist/                          # Built distributables (myMind.app, myMind.apk; gitignored)
```

---

## Font Attribution & License

**myMind** bundles **Lora Regular** (`Lora-Regular.ttf`), Copyright 2011 The Lora Project Authors (`https://github.com/cyrealtype/Lora-Cyrillic`), licensed under the **SIL Open Font License, Version 1.1**. See [shared/fonts/OFL.txt](shared/fonts/OFL.txt) for full license terms.
