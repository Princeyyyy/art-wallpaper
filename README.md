<p align="center">
  <img src="src/main/resources/branding/readme-banner-1600x420.png" alt="ArtWallpaper Banner" width="100%" />
</p>

<p align="center">
  <img src="src/main/resources/icons/128x128.png" alt="ArtWallpaper Logo" width="64" height="64" />
</p>

<h1 align="center">ArtWallpaper Manager v5.0.5</h1>

<p align="center">
  <strong>Transform your Windows and macOS desktop into a daily museum gallery.</strong><br>
  Curated open-access masterpieces from The Met, The Cleveland Museum of Art, and The Art Institute of Chicago delivered automatically to your screen every day.
</p>

<p align="center">
  <a href="https://art-wallpaper.vercel.app/"><img src="https://img.shields.io/badge/Web-art--wallpaper.vercel.app-000000?logo=vercel&logoColor=white" alt="Web Application" /></a>
  <a href="#features"><img src="https://img.shields.io/badge/Platform-Windows%2010%20%7C%2011%20%7C%20macOS-0078D6?logo=windows&logoColor=white" alt="Platform" /></a>
  <a href="#features"><img src="https://img.shields.io/badge/UI-Compose%20Desktop-4285F4?logo=jetpackcompose&logoColor=white" alt="Compose Desktop" /></a>
  <a href="#features"><img src="https://img.shields.io/badge/Language-Kotlin%202.1-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin" /></a>
  <a href="https://github.com/Princeyyyy/art-wallpaper/releases"><img src="https://img.shields.io/badge/Release-v5.0.5-C8A97E" alt="Release" /></a>
  <a href="https://buymeacoffee.com/princeyyyy"><img src="https://img.shields.io/badge/Buy%20Me%20a%20Coffee-Support-FFDD00?logo=buymeacoffee&logoColor=black" alt="Buy Me a Coffee" /></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-CC%20BY--NC%204.0-lightgrey" alt="License" /></a>
</p>

---

## What's New in v5.0.0

- **Multi-Museum Curatorial Engine**: Seamlessly draws from **The Metropolitan Museum of Art**, **The Cleveland Museum of Art** (CC0 3,400px `.print` tier), and **The Art Institute of Chicago** (CC0 exact-width IIIF delivery) with automatic cross-museum failover and zero API keys required.
- **Instant "Next Artwork" Engine (10x–20x Faster)**:
  - Metadata-first parallel candidate race downloads only the winning artwork at display-appropriate resolution (cutting warm live fetches from 26–32 s to ~1.6–2.3 s).
  - Background 1-artwork prefetch buffer turns manual **Next Artwork** clicks into an instant **< 10 ms** swap.
- **Frame Studio & Optional Museum Plaque**:
  - Choose from 4 procedural museum frame presets (*Classic Walnut*, *Gallery Matte Black*, *Archival White Mat*, *Frameless Ambient*).
  - Opt-in subtle bottom-right museum placard displaying title, artist, and year above the taskbar safe zone.
- **Favorites & Personal Collection**:
  - One-click **Pin / Unpin Favorite** in the main window and system tray protects beloved works from automatic cache pruning.
  - **Rotate Favorites Only** mode cycles exclusively through your pinned collection offline.
  - **Prefer Darker Art in Dark Mode** luminance-aware curation.
- **Slim jlink Runtime & Tuned JVM Ergonomics**:
  - Trimmed modular OpenJDK runtime cuts the Windows installed footprint by **34%** (188 MB to 123 MB) with tuned background memory limits and 0% GPU drain.
- **Pause That Sticks**: Pause (from the window or tray) is a saved setting. Your current wallpaper stays exactly as it is across restarts, reboots, and wake-ups until you resume. Manual Next Artwork still works while paused.
- **Lock Screen Section in Preferences**: Dedicated Windows lock screen sync toggle with a Sync Now button and clear error reporting; macOS shows how the system keeps the lock screen matched automatically.
- **Reliability & Hygiene Hardening**:
  - PowerShell `-EncodedCommand` lock screen sync, Met HTTP 403/429 rate-limit backoff, rate-limit-free GitHub web-redirect updater fallback, strict UTF-8 metadata I/O, and automatic post-update log pruning.

---

## Earlier Highlights (v4.x)

- **Full macOS Support**: Native wallpaper setting via AppleScript System Events and macOS `LaunchAgents` auto-start `.plist` management.
- **Dual Release Pipeline**: Automated manual GitHub Actions workflow building both **Windows MSI** (`packageMsi`) and **macOS DMG** (`packageDmg`) releases.
- **Guided 4-Step Onboarding**: A complete interactive setup wizard (Welcome → Schedule presets → System integration → Live curation and desktop reveal).
- **Performance & Battery Engine**:
  - Asynchronous non-blocking image decoding on `Dispatchers.IO`.
  - In-memory `ArtworkBitmapCache` for instantaneous 60/120fps window navigation with zero frame drops.
  - Off-heap native memory reclaim via automatic `BufferedImage.flush()` cleanup.
  - Battery-friendly timers sleeping precisely until the next rotation window without busy CPU polling.
  - In-memory Met Museum department ID caching to bypass 10,000+ item redundant network downloads.
- **Synchronized System Tray / Menu Bar**:
  - Dynamic Pause/Resume menu item that reflects background engine status in real time.
  - Active artwork tooltip and header displaying the currently loaded masterpiece title.
  - Direct "Next Wallpaper" trigger from the taskbar notification area.
  - Strict adherence to desktop notification preferences.

---

## Asset Showcase

<p align="center">
  <img src="src/main/resources/branding/preview-sheet.png" alt="ArtWallpaper Asset Pack" width="90%" />
</p>

ArtWallpaper includes a complete professional multi-platform asset pack:
- **Application Icons** (`src/main/resources/icons/`): Multi-resolution Windows executable icons (`icon.ico` from 16x16 to 256x256), master 1024x1024 artwork, and native Apple Icon Image (`icon.icns`).
- **Windows Start & Store Tiles** (`src/main/resources/icons/tiles/`): Full suite of Windows Start Menu and Microsoft Store tiles (`Square30x30Logo` up to `Square310x310Logo`, `StoreLogo`, and `Wide310x150Logo`).
- **System Tray Graphics** (`src/main/resources/tray/`): Pixel-perfect multi-DPI color icons (`tray-16` to `tray-64`, `tray.ico`) and native high-contrast monochrome variants (`tray-mono-white` and `tray-mono-black`) for dark and light taskbars/menu bars.
- **Installer Artwork** (`src/main/resources/installer/`): WiX MSI banners (`wix-banner-493x58.bmp`), dialog backgrounds (`wix-dialog-493x312.bmp`), and wizard sidebars (`wizard-large-164x314.bmp`).
- **Branding** (`src/main/resources/branding/`): Vector master logo (`logo.svg`), high-res README banner (`1600x420`), and GitHub social preview card (`1280x640`).

---

## Features

- **Museum-Grade Curation**: Draws from the public domain open-access collections of The Metropolitan Museum of Art, The Cleveland Museum of Art, and The Art Institute of Chicago.
- **Automatic Daily Rotation**: Configurable refresh time (default 07:00 AM) that persists across reboots and wakes from sleep.
- **Full-Bleed Gallery UI**: Editorial gallery aesthetic with Frame Studio presets, curatorial provenance details, and smooth crossfades.
- **Native System Tray & Menu Bar**: Runs discreetly in the Windows taskbar or macOS menu bar with dynamic pause/resume, instant refresh, Pin Favorite, Copy Citation, and notification support.
- **Smart Offline Fallback**: High-resolution artworks and JSON metadata stay saved locally in your personal gallery; if the internet is down, ArtWallpaper rotates through saved gems.
- **Automatic Storage Pruning with Favorites Protection**: Keeps up to 20 recent non-pinned artworks while permanently protecting pinned Favorites from eviction.
- **Windows 11 Native Integration**: Immersive DWM dark mode title bar (`DWMWA_USE_IMMERSIVE_DARK_MODE`), native rounded window corners, live registry system theme detection (`AppsUseLightTheme`), and native Segoe UI Variable typography.
- **macOS Native Integration**: Clean menu bar accessory (`LSUIElement=1` / `NSApplicationActivationPolicyAccessory` hiding Dock icon), live `AppleInterfaceStyle` detection, native Notification Center integration via `osascript`, and San Francisco typography.
- **Cross-Platform Auto-Start**:
  - *Windows*: Configured directly in `HKCU\Software\Microsoft\Windows\CurrentVersion\Run`.
  - *macOS*: Configured in `~/Library/LaunchAgents/com.prince.artwallpaper.plist`.
- **Crash-Resilient Settings**: Dual-layer settings storage with automatic `.json.bak` backup restoration.

---

## Getting Started

### Windows Installation via MSI
1. Download `ArtWallpaper-5.0.5-Windows.msi` from [Releases](https://github.com/Princeyyyy/art-wallpaper/releases).
2. Run the installer. ArtWallpaper installs into:
   ```
   C:\Users\%USERNAME%\AppData\Local\Art Wallpaper
   ```
3. Launch ArtWallpaper. The guided onboarding wizard will help you configure schedule, auto-start, and set your first masterpiece!

### macOS Installation via DMG
1. Download `ArtWallpaper-5.0.5-macOS.dmg` from [Releases](https://github.com/Princeyyyy/art-wallpaper/releases).
2. Open the `.dmg` and drag **Art Wallpaper** into your `/Applications` folder.
3. Launch the app from Spotlight or Applications.
   > **macOS Gatekeeper Note**: On macOS 14+ (Sonoma/Sequoia), if macOS prompts that the app cannot be opened because the developer cannot be verified, right-click `Art Wallpaper.app` in `/Applications` and choose **Open**, or run in Terminal:
   > ```bash
   > xattr -cr "/Applications/Art Wallpaper.app"
   > ```

### Command-Line Arguments
ArtWallpaper supports several flags for automated environments and troubleshooting:
```bash
# Launch minimized directly to system tray / menu bar
ArtWallpaper --minimized --autostart

# Reset and purge all local caches, history, and settings
ArtWallpaper --clear-data
```

---

## Data Storage

All user data is stored safely in `%USERPROFILE%\.artwallpaper\` (Windows) or `~/.artwallpaper/` (macOS):

| Path | Purpose |
|---|---|
| `artworks/` | High-resolution wallpapers (`{id}.jpg`) for active use and offline rotation |
| `metadata/` | Artwork information (`{id}.json` with title, artist, year, medium) |
| `settings.json` | Active user preferences (update time, auto-start, notifications) |
| `settings.json.bak` | Redundant backup copy automatically restored if primary file is corrupted |
| `history.json` | Record of visited artwork IDs to prevent duplicate wallpapers |
| `favorites.json` | User-pinned favorite artwork IDs protected from automatic eviction |
| `logs/` | Daily rolling diagnostic logs |
| `app.lock` | Single-instance lock storing active process ID |

---

## System Tray and Menu Bar Controls

Right-click the ArtWallpaper icon in your Windows notification area or click the macOS menu bar icon:
- **Art Wallpaper**: Displays the currently active artwork title.
- **Open Art Wallpaper**: Brings the main gallery window to the foreground.
- **Next Wallpaper**: Swaps to a new masterpiece immediately (instant via background prefetch).
- **Pin / Unpin Favorite**: Protects the active artwork in your personal Favorites collection.
- **Copy Artwork Citation**: Copies a formatted museum citation to your clipboard.
- **Pause / Resume Auto-Update**: Dynamically pauses or resumes scheduled background rotation.
- **Exit**: Performs safe coroutine cleanup, releases locks, and closes the application.

---

## Testing and CI/CD Pipeline

The project features a comprehensive multi-platform test suite:
- **Unit Tests**: `HistoryManagerTest`, `SettingsTest`, `RetryPolicyTest`, `ArtworkStorageManagerTest`, `WallpaperManagerTest`, `ServiceControllerTest`.
- **Integration Tests**: `UserFlowTest` (real file I/O tests covering onboarding, deduplication, storage, roundtrips, offline fallback, orphan pruning).
- **Stress & Concurrency Tests**: `LifecycleAndStressTest` (20-thread PID lock race, stale lock recovery, 200 concurrent history writes, service deadlock stress, wallpaper Mutex verification).
- **Resilience Tests**: `CorruptDataResilienceTest` (malformed JSON recovery, corrupt metadata skipping, empty file self-healing).
- **Platform Tests**: `PlatformServicesTest` (cross-platform OS detection, Windows/Mac service dispatch, macOS LaunchAgent `.plist` generator, AppleScript syntax validation).
- **Asset Integrity Tests**: `AssetIntegrityTest` (validates all 60+ icons, tray graphics, installer bitmaps, and brand vectors).
- **GitHub Actions Workflows**:
  - `ci.yml`: Runs `compileKotlin` and `test` matrix across `windows-latest` and `macos-latest`.
  - `release.yml`: Manually triggered workflow (`workflow_dispatch`) that runs tests, builds both Windows MSI and macOS DMG installers, and publishes a GitHub Release with both binaries attached.

---

## Contributing and Governance

Art Wallpaper is an open-source project welcoming community contributions:
- Please read our [Contributing Guide](CONTRIBUTING.md) to get started.
- Check our [Developer Handbook](DEVELOPMENT.md) for architectural details and local setup.
- Review our [Project Governance](GOVERNANCE.md) for merging rules and release authority.
- All participants must follow the [Code of Conduct](CODE_OF_CONDUCT.md).

> **Note on Merging & Releases**: To ensure software reliability, direct pushes to `master` are strictly disabled. All contributions must be submitted via Pull Requests. Only the repository owner ([@Princeyyyy](https://github.com/Princeyyyy)) can approve and merge Pull Requests and trigger official releases.

---

## Legal and Privacy

Art Wallpaper is built on local-first, zero-telemetry principles. The application collects no personal data and stores all preferences and artwork caches strictly on your local machine.

Detailed legal documentation and policies are maintained on the web application:
- [Privacy Policy](https://art-wallpaper.vercel.app/privacy)
- [Terms of Service](https://art-wallpaper.vercel.app/terms)
- [Software License (CC BY-NC 4.0)](https://github.com/Princeyyyy/art-wallpaper/blob/master/LICENSE)

---

## License

Licensed under [Creative Commons Attribution-NonCommercial 4.0 International (CC BY-NC 4.0)](http://creativecommons.org/licenses/by-nc/4.0/).
Artworks delivered by the application belong to the public domain open-access collections of The Metropolitan Museum of Art, The Cleveland Museum of Art, and The Art Institute of Chicago.
