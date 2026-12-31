# FocusScalpel Project Rules

Author attribution: **Dadireddy Gnaneshwar Reddy (GD)** — preserve this in `README.md` and release notes.

## 1. Build & Environment Constraints
- **Local-only, sequential, RAM-safe:** Never start an Android emulator, Docker container, remote agent, or concurrent Gradle daemon. Always pass `--no-daemon` and run Gradle tasks one at a time.
- **Keep low-memory `gradle.properties` caps:** `-Xmx2048m -XX:MaxMetaspaceSize=512m -XX:+UseG1GC`, `org.gradle.parallel=false`, `org.gradle.workers.max=2`, `org.gradle.caching=true`, `kotlin.daemon.jvmargs=-Xmx1024m`, `android.nonTransitiveRClass=true`.
- **Keep GCS Maven mirror first in `settings.gradle.kts`:** `https://maven-central.storage-download.googleapis.com/maven2/` stays ahead of `mavenCentral()` to avoid HTTP 429 rate limits.
- **No parallel edits to the same file:** Apply edits to a given file sequentially (parallel calls across distinct files are fine).
- **Verification honesty:** No device/emulator is attached in this environment. Always note that live OEM/Instagram UI behavior requires physical-device testing via `adb install -r`.

## 2. Hard APK, Dependency & Privacy Budgets
- **Release APK size:** Strictly `< 10 MB` (target `2–6 MB`) with `isMinifyEnabled = true`, `isShrinkResources = true`, and R8 full mode.
- **Banned dependencies:** Never add `material-icons-extended`, Lottie, Firebase, networking libraries (Retrofit/OkHttp/Ktor), or charting libraries. Draw custom minimal vector icons and `Canvas` graphics in-house.
- **Zero-internet privacy:** Never declare `android.permission.INTERNET`, `ACCESS_NETWORK_STATE`, or `QUERY_ALL_PACKAGES`. Verify merged APK permissions with `aapt2 dump permissions`.
- **Pure-Kotlin `core/` engines:** Do not depend on Android framework classes or `org.json` inside `app/src/main/java/com/focusscalpel/app/core/` (keep `MiniJsonParser` in `RulePackCodec`) so JVM tests run cleanly without Robolectric.

## 3. Explicit Feature Exclusion
- Do **NOT** implement ID-independent pure spatial/layout-geometry fingerprinting (explicitly excluded by the user). Multi-vector weighted scoring with resource IDs + text/desc/locale heuristics is the intended approach.

## 4. AccessibilityService & Anti-Tamper Invariants
- **Fast-path & instant-off contract:** Line 1 of `onAccessibilityEvent()` must return immediately when `!guardMasterEnabled && !inspectorEnabled` or `pkg !in watchedPackages`. Turning Master Guard off (or loosening rules) must clear pending `Handler` callbacks via `escapeGeneration`, reset `BehavioralGuards`, clear active lockouts, and dismiss blocking overlays/dim veil. Profile toggles (e.g., `STUDY_DEEP_WORK`) must be symmetric via `FocusStore.applyFocusProfile()`.
- **Geometry-verified escape (never global text search):** Never use `findAccessibilityNodeInfosByText()` for navigation escapes. Snapshot trees with BFS (`IdentityHashMap`) so top headers and bottom bars survive deep trees. Resolve escapes **per preferred target slot** (resource ID then exact/locale label) inside bottom-bar geometry with the forbidden-token blocklist — never click `"Profile"`, creator avatars, captions, or right-edge `"Send"` buttons. Key `tabBoundsCache` by `(package, orientation, targetKind)` and verify cached node labels before clicking.
- **Verification ladder & DM safety:** Wait at least `480 ms` (attempt 1) / `550 ms` (attempt 2), require `confidenceScore >= 65`, re-check `escapeGeneration` + live rule enablement, and never escalate to `GLOBAL_ACTION_HOME` when already in Instagram DMs (`isInstagramDirectScreen`). Use `EscapeStrategy.BACK_THEN_NAV` for DM-opened Reels.
- **1-Reel Limit state machine:** Never use a flat timed bypass window. Maintain `IDLE -> ARMED -> WATCHING_REEL_1` supporting both in-app Instagram DMs and external messaging apps, with `1,500 ms` settle grace, full-screen vertical pager scroll filtering (ignore DM lists, comment sheets, small views, horizontal swipes), same-kind `creator:`/`audio:` signature Reel-#2 detection, and instant revocation on bottom Reels/Shorts tab tap or returning to a non-DM safe screen.
- **Device Admin activation safety:** `SettingsTamperDetector` must allow the Device Admin *activation* screen when `isDeviceAdminActive == false` (blocking deactivation and post-activation edits). Launch Device Admin with an Activity-scoped `StartActivityForResult` launcher **without** `FLAG_ACTIVITY_NEW_TASK`, with explicit OEM fallback settings.
- **Android 8+ implicit broadcasts:** Register `ACTION_PACKAGE_ADDED` dynamically inside `ScalpelAccessibilityService.onServiceConnected()` with `addDataScheme("package")` and `Context.RECEIVER_EXPORTED` (do not register it in `AndroidManifest.xml`).
