# Simple Cut

A simple, dark, non-AI video editor for Android 10 (API 29) and newer. Kotlin, Jetpack Compose, Media3.

**Status: version 0.2, not yet compiled for Android or run on a device.** See `docs/TEST_REPORT.md`.

## Get the APK without installing anything (GitHub Actions)

1. Create an empty repository on GitHub.
2. From this folder:
   ```
   git init && git add . && git commit -m "Simple Cut 0.2"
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
| Projects | Ratio chosen when the project is created (9:16, 16:9, 1:1, 4:5), auto-save, rename, duplicate, delete, thumbnails, backup copy, relink a missing video |
| Video | Import several, trim, split, delete, duplicate, reorder, centre crop, fit or fill, rotate, flip, speed 0.25x to 4x, frame stepping, undo/redo |
| Transitions | Dissolve, fade black, fade white, zoom, slide left, slide up, spin, whip pan, flash, glitch, blur, with adjustable length. Tap the button on a cut |
| Fading | Picture fade in/out (black or white) and sound fade in/out, per clip |
| Effects | Shake, zoom pulse, flash, glitch, RGB split, VHS, film grain, vignette, pixelate, mirror, with strength. One per clip |
| Voice-over | Records from the playhead, up to 6 takes, each movable, with its own volume, envelope and fades |
| Volume envelope | Draggable volume points (0 to 200%) on clips, music and voice takes |
| Audio | One music track, mute |
| Colour | Brightness, contrast, saturation, warmth, six filters |
| Text | Several layers, position, size, colours, background, fade, start and end time |
| Export | MP4, 720p to 4K where the phone allows, 24/30/60 fps maximum, H.264 or H.265, bitrate, audio only, background, progress, cancel, save to gallery |

## Not included (no buttons for these)

- Video: reverse, freeze frame, speed ramping, drag-and-drop reordering, free-form crop, changing the ratio after creation
- Transitions: swipe, push, wipe, shake, 3D rotation
- Audio: extract to a separate track, splitting, more than one music track, waveform, pitch, equalizer, noise reduction, automatic ducking
- Effects: more than one per clip, motion blur, glow, bloom, lens flare, light leaks, distortion, ripple, wave, neon
- Colour: exposure, tint, highlights, shadows, whites, blacks, sharpness, HSL, curves, colour wheels, LUT import
- Text: custom fonts, outline, typewriter and slide animation, subtitle import
- Layers: video overlays, picture-in-picture, images, photos, stickers, GIFs, shapes, blend modes, opacity, chroma key, masks
- Picture keyframes and animation curves
- A settings screen, a custom media browser, project export for backup

## Known limits

- Dissolve blends from a still of the previous clip's last frame, not from moving video.
- Other transitions animate the end of one clip and then the start of the next; the two are never on screen together.
- Beat-timed effects (zoom pulse, flash) use a fixed 120 BPM; they do not follow the music.
- Transitions do not crossfade sound. Text is not affected by transitions or effects.
- Preview loads one clip at a time, so there may be a short pause at a cut.
- Preview cannot play volume above 100%; the export applies it.
- Projects are stored as JSON files, not in a Room database.
- Source audio with more than two channels is not supported. HDR footage has not been considered.

FFmpeg is not used.
