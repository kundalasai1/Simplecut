# Architecture

```
core/   pure Kotlin, no Android
  Model.kt         Project, Clip, TextLayer, AudioTrack
  Timeline.kt      editing operations, undo/redo
  Render.kt        colour matrices, fade and volume envelopes, text visibility
  Look.kt          transitions and effects as numbers for one instant
  Silence.kt       silent WAV that delays a later voice take
  ProjectStore.kt  JSON codec, atomic save, backup
app/
  data/    reading media, thumbnails
  media/   effects shared by preview and export, preview player, voice recorder
  export/  Project -> Media3 Composition, foreground export service
  ui/      Compose screens and view models (MVVM)
```

Edits never touch source files. A `Project` is immutable; each edit creates a new one, which gives undo/redo.

Preview and export read the same `Project` and use the same code for geometry, colour, fade amount, text bitmaps and volume. They differ in how the result is assembled:

| | Preview | Export |
|---|---|---|
| Clips | one ExoPlayer, one clip at a time | Transformer sequence |
| Fades, transitions, effects | `SceneEffect` shader | the same `SceneEffect` shader |
| Text | same bitmap drawn by Compose | same bitmap as a Media3 overlay |
| Music, voice | one extra player per track | one audio sequence per track, mixed |

Because of this, preview and export can differ slightly; compare them on a device.

Dependencies point inward: `ui -> media/export/data -> core`. The layers are packages and one domain module, not a module per layer.
