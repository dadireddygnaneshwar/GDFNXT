---
name: focusscalpel-release
description: >-
  Builds, audits, commits, and publishes a FocusScalpel Android release APK in
  dadireddygnaneshwar/GDFNXT. Use when bumping the app version, running the
  release verification audit, updating releases/ and README.md, or publishing
  a GitHub release tag.
---

# FocusScalpel Release Runbook

Use sequential, RAM-safe Gradle commands (`--no-daemon`) — never run concurrent Gradle builds. Ask the user for confirmation before committing, pushing, or publishing a GitHub release unless they already explicitly asked for it.

## Steps

1. **Bump version:**
   - Increment `versionCode` and update `versionName` in `app/build.gradle.kts`.
   - Update the footer version string in `app/src/main/java/com/focusscalpel/app/ui/ShieldScreen.kt`.

2. **Run JVM unit tests sequentially:**
   ```bash
   ./gradlew testDebugUnitTest --no-daemon
   ```
   Verify counts and zero failures/errors from `app/build/test-results/testDebugUnitTest/TEST-*.xml`.

3. **Build the R8-minified release APK (and optional lint):**
   ```bash
   ./gradlew assembleRelease --no-daemon
   ```
   *(Optionally run `./gradlew lintDebug --no-daemon` separately after `assembleRelease` finishes; report only checks actually executed for the current version.)*

4. **Audit APK size, checksum, badging, and permissions:**
   ```bash
   APK="app/build/outputs/apk/release/app-release.apk"
   python3 -c "import os; b=os.path.getsize('$APK'); print(f'BYTES={b} MB={b/1000000:.3f} MiB={b/1048576:.3f}')"
   sha256sum "$APK"
   AAPT2="$(find /opt/android-sdk/build-tools -name aapt2 | sort | tail -n 1)"
   "$AAPT2" dump badging "$APK" | head -n 4
   "$AAPT2" dump permissions "$APK"
   ```
   **Gates:** size strictly `< 10 MB`; `INTERNET`, `ACCESS_NETWORK_STATE`, and `QUERY_ALL_PACKAGES` completely absent.

5. **Stage release binary & docs:**
   - Copy `$APK` to `releases/FocusScalpel-v<version>.apk` (tracked via `!releases/*.apk` in `.gitignore`).
   - Append `<sha256>  FocusScalpel-v<version>.apk` to `releases/SHA256SUMS.txt`.
   - Update `README.md` with exact byte/MB/MiB size, SHA-256, `versionCode`, test counts, and "What's New", keeping **Dadireddy Gnaneshwar Reddy (GD)** attribution.

6. **Commit, push, and publish GitHub release (after user confirmation):**
   - Run `gh auth status` (configures git credentials on remote agents).
   - Stage, commit, and push to `origin main`.
   - Create the release linking the raw repository APK URL (avoiding direct asset upload because `uploads.github.com` can return HTTP 401 behind the remote proxy):
     ```bash
     gh release create v<version> -R dadireddygnaneshwar/GDFNXT --target main \
       --title "FocusScalpel v<version> — <short summary>" \
       --notes "## Download APK\n- **Direct Download:** [FocusScalpel-v<version>.apk](https://github.com/dadireddygnaneshwar/GDFNXT/raw/main/releases/FocusScalpel-v<version>.apk)\n..."
     ```

7. **Report back:**
   - Provide commit SHA, release URL, direct APK URL, exact size, SHA-256, `adb install -r FocusScalpel-v<version>.apk`, and note that live phone testing is still required.
