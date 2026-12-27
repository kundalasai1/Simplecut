# Architecture

```
core/   pure Kotlin, no Android
  Model.kt         Project, Clip, TextLayer, AudioTrack
  Timeline.kt      editing operations, undo/redo
  Render.kt        colour matrices, fade and volume envelopes, text visibility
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
| Fades | Compose layer over the video | RGB matrix on frames |
| Text | same bitmap drawn by Compose | same bitmap as a Media3 overlay |
| Music, voice | two extra players | extra audio sequences, mixed |

Because of this, preview and export can differ slightly; compare them on a device.

Dependencies point inward: `ui -> media/export/data -> core`. The layers are packages and one domain module, not a module per layer.
