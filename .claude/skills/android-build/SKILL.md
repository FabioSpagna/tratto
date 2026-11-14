---
name: android-build
description: Build the debug APK, install it on the connected tablet, launch Tratto and summarize logcat errors and crashes with probable causes. Use after code changes to run the app on the device, or when the user reports a crash.
---

# android-build

Script: `.claude/skills/android-build/build-install-run.ps1` (run from the repo root with PowerShell).

## Steps
1. Run:
   ```powershell
   pwsh -NoProfile -File .claude/skills/android-build/build-install-run.ps1
   ```
   Options: `-SkipBuild` (reinstall the existing APK), `-LogSeconds <n>` (default 8: how long to wait
   after launch before reading logcat), `-NoInstall` (only launch and read logs).
2. The script:
   - checks that exactly one device is attached (`adb devices`) and stops with a clear message otherwise;
   - runs `./gradlew assembleDebug` (stops and prints the Gradle error on failure);
   - `adb install -r app/build/outputs/apk/debug/app-debug.apk`;
   - clears logcat, launches `it.tratto.notes/.MainActivity`, waits, then saves
     - the app log filtered by PID (`adb logcat -d --pid=<pid>`),
     - the crash buffer (`adb logcat -d -b crash`) and `AndroidRuntime`/`DEBUG` errors
     to `build/device-logs/<timestamp>-*.txt`;
   - prints the error/fatal lines.
3. Read the printed lines (and the saved files if needed) and **summarize for the user**:
   - Build result; install result; app running yes/no (PID).
   - Each distinct error/crash: exception type, top app frame (`it.tratto.notes...`), **probable cause**
     and the fix you propose.
   - Ignore known system noise (e.g. `OpenGLRenderer` informational lines, other packages).
4. If the device is missing, tell the user what to check (USB data cable, USB debugging, authorize the PC,
   `adb kill-server; adb start-server`, wireless debugging) — do not retry in a loop.
