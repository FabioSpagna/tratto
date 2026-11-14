---
name: app-icon
description: Specifications and procedure for Tratto's adaptive launcher icon - 108dp canvas, 66dp safe zone, foreground/background/monochrome layers as Vector Drawables, 512x512 Play Store PNG, preview variants and verification on the launcher. Use when creating or changing the app icon.
---

# app-icon

## Specs
- Adaptive icon (`mipmap-anydpi/ic_launcher.xml` + `ic_launcher_round.xml`) with
  `<background>`, `<foreground>` and `<monochrome>` (Android 13+ themed icons).
- Each layer is a **Vector Drawable** with `android:width/height="108dp"`, `viewportWidth/Height="108"`.
- **Safe zone**: the meaningful foreground must fit in the central circle of diameter **66dp**
  (coordinates 21..87). The outer 18dp per side may be cropped or used for parallax.
- Tratto design:
  - background: diagonal linear gradient from ink blue `#1E3A8A` (top-left) to night blue `#0F172A`
    (bottom-right) — `<aapt:attr name="android:fillColor"><gradient android:type="linear" .../>`;
  - foreground: one white stroke of variable width forming a cursive "t", inside the safe zone.
    Variable width = a filled outline path (two offset curves joined), not a stroked path;
  - monochrome: same glyph path, single color (the system tints it), no background.
- Play Store: PNG **512×512**, 32-bit, full square (Play applies the mask), ≤ 1 MB.

## Procedure
1. Draft 2–3 variants as SVG (viewBox `0 0 108 108`) in `docs/icon/variant-<n>.svg`, with the 66dp safe
   circle drawn as a guide in a separate preview file. Show them to the user (render to PNG to preview
   at 48dp and 192dp, circle and squircle masks) **before integrating**.
2. After the user chooses: convert the SVG paths to Vector Drawables (path data is the same; gradients via
   `aapt:attr`). Files: `app/src/main/res/drawable/ic_launcher_background.xml`,
   `ic_launcher_foreground.xml`, `ic_launcher_monochrome.xml`.
3. Export the 512×512 PNG for the Store to `docs/icon/play-store-512.png` (render background + foreground,
   no mask).
4. Verify: build and install (`android-build`), then on the tablet check the launcher with default and
   themed icons (Wallpaper & style → Themed icons), capture with `device-check`, inspect for cropping
   and legibility at small size.
