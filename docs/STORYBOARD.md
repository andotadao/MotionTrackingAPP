# MotionTrack Studio Storyboard

이 문서는 사용자가 제안한 순서 그대로 앱 경험을 정리한 구현 전 스토리보드다. 각 보드는 실제 Compose 화면, 상태 모델, 비디오 처리 파이프라인으로 옮기기 쉽게 작성한다.

Visual board: `docs/visual-storyboard.html`

## Core Principle

- Preview 화면만 자동 재생한다.
- Import 이후 모든 편집 화면은 기본 정지 상태다.
- 사용자가 timeline에서 특정 지점을 선택하면 그 순간의 프레임을 보여준다.
- 자동 분석 결과는 항상 사용자가 수정할 수 있어야 한다.
- 사람이든 물체든 선택 대상 중심으로 crop window가 움직이지만, 사용자는 crop ratio와 크기를 계속 통제할 수 있어야 한다.

## Flow Overview

```mermaid
flowchart LR
    A["1. Import"] --> B["2. Trim"]
    B --> C["3. Frame & Target"]
    C --> E["4. Analyze"]
    E --> F["5. Auto Preview"]
    F --> G["Export"]
    F --> H["6. Keyframe Edit"]
    H --> F
```

## Board 01: Import

**User Goal**
사용자는 편집할 영상을 앱에 가져온다.

**Screen Composition**
- 상단: MotionTrack Studio 로고와 최근 프로젝트 진입 영역
- 중앙: 큰 video import drop zone 또는 choose button
- 하단: 최근 작업, 샘플 프로젝트, 지원 포맷 안내

**User Action**
- `Choose Video`를 누른다.
- Android Photo Picker 또는 파일 선택기에서 영상을 고른다.

**System Response**
- 영상 URI를 저장한다.
- duration, resolution, rotation, frame rate metadata를 읽는다.
- 첫 프레임 또는 대표 썸네일을 생성한다.
- 다음 화면인 Trim으로 이동한다.

**Playback Rule**
재생 없음. 선택 후에도 바로 자동 재생하지 않는다.

**Implementation Notes**
- `MotionProject.sourceUri`
- `VideoMetadata`
- `ThumbnailRepository`
- 실패 케이스: 권한 없음, 지원하지 않는 codec, 파일 손상

**Done When**
- 사용자가 영상을 선택하면 Trim 화면에 실제 영상 프레임이 보인다.

## Board 02: Trim

**User Goal**
사용자는 추적과 export에 사용할 영상 구간을 정한다.

**Screen Composition**
- 상단: 비디오 preview frame
- 중앙 또는 하단: trim range handle이 있는 timeline
- 하단 toolbar: Back, Next
- 보조 정보: 시작 시간, 끝 시간, 선택된 길이

**User Action**
- timeline을 scrub해서 원하는 순간을 본다.
- 시작/끝 handle을 움직여 trim 구간을 지정한다.
- `Set Crop`을 누른다.

**System Response**
- scrub 시 player가 해당 timestamp로 seek하고 pause 상태를 유지한다.
- trim start/end를 normalized 또는 millisecond 값으로 저장한다.
- 다음 화면인 Frame & Target으로 이동한다.

**Playback Rule**
항상 정지 상태. 사용자가 scrub할 때만 현재 frame이 바뀐다.

**Implementation Notes**
- `trimStartMs`
- `trimEndMs`
- ExoPlayer `seekTo()` 후 `pause()`
- Media3 Transformer export에서 clipping config로 연결

**Done When**
- 선택된 trim 구간 밖으로는 분석과 export가 진행되지 않는다.

## Board 03: Frame & Target

This board combines the original crop ratio/size step and tracking target selection step. Combining them is recommended for the first production UX because the user can choose the subject and immediately see the output frame that will follow it.

**User Goal**
사용자는 결과 영상의 비율과 crop window 크기를 정하고, 동시에 crop 영역이 따라갈 사람 또는 물체를 지정한다.

**Screen Composition**
- 상단: 정지된 영상 frame
- 영상 위: crop box overlay와 target selection box
- 하단: aspect preset chips
- 하단 controls: crop size slider, target type segmented control, position reset, safe margin toggle
- navigation: Back, Analyze

**User Action**
- `9:16`, `1:1`, `4:5`, `16:9`, custom 중 하나를 고른다.
- crop box를 드래그하거나 pinch로 크기를 조정한다.
- 사람 또는 물체를 tap한다.
- detection이 약하면 직접 박스를 드래그해 target을 지정한다.
- timeline을 scrub해서 다른 순간의 frame에서도 framing을 확인한다.

**System Response**
- crop aspect, center, scale을 저장한다.
- 초기 `TargetBox`를 저장한다.
- crop box는 영상 좌표계 기준 normalized rect로 관리한다.
- 가능하면 ML Kit detection candidate와 사용자의 box를 매칭한다.
- crop frame이 선택 target을 어떻게 포함할지 즉시 보여준다.
- scrub 시 현재 timestamp frame을 표시하고 crop overlay는 유지한다.

**Playback Rule**
정지 상태. scrub 시 frame만 변경된다.

**Implementation Notes**
- `CropAspect`
- `TargetBox`
- `CropKeyframe`의 기본값 생성 가능
- overlay 좌표는 view 좌표가 아니라 source video 좌표로 변환해야 한다.
- tap-to-detect와 drag-to-box를 모두 지원
- 사람 우선 모드에서는 person/pose/face detector 확장 가능
- 일반 물체는 template matching fallback 필요

**Done When**
- crop 설정과 target box가 모두 저장되고 Analyze를 시작할 수 있다.

## Board 04: Analyze

**User Goal**
사용자는 앱이 자동으로 target motion을 분석하길 기다린다.

**Screen Composition**
- 중앙: 분석 중 그래픽
- progress indicator
- 현재 단계 텍스트: frame decode, detect, smooth, build preview
- cancel button

**User Action**
- 기다린다.
- 필요하면 cancel한다.

**System Response**
- trim 구간의 frame을 sampling한다.
- 선택한 target과 가장 유사한 detection을 frame별로 추적한다.
- target center를 crop center로 변환한다.
- 흔들림을 smoothing한다.
- crop keyframes를 생성한다.
- Preview 화면으로 이동한다.

**Playback Rule**
재생 없음. 분석 상태만 표시한다.

**Implementation Notes**
- `TrackingPipeline.analyze()`
- frame sampling 간격은 성능에 따라 adaptive
- output: `List<CropKeyframe>`
- 실패 케이스: target lost, low confidence, long video memory pressure

**Done When**
- preview에 사용할 crop path와 keyframe list가 만들어진다.

## Board 05: Auto Preview

**User Goal**
사용자는 자동 변환된 결과를 보고 바로 export할지 수정할지 결정한다.

**Screen Composition**
- 전체 화면에 가까운 video preview
- 실제 output aspect ratio로 framing된 preview
- 하단: timeline progress
- primary button: Export
- secondary button: Refine Keyframes

**User Action**
- 자동 재생되는 결과를 확인한다.
- 마음에 들면 Export를 누른다.
- 보정이 필요하면 Refine Keyframes를 누른다.

**System Response**
- crop keyframes를 적용한 preview를 재생한다.
- Preview 진입 시 자동 재생한다.
- Export 선택 시 Export 화면으로 이동한다.
- Refine 선택 시 Keyframe Edit 화면으로 이동한다.

**Playback Rule**
이 화면만 자동 재생한다.

**Implementation Notes**
- 실제 export 전에는 preview-only crop renderer를 먼저 만들 수 있다.
- crop path interpolation은 preview와 export가 같은 로직을 써야 한다.
- target이 frame 밖으로 나가는 구간은 warning marker로 표시한다.

**Done When**
- 사용자가 자동 결과를 보고 export 또는 수정으로 명확히 갈 수 있다.

## Board 06: Keyframe Edit

**User Goal**
사용자는 자동 crop이 어색한 부분을 직접 고친다.

**Screen Composition**
- 상단: 정지된 video frame + crop box overlay
- 하단: keyframe dots가 있는 timeline
- controls: add keyframe, delete keyframe, reset segment, smoothing strength
- navigation: Back to Preview

**User Action**
- timeline에서 문제가 있는 지점으로 이동한다.
- crop box를 이동하거나 크기를 조정한다.
- keyframe을 추가하거나 기존 keyframe을 수정한다.
- `Preview Again`을 누른다.

**System Response**
- 선택 timestamp의 frame을 표시하고 pause 상태를 유지한다.
- 수정한 crop center/scale을 keyframe으로 저장한다.
- 주변 keyframe 사이를 다시 보간한다.
- Preview 화면으로 돌아가 자동 재생한다.

**Playback Rule**
정지 상태. scrub 시 frame만 바뀐다.

**Implementation Notes**
- `CropKeyframe(timeMs, centerX, centerY, scale)`
- user-edited keyframe은 analysis 재실행 시 보호
- interpolation: linear first, ease/smooth later

**Done When**
- 수정된 keyframe path가 Preview와 Export에 동일하게 반영된다.

## Board 07: Export

**User Goal**
사용자는 최종 결과 영상을 저장한다.

**Screen Composition**
- export settings sheet
- output resolution
- format and quality
- progress bar
- cancel button
- 완료 후 share/save actions

**User Action**
- Export를 확정한다.
- 진행을 기다린다.
- 완료 후 저장 위치 확인 또는 공유한다.

**System Response**
- Media3 Transformer를 실행한다.
- trim range와 dynamic crop effect를 적용한다.
- MP4를 생성한다.
- MediaStore 또는 앱 export directory에 저장한다.

**Playback Rule**
재생 없음. export 진행 상태만 보여준다.

**Implementation Notes**
- `DynamicCropExporter.export()`
- custom GL effect에서 timestamp별 crop matrix 적용
- progress, cancel, failure retry 필요

**Done When**
- 사용자가 최종 MP4 파일을 저장하거나 공유할 수 있다.

## State Map

| State | Source |
| --- | --- |
| selected video | `MotionProject.sourceUri` |
| metadata | `VideoMetadata` |
| trim range | `trimStartMs`, `trimEndMs` |
| crop aspect | `CropAspect` |
| crop base box | normalized crop rect |
| selected target | `TargetBox` |
| analysis output | `List<CropKeyframe>` |
| user edits | protected keyframes |
| preview mode | transformed preview playback |
| export request | `ExportRequest` |

## Implementation Checklist

- [ ] Replace placeholder canvas with ExoPlayer preview.
- [ ] Add real timeline duration and thumbnails.
- [ ] Implement paused scrub behavior on Trim, Frame & Target, and Keyframe screens.
- [ ] Implement Preview auto-play behavior.
- [ ] Combine crop overlay controls and target selection in one Frame & Target screen.
- [ ] Add crop overlay drag/resize handles.
- [ ] Add target tap and drag-to-box selection on the same paused frame.
- [ ] Decode frames from trimmed video segment.
- [ ] Run ML Kit object tracking and associate detections with selected target.
- [ ] Generate smoothed crop keyframes.
- [ ] Add keyframe timeline edit interactions.
- [ ] Use the same crop interpolation logic for preview and export.
- [ ] Implement Media3 dynamic crop export.

## UI Asset Needs

- App icon: done as `app_icon_concept.png`.
- Import empty-state illustration.
- Analyze motion graphic.
- Export success graphic.
- Tool icons for crop, target, keyframe, export.

## Next Build Decision

The best next implementation target is real video preview and scrub behavior. That unlocks Trim, Frame & Target, and Keyframe Edit because all three screens depend on accurate paused-frame seeking.

After the visual storyboard review, proceed with this implementation order:

1. Replace the placeholder video stage with ExoPlayer.
2. Implement timeline scrub that seeks and stays paused.
3. Merge the current Crop and Target prototype screens into the Frame & Target screen.
4. Add normalized crop and target overlay state.
5. Keep Preview as the only auto-playing screen.
