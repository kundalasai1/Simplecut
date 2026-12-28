# Test report (28 December 2026, version 0.2)

## Passed
24 engine tests in `core/src/test` passed, compiled with Kotlin 2.0.21 on JDK 21. They ran with a small
stand-in for JUnit because JUnit could not be downloaded. They cover split, trim, move, duplicate,
delete, undo/redo, colour matrices, fades, volume envelope, text timing, save/load, backup recovery.

## Checked without compiling
- Android Kotlin files: the compiler reported no syntax errors. It could not resolve the Android libraries, so types were not fully checked.
- Main Media3 class signatures, preview effect limits and speed-change timing: read against the Media3 1.5.1 source.
- XML resources parse.
- The effect shader compiles (glslangValidator) and was rendered on still test frames with desktop OpenGL
  for all 11 transitions and 10 effects. This checks the drawing, not motion, timing or a phone's GPU.

## Not done
The build environment could not reach Google's Maven repository or the Android SDK. So:

- the `app` module has **not been compiled**
- no APK was produced
- nothing has been run on a phone or emulator
- the Gradle build itself has not been run

Expect that the first build may show compile errors in `app`.

## Checklist for the first device run
| Check | Result |
|---|---|
| App opens, New Project works | |
| Videos import; restart app and they still open | |
| Trim, split, delete, undo | |
| Preview shows rotation, flip, crop, filter, after each change (also while paused) | |
| Speed 0.5x and 2x: picture and sound stay together in the export | |
| Fade, transition, effect and text timing in the export match the preview, on the 2nd and later clips too | |
| Every ratio on New Project gives that shape in the export | |
| Dissolve shows the previous clip's last frame, correctly rotated | |
| Voice-over recorded mid-video plays from that point in preview and export | |
| Two voice takes and music mix together | |
| Volume envelope points are audible; they stay on the same sound after a split | |
| Music and voice-over are heard at the chosen volume | |
| Clip with no sound mixed with clips that have sound | |
| Export continues in background; Cancel works; file is in gallery | |
| Audio-only export plays | |
| Delete a source video, then relink | |
