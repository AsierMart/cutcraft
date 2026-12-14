# CutCraft — Offline AI Background Remover & Sticker / Vector Studio

100% on-device Android app built with **Kotlin**, **Jetpack Compose**, and **MobileSAM (ONNX Runtime)** to cut out any object offline and export ready-to-edit **PNG**, **WebP**, and **editable SVG** vector files.

## Key Features
- **100% Offline AI (MobileSAM ONNX)**: Aspect-ratio preserving *ResizeLongestSide* encoding with sub-60ms interactive decoding — zero cloud uploads, zero server costs.
- **Swipe or Tap Selection (`+` / `-`)**: Slide your finger like a highlighter brush or tap points to keep or erase regions, plus manual Restore/Erase pixel brushes and Undo.
- **Edge & Sticker Studio**: Soft alpha feathering, edge tighten/expand, halo color decontamination, Auto-Trim bounding crop, die-cut sticker outlines, studio drop shadows, and solid/gradient backgrounds.
- **Editable Multi-Format Exports**:
  - Transparent PNG (Standard 1080px free / Original Ultra HD Pro)
  - Lossless Transparent WebP (Pro)
  - Editable SVG `<clipPath>` (Pro — Figma, Illustrator, Inkscape, Canva)
  - Pure Vector SVG Color Layers (2–8 k-means layers traced with Marching Squares + quadratic Bézier curves) & Pure Silhouette SVG (Pro — Cricut, plotters, logos)
- **16 Languages**: EN, ES, AR, DE, FR, HI, IT, JA, KO, NL, PL, PT, RU, SV, TR, ZH-CN.
- **Hybrid Monetization**: Google AdMob (Anchored Adaptive Banner + Interstitial + Rewarded 24h Pro Pass) & Google Play Billing v8 (`cutcraft_pro_unlock`).

## Local Setup
1. Open in Android Studio (JDK 17, compileSdk 36).
2. Debug builds work out of the box with official Google AdMob test IDs.
3. For signed release builds (`bundleRelease`), create gitignored `keystore.properties` and `admob.properties` in the project root.

## Privacy Policy
Live at: https://asiermart.github.io/cutcraft/privacy_policy.html
