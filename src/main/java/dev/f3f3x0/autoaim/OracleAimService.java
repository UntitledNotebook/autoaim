package dev.f3f3x0.autoaim;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Optional;

final class OracleAimService {
    private final TargetTracker tracker = new TargetTracker("autoaim.oracle.tracker");
    private final AimController controller = new AimController();
    private final ShotAccuracyTracker shotAccuracy;
    private final boolean autoRelease = AutoAimProperties.booleanValue("autoaim.oracle.autoRelease", false);

    OracleAimService(ShotAccuracyTracker shotAccuracy) {
        this.shotAccuracy = shotAccuracy;
    }

    void reset() {
        tracker.reset();
    }

    void tick(MinecraftClient client, DatasetSession session, long clientTick, String targetName) {
        ClientPlayerEntity player = client.player;
        if (player == null || client.world == null) {
            return;
        }

        long worldTick = client.world.getTime();
        long nanoTime = System.nanoTime();
        BowState bow = BowState.from(player);
        TargetObservation sample = null;
        TrackedTarget tracked = tracker.currentTarget();
        ControllerResult result;

        Optional<Entity> target = findOracleTarget(client, targetName);
        if (target.isEmpty()) {
            result = ControllerResult.skipped("no_target");
        } else if (!(target.get() instanceof PlayerEntity)) {
            result = ControllerResult.skipped("target_not_player");
        } else {
            sample = TargetObservation.fromEntity(target.get(), clientTick, worldTick, nanoTime);
            tracked = tracker.add(sample);
            result = controller.update(client, tracked, bow, worldTick, autoRelease);
        }

        writeOracleAimLog(session, clientTick, worldTick, nanoTime, sample, tracked, bow, result);
        if (result.applied() && result.solution().valid()) {
            shotAccuracy.recordAimContext(ShotAimContext.from(
                    client,
                    AimMode.ORACLE,
                    clientTick,
                    worldTick,
                    nanoTime,
                    targetName,
                    sample,
                    tracked,
                    bow,
                    result,
                    autoRelease,
                    null
            ));
        }
    }

    private static Optional<Entity> findOracleTarget(MinecraftClient client, String targetName) {
        if (targetName != null && !targetName.isBlank()) {
            Optional<Entity> named = EntityFinder.byName(client, targetName);
            if (named.isPresent()) {
                return named;
            }
        }
        return EntityFinder.nearestOtherPlayer(client);
    }

    private static void writeOracleAimLog(DatasetSession session,
                                          long clientTick,
                                          long worldTick,
                                          long nanoTime,
                                          TargetObservation sample,
                                          TrackedTarget tracked,
                                          BowState bow,
                                          ControllerResult result) {
        if (session == null) {
            return;
        }

        String json = "{"
                + "\"schema_version\":\"autoaim_oracle_v0\","
                + "\"client_tick\":" + clientTick + ","
                + "\"world_tick\":" + worldTick + ","
                + "\"nano_time\":" + nanoTime + ","
                + "\"oracle_enabled\":true,"
                + "\"sample\":" + (sample == null ? "null" : sample.toJson()) + ","
                + "\"line\":" + (tracked == null ? "null" : tracked.toJson(worldTick)) + ","
                + "\"bow\":" + bow.toJson() + ","
                + "\"solution\":" + result.solution().toJson() + ","
                + "\"applied\":" + result.applied() + ","
                + "\"status\":\"" + AutoAimJson.escape(result.status()) + "\""
                + "}";
        try {
            session.writeOracleAim(json);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
