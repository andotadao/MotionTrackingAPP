# Functional Audit

Date: 2026-07-02

This audit checks the current Android app against the requested product flow:

1. Import
2. Trim
3. Frame & Target
4. Analyze
5. Auto Preview
6. Keyframe Edit
7. Export

## Summary

The current app builds and launches, but it is not functionally complete. It still behaves like a visual prototype in most editing steps.

## Status By Feature

| Feature | Current Status | Evidence | Verdict |
| --- | --- | --- | --- |
| Video import | Uses Android content picker | `ActivityResultContracts.GetContent()` in `MainActivity.kt` | Partially real |
| Duration read | Reads metadata with fallback | `readVideoDurationMs()` | Partially real |
| Video preview | Uses Media3 `PlayerView` after import | `RealVideoSurface()` | Partially real |
| Paused scrub | Slider seeks preview position | `playbackPositionMs()` + `RealVideoSurface()` | Basic only |
| Trim in/out | No editable start/end handles | Single `Slider` only | Missing |
| Trim state mutation | Does not update `trimStartMs`/`trimEndMs` from UI | no trim handle callbacks | Missing |
| Timeline thumbnails | Decorative blocks only | repeated gradient boxes | Mock |
| Crop ratio | Aspect chips update state | `onAspectChange` updates `CropAspect` | Basic only |
| Crop resize/reposition | Not user editable | crop rect is computed at center | Missing |
| Target selection | Tap anywhere sets a fixed box | `TargetBox(0.37f, 0.2f, 0.26f, 0.52f)` | Mock |
| Analyze | Static progress and manual completion | `AnalyzeScreen` button | Mock |
| Tracking pipeline | Returns hard-coded keyframes | `MlKitTrackingPipeline.analyze()` | Mock |
| Preview | Plays original video with overlays | no transformed crop render | Mock/partial |
| Keyframe edit | Decorative strip only | no keyframe edit mutation | Mock |
| Export | Export screen does not call exporter | `ExportScreen` only resets/returns | Missing |
| Exporter class | Exists but does not apply trim/crop | `Media3DynamicCropExporter` TODO comments | Prototype only |

## Main Problems

- The trim experience is incorrect. A real trim editor needs separate start and end handles, not one scrub slider.
- The UI does not yet match the generated premium reference closely enough in interaction model. It borrows styling, but not the actual editing workflow density.
- Several screens are labeled as functional but are still mock screens.
- The current `MainActivity.kt` is too large and mixes state, UI, preview, and editor logic. Continuing to patch it will make the app harder to finish.

## Required Rebuild Direction

Rebuild the editor around a real `EditorState` and split screens/components:

- `VideoPreviewSurface`
- `TrimRangeSelector`
- `FrameTargetEditor`
- `OverlayCanvas`
- `AnalyzeProgressScreen`
- `KeyframeTimeline`
- `ExportProgressScreen`

The first corrective implementation should be:

1. Replace the current Trim screen with a real two-handle trim range selector.
2. Persist `trimStartMs` and `trimEndMs` from user gestures.
3. Keep the scrub playhead separate from trim handles.
4. Use actual imported video duration everywhere.
5. Remove decorative timeline blocks or clearly replace them with actual thumbnails later.

