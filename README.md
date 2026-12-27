# FocusScalpel

**Surgical Anti-Doomscroll Guard & Tamper-Resistant Shield for Android**  
Made by **Dadireddy Gnaneshwar Reddy (GD)**

FocusScalpel is an ultra-lightweight, **100% offline** Android utility that surgically redirects short-form infinite-scroll feeds (YouTube Shorts, Instagram Reels & Explore, Facebook Reels, Snapchat Spotlight, browser & in-app WebView Shorts/Reels URLs) while keeping useful features (Search, long-form lectures/videos, Subscriptions, Playlists, and Direct Messages) completely usable.

It pairs adaptive feed blocking with a multi-layered **Ironclad Anti-Deletion Shield** backed by safe, deterministic unlock paths so you are never permanently locked out.

---

## Download Latest Release APK (v1.2.1)

Download the R8-minified **v1.2.1** release APK directly from this repository or the **[v1.2.1 Release page](https://github.com/dadireddygnaneshwar/GDFNXT/releases/tag/v1.2.1)**:

- **Direct Download:** [`releases/FocusScalpel-v1.2.1.apk`](https://github.com/dadireddygnaneshwar/GDFNXT/raw/main/releases/FocusScalpel-v1.2.1.apk)
- **File Page:** [`releases/FocusScalpel-v1.2.1.apk`](releases/FocusScalpel-v1.2.1.apk)
- **Checksums:** [`releases/SHA256SUMS.txt`](releases/SHA256SUMS.txt)
- **Size:** `2.30 MiB` (`2.41 MB` / `2,408,381 bytes`)
- **SHA-256:** `622a52f13ab4e7a97a89b91b28619f068190108aa6cffcb7a10f219e421e955b`
- **Compatibility:** Android 10+ (`minSdk 29`, `targetSdk 35`)
- **Package ID:** `com.focusscalpel.app` (`versionCode 4`)

### Install or Upgrade via ADB
```bash
adb install -r FocusScalpel-v1.2.1.apk
```
*(Or copy the APK to your phone and install it directly. Release builds are locally signed for direct sideloading and ADB testing. Previous builds: [v1.2.0](https://github.com/dadireddygnaneshwar/GDFNXT/releases/tag/v1.2.0), [v1.0.0](https://github.com/dadireddygnaneshwar/GDFNXT/releases/tag/v1.0.0).)*

---

## What's New in v1.2.1

### Bug Fixes (from real-device v1.2.0 testing)
- **Master Protection Guard switch & instant cancellation (fixes blocking continuing after turning off):**
  - Added a prominent **Master Protection Guard** ON/OFF toggle on the Shield screen (locked ON only while Strict Mode is armed outside Maintenance Mode) with `PAUSED` badges across the top bar, status ring, widget, and persistent notification.
  - Turning the switch OFF immediately clears `watchedPackages`, cancels pending `Handler` runnables via `escapeGeneration`, resets `BehavioralGuards`, clears any active 30-min lockout, and removes blocking overlays + the bedtime dim veil.
  - Fixed `STUDY_DEEP_WORK` leaving `intentCheck` and `velocityGuard` stuck ON: leaving Study Mode via either the profile strip or Quick Settings tile now restores only the toggles Study Mode auto-enabled (`FocusStore.applyFocusProfile`).
  - Gated lockouts, scroll guards, click interception, and escape verification callbacks on live master/rule state.
- **DM-first Instagram Reels escape & selectable escape destination (fixes redirecting to Home instead of DMs):**
  - Added `InstagramEscapeTarget` (`Direct (DMs)` default, `Smart (DM / Last)`, `Home Feed`) with selector chips in **Scalpel → Instagram Surgical Rules**.
  - Updated `RuleMatcherEngine.findSafeEscapeTarget()` to resolve **per target slot** (resource ID then exact/locale label), so `Messages` / `Direct` beats `feed_tab` even if Instagram obfuscates `direct_tab`'s ID — while continuing to reject creator avatars and right-edge `Send` icons.
  - Expanded `LocaleKeywords.DIRECT_LABELS` (`"direct messages"`, `"messaging"`) and unread-count suffix matching (`"messages · 2 unread"`, `"messages 3 new"`).
  - Added `EscapeStrategy.BACK_THEN_NAV` so Reels opened from DMs press `BACK` straight back into that DM thread before falling back to `Messages`/`Direct`.
  - Keyed `tabBoundsCache` by `targetKind` (`"direct"` vs `"home"`), verified cached node labels before clicking, tuned verification settle delays (`480 ms` / `550 ms`) with `confidenceScore >= 65` to avoid premature `GLOBAL_ACTION_HOME`, and updated banner text dynamically (`→ Messages` / `→ DMs` / `→ Home`).
- **Rewritten 1-Reel Limit state machine (`IDLE → ARMED → WATCHING_REEL_1`):**
  - Now works from **both in-app Instagram DMs** (`direct_inbox` / `direct_thread`) and external messaging apps (WhatsApp, Telegram, Google Messages, Messenger).
  - Eliminates false kills during Reel #1 loading or DM chat scrolling (`1,500 ms` settle grace, ignored scrolls while `ARMED`, and `isScrollFromFullScreenVerticalPager` filtering out DM lists, comment sheets, small views, and horizontal swipes).
  - Detects Reel #2 even without scroll extras via same-kind creator/audio signature changes (`RuleMatcherEngine.extractReelSignature`).
  - Immediately revokes the pass when tapping or selecting the Reels/Shorts bottom tab or returning to a non-DM safe screen (no stale 90s bypass) and escapes back to DMs.

---

## Highlights (v1.0.0 – v1.2.0)

- **Device Admin activation fix (v1.2.0):** `SettingsTamperDetector` allows initial activation while blocking deactivation once active; Activity-scoped `StartActivityForResult` launch (no `FLAG_ACTIVITY_NEW_TASK`) with OEM fallback chain and troubleshooting dialog.
- **Geometry-verified bottom-nav escape & BFS traversal (v1.1.0):** Never clicks creator avatars/captions (`findSafeEscapeTarget`), BFS `IdentityHashMap` snapshotting preserves headers and bottom bars on deep trees, and zero-frame bottom-tab tap interception.
- **Weighted Multi-Signal Confidence Scorer** (`score >= 60` triggers block with safe-zone penalties and logged confidence percentages). *(Note: ID-independent pure layout-geometry fingerprinting is intentionally excluded.)*
- **Multi-Language / Locale Resilience** (`EN`, `HI`, `TE`, `TA`, `ES`, `PT`, `ID` via `LocaleKeywords`).
- **Scroll-Velocity Doomscroll Guard (`TYPE_VIEW_SCROLLED`)** catching 5+ rapid snaps in 15s on discovery feeds (Reddit, X/Twitter, Pinterest, LinkedIn, Google Feed).
- **Learn This Screen & Offline JSON Rule Packs:** One-tap distinguishing rule extraction from the Floating Node Inspector + pure-Kotlin JSON import/export via Android SAF (`CreateDocument`/`OpenDocument` — zero storage or internet permissions).
- **Dynamic Safe Zones:** Automatically pauses heuristic blocking while the on-screen keyboard (`TYPE_INPUT_METHOD`) is open or during landscape fullscreen video.
- **Adaptive Friction Gradient & Rage-Tap Cooldown:** Attempt 1 silent redirect → Attempts 2–3 `5s` pause → Attempt 4+ `15s` pause + `30m` lockout prompt; 3 blocks inside 30s triggers a 5-min app cool-down.
- **Context-Aware Focus Profiles & Bedtime Wind-Down:** `Balanced`, `Study / Deep Work`, `Evening Wind-Down` (with touch-through dim veil cue), and `Weekend Relaxed`.
- **Built-In Pomodoro Focus Timer:** `15m` / `25m` focus sessions earning daily mindful break credit.
- **Local SQLite Impulse Analytics:** `7×24` hour×day **Heatmap** (`Canvas`, zero charting library), peak urge window suggestion, **Minutes Saved** estimate, and **Urge Survival Streak**.
- **Quick Settings Tile & Home Screen Widget:** `FocusQuickTileService` (toggle Study Mode) and `FocusStatusWidgetProvider` (`RemoteViews`, blocked count + streak + status).
- **Browser & Embedded WebView Hardening:** Chrome, Brave, Firefox, Edge, Samsung, Kiwi, Opera, Opera Mini, DuckDuckGo, redirect-wrapper URL checks, in-app WebView hosts (Reddit, Telegram, Discord, Gmail, WhatsApp), and dynamic `ACTION_PACKAGE_ADDED` browser detection.
- **OEM Survival Guide & Service-Kill Watchdog:** Manufacturer-specific survival instructions (`OPPO/Realme/OnePlus` including ColorOS 15 / Realme UI 6 App Quick Freeze, `Xiaomi/HyperOS`, `Samsung One UI`, `Vivo/iQOO`, `Pixel/AOSP`) + watchdog alert in `ClockHeartbeatWorker`.
- **Asymmetric Rule Editing:** Tightening protection or lengthening cooldown is always instant; loosening requires Safe Maintenance Mode.
- **Offline RFC 6238 TOTP Accountability Code:** Pure-Kotlin 6-digit 30-second TOTP (`HmacSHA1`, ±1 step drift, copyable `otpauth://` URI) — 100% offline.

---

## Privacy & Engineering Budgets

| Metric | Value |
| :--- | :--- |
| **Release APK Size** | **2.30 MiB (2.41 MB / 2,408,381 bytes)** — R8 full mode + resource shrinking |
| **Network Permissions** | **None** (`INTERNET`, `ACCESS_NETWORK_STATE`, and `QUERY_ALL_PACKAGES` absent) |
| **Telemetry / Cloud** | Zero analytics, zero accounts, zero network calls |
| **Unit Tests** | **46 / 46 passing** (`testDebugUnitTest`) |
| **Android Lint** | **0 Fatal, 0 Error** (verified via `lintDebug` on v1.2.0) |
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
│   ├── UiNodeSnapshot.kt                   # BFS snapshot, InstagramEscapeTarget & config models
│   ├── RuleMatcherEngine.kt                # Weighted scorer, slot-ordered DM/Home escape & Reel signature
│   ├── LocaleKeywords.kt                   # EN/HI/TE/TA/ES/PT/ID keyword dictionary
│   ├── BehavioralGuards.kt                 # 1-Reel state machine, velocity, friction, rage & target-keyed cache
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
│   └── FocusQuickTileService.kt            # Quick Settings tile toggling Study Mode symmetrically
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
├── V12FeaturesAndAdminFixTest.kt           # 8 tests
└── V121FixesTest.kt                        # 6 tests
```

---

## Build from Source

Requires JDK 17+ and Android SDK (Platform 35, Build-Tools 35.0.0).

```bash
# Run JVM unit tests (46 tests)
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
