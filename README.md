# Minecraft Fabric AutoAim

Local-only Fabric Minecraft dataset, oracle-aim, and live CV-aim scaffold for
the CV final project.

## Demo

<video src="https://github.com/UntitledNotebook/autoaim/raw/main/videos/autoaim-demo.mp4" controls width="100%"></video>

Pinned stack:

- Minecraft `1.21.11`
- Java `21`
- Fabric Loader `0.19.3`
- Yarn `1.21.11+build.6`
- Fabric API `0.141.4+1.21.11`
- Carpet `1.4.194` for Minecraft `1.21.11`

## Setup

```bash
uv venv
uv sync --dev
./scripts/download_runtime_assets.sh
tools/gradle/gradle-9.5.0/bin/gradle build
```

## Run Client

```bash
./scripts/launch_client.sh
```

The interactive dev run does not collect dataset frames by keybind. In a world,
press `O` to toggle oracle aim, or press `C` to toggle live CV aim. The two aim
modes are mutually exclusive.

Live CV aim expects a local detector service at `127.0.0.1:47651` by default.
The Java client sends length-prefixed RGB framebuffer packets and reads
length-prefixed JSON detections. Start the trained YOLO detector first, using
the laptop GPU explicitly:

```bash
YOLO_CONFIG_DIR=.ultralytics \
MPLCONFIGDIR=/tmp/autoaim-matplotlib \
PYTORCH_CUDA_ALLOC_CONF=expandable_segments:True \
uv run python detector/yolo_socket_detector.py \
  --model runs/detect/runs/detect/autoaim_yolo26n/weights/best.pt \
  --device 0 \
  --conf 0.50 \
  --imgsz 640 \
  --host 127.0.0.1 \
  --port 47651
```

Then launch the client and press `C` in game to toggle live CV aim:

```bash
./scripts/launch_client.sh \
  -PautoaimCvHost=127.0.0.1 \
  -PautoaimCvPort=47651 \
  -PautoaimCvCaptureEveryTicks=2 \
  -PautoaimCvMaxResultAgeTicks=3 \
  -PautoaimCvTrackerMaxSamples=80
```

Live CV aim is aim-only by default: hold and draw a bow, and the controller
rotates yaw/pitch only when detector output, 3D estimation, tracking, and the
arrow solver all produce a fresh valid solution. Automatic bow release is
disabled unless `-PautoaimCvAutoRelease=true` is passed; keep it off until
`cv_aim.jsonl` shows stable `cv_track_updated` and `aim_applied` rows.
The tracker defaults to 200 samples. Larger values smooth noisy detections;
smaller values, such as 40-80 with `-PautoaimCvCaptureEveryTicks=1`, react
faster when the target passes near the camera and its relative bearing changes
quickly.

For a protocol smoke test before a real detector is running:

```bash
uv run python detector/fake_socket_detector.py --delay-ms 120
```

For the self-terminating smoke test used during setup:

```bash
./scripts/smoke_capture.sh
```

Dataset collection is launch-time only and is triggered by Gradle scenario
properties, normally through the helper scripts. For the in-world fake-player
capture requested by the project milestone:

```bash
./scripts/inworld_player_capture.sh
```

This creates `run/client/saves/autoaim_flat` from a superflat server save when
needed, then reuses that same world on later runs. It also disables the vanilla
tutorial prompt before quick-play. The default scenario uses
`player_mixed_random`: the configured Carpet fake player is kept in the
camera's visible region while target position, target facing direction, target
standing/walking motion, and ground/air camera placement vary. The default
target name is `sparkyrage`, but any Carpet player name can be supplied with
`AUTOAIM_TARGET_NAME`. Each capture writes one framebuffer PNG plus
projected-oracle `label_2d`.

To scale this up without relaunching Minecraft for every image, set
`AUTOAIM_CAPTURE_COUNT`. This keeps one client session alive, repeatedly
teleports the fake player to new randomized visible positions, captures each
frame with its projected `label_2d`, and exits when the requested count is
saved:

```bash
AUTOAIM_CAPTURE_COUNT=200 \
AUTOAIM_SCENARIO_READY_TICKS=10 \
AUTOAIM_SCENARIO_CAPTURE_DELAY_TICKS=5 \
./scripts/inworld_player_capture.sh
```

Useful bucketed collection commands:

```bash
# Distance bucket.
AUTOAIM_CAPTURE_COUNT=100 \
AUTOAIM_TARGET_DEPTH_MIN=20 \
AUTOAIM_TARGET_DEPTH_MAX=30 \
AUTOAIM_SCENARIO_READY_TICKS=10 \
AUTOAIM_SCENARIO_CAPTURE_DELAY_TICKS=5 \
./scripts/inworld_player_capture.sh

# Walking-only target pose/motion.
AUTOAIM_CAPTURE_COUNT=100 \
AUTOAIM_TARGET_MOTION=walking \
AUTOAIM_SCENARIO_READY_TICKS=10 \
AUTOAIM_SCENARIO_CAPTURE_DELAY_TICKS=5 \
./scripts/inworld_player_capture.sh

# Standing-only target pose.
AUTOAIM_CAPTURE_COUNT=100 \
AUTOAIM_TARGET_MOTION=standing \
AUTOAIM_SCENARIO_READY_TICKS=10 \
AUTOAIM_SCENARIO_CAPTURE_DELAY_TICKS=5 \
./scripts/inworld_player_capture.sh

# Ground-camera and air-camera buckets.
AUTOAIM_CAPTURE_COUNT=100 AUTOAIM_CAMERA_MODE=ground ./scripts/inworld_player_capture.sh
AUTOAIM_CAPTURE_COUNT=100 AUTOAIM_CAMERA_MODE=air ./scripts/inworld_player_capture.sh
```

For the floating-camera case, with the current player above the ground and the
target player randomly placed on the ground:

```bash
AUTOAIM_SCENARIO=player_air_random ./scripts/inworld_player_capture.sh
```

To intentionally rebuild the superflat world:

```bash
AUTOAIM_FORCE_WORLD_RECREATE=1 ./scripts/inworld_player_capture.sh
```

Frames are written under:

```text
data/sessions/<session_id>/frames/frame_XXXXXXXX.png
data/sessions/<session_id>/frames.jsonl
data/sessions/<session_id>/oracle_aim.jsonl
data/sessions/<session_id>/cv_aim.jsonl
```

Each JSONL row uses `schema_version=autoaim_frame_v0` and includes screenshot
dimensions, tick metadata, camera/player state when available, target oracle
state when available, and `label_2d`. In the fake-player scenario, `label_2d`
is the projection of the target AABB into the captured framebuffer.
Oracle and CV aim modes write their own JSONL logs when toggled.

## Carpet Fake Players

Carpet is included as a runtime mod through Gradle. In a local world with cheats
enabled, use Carpet commands such as:

```text
/player TargetBot spawn
/player TargetBot move forward
/player TargetBot stop
```

For more controlled trials, keep the world flat/superflat and script command
sequences from the integrated server console or in-game command blocks.

## Validate A Session

```bash
SESSION="$(./scripts/find_latest_session.sh)"
uv run python detector/validate_session.py "$SESSION"
uv run python detector/draw_bbox_overlay.py "$SESSION"
```

## Export YOLO Labels

To collect a session and immediately export it as an Ultralytics-style YOLO
dataset:

```bash
AUTOAIM_CAPTURE_COUNT=200 ./scripts/collect_yolo_dataset.sh
```

The generated dataset is written to:

```text
data/yolo/autoaim_player/dataset.yaml
data/yolo/autoaim_player/images/train/
data/yolo/autoaim_player/images/val/
data/yolo/autoaim_player/images/test/
data/yolo/autoaim_player/labels/train/
data/yolo/autoaim_player/labels/val/
data/yolo/autoaim_player/labels/test/
```

To export all existing sessions under `data/sessions` and split exported images
between train/val/test:

```bash
uv run python detector/export_yolo_dataset.py data/sessions \
  --output data/yolo/autoaim_player \
  --val-ratio 0.2 \
  --test-ratio 0.1 \
  --clean
```

The YOLO label files contain one class, `player_body`, converted from
`label_2d.bbox_xyxy` in `frames.jsonl`.

## Validate BBox To World Position

The inverse-position check uses the generated `label_2d` bbox as the detector
input, estimates the target player position on the superflat ground plane, and
compares the result with `oracle_target.pos` read from Minecraft:

```bash
SESSION="$(./scripts/find_latest_session.sh)"
.venv/bin/python detector/position_from_bbox.py "$SESSION"
```

For the current player scenario the ground plane defaults to `y=-60.0`.
New captures also include `projection.focal_px`, measured from
`GameRenderer.project(...)`, so the inverse calculation uses the same effective
projection calibration as the bbox generator.
