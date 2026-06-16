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
tutorial prompt before quick-play. The default scenario randomly places Carpet
fake player `sparkyrage` off-center on the ground while keeping it inside the
camera's visible region, writes one framebuffer capture, writes a
projected-oracle `label_2d`, and exits.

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
