package dev.f3f3x0.autoaim;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

record ShotAimContext(
        AimMode mode,
        long clientTick,
        long worldTick,
        long nanoTime,
        String targetUuid,
        String targetName,
        String configuredTargetName,
        Vec3d playerPos,
        Vec3d playerEye,
        Vec3d aimTargetPos,
        Vec3d aimTargetEye,
        Box aimTargetBox,
        BowState bow,
        AimSolution solution,
        TrackedTarget track,
        String aimStatus,
        boolean autoReleaseConfigured,
        DetectorSummary detector
) {
    static ShotAimContext from(MinecraftClient client,
                               AimMode mode,
                               long clientTick,
                               long worldTick,
                               long nanoTime,
                               String configuredTargetName,
                               TargetObservation sample,
                               TrackedTarget track,
                               BowState bow,
                               ControllerResult result,
                               boolean autoReleaseConfigured,
                               DetectorSummary detector) {
        ClientPlayerEntity player = client.player;
        TargetObservation latest = sample != null ? sample : track == null ? null : track.latestSample();
        Vec3d playerPos = player == null ? Vec3d.ZERO : new Vec3d(player.getX(), player.getY(), player.getZ());
        Vec3d playerEye = player == null ? Vec3d.ZERO : player.getEyePos();
        Vec3d targetPos = latest == null ? Vec3d.ZERO
                : track == null ? latest.pos() : track.positionAt(worldTick);
        Vec3d targetEye = latest == null ? Vec3d.ZERO
                : track == null ? latest.eyePos() : track.eyeAt(worldTick);
        Box targetBox = latest == null ? new Box(Vec3d.ZERO, Vec3d.ZERO)
                : track == null ? latest.box() : track.aabbAt(worldTick);
        String targetUuid = latest == null ? "" : latest.uuid();
        String targetName = latest == null ? configuredTargetName : latest.name();
        if ((targetName == null || targetName.isBlank()) && configuredTargetName != null) {
            targetName = configuredTargetName;
        }

        return new ShotAimContext(
                mode,
                clientTick,
                worldTick,
                nanoTime,
                targetUuid,
                targetName == null ? "" : targetName,
                configuredTargetName == null ? "" : configuredTargetName,
                playerPos,
                playerEye,
                targetPos,
                targetEye,
                targetBox,
                bow,
                result.solution(),
                track,
                result.status(),
                autoReleaseConfigured,
                detector
        );
    }

    String releaseSource() {
        return "aim_applied_release_requested".equals(aimStatus) ? "auto" : "manual";
    }

    record DetectorSummary(
            String frameId,
            long clientTick,
            long worldTick,
            long currentWorldTick,
            long latencyTicks,
            long latencyNs,
            double inferenceMs,
            CvDetectionBox box,
            TargetObservation observation,
            String status
    ) {
        String toJson(long releaseWorldTick) {
            long observationAgeTicks = observation == null ? -1L : releaseWorldTick - observation.worldTick();
            return "{"
                    + "\"frame_id\":\"" + AutoAimJson.escape(frameId) + "\","
                    + "\"client_tick\":" + clientTick + ","
                    + "\"world_tick\":" + worldTick + ","
                    + "\"current_world_tick\":" + currentWorldTick + ","
                    + "\"latency_ticks\":" + latencyTicks + ","
                    + "\"latency_ns\":" + latencyNs + ","
                    + "\"inference_ms\":" + AutoAimJson.format(inferenceMs) + ","
                    + "\"observation_age_ticks\":" + observationAgeTicks + ","
                    + "\"box\":" + (box == null ? "null" : box.toJson()) + ","
                    + "\"status\":\"" + AutoAimJson.escape(status) + "\""
                    + "}";
        }
    }
}
