# Simple Cut

A simple, dark, non-AI video editor for Android 10 (API 29) and newer. Kotlin, Jetpack Compose, Media3.

**Status: version 0.1, not yet compiled for Android or run on a device.** See `docs/TEST_REPORT.md`.

## Get the APK without installing anything (GitHub Actions)

1. Create an empty repository on GitHub.
2. From this folder:
   ```
   git init && git add . && git commit -m "Simple Cut 0.1"
   git branch -M main
   git remote add origin https://github.com/<you>/<repo>.git
   git push -u origin main
   ```
   Use git, not the web upload page: the web page tends to skip the hidden `.github` folder.
3. Open the repository's **Actions** tab, then the **Build APK** run.
4. When it is green, download **SimpleCut-debug-apk** under *Artifacts* and unzip it.
5. Copy `app-debug.apk` to the phone, open it and allow installing from that source.

If the run fails, the log of the *Test and build* step shows the compiler error.

## Build on your computer

Needs Android Studio (Ladybug or newer), which includes JDK and SDK manager. Install SDK Platform 35.

```
./gradlew :core:test            # engine tests
./gradlew :app:assembleDebug    # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:installDebug     # to a connected phone with USB debugging
```

Release APK: set `KEYSTORE_FILE`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`, then run `./gradlew :app:assembleRelease`.

## What is included

| Area | Features |
|---|---|
| Video | Import several, trim, split, delete, duplicate, reorder, merge in sequence, centre crop (zoom), fit or fill, rotate, flip, speed 0.25x to 4x, frame stepping (33 ms), undo/redo |
| Transitions | Fade in and out through black or white, adjustable length (includes clip audio) |
| Audio | One music track, one voice-over recording, clip and track volume up to 200%, mute, fade in/out, skip into track |
| Colour | Brightness, contrast, saturation, warmth, six filter presets |
| Text | Several layers, position, size, six colours, background, shadow, fade, start and end time |
| Canvas | 9:16, 16:9, 1:1, 4:5 |
| Export | MP4, 720p to 4K where the phone's encoder allows, 24/30/60 fps maximum, H.264 or H.265, bitrate, audio only (M4A), background, progress, cancel, saved to gallery |
| Projects | Auto-save, rename, duplicate, delete, thumbnails, backup copy used if a save is damaged, relink a missing video |

## Not included (no buttons for these)

- Video: reverse, freeze frame, speed ramping, drag-and-drop reordering, free-form crop
- Transitions: cross dissolve, zoom, slide, swipe, push, wipe, spin, blur, glitch, flash, shake, whip pan, 3D
- Audio: extract to a separate track, splitting, more than one music track, moving audio along the timeline, waveform, pitch, equalizer, noise reduction, ducking, keyframes
- Visual effects: all of section D (glitch, VHS, blur, glow, grain, vignette and so on)
- Colour: exposure, tint, highlights, shadows, whites, blacks, sharpness, HSL, curves, colour wheels, LUT import
- Text: custom fonts, outline, typewriter and slide animation, subtitle file import, keyframes
- Layers: video overlays, picture-in-picture, images, photos, stickers, GIFs, shapes, blend modes, opacity, chroma key, masks
- Keyframes and animation curves
- A settings screen, a custom media browser (the Android file picker is used), project export for backup

## Known limits

- Preview loads one clip at a time, so there may be a short pause between clips.
- Preview cannot play volume above 100%; the export applies it.
- Projects are stored as JSON files, not in a Room database.
- Source audio with more than two channels is not supported.
- HDR footage has not been considered.

FFmpeg is not used.
