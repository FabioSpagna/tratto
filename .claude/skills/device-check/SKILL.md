---
name: device-check
description: Capture a screenshot from the tablet, inspect it to verify the UI of the feature just built, then produce a short manual test checklist with the pen for the user. Use after installing a build with visible UI changes and in phase-complete.
---

# device-check

Script: `.claude/skills/device-check/screenshot.ps1`.

## Steps
1. Check the tablet is awake: `adb shell dumpsys power | Select-String mWakefulness` must say `Awake`.
   If not, **ask the user** to unlock it — never wake it with key events without permission. Also ask before using
   `-Rotate`, `-Dark` or `-Light` (they change device settings temporarily; the script restores them).
   Make sure the app is on the screen to check (launch it with `android-build -NoInstall` if needed).
2. Capture:
   ```powershell
   pwsh -NoProfile -File .claude/skills/device-check/screenshot.ps1 -Name <short-label>
   ```
   The script saves `build/device-screens/<timestamp>-<label>.png` and prints the path.
   (It uses `screencap` on the device + `adb pull` instead of `adb exec-out screencap -p > file`, because
   Windows PowerShell redirection can corrupt binary output.)
   Optional: `-Rotate landscape|portrait` forces the orientation before the capture (and restores auto-rotate);
   `-Dark` / `-Light` switches system night mode before the capture.
3. **Open the PNG with the Read tool** and check: layout not clipped, texts translated (no English
   leftovers when the device is in Italian) and not truncated,
   contrast, touch targets plausibly ≥ 48dp, status/navigation bar insets, light/dark consistency.
   Report any issue concretely (what, where, likely file).
4. Write for the user a **short checklist (5–10 items) of manual tests with the pen** for the feature just
   built, e.g. pressure variation, palm resting while writing, two-finger zoom, rotation mid-stroke,
   app to background and back. Each item: action → expected result.
