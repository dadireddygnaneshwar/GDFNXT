# FocusScalpel

**Surgical Anti-Doomscroll Guard & Tamper-Resistant Shield for Android**  
Made by **Dadireddy Gnaneshwar Reddy (GD)**

FocusScalpel is an ultra-lightweight, **100% offline** Android utility that surgically redirects short-form infinite-scroll feeds (YouTube Shorts, Instagram Reels & Explore, Facebook Reels, Snapchat Spotlight, and browser Shorts/Reels URLs) while keeping useful features (Search, long-form lectures/videos, Subscriptions, Playlists, and Direct Messages) completely usable.

It pairs feed blocking with a multi-layered **Ironclad Anti-Deletion Shield** backed by safe, deterministic unlock paths so you are never permanently locked out.

---

## Download Release APK

Download the R8-minified release APK directly from this repository or the **[v1.0.0 Release page](https://github.com/dadireddygnaneshwar/GDFNXT/releases/tag/v1.0.0)**:

- **Direct Download:** [`releases/FocusScalpel-v1.0.0.apk`](https://github.com/dadireddygnaneshwar/GDFNXT/raw/main/releases/FocusScalpel-v1.0.0.apk)
- **File Page:** [`releases/FocusScalpel-v1.0.0.apk`](releases/FocusScalpel-v1.0.0.apk)
- **Size:** `2.19 MiB` (`2.29 MB` / `2,291,161 bytes`)
- **SHA-256:** `e70e6972d2c9893f06393015b7657fbb872a82c9afc3c4053398e985bd945377`
- **Compatibility:** Android 10+ (`minSdk 29`, `targetSdk 35`)
- **Package ID:** `com.focusscalpel.app`

### Install via ADB
```bash
adb install -r FocusScalpel-v1.0.0.apk
```
*(Or copy the APK to your phone and install it directly. Release v1.0.0 is locally signed for sideloading and ADB testing.)*

---

## Privacy & Engineering Budgets

| Metric | Value |
| :--- | :--- |
| **Release APK Size** | **2.19 MiB (2.29 MB)** — R8 full mode + resource shrinking |
| **Network Permissions** | **None** (`INTERNET` and `ACCESS_NETWORK_STATE` absent from merged manifest & APK) |
| **Telemetry / Cloud** | Zero analytics, zero accounts, zero network calls |
| **Unit Tests** | **26 / 26 passing** (`testDebugUnitTest`) |
| **Dependencies** | Lean Compose BOM + Material 3 + WorkManager; zero `material-icons-extended`, Lottie, Firebase, or HTTP clients |
| **Icons** | Custom in-house `ImageVector.Builder` & XML vector drawables |

### Verified APK Permissions (`aapt2 dump permissions`)
- `android.permission.RECEIVE_BOOT_COMPLETED` — re-arms monotonic timer checks after reboot
- `android.permission.SYSTEM_ALERT_WINDOW` — optional fallback overlay banner layer
- `android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` — prevents aggressive OEM RAM killers from stopping the guard
- `android.permission.POST_NOTIFICATIONS` — optional silent survival notification & Maintenance Mode alert
- `android.permission.WAKE_LOCK` / `android.permission.FOREGROUND_SERVICE` — transitive from AndroidX WorkManager for offline timer heartbeats
- `com.focusscalpel.app.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` — standard AndroidX internal permission

---

## Surgical Blocking Features

The `ScalpelAccessibilityService` uses a fast-path `HashSet<String>` package filter on the first line of `onAccessibilityEvent()` (ignoring all unmonitored apps before touching any view tree), per-package debouncing (`140 ms` on content changes, instant on state changes), bounded tree traversal, and smart tab-click escape with a `600 ms` back-action cooldown.

- **YouTube** (`com.google.android.youtube` + user-configured patched/ReVanced packages)
  - Blocks Shorts player containers, Shorts tab, and structural heuristics (`Remix` + `Dislike` + vertical pager)
  - Optional **Shorts Shelf Tap** interception
  - **Safe Zones:** Search, horizontal long-form watch player, Subscriptions, Playlists, Library/You, and comments
  - Smart escape clicks `Home` or `Subscriptions` before falling back to `GLOBAL_ACTION_BACK`
- **Instagram** (`com.instagram.android`, `com.instagram.lite`)
  - Individually toggleable Reels blocker & Explore grid blocker (Stories toggle available, **OFF by default**)
  - **Safe Zones:** Direct Messages, chat replies, Profile pages, and active typing inside the Search box
- **Browsers** (Chrome, Brave, Firefox, Edge, Samsung Internet, Kiwi)
  - Inspects only the URL bar node for `youtube.com/shorts/`, `m.youtube.com/shorts/`, `instagram.com/reel/`, `instagram.com/reels/`, and `facebook.com/reel/`
  - Standard `youtube.com/watch?v=...` remains fully usable
- **Facebook Reels** (`com.facebook.katana`, `com.facebook.lite`) — keeps Marketplace, Groups & Messenger untouched
- **Snapchat Spotlight** (`com.snapchat.android`) — keeps Chat & Camera untouched
- **Custom Rule Builder & Floating Node Inspector Pill** — inspect live package names, resource IDs, and descriptions on tap to add new rules if an app updates its layout
- **Optional 5-Second Intent Check** — mindfulness pause (*"What are you opening this app to find?"*) with a 15-minute grace session
- **Local Shield Counter & Audit Log** — stored on-device in SQLite (`focusscalpel_audit.db`)

---

## Ironclad Anti-Deletion Shield

When **Strict Mode** is armed, FocusScalpel activates multiple defense layers:

1. **Device Administrator Lock** (`FocusDeviceAdminReceiver`) — minimal empty `<uses-policies />` (zero wipe-data permissions) so Android natively blocks impulsive uninstalls.
2. **OEM-Aware Surgical Settings & Installer Guard** — monitors `com.android.settings` and major OEM installers/security centers (`Google`, `AOSP`, `Samsung`, `MIUI`, `ColorOS/Oplus`, `Vivo`).
   - Intercepts **only**: FocusScalpel App Info, Uninstall dialog, Accessibility toggle, Device Admin page, Date & Time settings, and optional hardcore toggles (Developer Options / App Cloner).
   - **Usability rule:** Wi-Fi, Bluetooth, Display, Battery, and other apps' App Info remain completely accessible.
   - **Split-screen / Pop-up defense:** inspects all visible interactive windows via `getWindows()`.
3. **Monotonic Anti-Clock-Tamper Timekeeper** (`MonotonicLockClock`) — tracks remaining cooldowns using `SystemClock.elapsedRealtime()` deltas and `Settings.Global.BOOT_COUNT`, rejecting suspicious wall-clock jumps (> 90 seconds) and surviving reboots.
4. **Survival & Health Checker** — optional silent status notification and one-tap permission health checks (Accessibility, Device Admin, Overlay, Battery Optimization).

---

## Safe Unlock & Deletion Paths

Strict Mode cannot be armed until you confirm an offline **Master Recovery Key** and enable at least one Safe Unlock condition. Satisfying any path opens **Safe Maintenance Mode** (15 minutes by default):

1. **Two-Stage Time-Locked Cooldown:** `15m`, `1h`, `6h`, `12h`, or `24h` monotonic countdown with a prominent **"Cancel Unlock (Keep Guarding)"** button.
2. **Weekly Scheduled Maintenance Window:** recurring window (e.g., Sunday `10:00–10:30`) where the guard relaxes automatically; locked against edits while armed.
3. **Cognitive Friction Boredom Gate (Optional):** either a 64-character case-sensitive hash transcription (paste disabled, 3 mistakes regenerates) or a 90-second unbroken drifting press-and-hold.
4. **Offline Master Recovery Key:** one-time `XXXX-XXXX-XXXX-XXXX` key generated via `SecureRandom`. Only its **salted SHA-256 hash** is stored locally.

### Clean Safe Uninstall
Inside Safe Maintenance Mode (or when Strict Mode is off), **Log → Clean Safe Uninstall** clears active lock timers, programmatically revokes Device Admin, and launches Android's native uninstall confirmation.

### Hardware-Level Failsafe
You are never permanently locked out:
- Boot Android into **Safe Mode** to disable Device Admin and uninstall normally, or
- Run `adb uninstall com.focusscalpel.app`.

---

## OLED UI Overview

Built with Jetpack Compose (Material 3) in a true OLED dark palette (`#07090C` background, `#11161D` slate cards, `#00E676` emerald, `#00E5FF` cyan, `#FFB300` amber, `#FF3D57` red) with tabular monospace counters:

- **Shield** — live animated status ring, Today / 7-day / Tamper counters, active cooldown/maintenance banners, and 4-item permission health strip
- **Scalpel** — surgical blocking toggles, ReVanced/custom YouTube packages, 5s Intent Check, Floating Node Inspector Pill, and Custom Rule Manager
- **Armor** — Strict Mode arming wizard, anti-tamper layers, survival notification, and Safe Unlock policy setup
- **Log** — filterable local audit feed, Clean Safe Uninstall wizard, and emergency recovery guide

---

## Project Structure

```text
app/src/main/java/com/focusscalpel/app/
├── MainActivity.kt                        # 4-tab OLED Compose shell & dialogs
├── admin/FocusDeviceAdminReceiver.kt      # Minimal Device Admin (no wipe policies)
├── core/                                  # Pure-Kotlin unit-tested engines
│   ├── UiNodeSnapshot.kt                  # Node snapshot & config models
│   ├── RuleMatcherEngine.kt               # Multi-vector feed blocker + safe zones
│   ├── SettingsTamperDetector.kt          # OEM-aware surgical Settings guard
│   ├── MonotonicLockClock.kt              # Anti-clock-tamper monotonic timekeeper
│   ├── UnlockPolicyEngine.kt              # Cooldown, weekly window, recovery key, boredom gate
│   └── EventThrottleAndIntent.kt          # Debounce, back cooldown & intent grace tracker
├── data/FocusStore.kt                     # Local SharedPreferences + SQLite audit DB
├── overlay/ShieldOverlayManager.kt        # Banner, 5s Intent Check & Inspector pill
├── receiver/BootAndTimeReceiver.kt        # Boot persistence & wall-clock jump receiver
├── service/ScalpelAccessibilityService.kt # Fast-path AccessibilityService
├── ui/                                    # Theme, custom icons, screens & dialogs
├── util/ProtectionHelpers.kt              # Health checker, notifications & safe uninstall
└── worker/ClockHeartbeatWorker.kt         # Offline 15-min WorkManager clock checkpoint

app/src/test/java/com/focusscalpel/app/core/
├── RuleMatcherEngineTest.kt               # 12 tests
├── SettingsTamperDetectorTest.kt          # 6 tests
└── MonotonicLockClockAndUnlockPolicyTest.kt # 8 tests
```

---

## Build from Source

Requires JDK 17+ and Android SDK (Platform 35, Build-Tools 35.0.0).

```bash
# Run JVM unit tests (26 tests)
./gradlew testDebugUnitTest --no-daemon

# Build debug APK
./gradlew assembleDebug --no-daemon

# Build R8-minified release APK
./gradlew assembleRelease --no-daemon
```

`gradle.properties` is pre-configured with low-memory sequential caps (`-Xmx2048m`, `org.gradle.parallel=false`, `org.gradle.workers.max=2`, `kotlin.daemon.jvmargs=-Xmx1024m`).

---

## Author

**Dadireddy Gnaneshwar Reddy (GD)**  
Repository: [github.com/dadireddygnaneshwar/GDFNXT](https://github.com/dadireddygnaneshwar/GDFNXT)

## License

Licensed under the [Apache License 2.0](LICENSE). See [NOTICE](NOTICE) for copyright and attribution.
