package dev.f3f3x0.autoaim;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.texture.NativeImage;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

final class CvAimService {
    private final CvAimConfig config = CvAimConfig.fromSystemProperties();
    private final FrameCaptureService captureService;
    private final CvDetectorSocket detector = new CvDetectorSocket(config);
    private final CvTargetEstimator estimator = new CvTargetEstimator(config);
    private final TargetTracker tracker = new TargetTracker("autoaim.cv.tracker");
    private final AimController controller = new AimController();
    private final ShotAccuracyTracker shotAccuracy;
    private final Map<String, CvFrameContext> pendingFrames = new ConcurrentHashMap<>();
    private final AtomicBoolean detectorBusy = new AtomicBoolean(false);
    private final AtomicReference<CvDetectionResult> latestResult = new AtomicReference<>();
    private final AtomicReference<String> failure = new AtomicReference<>();
    private ExecutorService executor;
    private long lastObservationWorldTick = Long.MIN_VALUE;
    private ShotAimContext.DetectorSummary latestDetectorSummary;

    CvAimService(FrameCaptureService captureService, ShotAccuracyTracker shotAccuracy) {
        this.captureService = captureService;
        this.shotAccuracy = shotAccuracy;
    }

    boolean enable(MinecraftClient client, StatusSender statusSender) {
        try {
            detector.connect();
        } catch (IOException e) {
            statusSender.send(client, "autoaim cv detector unavailable at "
                    + config.host() + ":" + config.port() + " (" + e.getMessage() + ")");
            return false;
        }
        if (executor == null || executor.isShutdown()) {
            executor = Executors.newSingleThreadExecutor(new CvThreadFactory());
        }
        reset();
        statusSender.send(client, "autoaim cv aim enabled");
        return true;
    }

    void disable() {
        reset();
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
        try {
            detector.close();
        } catch (IOException ignored) {
            // Disabling CV aim should not make the client noisy.
        }
    }

    void reset() {
        tracker.reset();
        pendingFrames.clear();
        detectorBusy.set(false);
        latestResult.set(null);
        failure.set(null);
        lastObservationWorldTick = Long.MIN_VALUE;
        latestDetectorSummary = null;
    }

    boolean tick(MinecraftClient client,
                 DatasetSession session,
                 long clientTick,
                 StatusSender statusSender) {
        String detectorFailure = failure.getAndSet(null);
        if (detectorFailure != null) {
            statusSender.send(client, "autoaim cv detector stopped: " + detectorFailure);
            disable();
            return false;
        }
        if (client.player == null || client.world == null) {
            return true;
        }

        processLatestResult(client, session);
        runAimTick(client, session, clientTick);
        if (clientTick % config.captureEveryTicks() == 0) {
            requestLiveFrame();
        }
        return true;
    }

    private void requestLiveFrame() {
        if (!detectorBusy.compareAndSet(false, true)) {
            return;
        }
        boolean accepted = captureService.requestCapture("cv_live", this::submitFrame);
        if (!accepted) {
            detectorBusy.set(false);
        }
    }

    private void submitFrame(NativeImage image, StateSnapshot state, String reason) {
        CvFrameContext context = new CvFrameContext(state, image.getWidth(), image.getHeight());
        byte[] rgb = rgbBytes(image);
        pendingFrames.put(state.frameId(), context);
        ExecutorService currentExecutor = executor;
        if (currentExecutor == null || currentExecutor.isShutdown()) {
            detectorBusy.set(false);
            return;
        }
        currentExecutor.submit(() -> {
            try {
                latestResult.set(detector.sendAndReceive(context, rgb));
            } catch (IOException e) {
                failure.compareAndSet(null, e.getMessage());
            } finally {
                detectorBusy.set(false);
            }
        });
    }

    private void processLatestResult(MinecraftClient client, DatasetSession session) {
        CvDetectionResult result = latestResult.getAndSet(null);
        if (result == null) {
            return;
        }

        CvFrameContext context = pendingFrames.remove(result.frameId());
        if (context == null) {
            writeCvLog(session, client, result, null, null, ControllerResult.skipped("unknown_frame_id"));
            return;
        }

        long currentWorldTick = client.world == null ? context.state().worldTick() : client.world.getTime();
        long ageTicks = Math.max(0L, currentWorldTick - context.state().worldTick());
        if (ageTicks > config.maxResultAgeTicks()) {
            writeCvLog(session, client, result, context, null, ControllerResult.skipped("stale_detection"));
            return;
        }

        Optional<CvDetectionBox> box = result.bestBox();
        if (box.isEmpty()) {
            writeCvLog(session, client, result, context, null, ControllerResult.skipped("no_detection_box"));
            return;
        }
        if (box.get().confidence() < config.minConfidence()) {
            writeCvLog(session, client, result, context, null, ControllerResult.skipped("low_confidence_detection"));
            return;
        }

        CvDetectionBox clampedBox = box.get().clamped(context.width(), context.height());
        if (clampedBox.width() <= 1.0 || clampedBox.height() <= 1.0) {
            writeCvLog(session, client, result, context, null, ControllerResult.skipped("invalid_detection_box"));
            return;
        }

        Optional<TargetObservation> observation = estimator.estimate(context, clampedBox, System.nanoTime());
        if (observation.isEmpty()) {
            writeCvLog(session, client, result, context, null, ControllerResult.skipped("position_estimate_failed"));
            return;
        }

        lastObservationWorldTick = observation.get().worldTick();
        TrackedTarget tracked = tracker.add(observation.get());
        latestDetectorSummary = detectorSummary(client, result, context, clampedBox, observation.get(),
                tracked == null || !tracked.fitted() ? "cv_observation_added" : "cv_track_updated");
        writeCvLog(session, client, result, context, observation.get(), ControllerResult.skipped(
                tracked == null || !tracked.fitted() ? "cv_observation_added" : "cv_track_updated"));
    }

    private void runAimTick(MinecraftClient client, DatasetSession session, long clientTick) {
        ClientPlayerEntity player = client.player;
        if (player == null || client.world == null) {
            return;
        }

        long worldTick = client.world.getTime();
        BowState bow = BowState.from(player);
        TrackedTarget tracked = tracker.currentTarget();
        ControllerResult result;
        if (tracked == null) {
            result = ControllerResult.skipped("no_cv_track");
        } else if (worldTick - lastObservationWorldTick > config.maxResultAgeTicks()) {
            result = ControllerResult.skipped("cv_track_stale");
        } else if (!tracked.fitted()) {
            result = ControllerResult.skipped("cv_track_unfitted");
        } else {
            result = controller.update(client, tracked, bow, worldTick, config.autoRelease());
        }

        String json = "{"
                + "\"schema_version\":\"autoaim_cv_aim_v0\","
                + "\"client_tick\":" + clientTick + ","
                + "\"world_tick\":" + worldTick + ","
                + "\"event\":\"aim_tick\","
                + "\"track\":" + (tracked == null ? "null" : tracked.toJson(worldTick)) + ","
                + "\"bow\":" + bow.toJson() + ","
                + "\"solution\":" + result.solution().toJson() + ","
                + "\"applied\":" + result.applied() + ","
                + "\"status\":\"" + AutoAimJson.escape(result.status()) + "\""
                + "}";
        writeCvJson(session, json);
        if (result.applied() && result.solution().valid()) {
            shotAccuracy.recordAimContext(ShotAimContext.from(
                    client,
                    AimMode.CV,
                    clientTick,
                    worldTick,
                    System.nanoTime(),
                    PlayerDatasetScenario.targetName(),
                    tracked == null ? null : tracked.latestSample(),
                    tracked,
                    bow,
                    result,
                    config.autoRelease(),
                    latestDetectorSummary
            ));
        }
    }

    private static ShotAimContext.DetectorSummary detectorSummary(MinecraftClient client,
                                                                  CvDetectionResult result,
                                                                  CvFrameContext context,
                                                                  CvDetectionBox box,
                                                                  TargetObservation observation,
                                                                  String status) {
        long currentWorldTick = client.world == null ? -1L : client.world.getTime();
        long captureWorldTick = context == null ? result.worldTick() : context.state().worldTick();
        long latencyTicks = currentWorldTick < 0 || captureWorldTick < 0 ? -1L : currentWorldTick - captureWorldTick;
        long latencyNs = context == null ? -1L : System.nanoTime() - context.state().nanoTime();
        return new ShotAimContext.DetectorSummary(
                result.frameId(),
                result.clientTick(),
                result.worldTick(),
                currentWorldTick,
                latencyTicks,
                latencyNs,
                result.inferenceMs(),
                box,
                observation,
                status
        );
    }

    private void writeCvLog(DatasetSession session,
                            MinecraftClient client,
                            CvDetectionResult result,
                            CvFrameContext context,
                            TargetObservation observation,
                            ControllerResult status) {
        long currentWorldTick = client.world == null ? -1L : client.world.getTime();
        long captureWorldTick = context == null ? result.worldTick() : context.state().worldTick();
        long latencyTicks = currentWorldTick < 0 || captureWorldTick < 0 ? -1L : currentWorldTick - captureWorldTick;
        long latencyNs = context == null ? -1L : System.nanoTime() - context.state().nanoTime();
        String json = "{"
                + "\"schema_version\":\"autoaim_cv_aim_v0\","
                + "\"event\":\"detector_result\","
                + "\"frame_id\":\"" + AutoAimJson.escape(result.frameId()) + "\","
                + "\"client_tick\":" + result.clientTick() + ","
                + "\"world_tick\":" + result.worldTick() + ","
                + "\"current_world_tick\":" + currentWorldTick + ","
                + "\"latency_ticks\":" + latencyTicks + ","
                + "\"latency_ns\":" + latencyNs + ","
                + "\"inference_ms\":" + AutoAimJson.format(result.inferenceMs()) + ","
                + "\"box\":" + result.bestBox().map(CvDetectionBox::toJson).orElse("null") + ","
                + "\"observation\":" + (observation == null ? "null" : observation.toJson()) + ","
                + "\"status\":\"" + AutoAimJson.escape(status.status()) + "\""
                + "}";
        writeCvJson(session, json);
    }

    private void writeCvJson(DatasetSession session, String json) {
        if (session == null) {
            return;
        }
        try {
            session.writeCvAim(json);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static byte[] rgbBytes(NativeImage image) {
        int width = image.getWidth();
        int height = image.getHeight();
        byte[] rgb = new byte[width * height * 3];
        int index = 0;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int argb = image.getColorArgb(x, y);
                rgb[index++] = (byte) ((argb >> 16) & 0xFF);
                rgb[index++] = (byte) ((argb >> 8) & 0xFF);
                rgb[index++] = (byte) (argb & 0xFF);
            }
        }
        return rgb;
    }

    @FunctionalInterface
    interface StatusSender {
        void send(MinecraftClient client, String message);
    }

    private static final class CvThreadFactory implements ThreadFactory {
        @Override
        public Thread newThread(Runnable runnable) {
            Thread thread = new Thread(runnable, "autoaim-cv-detector");
            thread.setDaemon(true);
            return thread;
        }
    }
}
