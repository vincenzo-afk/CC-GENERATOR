# CC Forge (Android)

A native Android app (Kotlin and Jetpack Compose) for building Alight Motion colour-grading CCs. You can preview them, tune them and export them as XML. This is the plan in `../README.MD`, built **without any AI features**: §8, §41 and §42 are left out on purpose. The app makes no network calls.

## Build

1. Open the `CCForge` folder in Android Studio (Ladybug or newer). Android Studio installs the Android SDK 35 if it isn't already there.
2. Run the `app` configuration on a device or emulator (Android 8.0 or newer).

To build from the command line once the SDK is installed: `gradlew assembleDebug` (needs `ANDROID_HOME`, or a `local.properties` file with `sdk.dir`).
Unit tests: `gradlew test`.

## Where each README feature lives

| README § | Feature | Code |
|---|---|---|
| 2, 3, 16, 17 | Exposure, brightness/contrast, saturation/vibrance, temperature, ColorTune (RGB lift/gamma/gain), highlights/shadows, sharpen, blur, colorize | `model/Model.kt` (registry), `engine/Renderer.kt` |
| 4 | Colour overlays (colour, opacity, blend mode; verified modes are marked) | `OverlayItem`, Stack tab |
| 5 | Effect stack: enable, reorder (long-press the handle and drag), duplicate, delete, reset, edit | `ui/StackScreen.kt` |
| 6, 18, 33 | 25 built-in presets (Dark, Anime, Cinematic, Social) with thumbnail comparison | `engine/Presets.kt`, Presets tab |
| 7 | Constrained preset randomizer | `Randomizer` (Smart tab) |
| 9, 10 | Image and video preview, before/after slider, timeline, preview frames | `MainActivity.kt` |
| 11 | Reference image matching (statistics, colour only) | `Analysis.matchReference` |
| 12, 13 | RGB and luma histogram, waveform, RGB parade, vectorscope | Scopes tab |
| 14 | `.cube` LUT: exact preview plus a labelled *approximate* AM stack | `engine/Analysis.kt` (`Lut`) |
| 15 | Vignette (exporting it is experimental) | `VignetteItem` |
| 19, 34–36 | Library (save, duplicate, rename, delete, share), version metadata, `.ccforge`, `.ccpack`, `.xml` import and export | `format/CCForgeFormat.kt` |
| 21–25, 37 | Alight Motion adapter, validator, XML parser, keeps unknown effects and layers, compatibility report | `xml/AlightMotion.kt` |
| 27–29 | Canvas presets (1080p, 1440p, 4K at 30/60 fps), timeline, keyframes with easing | Project tab, keyframe dialog |
| 30–31 | Smart intents (Darkness, Cinematic, Cold, …) with highlight protection | `Smart` |
| 43–45 | Sanity checks on a test image, round-trip tests, safe XML parsing (no DTDs or external entities), size limits | `CoreTests.kt`, `XNode.kt` |

Not built: §32 skin-tone protection, because Alight Motion XML has no masks to export it through, and the §50 community layer.

## Important: verify against real Alight Motion files

The two sample CCs (`CC 3.xml`, `4K ANIME CC.xml`) weren't in this folder. The XML layout (`<scene>`, `<effect id=…>`, `<property name type value>`, `blending`, `fillColor`) therefore comes from the plan and general knowledge, not from those files. Everything that's a guess is kept in `xml/AlightMotion.kt` and flagged ⚠ in the app. Once you import a real AM XML, its scene attributes and layer structure are used as the template for export.

To do next: put both sample files in `app/src/test/resources/fixtures/`, add round-trip tests for them, then export a CC from the app and confirm Alight Motion opens it.
