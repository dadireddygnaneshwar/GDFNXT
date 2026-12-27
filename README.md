# FocusScalpel

**Surgical Anti-Doomscroll Guard & Tamper-Resistant Shield for Android**  
Made by **Dadireddy Gnaneshwar Reddy (GD)**

FocusScalpel is an ultra-lightweight, **100% offline** Android utility that surgically redirects short-form infinite-scroll feeds (YouTube Shorts, Instagram Reels & Explore, Facebook Reels, Snapchat Spotlight, browser & in-app WebView Shorts/Reels URLs) while keeping useful features (Search, long-form lectures/videos, Subscriptions, Playlists, and Direct Messages) completely usable.

It pairs adaptive feed blocking with a multi-layered **Ironclad Anti-Deletion Shield** backed by safe, deterministic unlock paths so you are never permanently locked out.

---

## Download Latest Release APK (v1.2.0)

Download the R8-minified **v1.2.0** release APK directly from this repository or the **[v1.2.0 Release page](https://github.com/dadireddygnaneshwar/GDFNXT/releases/tag/v1.2.0)**:

- **Direct Download:** [`releases/FocusScalpel-v1.2.0.apk`](https://github.com/dadireddygnaneshwar/GDFNXT/raw/main/releases/FocusScalpel-v1.2.0.apk)
- **File Page:** [`releases/FocusScalpel-v1.2.0.apk`](releases/FocusScalpel-v1.2.0.apk)
- **Checksums:** [`releases/SHA256SUMS.txt`](releases/SHA256SUMS.txt)
- **Size:** `2.28 MiB` (`2.39 MB` / `2,391,997 bytes`)
- **SHA-256:** `e03632856cda2c74d2cd22b14557d15c2858a255072cd71860fb3240110f6111`
- **Compatibility:** Android 10+ (`minSdk 29`, `targetSdk 35`)
- **Package ID:** `com.focusscalpel.app` (`versionCode 3`)

### Install or Upgrade via ADB
```bash
adb install -r FocusScalpel-v1.2.0.apk
```
*(Or copy the APK to your phone and install it directly. Release builds are locally signed for direct sideloading and ADB testing. Previous build: [v1.0.0](https://github.com/dadireddygnaneshwar/GDFNXT/releases/tag/v1.0.0).)*

---

## What's New in v1.2.0

### Bug Fixes (from real-device testing)
- **Fixed Device Admin activation prompt not opening:**
  - Stopped `SettingsTamperDetector` from self-blocking the Device Admin *activation* screen when Device Admin is not yet granted (deactivation/removal remains blocked once active).
  - Switched Device Admin launch in `MainActivity` to an Activity-scoped `StartActivityForResult` launcher **without** `FLAG_ACTIVITY_NEW_TASK`.
  - Added multi-step OEM fallback (`ACTION_ADD_DEVICE_ADMIN` → explicit `com.android.settings/.DeviceAdminAdd` → `Settings$DeviceAdminSettingsActivity` → `ACTION_SECURITY_SETTINGS`) plus a troubleshooting dialog with one-tap **Open Device Admin List** and **Open App Info** (for Android 13+ *Allow restricted settings*).
- **Fixed Instagram Reels / YouTube Shorts escape opening creator profile/channel (v1.1.0 fix carried forward):**
  - Replaced global `findAccessibilityNodeInfosByText()` with geometry-verified bottom navigation bar escape (`findSafeEscapeTarget`) — strictly inside the bottom bar with a forbidden-token blocklist (`picture`, `photo`, `avatar`, `follow`, `subscribe`, `channel`, captions, etc.) and removed generic `"Profile"` fallback from Instagram's escape list.
  - Switched tree traversal to **BFS** (`IdentityHashMap`) so top headers and bottom navigation bars are never truncated out of deep video trees.
  - Added self-verifying escalation ladder (`Home tab → 240 ms check → Back → 300 ms check → Global Home`) and zero-frame bottom-tab tap interception.
- **Fixed `ACTION_PACKAGE_ADDED` on Android 8+:** Dynamically registered `PackageAddedReceiver` inside `ScalpelAccessibilityService.onServiceConnected()` with `addDataScheme("package")` and `Context.RECEIVER_EXPORTED`.

### New Intelligence, UX & Security Features
- **Weighted Multi-Signal Confidence Scorer** (`score >= 60` triggers block with safe-zone penalties and logged confidence percentages). *(Note: ID-independent pure layout-geometry fingerprinting is intentionally excluded.)*
- **Multi-Language / Locale Resilience** (`EN`, `HI`, `TE`, `TA`, `ES`, `PT`, `ID` via `LocaleKeywords`).
- **Scroll-Velocity Doomscroll Guard (`TYPE_VIEW_SCROLLED`)** catching 5+ rapid snaps in 15s on discovery feeds (Reddit, X/Twitter, Pinterest, LinkedIn, Google Feed).
- **"1-Reel Limit" Mode:** Allows watching 1 Reel/Short opened from DMs/WhatsApp/Messages and immediately blocks on the first swipe to Reel #2.
- **Learn This Screen & Offline JSON Rule Packs:** One-tap distinguishing rule extraction from the Floating Node Inspector + pure-Kotlin JSON import/export via Android SAF (`CreateDocument`/`OpenDocument` — zero storage or internet permissions).
- **Dynamic Safe Zones:** Automatically pauses heuristic blocking while the on-screen keyboard (`TYPE_INPUT_METHOD`) is open or during landscape fullscreen video.
- **Adaptive Friction Gradient & Rage-Tap Cooldown:** Attempt 1 silent redirect → Attempts 2–3 `5s` pause → Attempt 4+ `15s` pause + `30m` lockout prompt; 3 blocks inside 30s triggers a 5-min app cool-down.
- **Verified Bottom-Nav Coordinate Cache:** Caches verified `Home` tab bounds per `(package, orientation)` for instant repeat escapes.
- **Context-Aware Focus Profiles & Bedtime Wind-Down:** `Balanced`, `Study / Deep Work`, `Evening Wind-Down` (with touch-through dim veil cue), and `Weekend Relaxed`.
- **Built-In Pomodoro Focus Timer:** `15m` / `25m` focus sessions earning daily mindful break credit.
- **Local SQLite Impulse Analytics:** `7×24` hour×day **Heatmap** (`Canvas`, zero charting library), peak urge window suggestion, **Minutes Saved** estimate, and **Urge Survival Streak**.
- **Quick Settings Tile & Home Screen Widget:** `FocusQuickTileService` (toggle Study Mode) and `FocusStatusWidgetProvider` (`RemoteViews`, blocked count + streak + status).
- **Browser & Embedded WebView Hardening:** Expanded browser list (Chrome, Brave, Firefox, Edge, Samsung, Kiwi, Opera, Opera Mini, DuckDuckGo), redirect-wrapper URL checks, in-app WebView hosts (Reddit, Telegram, Discord, Gmail, WhatsApp), and automatic newly-installed browser detection.
- **OEM Survival Guide & Service-Kill Watchdog:** Manufacturer-specific survival instructions (`OPPO/Realme/OnePlus` including ColorOS 15 / Realme UI 6 App Quick Freeze, `Xiaomi/HyperOS`, `Samsung One UI`, `Vivo/iQOO`, `Pixel/AOSP`) + watchdog alert in `ClockHeartbeatWorker`.
- **Asymmetric Rule Editing:** Tightening protection or lengthening cooldown is always instant; loosening requires Safe Maintenance Mode.
- **Offline RFC 6238 TOTP Accountability Code:** Pure-Kotlin 6-digit 30-second TOTP (`HmacSHA1`, ±1 step drift, copyable `otpauth://` URI) — 100% offline.

---

## Privacy & Engineering Budgets

| Metric | Value |
| :--- | :--- |
| **Release APK Size** | **2.28 MiB (2.39 MB)** — R8 full mode + resource shrinking |
| **Network Permissions** | **None** (`INTERNET`, `ACCESS_NETWORK_STATE`, and `QUERY_ALL_PACKAGES` absent) |
| **Telemetry / Cloud** | Zero analytics, zero accounts, zero network calls |
| **Unit Tests** | **40 / 40 passing** (`testDebugUnitTest`) |
| **Android Lint** | **0 Fatal, 0 Error** (`lintDebug`) |
| **Dependencies** | Lean Compose BOM + Material 3 + WorkManager; zero `material-icons-extended`, Lottie, Firebase, charting, or HTTP clients |

### Verified APK Permissions (`aapt2 dump permissions`)
- `android.permission.RECEIVE_BOOT_COMPLETED`
- `android.permission.SYSTEM_ALERT_WINDOW`
- `android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`
- `android.permission.POST_NOTIFICATIONS`
- `android.permission.WAKE_LOCK` / `android.permission.FOREGROUND_SERVICE` (transitive from AndroidX WorkManager)
- `com.focusscalpel.app.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`

---

## Safe Unlock & Deletion Paths

Strict Mode cannot be armed until you confirm an offline **Master Recovery Key** and enable at least one Safe Unlock condition. Satisfying any path opens **Safe Maintenance Mode** (15 minutes by default):

1. **Two-Stage Time-Locked Cooldown:** `15m`, `1h`, `6h`, `12h`, or `24h` monotonic `elapsedRealtime()` countdown with a prominent **"Cancel Unlock (Keep Guarding)"** button.
2. **Weekly Scheduled Maintenance Window:** recurring window where the guard relaxes automatically (locked against edits while armed).
3. **Cognitive Friction Boredom Gate (Optional):** 64-character case-sensitive hash transcription (paste disabled, 3 mistakes regenerates) or 90-second unbroken drifting hold.
4. **Offline TOTP Accountability Partner Code (Optional):** RFC 6238 6-digit code shared offline with a trusted friend or separate authenticator app.
5. **Offline Master Recovery Key:** one-time `XXXX-XXXX-XXXX-XXXX` key generated via `SecureRandom`; only its **salted SHA-256 hash** is stored locally.

### Clean Safe Uninstall & Hardware Failsafe
- Inside Safe Maintenance Mode (or when Strict Mode is off), **Log → Clean Safe Uninstall** clears lock timers, programmatically revokes Device Admin, and launches Android's native uninstall confirmation.
- **Hardware Failsafe:** Boot Android into **Safe Mode** or run `adb uninstall com.focusscalpel.app`.

---

## Project Structure

```text
app/src/main/java/com/focusscalpel/app/
├── MainActivity.kt                         # 4-tab OLED Compose shell & SAF/Admin launchers
├── admin/FocusDeviceAdminReceiver.kt       # Minimal Device Admin (zero wipe policies)
├── core/                                   # Pure-Kotlin unit-tested engines
│   ├── UiNodeSnapshot.kt                   # BFS snapshot & config models
│   ├── RuleMatcherEngine.kt                # Weighted scorer, locale escape & WebView guard
│   ├── LocaleKeywords.kt                   # EN/HI/TE/TA/ES/PT/ID keyword dictionary
│   ├── BehavioralGuards.kt                 # 1-Reel limit, velocity, friction, rage & tab cache
│   ├── AnalyticsAndRulePacks.kt            # Profiles, 7x24 heatmap, Learn Screen & pure-Kotlin JSON
│   ├── SettingsTamperDetector.kt           # OEM-aware guard (activation-safe Device Admin)
│   ├── MonotonicLockClock.kt               # Anti-clock-tamper monotonic timekeeper
│   ├── UnlockPolicyEngine.kt               # Cooldown, weekly window, recovery key, boredom & TOTP policy
│   ├── TotpEngine.kt                       # Offline RFC 6238 TOTP (HmacSHA1)
│   └── EventThrottleAndIntent.kt           # Debounce, back cooldown & intent grace tracker
├── data/FocusStore.kt                      # Local SharedPreferences + SQLite audit & analytics DB
├── overlay/ShieldOverlayManager.kt         # Banners, Intent Check, Friction pause, Wind-Down veil & Inspector pill
├── receiver/
│   ├── BootAndTimeReceiver.kt              # Boot persistence & wall-clock jump receiver
│   └── PackageAddedReceiver.kt             # Dynamically registered newly-installed browser guard
├── service/
│   ├── ScalpelAccessibilityService.kt      # Fast-path BFS AccessibilityService
│   └── FocusQuickTileService.kt            # Quick Settings tile toggling Study Mode
├── ui/                                     # OLED Theme, custom icons, 4 screens & dialogs
├── util/
│   ├── ProtectionHelpers.kt                # OEM-safe Device Admin launcher, health & safe uninstall
│   └── OemSurvivalGuide.kt                 # Manufacturer-specific anti-kill guidance
├── widget/FocusStatusWidgetProvider.kt     # Lean XML RemoteViews home screen widget
└── worker/ClockHeartbeatWorker.kt          # Offline 15-min WorkManager clock & service watchdog

app/src/test/java/com/focusscalpel/app/core/
├── RuleMatcherEngineTest.kt                # 18 tests
├── SettingsTamperDetectorTest.kt           # 6 tests
├── MonotonicLockClockAndUnlockPolicyTest.kt # 8 tests
└── V12FeaturesAndAdminFixTest.kt           # 8 tests
```

---

## Build from Source

Requires JDK 17+ and Android SDK (Platform 35, Build-Tools 35.0.0).

```bash
# Run JVM unit tests (40 tests)
./gradlew testDebugUnitTest --no-daemon

# Run Android lint
./gradlew lintDebug --no-daemon

# Build debug APK
./gradlew assembleDebug --no-daemon

# Build R8-minified release APK
./gradlew assembleRelease --no-daemon
```

---

## Author

**Dadireddy Gnaneshwar Reddy (GD)**  
Repository: [github.com/dadireddygnaneshwar/GDFNXT](https://github.com/dadireddygnaneshwar/GDFNXT)

## License

Licensed under the [Apache License 2.0](LICENSE). See [NOTICE](NOTICE) for copyright and attribution.
