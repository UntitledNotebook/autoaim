# Minecraft Fabric AutoAim Dataset Scaffold

Local-only Fabric Minecraft data-generation scaffold for the CV final project.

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

The interactive dev run starts with `-Dautoaim.autocapture=true`, so the mod
captures one Minecraft framebuffer image after startup and then keeps running.
In a world, press `K` to capture a single frame or `B` to toggle burst capture.

For the self-terminating smoke test used during setup:

```bash
./scripts/smoke_capture.sh
```

For the in-world fake-player capture requested by the project milestone:

```bash
./scripts/inworld_sparkyrage_capture.sh
```

This creates `run/client/saves/autoaim_flat` from a superflat server save when
needed, then reuses that same world on later runs. It also disables the vanilla
tutorial prompt before quick-play. The default scenario uses
`sparkyrage_mixed_random`: Carpet fake player `sparkyrage` is kept in the
camera's visible region while target position, target facing direction, target
standing/walking motion, and ground/air camera placement vary. Each capture
writes one framebuffer PNG plus projected-oracle `label_2d`.

To scale this up without relaunching Minecraft for every image, set
`AUTOAIM_CAPTURE_COUNT`. This keeps one client session alive, repeatedly
teleports the fake player to new randomized visible positions, captures each
frame with its projected `label_2d`, and exits when the requested count is
saved:

```bash
AUTOAIM_CAPTURE_COUNT=200 \
AUTOAIM_SCENARIO_READY_TICKS=10 \
AUTOAIM_SCENARIO_CAPTURE_DELAY_TICKS=5 \
./scripts/inworld_sparkyrage_capture.sh
```

Useful bucketed collection commands:

```bash
# Distance bucket.
AUTOAIM_CAPTURE_COUNT=100 \
AUTOAIM_TARGET_DEPTH_MIN=20 \
AUTOAIM_TARGET_DEPTH_MAX=30 \
AUTOAIM_SCENARIO_READY_TICKS=10 \
AUTOAIM_SCENARIO_CAPTURE_DELAY_TICKS=5 \
./scripts/inworld_sparkyrage_capture.sh

# Walking-only target pose/motion.
AUTOAIM_CAPTURE_COUNT=100 \
AUTOAIM_TARGET_MOTION=walking \
AUTOAIM_SCENARIO_READY_TICKS=10 \
AUTOAIM_SCENARIO_CAPTURE_DELAY_TICKS=5 \
./scripts/inworld_sparkyrage_capture.sh

# Standing-only target pose.
AUTOAIM_CAPTURE_COUNT=100 \
AUTOAIM_TARGET_MOTION=standing \
AUTOAIM_SCENARIO_READY_TICKS=10 \
AUTOAIM_SCENARIO_CAPTURE_DELAY_TICKS=5 \
./scripts/inworld_sparkyrage_capture.sh

# Ground-camera and air-camera buckets.
AUTOAIM_CAPTURE_COUNT=100 AUTOAIM_CAMERA_MODE=ground ./scripts/inworld_sparkyrage_capture.sh
AUTOAIM_CAPTURE_COUNT=100 AUTOAIM_CAMERA_MODE=air ./scripts/inworld_sparkyrage_capture.sh
```

For the floating-camera case, with the current player above the ground and
`sparkyrage` randomly placed on the ground:

```bash
AUTOAIM_SCENARIO=sparkyrage_air_random ./scripts/inworld_sparkyrage_capture.sh
```

To intentionally rebuild the superflat world:

```bash
AUTOAIM_FORCE_WORLD_RECREATE=1 ./scripts/inworld_sparkyrage_capture.sh
```

Frames are written under:

```text
data/sessions/<session_id>/frames/frame_XXXXXXXX.png
data/sessions/<session_id>/frames.jsonl
```

Each JSONL row uses `schema_version=autoaim_frame_v0` and includes screenshot
dimensions, tick metadata, camera/player state when available, target oracle
state when available, and `label_2d`. In the fake-player scenario, `label_2d`
is the projection of the target AABB into the captured framebuffer.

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
data/yolo/autoaim_player/labels/train/
```

To export all existing sessions under `data/sessions` and split whole sessions
between train/val:

```bash
uv run python detector/export_yolo_dataset.py data/sessions \
  --output data/yolo/autoaim_player \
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

For the current `sparkyrage` scenario the ground plane defaults to `y=-60.0`.
New captures also include `projection.focal_px`, measured from
`GameRenderer.project(...)`, so the inverse calculation uses the same effective
projection calibration as the bbox generator.
