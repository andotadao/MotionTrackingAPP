# Implementation Plan

## Feasibility

The app is feasible as a native Android application. The recommended stack is:

- UI: Kotlin, Jetpack Compose, Material 3.
- Video preview: Media3 ExoPlayer.
- Trim/export: Media3 Transformer.
- Object/person analysis: ML Kit first, then optional OpenCV/TFLite/MediaPipe fallback.
- Dynamic crop rendering: custom Media3 GL effect or a lower-level MediaCodec/OpenGL pipeline.

## Functional Architecture

```text
Video import
  -> metadata and timeline thumbnails
  -> trim range
  -> crop aspect and crop box state
  -> target selection
  -> frame analysis
  -> smoothed crop keyframes
  -> preview playback
  -> manual keyframe refinement
  -> Media3 export
```

## UX Rules From The Brief

- Import is the first screen.
- Trim, crop, target selection, and keyframe edit screens are paused by default.
- Scrubbing any non-preview screen seeks to the chosen frame.
- Preview auto-plays the converted result.
- From Preview, the user can export immediately or enter keyframe refinement.
- Returning from refinement leads back to Preview.

## Milestones

### Milestone 1: Importable Prototype

- Create Android Studio project.
- Add Compose flow for all requested screens.
- Add data models for crop, target, keyframes, and export request.
- Add generated visual asset.

### Milestone 2: Real Preview

- Integrate ExoPlayer into Compose.
- Implement real video import through Photo Picker.
- Display actual frame on scrub.
- Respect trim boundaries.

### Milestone 3: Tracking Prototype

- Decode frames in the trim range.
- Run ML Kit object detection/tracking.
- Use selected bounding box to choose the tracked object.
- Generate rough crop keyframes.

### Milestone 4: Editable Crop Path

- Add crop overlay handles.
- Add timeline keyframe nodes.
- Implement interpolation and smoothing controls.
- Support re-analysis without losing user-edited keyframes.

### Milestone 5: Export

- Implement static crop export first.
- Add timestamp-aware dynamic crop effect.
- Show progress and cancellation.
- Save/share the final MP4.

## Generated Asset Prompt

The app icon concept was generated with this prompt:

```text
Create a polished app icon for an app named MotionTrack Studio that edits video by tracking a subject with an adaptive crop frame. Use a clean camera crop frame following a small motion path around a human silhouette and object dot. Premium mobile app icon, crisp 3D glass and matte surfaces, high contrast, modern editing-tool feel, no text, no watermark. Deep charcoal background with electric cyan, coral, and white accents; avoid purple-dominant gradients.
```
