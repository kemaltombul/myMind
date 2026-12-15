# myMind — Design Document

**Date:** 2026-12-15
**Status:** Draft (Pending Builder Check & User Approval)

---

## 1. Intent & Why

The user wants a quiet, personal wallpaper application (**myMind**) for seeing their favorite sentences, idioms, and lyrics effortlessly throughout the day without ever opening an app to read them.

The core experience is passive and background-first: every time the user reopens their screen on their Mac or Android phone (Xiaomi 13T), their wallpaper automatically displays a different line from their collection on a calm dark gray background. They only open the app when they want to add, edit, organize, or delete entries.

---

## 2. Goals

1. **Silent background wallpaper rotation on two platforms:**
   - **macOS:** Native menu bar app (no Dock icon) that updates the desktop wallpaper automatically whenever the screen reopens (wake/unlock).
   - **Android (Xiaomi 13T / HyperOS):** Native app that updates **both lock screen and home screen** automatically whenever the screen reopens, surviving HyperOS background restrictions with near-zero battery impact.
2. **Minimal, fixed editorial wallpaper look:**
   - Solid dark gray background (`#1E1F22`).
   - Off-white text (`#ECEEF2`), **Lora** editorial serif font (bundled identically on both platforms with full Turkish/Unicode character support: `ş, ı, ğ, ç, ü, ö, İ`).
   - Positioned in the **lower-left corner**, left-aligned, with safe margins that stay clear of system UI.
   - Strictly **only the sentence text** appears on the wallpaper — no author, song title, category tag, or chrome.
3. **Simple English management UI with categories:**
   - All app buttons, menus, and labels are in **English**; user content supports full Unicode (including Turkish).
   - Entries are organized into **categories** inside the app, while the wallpaper **mixes all categories together**.
   - Fast, clean Mac top menu bar popover and clean single-screen Android app for adding, editing, and deleting entries.
4. **Automatic GitHub cloud sync:**
   - Entries and categories added or edited on either device sync automatically via a private GitHub Gist — free, private, and with no custom backend server.
5. **Finished, rock-solid quality:**
   - Complete, installable builds for both macOS (`.app`) and Android (`.apk`), with zero UI glitches and clean error handling.

---

## 3. Non-Goals

- **No wallpaper customization controls:** No font picker, color picker, text size sliders, custom background images, or alignment toggles. The look is intentionally fixed and simple.
- **No metadata on the wallpaper:** Never display author, song title, category name, timestamps, or quote counters on the wallpaper.
- **No per-category wallpaper filtering:** Categories exist strictly to keep the list tidy inside the app; wallpaper rotation always draws from all entries mixed together.
- **No Turkish UI localization:** The app interface itself must stay in English.
- **No hosted backend or multi-user features:** No accounts to manage beyond the user's own GitHub token, no social sharing, no cloud server costs.

---

## 4. Anti-Goals (Failure Conditions)

The project fails even if it technically runs if any of the following happen:
- **UI glitches or layout bugs:** Clipped text, broken Turkish characters (`ş, ı, ğ, ç, ü, ö, İ`), text hidden behind the Xiaomi 13T lock screen clock / home dock / gesture bar or Mac Dock, awkward wrapping on multi-line lyrics, or messy management screens.
- **Unreliable background behavior:** Wallpaper stops updating after swiping the app from Xiaomi HyperOS Recents, drains phone battery, flickers/lags visibly after unlocking, or fails silently.
- **Data loss or sync corruption:** Losing entries during offline edits, duplicating entries on sync, or silently dropping sync failures.
- **Half-finished deliverables:** Leaving build errors, stubbed sync, or unverified UI states.

---

## 5. Constraints & Environment

- **Build Machine:** macOS 27.2.1 with Xcode (`swift`, `swiftc`, `xcodebuild`) and Android Studio (bundled JBR JDK + Android SDK platforms 34/36, build-tools 34–37, `adb`) already installed.
- **Target Devices:**
  - User's **Mac** (macOS desktop). Note macOS platform constraint: `NSWorkspace.setDesktopImageURL` updates the desktop wallpaper across all connected displays; macOS provides no public API for third-party apps to independently set a separate login/lock screen image outside the user's desktop wallpaper.
  - User's **Xiaomi 13T** (Android / HyperOS). HyperOS aggressively terminates background services and Recents-swiped apps; the Android wallpaper engine must be resilient to this.
- **Cloud Provider:** User chose **GitHub** for cloud sync.

---

## 6. Product & Design Specification

### 6.1 Wallpaper Visual Design

- **Decided by user:**
  - Background color: `#1E1F22`
  - Font: **Lora** (Editorial Serif, Regular weight)
  - Placement: **Lower-left corner**, left-aligned
  - Content: Strictly the sentence text only (single-line or multi-line lyrics preserved)
- **Our calls (to keep typography crisp and glitch-free across all screen sizes and text lengths):**
  - Text color: `#ECEEF2` (soft off-white for calm contrast against `#1E1F22`).
  - Font bundling: Bundle `Lora-Regular.ttf` (SIL Open Font License, full Latin-Extended / Turkish support) directly inside both the Mac app bundle and the Android APK so both devices render identical typography offline.
  - **Mac Desktop Rendering & Safe Area:**
    - Render a crisp PNG matching each connected display's exact native pixel dimensions (`screen.frame.size * backingScaleFactor`).
    - Safe area: Left margin `7%` of display width; bottom margin `13%` of display height (clears the macOS Dock comfortably); top margin `10%` (clears menu bar); max text block width `46%` of display width (editorial column on the lower-left, completely clear of right-side desktop icons).
    - Auto-sizing: Start at a balanced editorial size proportional to display height (e.g., `~3.8%` of display height for short quotes, stepping down smoothly for longer sentences or multi-line lyrics down to a readable minimum, with `1.45` line-height). Measure wrapped text height before drawing; if it exceeds the vertical safe box, step font size down iteratively until it fits cleanly with zero clipping.
  - **Android (Xiaomi 13T) Rendering & Safe Area:**
    - Render directly to the wallpaper surface/bitmap at exact device display pixel dimensions (Xiaomi 13T is `1220×2712` / ~20:9, dynamically read from surface/display metrics so any orientation/resolution works cleanly).
    - Safe area: Left & right horizontal padding `9%` of screen width (max text width `82%`); bottom margin `17%` of screen height (clears the home screen bottom app dock, gesture bar, and lock screen shortcuts); top margin `44%` of screen height (guaranteed never to overlap HyperOS lock screen clock or notifications).
    - Auto-sizing: Same proportional scaling and iterative fit-to-box check (`1.45` line-height), preserving explicit line breaks in lyrics, guaranteeing zero horizontal or vertical clipping.
  - **Empty Collection Behavior *(our call)*:** When there are 0 active entries, render a clean solid `#1E1F22` dark gray wallpaper with no placeholder text.

### 6.2 Triggering & Rotation Behavior

- **Decided by user:**
  - Wallpaper changes automatically every time the user reopens the screen.
  - All categories are mixed together for wallpaper playback.
- **Our calls:**
  - **Shuffled Deck Rotation:** Maintain a locally persisted shuffled queue of all active entry IDs. Each trigger pops the next entry so every sentence is seen once before any repeats. When reshuffling a new deck, guarantee the first entry of the new deck is never equal to the just-shown entry (whenever 2+ entries exist). Adding a new entry inserts it into the current remaining deck so new additions appear naturally without waiting for a full cycle; deleting the currently displayed entry immediately advances the wallpaper.
  - **macOS Trigger Mechanism:**
    - Run as a background menu bar agent (`LSUIElement = true`, no Dock icon).
    - Enable Launch at Login by default via `SMAppService` (toggleable in Settings).
    - Observe `NSWorkspace.screensDidSleepNotification`, `NSWorkspace.willSleepNotification`, and `NSDistributedNotificationCenter` `com.apple.screenIsLocked`.
    - Advance and apply the next wallpaper **when the screen sleeps/locks** (with a short debounce window, e.g., 3 seconds, so a simultaneous lock + sleep event only advances once). Because the image is already swapped before wake, unlocking the Mac reveals the new sentence instantaneously with zero flicker.
    - Also observe `NSWorkspace.didChangeScreenParametersNotification` to re-render the current sentence at the right resolution if displays are plugged/unplugged (without skipping to a new sentence).
    - Write wallpaper PNGs using alternating filenames per display (`wallpaper-<displayId>-a.png` / `-b.png`) so macOS never serves a cached image for the same URL.
  - **Android (Xiaomi 13T) Trigger Mechanism:**
    - **Primary Engine — Native Live Wallpaper (`WallpaperService`):**
      - Hosted directly by Android SystemUI, so HyperOS does not kill it when the user swipes the app from Recents, requires **no persistent notification**, and uses **near-zero battery** (no animation loop; draws a single static canvas frame only on demand).
      - Registers a dynamic `Intent.ACTION_SCREEN_OFF` receiver while the engine is active (plus handles `onSurfaceChanged` / `onVisibilityChanged`).
      - When `ACTION_SCREEN_OFF` fires (screen actually turns off), advances the shuffled deck to the next sentence and renders one static frame immediately so reopening the screen instantly displays the fresh sentence on **both lock screen and home screen**. Switching between apps while the screen remains on does **not** advance the sentence.
      - The app guides the user with a single "Set as Wallpaper" button opening `WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER` pre-targeted at `MyMindWallpaperService` (where HyperOS lets them choose "Apply to both" lock screen and home screen).
    - **HyperOS Static Lock Screen Fallback *(our call)*:**
      - Include an optional Settings toggle ("Sync Lock Screen Fallback") that also calls `WallpaperManager.setBitmap(bitmap, null, true, WallpaperManager.FLAG_LOCK)` on sentence advance, in case a HyperOS lock screen theme overrides live wallpaper rendering on the lock screen.
  - **Manual Advance *(our call)*:** Both Mac menu bar popover and Android app include a one-tap **Next Wallpaper** button so the user can preview or skip to the next sentence anytime.

### 6.3 Management UI (Mac & Android)

- **Decided by user:**
  - English UI on both platforms.
  - Mac: tiny icon in the top menu bar opening a simple management popover.
  - Android: simple app screen.
  - Entries organized into categories.
- **Our calls:**
  - **Dark Aesthetic:** Both management UIs use a calm dark theme matching `#1E1F22` / `#18191C` with `#ECEEF2` text, generous padding, and crisp hierarchy.
  - **Default & Custom Categories:**
    - Start with 3 built-in categories: `Sentences`, `Idioms`, `Lyrics`.
    - Users can create custom categories, rename custom categories, and delete custom categories. Deleting a category safely reassigns its entries to `Sentences` (never deletes entries).
  - **Entry Operations:**
    - **Add:** Multi-line text field (supports short quotes and multi-line lyrics) + category picker + Add button. On Mac, `Cmd+Enter` submits quickly. Also include a simple **Bulk Paste** option (one entry per non-empty line, or separated by blank lines for multi-line lyrics) so pasting several lines at once is effortless.
    - **Edit:** Click/tap any entry to edit its text or move it to another category.
    - **Delete:** Clear delete action with brief confirmation or undo banner so entries are never lost by accident.
    - **Browse & Search:** Category filter pills (`All`, `Sentences`, `Idioms`, `Lyrics`, plus custom categories) with counts, plus a clean search bar to find any sentence quickly.
  - **Initial Empty State *(our call)*:** Start with an empty entry list (no pre-seeded fake data) so syncing a brand-new Mac and Android install never produces duplicate seed entries.
  - **Settings Screen (kept minimal):**
    - GitHub Sync status, Connect / Disconnect, Sync Now, and QR pairing (Mac shows QR code; Android scans QR code or accepts manual token paste).
    - Mac: Launch at Login toggle.
    - Android: Wallpaper Active status + "Set Wallpaper" button + optional HyperOS Lock Screen Fallback toggle.

### 6.4 GitHub Cloud Sync

- **Decided by user:** Cloud sync using GitHub.
- **Our calls:**
  - **Storage Backend:** A single **private (secret) GitHub Gist** owned by the user's GitHub account, storing one file: `mymind-data.json` (description: `myMind Sync Data`).
  - **Authentication & Easy Device Pairing:**
    - Uses a GitHub Personal Access Token (classic token with `gist` scope only).
    - Settings provides a concise 3-step guide and a link directly to GitHub's token creation page with `gist` scope pre-selected.
    - Token is stored securely in **macOS Keychain** on Mac and **EncryptedSharedPreferences (Android Keystore)** on Android — never logged or stored in plaintext files.
    - **QR Code Pairing:** Once connected on Mac, the Mac Settings view generates a local QR code encoding the Gist ID and token. The Android app includes a camera QR scanner (plus manual paste fallback) so pairing the Xiaomi 13T takes one scan with no typing.
    - If a user connects a second device manually with only their token (no Gist ID), the app searches the user's private Gists for the existing `myMind Sync Data` Gist (`mymind-data.json`) and attaches to it automatically before creating a new one.
  - **Data Schema (`mymind-data.json`):**
    ```json
    {
      "schemaVersion": 1,
      "categories": [
        {
          "id": "cat-sentences",
          "name": "Sentences",
          "isDefault": true,
          "createdAt": "2026-12-15T20:00:00Z",
          "updatedAt": "2026-12-15T20:00:00Z",
          "deletedAt": null
        }
      ],
      "entries": [
        {
          "id": "uuid-v4",
          "text": "Küçük yolların kahramanı büyük yolların şaklabanı",
          "categoryId": "cat-sentences",
          "createdAt": "2026-12-15T20:00:00Z",
          "updatedAt": "2026-12-15T20:00:00Z",
          "deletedAt": null
        }
      ]
    }
    ```
  - **Conflict-Free Sync & Merge Rules:**
    - **Local-first:** All edits save immediately to local storage and update the UI/wallpaper with zero network wait.
    - **Deterministic LWW Merge:** Sync always fetches remote `mymind-data.json` (using `If-None-Match` ETag when unchanged), merges categories and entries record-by-record by `id` choosing the record with the newer `updatedAt` timestamp (tie-breaker: prefer deleted tombstone or deterministic lexicographical comparison), persists the merged result locally, and PATCHes the Gist only if the merged state differs from remote.
    - **Soft Deletes:** Deleting an entry or custom category sets `deletedAt` and updates `updatedAt` rather than immediately removing the record, so deletions sync cleanly across offline devices without resurrecting deleted items.
    - **Sync Triggers:** Debounced (~1.5s) after any local change, on opening the UI, on Mac wake (if online & >5 min since last sync), and periodically on Android via battery-friendly `WorkManager` (every 6 hours when network is connected, plus on app open).
    - **Visible Status:** Clear compact indicator (`Synced`, `Syncing…`, `Offline — saved locally`, or specific actionable error such as `GitHub token expired — reconnect in Settings`).

---

## 7. Left to the Builder

The builder is free to settle implementation details that preserve every goal and constraint above, including:
- Exact macOS project packaging (SwiftPM / Xcode project building a signed/ad-hoc runnable `myMind.app` bundle).
- Exact Android Gradle / Compose / CameraX+MLKit (or ZXing) library versions compatible with the installed Android SDK (`34`–`36`) and bundled JBR.
- Local persistence format on each platform (e.g., atomic JSON file in Application Support on Mac, Room or atomic JSON + DataStore on Android — atomic JSON is lightweight and mirrors the Gist schema directly).
- Exact unit test structure (must cover shuffle deck non-repeat invariants, Turkish/Unicode text layout & fit-to-box rendering, LWW sync merge & tombstone handling, and category deletion safety).
- Exact icon artwork for the minimal menu bar symbol and Android launcher icon (clean dark gray `#1E1F22` with crisp minimalist glyph matching the editorial aesthetic).
