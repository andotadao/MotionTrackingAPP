# MotionTrack Studio

Android Studio importable prototype for a video reframing app that tracks a selected person or object, generates a dynamic crop path, previews the result, allows keyframe refinement, and exports an MP4.

## Current State

- Kotlin + Jetpack Compose Android project scaffold.
- Commercial-style step editor UI for the requested flow:
  1. Import
  2. Trim
  3. Frame & Target
  4. Analyze
  5. Auto-playing preview
  6. Keyframe refinement
  7. Export
- Media3 and ML Kit dependencies are wired.
- Generated app icon concept is saved at `app/src/main/res/drawable-nodpi/app_icon_concept.png`.
- Tracking/export classes are intentionally structured as replaceable production services.
- Product storyboard is documented at `docs/STORYBOARD.md`.
- Visual screen storyboard is available at `docs/visual-storyboard.html`.
- Visual storyboard preview image is saved at `docs/assets/visual-storyboard-preview.png`.

## Import

Open this folder in Android Studio:

```text
/Users/jaewon/Documents/MotionTrackingAPP
```

Android Studio can use its bundled JDK. This project was also verified from the command line with Android Studio's bundled JDK and the local Android SDK:

```bash
JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" \
ANDROID_HOME="$HOME/Library/Android/sdk" \
./gradlew assembleDebug --no-daemon
```

## Production Implementation Path

Use `docs/STORYBOARD.md` and `docs/visual-storyboard.html` as the screen-by-screen source of truth before implementing each milestone.

The app should be built in milestones:

1. Real video preview
   - Replace the placeholder canvas with an ExoPlayer-backed preview surface.
   - Keep all steps except Preview paused by default.
   - In Preview, auto-play the transformed or simulated transformed result.

2. Trim and frame seeking
   - Extract video metadata.
   - Drive the timeline with real duration.
   - Seek preview frame when the user scrubs.

3. Frame and target model
   - Store aspect ratio, crop scale, and crop center.
   - Add direct manipulation handles over the video.
   - Preserve coordinates as normalized video-space values.
   - Support tap-to-detect and drag-to-box.
   - Save an initial `TargetBox`.
   - Prefer person/face tracking presets when available.

4. Analyze
   - Decode sampled frames from the trimmed segment.
   - Run ML Kit object tracking.
   - Match detections to the selected box using IoU and distance.
   - Add optical-flow/template matching fallback for weak object detections.
   - Smooth the resulting crop path and output editable keyframes.

5. Keyframe editor
   - Show generated keyframes on the timeline.
   - Allow moving crop center and adjusting scale at the selected time.
   - Interpolate between user-edited keyframes.

6. Export
   - Use Media3 Transformer for trimming and encoding.
   - Add a custom GL effect that interpolates `CropKeyframe` values per presentation timestamp.
   - Write MP4 output through MediaStore or an app export directory.

## Main Technical Risks

- Dynamic per-frame crop export needs a custom Media3 video effect. Static crop is straightforward; tracking-driven crop requires timestamp-aware matrix updates.
- Generic object tracking quality varies. Person/face tracking is easier than arbitrary small objects, so manual keyframe correction is not optional.
- Long videos need background work, cancellation, progress, and memory-safe frame sampling.
