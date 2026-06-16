# Fabric-Based Minecraft Archery Auto-Aim Assistant

**Detailed Engineering Plan for a Local-Laptop Computer Vision Final Project**

Fabric client mod, Minecraft framebuffer capture, known camera/player state, and controlled local evaluation

Project direction: Option 2 open-ended CV project

Compiled June 16, 2026

> **Scope and safety boundary.** This plan is for a private local Minecraft environment on the project laptop. The deliverable should be framed as an educational computer-vision, tracking, and projectile-physics demonstration. It should not be tested on public multiplayer servers, distributed as a competitive cheat, or designed to bypass anti-cheat systems.

> **Chosen implementation constraints.** The system uses a Fabric client mod; all experiments run locally; images are captured from Minecraft's screenshot/framebuffer path, not from a webcam or operating-system screen recording; camera pose, FOV/projection, current player position, facing direction, bow state, and oracle target state can be read from the local game for labeling, calibration, and evaluation.

## Executive Summary

This project builds a local Fabric-based Minecraft archery assistant. The assistant observes rendered Minecraft frames, detects a moving player target, estimates the target's 3D position and constant velocity, computes a drag-aware bow-arrow interception solution, rotates the local reticle to the computed yaw/pitch, and releases the bow at a scheduled tick. The intended target is a scripted local player or fake-player entity moving along a straight line at constant speed.

The project fits an open-ended computer vision project because its core pipeline is visual: rendered frame $\rightarrow$ player detection $\rightarrow$ 3D localization $\rightarrow$ temporal tracking $\rightarrow$ predictive aiming. The local game APIs are not used to skip the CV task; they are used to provide exact camera geometry, automatic labels, and evaluation ground truth. This avoids the hardest non-CV noise sources from the earlier plan, especially camera calibration uncertainty and external screen-capture distortion.

### Final pipeline

**Final pipeline architecture**

```mermaid
flowchart LR
  MC[Minecraft Fabric local client] --> CAP[Framebuffer capture<br/>NativeImage / PNG]
  CAP --> DET[Player detector<br/>body/head boxes]
  DET --> EST[3D estimator<br/>known camera pose]
  EST --> TRK[Constant-velocity tracker]
  TRK --> SOL[Arrow intercept solver<br/>drag + gravity]
  SOL --> CTRL[Yaw/pitch + bow release controller]
  CTRL --> MC
  STATE[Known game state<br/>camera, self pose, bow, oracle target] --> EST
  STATE --> SOL
  STATE --> LAB[Auto labels<br/>projected target AABB]
  LAB --> DET
  SOL --> EVAL[Logger and evaluation<br/>hit rate, miss distance]
  TRK --> EVAL
  DET --> EVAL
```

*Figure: Local end-to-end architecture. The exact game state is used for geometry, labels, and evaluation; the main CV mode still derives target observations from framebuffer frames.*

### Main deliverables

| **Deliverable** | **Concrete output** |
| --- | --- |
| Fabric local mod | Keybinds, tick loop, framebuffer capture, state logger, target script controller, overlay, yaw/pitch control, bow draw/release controller. |
| Autolabeled dataset | Framebuffer images with JSONL metadata and YOLO-format labels from projected target AABB/body/head regions. |
| Detector | Lightweight player-body detector, optional head detector, AP/FPS benchmark, qualitative failure cases. |
| 3D estimator and tracker | BBox-height depth and/or ground-plane ray intersection, least-squares velocity fit, Kalman filter, position/velocity error report. |
| Projectile solver | Drag-aware Minecraft arrow solver, no-drag baseline, bow-speed calibration, hitbox segment-intersection validator. |
| Final evaluation | Experiment grid over distance, speed, direction, FOV, and background; metrics include hit rate, miss distance, latency, and runtime. |

## Course Fit and Polished Problem Statement

The course proposal allows a self-designed project if it is related to computer vision or visual learning. Its suggested examples include game-screen capture, in-game head detection, and an auto-aim reticle for educational/demonstration purposes. The proposal asks for a problem statement, related work, methodology, evaluation plan, and week-by-week milestones [courseproposal].

### Problem statement

**Goal.** Build and evaluate a Fabric-based local Minecraft archery assistant that can hit a scripted moving player target. The target moves in a constant direction at constant speed. The assistant captures the Minecraft framebuffer, detects the target, estimates its 3D state, predicts an interception point, computes the correct bow yaw/pitch and release tick, and fires an arrow.

**Why it is interesting.** The project joins four technical components that are normally taught separately:
- real-time object detection in rendered game frames;
- camera geometry and 2D-to-3D target state estimation;
- temporal state estimation under a constant-velocity model;
- projectile interception with discrete-time drag and gravity.

Unlike a purely qualitative demo, Minecraft gives exact local ground truth, so each module can be evaluated quantitatively.

### Scope decisions based on your chosen direction

| **Decision** | **Plan consequence** |
| --- | --- |
| Use Fabric | All game extraction and control are implemented in the client mod. Avoid OS-level mouse automation and avoid external screen capture. |
| Use local laptop only | Use one reproducible local world. Keep detector small. Use asynchronous inference. Store logs locally. |
| Use framebuffer capture | Training and inference images come from the exact rendered framebuffer. No lens distortion, no monitor geometry, no camera calibration with a webcam. |
| Known camera/player parameters | Use exact camera pose, view/projection matrix, player eye position, yaw, pitch, FOV, and bow state. This makes image-to-world conversion and evaluation reliable. |
| Target state can be read | Use target oracle state for labels, calibration, and oracle baseline. Do not use it in the final CV mode except for evaluation. |
| Constant direction/speed target | Use a line fit/Kalman model and report velocity error directly against scripted ground truth. |

## Local Fabric Environment

### Version pinning

Use one fixed Minecraft/Fabric/Yarn version for the entire project. The API references in this plan point to Fabric/Yarn 1.21.11 examples because current Yarn documentation exposes the relevant methods: `ScreenshotRecorder.takeScreenshot`, entity position/velocity/bounding-box access, bow pull progress, and interaction manager item-use methods [fabric_keymappings, yarn_screenshot, yarn_entity, yarn_bow, yarn_interaction]. If you choose another version, verify method names in your generated sources.

| **Item** | **Recommendation** |
| --- | --- |
| Minecraft version | Pin one version, e.g. 1.21.11 if compatible with your laptop and target-generation utilities. |
| Fabric Loader/API | Use versions matched to the chosen Minecraft version. Do not mix versions from different Minecraft releases. |
| Yarn mappings | Use the exact mapping version in Gradle and in all code snippets. Regenerate sources after changing mappings. |
| Java | Use the Java version required by your selected Minecraft/Fabric version. |
| IDE | IntelliJ IDEA or VS Code with Gradle; commit Gradle wrapper files. |
| Python/ML | Python 3.10+ environment for detector training/inference, ONNX export, analysis notebooks. |

### Suggested repository layout

**Repository layout.**

```bash
cv-minecraft-autoaim/
  fabric-mod/
    build.gradle
    gradle.properties
    settings.gradle
    src/main/java/<group>/autoaim/
      AutoAimClient.java
      config/AutoAimConfig.java
      capture/FrameCaptureService.java
      game/StateSampler.java
      game/TargetScriptController.java
      game/BowController.java
      game/ArrowTrajectoryLogger.java
      cv/DetectionBridge.java
      cv/CameraModel.java
      cv/TargetStateEstimator.java
      tracking/ConstantVelocityTracker.java
      solver/ArrowInterceptSolver.java
      solver/HitboxIntersection.java
      render/OverlayRenderer.java
      log/ExperimentLogger.java
    src/main/resources/fabric.mod.json
  detector/
    train.py
    infer_server.py
    export_onnx.py
    datasets.yaml
  analysis/
    evaluate_detection.py
    evaluate_3d.py
    evaluate_hits.py
    make_figures.py
  data/
    sessions/
    splits/
  report/
    proposal.pdf
    final_report.pdf
```

## Fabric Mod Architecture

### Client tick loop and key mappings

Fabric's client key mapping documentation shows how to register client-side keys and react to them through client tick events [fabric_keymappings]. This is the right structure for toggling capture, oracle aiming, CV aiming, target scripting, and overlays.

**Conceptual client initializer.**

```java
public final class AutoAimClient implements ClientModInitializer {
    private final StateSampler sampler = new StateSampler();
    private final FrameCaptureService capture = new FrameCaptureService();
    private final DetectionBridge detector = new DetectionBridge();
    private final TargetStateEstimator estimator = new TargetStateEstimator();
    private final ArrowInterceptSolver solver = new ArrowInterceptSolver();
    private final BowController bow = new BowController();
    private final ExperimentLogger logger = new ExperimentLogger();

    @Override
    public void onInitializeClient() {
        registerKeybinds();
        ClientTickEvents.END_CLIENT_TICK.register(client -> onClientTick(client));
    }

    private void onClientTick(MinecraftClient client) {
        if (client.player == null || client.world == null) return;

        GameState state = sampler.sample(client);
        handleKeyToggles(client);

        if (targetScriptEnabled) {
            targetScriptController.update(client, state.tick);
        }

        if (captureEnabled || cvAimEnabled) {
            capture.request(client, state, frame -> detector.submit(frame));
        }

        DetectionResult det = detector.getLatestForTick(state.tick);
        EstimatedTarget cvTarget = estimator.update(state, det);

        AimSolution solution = null;
        if (oracleAimEnabled) {
            solution = solver.solve(state, state.oracleTarget);
        } else if (cvAimEnabled && cvTarget.isValid()) {
            solution = solver.solve(state, cvTarget);
        }

        if (solution != null && solution.isSafeToFire()) {
            bow.apply(client, state, solution);
        }

        logger.writeTick(state, det, cvTarget, solution);
    }
}
```

### Recommended keybinds

| **Key** | **Flag** | **Behavior** |
| --- | --- | --- |
| K | `captureEnabled` | Capture framebuffer frames and write frame/metadata pairs. |
| O | `oracleAimEnabled` | Use exact target state for aiming and shooting; validates solver and controller. |
| C | `cvAimEnabled` | Use detector/tracker target state; final CV mode. |
| P | `targetScriptEnabled` | Start/stop scripted constant-velocity target movement. |
| L | `overlayEnabled` | Draw detector boxes, projected target AABB, predicted path, and intercept point. |
| R | `recordTrial` | Reset trial logs and run the next configured condition. |

### State sampler

Yarn's `Entity` API exposes methods for bounding boxes, camera position vectors, yaw/pitch, position, and rotation setters [yarn_entity]. The sampler should collect more data than the first implementation needs, because debug logs are the fastest way to find projection, latency, and physics errors.

**State sampler outline.**

```java
GameState sample(MinecraftClient client) {
    ClientWorld world = client.world;
    ClientPlayerEntity self = client.player;

    GameState s = new GameState();
    s.tick = world.getTime();
    s.nanoTime = System.nanoTime();
    s.imageWidth = client.getWindow().getFramebufferWidth();
    s.imageHeight = client.getWindow().getFramebufferHeight();

    s.self.pos = self.getPos();
    s.self.eye = self.getCameraPosVec(1.0f);     // or getEyePos if preferred
    s.self.velocity = self.getVelocity();
    s.self.yawDeg = self.getYaw();
    s.self.pitchDeg = self.getPitch();
    s.camera = readCameraAndProjection(client);
    s.bow = BowState.fromPlayer(self);

    Entity target = findTarget(world, self);
    if (target != null) {
        s.oracleTarget.id = target.getUuid();
        s.oracleTarget.pos = target.getPos();
        s.oracleTarget.velocity = target.getVelocity();
        s.oracleTarget.aabb = target.getBoundingBox();
        s.oracleTarget.yawDeg = target.getYaw();
        s.oracleTarget.pitchDeg = target.getPitch();
    }
    return s;
}
```

### Module interfaces

Define small immutable packet classes. This is more important than it looks: tick synchronization bugs become obvious when every object carries `tick`, `timestamp`, and `source`.

**Minimal data interfaces.**

```java
record FramePacket(
    long tick,
    long nanoTime,
    int width,
    int height,
    byte[] rgbBytes,
    GameState stateSnapshot
) {}

record DetectionResult(
    long tick,
    List<DetectionBox> boxes,
    double inferenceMs
) {}

record EstimatedTarget(
    boolean valid,
    long tick,
    Vec3d position,
    Vec3d velocity,
    Box predictedAabb,
    double confidence,
    String mode
) {}

record AimSolution(
    boolean valid,
    double yawDeg,
    double pitchDeg,
    int flightTicks,
    int recommendedReleaseUseTicks,
    Vec3d initialVelocity,
    double predictedMargin,
    String failureReason
) {}
```

## Framebuffer Capture and Dataset Logging

### Why framebuffer capture is the correct choice

Minecraft framebuffer capture is the simplest and most accurate image source for this project. It eliminates external-camera distortion, screen glare, display scaling, and window-border ambiguity. The saved pixels are exactly what the detector sees. Yarn's `ScreenshotRecorder` exposes screenshot methods that accept a `Framebuffer` and return/save a `NativeImage`, including `takeScreenshot(Framebuffer, Consumer<NativeImage>)` [yarn_screenshot]. Use this API path first, then optimize if it is too slow.

**Framebuffer capture outline.**

```java
public void request(MinecraftClient client,
                    GameState state,
                    Consumer<FramePacket> callback) {
    Framebuffer fb = client.getFramebuffer();

    ScreenshotRecorder.takeScreenshot(fb, nativeImage -> {
        byte[] rgb = convertNativeImageToRgb(nativeImage);
        FramePacket packet = new FramePacket(
            state.tick,
            state.nanoTime,
            nativeImage.getWidth(),
            nativeImage.getHeight(),
            rgb,
            state
        );
        callback.accept(packet);
    });
}
```

### Timing policy

Minecraft physics updates at ticks; rendering may occur at a different frame rate. Treat the tick as the canonical time base. A frame should be associated with the most recent sampled game state, and a detector result should not be used if it is stale.

- **Dataset mode:** Save a frame every tick if I/O allows. If disk writes stall the game, save at 5-10 Hz and still log every tick in JSONL.
- **Real-time mode:** Keep only the latest frame in memory. The detector runs asynchronously and returns a result tagged with the source tick.
- **Staleness rule:** Discard a detection if \(t_{current}-t_{det}>2\) ticks during shooting.
- **Fixed window:** Start with a fixed framebuffer size, e.g. 1280\(\times\)720 or 1600\(\times\)900. Add FOV/resolution variation only after baseline correctness.

### Dataset directory structure

**Recommended data directory layout.**

```bash
data/
  sessions/
    2026_05_18_superflat_lateral_d20_s010/
      config.json
      metadata.jsonl
      arrows.jsonl
      trials.csv
      frames/
        tick_000000.png
        tick_000001.png
      labels_yolo/
        tick_000000.txt
        tick_000001.txt
      detections/
        tick_000000.json
  splits/
    train.txt
    val.txt
    test.txt
```

### Metadata schema

Every frame must have one metadata record. This schema is also the backbone of final evaluation.

**Per-frame JSONL schema.**

```json
{
  "session_id": "superflat_lateral_d20_s010",
  "tick": 1234,
  "time_ns": 983441223300,
  "frame_path": "frames/tick_001234.png",
  "image": {"width": 1280, "height": 720},
  "camera": {
    "eye_pos": [12.50, 65.62, -4.20],
    "yaw_deg": -32.0,
    "pitch_deg": -4.5,
    "fov_deg": 70.0,
    "projection_matrix": [/* optional exact matrix */],
    "view_matrix": [/* optional exact matrix */]
  },
  "self": {
    "pos": [12.50, 64.00, -4.20],
    "velocity": [0.0, 0.0, 0.0],
    "selected_item": "minecraft:bow",
    "bow_use_ticks": 18,
    "bow_pull_progress": 0.94
  },
  "target_oracle": {
    "uuid": "...",
    "pos": [30.00, 64.00, 10.00],
    "velocity": [0.10, 0.00, 0.00],
    "aabb_min": [29.70, 64.00, 9.70],
    "aabb_max": [30.30, 65.80, 10.30]
  },
  "label_2d": {
    "body_bbox_xyxy": [650, 260, 700, 405],
    "head_bbox_xyxy": [662, 258, 688, 286],
    "visible": true
  },
  "trial": {
    "distance_blocks": 20,
    "speed_blocks_per_tick": 0.10,
    "motion_type": "lateral"
  }
}
```

## Local Target Generation

### Target requirements

The target should look like a Minecraft player and should move predictably. The simplest mathematical target path is
$$
\bm{p}_{target}(k) = \bm{p}_{start} + k\,\bm{v}_{target},
$$

where \(k\) is the game tick and \(v_{target}\) is a constant velocity in blocks/tick. For an initial local demo, keep \(y\) constant on a superflat world.

### Target implementation options

| **Option** | **Description** | **Use when** |
| --- | --- | --- |
| Fake/puppet player utility | Use a Fabric-compatible fake-player utility and script its motion. | Best one-laptop option if version-compatible. |
| Second local client | Run integrated/LAN server and connect a second local client. | Most faithful player entity but heavier. |
| Custom player-like dummy | Render a humanoid player-model entity under your control. | Good fallback if fake players are incompatible. |
| Armor stand proxy | Armor stand with player head/armor. | Debug-only fallback; weaker visual match. |

### Scripted path controller

A deterministic path controller should reset the target at trial boundaries and enforce constant speed. If controlling a fake player by teleporting each tick, log that this is scripted motion and use the exact assigned position for ground truth. If controlling by velocity, verify the actual target position against the intended path because friction, collision, or network interpolation can alter motion.

**Scripted target path.**

```java
class TargetScriptController {
    Vec3d p0;
    Vec3d v;        // blocks per tick
    int startTick;
    int duration;

    void update(MinecraftClient client, long tick) {
        Entity target = findTarget(client.world, client.player);
        if (target == null) return;

        int k = (int)(tick - startTick);
        if (k < 0 || k > duration) {
            resetTrial(target, tick);
            return;
        }

        Vec3d desired = p0.add(v.multiply(k));
        setTargetPositionForExperiment(target, desired);
    }
}
```

## Automatic 2D Labels by Projection

### Projection principle

Since the mod knows the target AABB and camera projection, it can generate 2D bounding-box labels automatically. This is more reliable than manual labeling and gives exact detection ground truth for every saved frame.

For a world point \(P_w=[X_w,Y_w,Z_w,1]^T\), use the view-projection transform
$$
\bm{p}_{clip}=\bm{P}_{proj}\,\bm{V}_{view}\,\bm{P}_w.
$$

If \(w_{clip}>0\), normalized device coordinates are
$$
\bm{p}_{ndc}=\frac{1}{w_{clip}}[x_{clip},y_{clip},z_{clip}]^T.
$$

Then pixel coordinates are
$$
u = \left(\frac{x_{ndc}+1}{2}\right)W,\qquad
v = \left(1-\frac{y_{ndc}+1}{2}\right)H.
$$

Project the eight AABB corners, clip to the image, and take the min/max visible pixel coordinates. For the first dataset, label one class: `player_body`. Add `player_head` only after the body detector works.

### YOLO label conversion

For a 2D bounding box \((u_1,v_1,u_2,v_2)\), write normalized YOLO labels:
$$
\begin{aligned}
x_c &= \frac{u_1+u_2}{2W}, & y_c &= \frac{v_1+v_2}{2H},\\
w &= \frac{u_2-u_1}{W}, & h &= \frac{v_2-v_1}{H}.
\end{aligned}
$$

**YOLO label example.**

```bash
# class x_center y_center width height
0 0.5273 0.4618 0.0398 0.2014
```

### Label verification

Before training, render overlay images with the projected boxes. Compare against the visible target and, during debugging, Minecraft's F3+B hitbox overlay. The Minecraft Wiki describes hitboxes as visible regions shown by F3+B, which is useful for sanity checking [mc_hitboxes].

## Computer Vision Detector

### Model choice

Use a lightweight YOLO-family object detector. The original YOLO line is appropriate because it formulates detection as direct regression to bounding boxes and class probabilities from full images and is designed for real-time inference [yolo]. The exact implementation can be Ultralytics YOLO, YOLOv5/YOLOv8/YOLO11, or another small detector that exports to ONNX. The report should cite the YOLO paper and then describe the actual implementation used.

### Detector outputs

| **Output** | **Required?** | **Use** |
| --- | --- | --- |
| `player_body` box | Yes | Depth estimate, target center, tracking, release safety. |
| confidence | Yes | Gating false positives and stale tracks. |
| `player_head` box | Optional | Better aim-point selection and debugging. |
| segmentation mask | Stretch | Improves occlusion handling. |
| 2D cuboid/keypoints | Stretch | Enables solvePnP. |

### Dataset generation plan

- Start with superflat world: cleanest geometry and easiest debugging.
- Generate sessions at distances \(5,10,20,30,40,50\) blocks.
- Use speeds \(0,0.05,0.10,0.15,0.20\) blocks/tick.
- Capture lateral, diagonal, approaching, and receding motion.
- Add 3-5 skins or armor states after the initial detector works.
- Hold out entire sessions for validation/test; do not randomly split adjacent frames.

### Training setup

| **Parameter** | **Initial value** | **Reason** |
| --- | --- | --- |
| Input size | 640 or 768 | Good balance for laptop inference and small/far targets. |
| Classes | body, optional head | Keeps labeling and detector simple. |
| Augmentation | mild brightness, scale, blur | Helps map/lighting variation without breaking geometry. |
| Batch size | laptop-limited | Use the largest stable batch. |
| Epochs | 50-150 | Small synthetic/autolabeled datasets converge quickly. |
| Export | ONNX | Easy Python or Java inference bridge. |

### Inference bridge

Use the simplest bridge first. File-based inference is slow but debuggable. A localhost socket or direct ONNX runtime bridge can be added for real-time demonstration.

| **Bridge** | **Description** | **Recommended phase** |
| --- | --- | --- |
| File queue | Fabric saves PNG; Python writes JSON result. | Dataset/debug phase. |
| Local socket | Fabric sends compressed image/raw RGB; Python returns detections. | Real-time prototype. |
| ONNX in Java | Fabric runs ONNX model directly. | Final polish if dependency setup is stable. |
| ONNX in Python | Python keeps session hot and returns latest detections. | Good laptop compromise. |

## Camera Geometry and 3D Estimation

### Known intrinsics/extrinsics

OpenCV's camera model projects camera-frame points using an intrinsic matrix \(K\) with focal lengths and principal point, and its solvePnP documentation formalizes projection from 3D points to 2D pixels using \(K\), rotation, and translation [opencv_pnp, opencv_calib]. For framebuffer capture, lens distortion is zero; the remaining issue is matching Minecraft's projection matrix and coordinate conventions.

For width \(W\), height \(H\), and horizontal/vertical FOV:
$$
f_x = \frac{W}{2\tan(\mathrm{FOV}_x/2)},\qquad
f_y = \frac{H}{2\tan(\mathrm{FOV}_y/2)},\qquad
c_x=\frac{W}{2},\qquad c_y=\frac{H}{2}.
$$

If the exact projection matrix is available from the renderer, log it and use it instead of reconstructing \(K\) from settings.

### Estimator A: bounding-box height depth

Assume the target is a standing player-like body with height \(H_p\approx 1.8\) blocks and width \(W_p\approx 0.6\) blocks. If the detected body has pixel height \(h_{px}\), approximate depth along the camera forward direction as
$$
Z_c \approx \frac{f_y H_p}{h_{px}}.
$$

For a target pixel center \((u_c,v_c)\):
$$
X_c = \frac{(u_c-c_x)Z_c}{f_x},\qquad
Y_c = \frac{(v_c-c_y)Z_c}{f_y}.
$$

Then transform to world coordinates:
$$
\bm{P}_w = \bm{C}_w + \bm{R}_{c\rightarrow w}\,[X_c,Y_c,Z_c]^T.
$$

This estimator is simple, fast, and sufficient for a baseline, but it is sensitive to partial occlusion, pose changes, and inaccurate bounding-box height.

### Estimator B: ground-plane ray intersection

If the target stands on known flat ground, cast a ray through the bottom-center pixel and intersect it with the ground plane \(Y=Y_g\). This often gives better depth than bbox height when the whole body is visible and the floor is known.

$$
\begin{aligned}
\bm{r}_c &= K^{-1}[u_{bottom},v_{bottom},1]^T,\\
\bm{r}_w &= R_{c\rightarrow w}\,\frac{\bm{r}_c}{\|\bm{r}_c\|},\\
\lambda &= \frac{Y_g-C_{w,y}}{r_{w,y}},\\
\bm{P}_{feet} &= \bm{C}_w + \lambda \bm{r}_w.
\end{aligned}
$$

Then use an aim point such as \(\bm{P}_{feet}+[0,1.2,0]^T\).

### Estimator C: cuboid solvePnP

A stretch goal is to detect projected cuboid keypoints and estimate target pose using `cv::solvePnP`. The object model can be the standing player hitbox cuboid:
$$
\mathcal{C}=\{(\pm 0.3,0,\pm 0.3), (\pm 0.3,1.8,\pm 0.3)\}.
$$

This estimator is more geometrically principled but requires reliable 2D correspondences, so it should not block the main project.

### Coordinate-system verification tests

1. Place target exactly in front of self at the same height. Expected pixel \(u\) is near image center.
2. Place target to the player's right. Expected image \(u\) moves in the correct direction.
3. Raise target by two blocks. Expected image \(v\) moves upward.
4. Rotate yaw by 90 degrees and repeat the tests.
5. Compare projected AABB with saved screenshot overlay and F3+B hitbox visualization.

## Constant-Velocity Tracking

### Least-squares line fit

Given estimated 3D positions \(p_i\) at ticks \(t_i\), fit the target line
$$
\bm{p}(t)=\bm{p}_0+\bm{v}t.
$$

The closed-form velocity is
$$
\hat{\bm{v}} = \frac{\sum_i (t_i-\bar{t})(\bm{p}_i-\bar{\bm{p}})}{\sum_i (t_i-\bar{t})^2},
$$

with
$$
\hat{\bm{p}}_0 = \bar{\bm{p}}-\hat{\bm{v}}\bar{t}.
$$

Report \(\|\hat{\bm{v}}-\bm{v}_{oracle}\|\), speed error, and direction angular error.

### Kalman filter

Use a constant-velocity state
$$
\bm{x}=[p_x,p_y,p_z,v_x,v_y,v_z]^T.
$$

With tick interval \(\Delta t\), the transition matrix is
$$
F=\begin{bmatrix}
1&0&0&\Delta t&0&0\\
0&1&0&0&\Delta t&0\\
0&0&1&0&0&\Delta t\\
0&0&0&1&0&0\\
0&0&0&0&1&0\\
0&0&0&0&0&1
\end{bmatrix},
\quad
H=\begin{bmatrix}
1&0&0&0&0&0\\
0&1&0&0&0&0\\
0&0&1&0&0&0
\end{bmatrix}.
$$

SORT demonstrates that simple Kalman filtering with efficient association can be very fast for online tracking [sort]. ByteTrack is useful if the project later expands to multiple players or low-confidence detections [bytetrack].

### Safety gates before shooting

- Require at least 5 valid detections before the first shot.
- Require detector confidence above threshold, initially 0.50.
- Reject 3D jumps inconsistent with the maximum scripted speed.
- Invalidate the track if no valid detection arrives for more than 2-3 ticks.
- Do not fire if the predicted target AABB is outside the image or mostly occluded.

## Minecraft Arrow Physics and Intercept Solver

### Projectile recurrence

Minecraft arrows are affected by drag and gravity. The Minecraft Wiki's arrow mechanics describe per-tick movement in air: the velocity is added to position, velocity is multiplied by 0.99 in air, and 0.05 is subtracted from the vertical velocity; it also gives a closed-form recurrence for arrow position and velocity [mc_arrow]. Restrict the initial experiments to arrows in air, not water/lava.

Let \(r=0.99\), use y-up coordinates, and let \(V_0\) be the arrow velocity at spawn. Then the closed form used by the plan is
$$
\bm{V}(\tau)=r^{\tau}\left(\bm{V}_0+[0,5,0]^T\right)-[0,5,0]^T,
$$

$$
\bm{P}(\tau)=\bm{S}+100(1-r^{\tau})\left(\bm{V}_0+[0,5,0]^T\right)-[0,5\tau,0]^T,
$$

where \(S\) is the spawn position and \(\tau\) is flight time in ticks.

### Candidate flight-time solver

Target prediction with release delay \(\delta\) is
$$
\bm{P}_{target}(\tau)=\bm{P}_{0}+\bm{V}_{target}(\tau+\delta).
$$

For a candidate flight time \(\tau\), solve the required initial velocity:
$$
\bm{V}_{req}(\tau)=\frac{\bm{P}_{target}(\tau)-\bm{S}+[0,5\tau,0]^T}{100(1-0.99^{\tau})}-[0,5,0]^T.
$$

The solver searches \(\tau=1,\ldots,80\) ticks and candidate aim points inside the predicted target hitbox.

**Candidate-time intercept search.**

```python
best = None
for tau in range(1, MAX_FLIGHT_TICKS + 1):
    for aim_offset in hitbox_aim_offsets:
        target_point = target.pos + target.vel * (tau + release_delay) + aim_offset
        v_req = required_velocity_with_drag(arrow_spawn, target_point, tau)
        speed_error = abs(norm(v_req) - bow_speed(current_use_ticks))
        if speed_error > speed_tolerance:
            continue

        yaw, pitch = velocity_to_yaw_pitch(v_req)
        sim = simulate_arrow_and_intersect_aabb(
            arrow_spawn, v_req, target.aabb, target.vel, tau)

        if sim.hit and score(sim, speed_error, tau) < best.score:
            best = AimSolution(tau, v_req, yaw, pitch, sim.margin)
return best
```

### Bow speed and release time

Yarn's `BowItem` exposes `getPullProgress(int useTicks)` and a `shoot` method with speed/divergence parameters [yarn_bow]. Use the API where possible instead of hardcoding a formula. Then calibrate with logged arrow velocities.

Define a measured launch-speed model
$$
v_{bow}(n)=\alpha\cdot \mathrm{pullProgress}(n)+\beta,
$$

where \(n\) is bow use ticks. Fit \(\alpha,\beta\) from logged arrow spawn velocities, or simply use a lookup table \(n\mapsto \|V_0\|\). The release scheduler then chooses
$$
n^*(\tau)=\arg\min_n \left|v_{bow}(n)-\|\bm{V}_{req}(\tau)\|\right|.
$$

Release when the current \(n\) reaches \(n^*\), the aim error is below threshold, and segment-AABB simulation predicts a hit.

### Hitbox intersection

Do not use only a point target. Let the target AABB at tick \(k\) be
$$
\mathrm{AABB}(k)=\mathrm{AABB}_0 + \bm{V}_{target}(k+\delta).
$$

For every simulated arrow step, test the segment \([P(k),P(k+1)]\) against the expanded AABB. Expanding by a small tolerance accounts for arrow radius, discretization, and visual/model mismatch.

**Segment-AABB validation.**

```python
for k in range(0, tau + safety_ticks):
    box_k = target_aabb.translate(target_velocity * (k + release_delay))
    box_k = box_k.expand(arrow_radius + tolerance)
    seg = Segment(arrow_pos[k], arrow_pos[k + 1])
    if segment_intersects_aabb(seg, box_k):
        return HitResult(hit=True, tick=k, margin=intersection_margin(seg, box_k))
return HitResult(hit=False, miss_distance=min_distance_to_aabb_sequence())
```

## Yaw/Pitch Control and Bow Release

### Velocity to rotation

Given \(V_{req}=[v_x,v_y,v_z]^T\), compute
$$
h=\sqrt{v_x^2+v_z^2},
$$

$$
\mathrm{yaw}=-\mathrm{atan2}(v_x,v_z),\qquad
\mathrm{pitch}=-\mathrm{atan2}(v_y,h).
$$

Convert to degrees and verify signs in Minecraft. In Minecraft conventions, negative pitch generally aims upward and positive pitch downward. Use `setYaw` and `setPitch` on the local player entity in the private local demo; Yarn documents these entity rotation methods [yarn_entity].

### Starting and stopping bow use

Yarn's `ClientPlayerInteractionManager` exposes `interactItem(PlayerEntity, Hand)`, which is the correct path to start item use on the client side, while bow stopping/releasing should be implemented with the version-correct stop-using path or key-state path [yarn_interaction]. Verify behavior in your chosen version by logging `bow_use_ticks` and spawned arrow velocity.

**Bow control outline.**

```java
void apply(MinecraftClient client, GameState state, AimSolution sol) {
    ClientPlayerEntity player = client.player;
    if (player == null) return;

    player.setYaw((float) sol.yawDeg());
    player.setPitch((float) sol.pitchDeg());

    if (!state.bow.isDrawing()) {
        startUsingBow(client);       // e.g., interactionManager.interactItem(...)
        return;
    }

    boolean angleOk = absAngleError(player.getYaw(), sol.yawDeg()) < yawThresholdDeg
                   && absAngleError(player.getPitch(), sol.pitchDeg()) < pitchThresholdDeg;
    boolean chargeOk = Math.abs(
        speedModel.speed(state.bow.useTicks()) - sol.initialVelocity().length()
    ) < speedTolerance;
    boolean safe = sol.predictedHit() && state.detectorFresh() && state.trackFresh();

    if (angleOk && chargeOk && safe) {
        releaseBow(client);          // version-correct stop-using/release path
    }
}
```

### Release gates

| **Gate** | **Initial threshold** | **Reason** |
| --- | --- | --- |
| Detector confidence | \(\ge 0.50\) | Prevent false-positive shots. |
| Track age | \(\ge 5\) frames | Need velocity estimate. |
| Yaw error | \(\le 0.3^\circ\)-\(0.5^\circ\) | Prevent release before aim settles. |
| Pitch error | \(\le 0.3^\circ\)-\(0.5^\circ\) | Vertical error dominates long-range misses. |
| Speed error | \(\le \epsilon_v\) | Bow charge must match the candidate solution. |
| Predicted hit | segment-AABB intersection | Solver must predict an actual hitbox hit. |
| Staleness | \(\le 2\) ticks | Avoid firing using outdated detections. |
| Obstacle check | no path collision | Avoid shooting into terrain in non-flat maps. |

## Debugging Order

Implement in the following order. Do not connect every module at once.

1. **Static target, oracle aim, no release.** Set target at known position. Verify yaw/pitch visually and by overlay.
2. **Static target, oracle release.** Fire at stationary target. Compare predicted and logged arrow trajectories.
3. **Moving target, oracle state.** Add constant-velocity target. Tune release delay and arrow model.
4. **CV position, oracle velocity.** Use image-derived 3D target position but exact velocity. Isolate depth/localization error.
5. **CV position and CV velocity.** Use full detector + tracker state. This is the final pipeline.
6. **Harder scenes.** Add distance, speed, diagonal motion, FOV variation, background variation, and partial occlusion.

## Evaluation Plan

### Experiment grid

| **Factor** | **Values** |
| --- | --- |
| Distance | 5, 10, 20, 30, 40, 50 blocks |
| Target speed | 0.00, 0.05, 0.10, 0.15, 0.20 blocks/tick |
| Motion type | lateral, diagonal, approaching, receding |
| Elevation | -2, 0, +2 blocks relative to shooter |
| FOV | 70 and 90 first; add more later if time permits |
| Background | superflat first, then village/forest/occlusion scenes |
| Target appearance | at least 3 skins/armor states |
| Trials per condition | 20-50 arrows for meaningful hit-rate estimates |

### Metrics

| **Module** | **Metric** | **Definition** |
| --- | --- | --- |
| Detection | AP50/AP75 | Average precision of body/head boxes against projected labels. |
| Detection | Center error | Pixel distance between detected box center and oracle projected target center. |
| Detection | False-fire rate | Fraction of releases triggered when detector target is invalid or stale. |
| 3D estimation | Position MAE | Mean 3D error in blocks against oracle target aim point. |
| 3D estimation | Depth MAE | Absolute range/depth error in blocks. |
| Tracking | Velocity error | \(\|\hat{\bm{v}}-\bm{v}_{oracle}\|\) in blocks/tick. |
| Tracking | Direction error | Angle between estimated and oracle velocity vectors in degrees. |
| Solver | Predicted miss distance | Minimum simulated arrow-to-AABB distance before firing. |
| End-to-end | Hit rate | Actual hits divided by valid fired arrows. |
| End-to-end | Actual miss distance | Minimum logged arrow trajectory distance to target AABB for misses. |
| System | Latency | Capture-to-detection, detection-to-solve, solve-to-release timing. |
| System | Runtime | Average and p95 tick cost/FPS. |

### Ablations

| **Experiment** | **Input state** | **Purpose** |
| --- | --- | --- |
| Oracle + drag-aware solver | Exact target pos/vel/AABB | Upper bound; validates physics/control. |
| Oracle + no-drag solver | Exact target pos/vel/AABB | Shows value of Minecraft drag modeling. |
| CV position + oracle velocity | Detector 3D position, exact velocity | Isolates localization error. |
| CV position + LS velocity | Detector positions + line fit | Evaluates simple constant-velocity estimate. |
| CV position + Kalman velocity | Detector positions + Kalman filter | Evaluates temporal filtering. |
| BBox depth vs ground-plane depth | Same detections, different 3D estimator | Tests geometry design choice. |
| Detector input rate | 5 Hz, 10 Hz, 20 Hz | Quantifies latency/accuracy trade-off. |
| Aim point choice | head, torso center, best-margin sample | Determines robust hitbox aiming strategy. |

### Minimum success criteria

- Oracle stationary target hit rate \(\ge 95\%\) at 10-30 blocks.
- Oracle moving target hit rate \(\ge 80\%\) for lateral motion up to 30 blocks and speed \(\le 0.10\) blocks/tick.
- CV moving target hit rate \(\ge 50\%\)-\(70\%\) in the easiest unoccluded conditions, with failure analysis.
- 3D position MAE below 0.5 blocks at 10-30 blocks in superflat unoccluded scenes.
- Velocity direction error below 10 degrees after at least 5 valid frames.
- End-to-end latency stable enough that release-delay compensation remains within 1-2 ticks.

## Timeline and Milestones

| **Week** | **Main goal** | **Concrete deliverables** |
| --- | --- | --- |
| 1 | Fabric infrastructure and oracle logger | Fabric mod builds; keybinds; client tick loop; framebuffer capture; JSONL logging; self/camera/target/bow state sampler; scripted target path; visual label verification. |
| 2 | Dataset and detector | Autolabeled train/val/test sessions; projected YOLO labels; player-body detector trained; AP/FPS benchmark; qualitative detection figures. |
| 3 | 3D estimation and tracking | Camera model; bbox-height estimator; optional ground-plane estimator; least-squares velocity; Kalman tracker; error report vs oracle. |
| 4 | Projectile solver and controller | Drag-aware solver; no-drag baseline; bow-speed calibration; yaw/pitch conversion; hitbox intersection; oracle-mode auto-aim for stationary/moving targets. |
| 5 | Full CV demo and final evaluation | CV mode integrated; experiment grid; ablations; failure analysis; final demo video; report and proposal-ready summary. |

### First-week micro-plan

| **Day** | **Task** | **Pass condition** |
| --- | --- | --- |
| 1 | Create Fabric project and run a hello-world client mod. | Game launches and logs a tick message. |
| 2 | Add keybinds and toggles. | Capture/oracle/CV/target flags appear in log/chat. |
| 3 | Implement `StateSampler`. | JSONL contains tick, position, yaw, pitch, FOV/resolution. |
| 4 | Implement framebuffer capture. | PNG frame saved with matching metadata. |
| 5 | Add fake/local target and constant-velocity script. | Target follows \(p(t)=p_0+vt\). |
| 6 | Project target AABB to labels. | Boxes align visually on screenshots. |
| 7 | Run first dataset session. | At least 500 labeled frames saved. |

## Risk Register

| **Risk** | **Impact** | **Mitigation** |
| --- | --- | --- |
| Framebuffer capture stalls the client | Dropped FPS and timing errors | Use async writer, lower capture rate, in-memory inference for demo, and avoid saving every frame while shooting. |
| Projection signs are wrong | Labels/3D estimates mirrored or vertically wrong | Run cardinal-direction tests and overlay projected AABB on saved screenshots. |
| Fake player utility incompatible | Cannot create player-like local target | Fall back to second local client or custom humanoid dummy. |
| Detector overfits superflat scenes | Poor generalization | Split by session and add held-out maps/skins after baseline works. |
| BBox-depth noisy at long range | Misses due to range error | Use temporal filtering, ground-plane ray intersection, and hitbox-margin aim-point sampling. |
| Bow-speed mismatch | Wrong release angle/tick | Log spawned arrow velocities and calibrate actual speed curve. |
| Release-delay mismatch | Target moves after solution computed | Measure capture-to-release delay and include \(\delta\) in prediction. |
| Projectile divergence/randomness | Occasional misses even with correct solution | Evaluate many trials; report hit rate and miss distribution. |
| Public-server ethics concern | Misinterpretation as cheat | Use private local world only and state boundary in report/demo. |

## Proposal-Ready Condensed Text

This section can be adapted into the required 1-2 page proposal; the rest of this document can serve as the engineering appendix.

### Problem Statement

We propose a local Fabric-based Minecraft archery assistant that detects a moving player from the Minecraft framebuffer, estimates the target position and constant velocity, computes a drag-aware arrow interception solution, and controls the local reticle and bow release to hit the target. The project is interesting because it connects real-time visual detection, camera geometry, temporal tracking, and projectile physics in a fully measurable environment. All experiments run on a local laptop in a private Minecraft world, using exact game state for camera parameters, label generation, baselines, and evaluation.

### Related Work

The vision component builds on real-time object detection methods such as YOLO [yolo]. The tracking component uses constant-velocity filtering inspired by SORT and ByteTrack [sort, bytetrack]. The 3D estimation component follows standard pinhole camera geometry and optional OpenCV solvePnP pose estimation [opencv_pnp]. The engineering side uses Fabric/Yarn APIs for framebuffer capture, entity state, bow state, and local client control [fabric_keymappings, yarn_screenshot, yarn_entity, yarn_bow].

### Methodology

We will implement a Fabric client mod with modules for framebuffer capture, state logging, target scripting, detection, 3D estimation, tracking, projectile solving, and control. The target will be a fake/local player moving along scripted straight-line paths with constant speed. The mod saves framebuffer images and JSON metadata; target AABBs are projected into the image to generate automatic labels. A lightweight detector outputs player body/head boxes. Using known camera pose and FOV/projection, we estimate 3D target position through bbox-height depth or ground-plane ray intersection, then fit target velocity with a least-squares or Kalman constant-velocity tracker. The solver searches candidate arrow flight times, computes the required initial velocity under Minecraft drag/gravity, converts the solution to yaw/pitch, and releases the bow only when the predicted arrow segment intersects the future target AABB.

### Evaluation Plan

Detection will be measured by AP50/AP75 and pixel center error. 3D localization will be measured by position and depth MAE in blocks against oracle target state. Tracking will be measured by velocity magnitude error and direction angular error. End-to-end performance will be measured by hit rate, miss distance to the AABB, release latency, and runtime FPS/tick cost. Ablations will compare oracle state versus CV-estimated state, drag-aware versus no-drag solver, bbox-height versus ground-plane depth, and least-squares versus Kalman tracking.

### Timeline

Week 1: Fabric mod, keybinds, framebuffer capture, state logger, scripted local target. Week 2: autolabeled dataset and trained player detector. Week 3: camera model, 3D estimator, constant-velocity tracker, error evaluation. Week 4: drag-aware arrow solver, bow controller, oracle-mode auto-aim demo. Week 5: full CV-mode demo, ablations, final quantitative report and demo video.

## Final Implementation Checklist

- Fabric mod runs in a clean local instance and versions are locked.
- Framebuffer frames and JSONL metadata share matching tick IDs.
- Projected labels align visually with saved screenshots.
- Detector benchmark includes AP and inference FPS.
- 3D estimator and tracker are evaluated against oracle target state.
- Arrow solver is validated with stationary and moving oracle targets.
- Bow release uses local Fabric game control, not OS mouse automation.
- End-to-end CV mode is evaluated over repeated scripted trials.
- Final report includes ablations, failure examples, latency, hit/miss statistics, and the local-only ethics boundary.

## References

- <a id="courseproposal"></a>**[courseproposal]** Computer Vision Final Project Proposal, Spring 2026. Uploaded course document: Option 2 open-ended project requirements and suggested CV application topics.
- <a id="fabric_keymappings"></a>**[fabric_keymappings]** Fabric Documentation. "Key Mappings." Shows client-side key mappings and reacting through client tick events. https://docs.fabricmc.net/develop/key-mappings
- <a id="yarn_screenshot"></a>**[yarn_screenshot]** FabricMC Yarn API. `net.minecraft.client.util.ScreenshotRecorder`, Yarn 1.21.11+build.1. Documents `takeScreenshot(Framebuffer, Consumer<NativeImage>)` and screenshot methods. https://maven.fabricmc.net/docs/yarn-1.21.11+build.1/net/minecraft/client/util/ScreenshotRecorder.html
- <a id="yarn_entity"></a>**[yarn_entity]** FabricMC Yarn API. `net.minecraft.entity.Entity`, Yarn 1.21.8/1.21.11 API. Relevant methods include position, velocity, bounding box, camera position vector, yaw, pitch, and rotation setters. https://maven.fabricmc.net/docs/yarn-1.21.8+build.1/net/minecraft/entity/Entity.html
- <a id="yarn_bow"></a>**[yarn_bow]** FabricMC Yarn API. `net.minecraft.item.BowItem`, Yarn 1.21.11+build.1. Documents `getPullProgress`, `getMaxUseTime`, `use`, and `shoot` parameters. https://maven.fabricmc.net/docs/yarn-1.21.11+build.1/net/minecraft/item/BowItem.html
- <a id="yarn_interaction"></a>**[yarn_interaction]** FabricMC Yarn API. `net.minecraft.client.network.ClientPlayerInteractionManager`, Yarn 1.21.8+build.1. Documents `interactItem(PlayerEntity, Hand)`. https://maven.fabricmc.net/docs/yarn-1.21.8+build.1/net/minecraft/client/network/ClientPlayerInteractionManager.html
- <a id="opencv_pnp"></a>**[opencv_pnp]** OpenCV Documentation. "Perspective-n-Point (PnP) pose computation." Describes camera matrix, 3D-2D correspondences, and `solvePnP`. https://docs.opencv.org/4.x/d5/d1f/calib3d_solvePnP.html
- <a id="opencv_calib"></a>**[opencv_calib]** OpenCV Documentation. "Camera Calibration." Relevant for intrinsic/extrinsic camera parameters. https://docs.opencv.org/4.x/dc/dbb/tutorial_py_calibration.html
- <a id="yolo"></a>**[yolo]** J. Redmon, S. Divvala, R. Girshick, and A. Farhadi. "You Only Look Once: Unified, Real-Time Object Detection." arXiv:1506.02640, 2015. https://arxiv.org/abs/1506.02640
- <a id="sort"></a>**[sort]** A. Bewley, Z. Ge, L. Ott, F. Ramos, and B. Upcroft. "Simple Online and Realtime Tracking." arXiv:1602.00763, 2016. https://arxiv.org/abs/1602.00763
- <a id="bytetrack"></a>**[bytetrack]** Y. Zhang et al. "ByteTrack: Multi-Object Tracking by Associating Every Detection Box." arXiv:2110.06864, 2021. https://arxiv.org/abs/2110.06864
- <a id="mc_arrow"></a>**[mc_arrow]** Minecraft Wiki. "Arrow," Movement section. Documents arrow drag/gravity recurrence and closed-form formulas. https://minecraft.wiki/rest.php/v1/page/Arrow/html
- <a id="mc_hitboxes"></a>**[mc_hitboxes]** Minecraft Wiki. "Tutorial: Hitboxes." Documents F3+B hitbox visualization. https://minecraft.wiki/w/Tutorial:Hitboxes
