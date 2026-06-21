package dev.f3f3x0.autoaim;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.projectile.ArrowEntity;
import net.minecraft.entity.projectile.PersistentProjectileEntity;
import net.minecraft.entity.projectile.ProjectileEntity;
import net.minecraft.entity.projectile.SpectralArrowEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

final class ShotAccuracyTracker {
    private static final String SCHEMA_VERSION = "autoaim_shot_v0";
    private static final double HEALTH_EPSILON = 1.0e-4;

    private final boolean enabled = AutoAimProperties.booleanValue("autoaim.shots.enabled", true);
    private final int contextMaxAgeTicks = AutoAimProperties.nonNegativeInt("autoaim.shots.contextMaxAgeTicks", 5);
    private final int maxFlightTicks = AutoAimProperties.positiveInt("autoaim.shots.maxFlightTicks", 100);
    private final Set<Integer> seenArrowIds = new HashSet<>();
    private final Map<Integer, ActiveShot> activeShots = new HashMap<>();
    private Object lastWorld;
    private ShotAimContext latestOracleContext;
    private ShotAimContext latestCvContext;
    private long nextShotIndex = 1L;

    void recordAimContext(ShotAimContext context) {
        if (!enabled || context == null || !context.solution().valid()) {
            return;
        }
        if (context.mode() == AimMode.ORACLE) {
            latestOracleContext = context;
        } else {
            latestCvContext = context;
        }
    }

    void tick(MinecraftClient client, DatasetSession session, long clientTick, String targetName) {
        if (!enabled || session == null || client.player == null || client.world == null) {
            return;
        }
        if (lastWorld != client.world) {
            activeShots.clear();
            seenArrowIds.clear();
            lastWorld = client.world;
        }

        long worldTick = client.world.getTime();
        discoverNewArrows(client, session, clientTick, worldTick, targetName);
        updateActiveShots(client, session, clientTick, worldTick, targetName);
    }

    private void discoverNewArrows(MinecraftClient client,
                                   DatasetSession session,
                                   long clientTick,
                                   long worldTick,
                                   String targetName) {
        ClientPlayerEntity player = client.player;
        for (Entity entity : client.world.getEntities()) {
            if (!isArrow(entity) || seenArrowIds.contains(entity.getId()) || activeShots.containsKey(entity.getId())) {
                continue;
            }
            PersistentProjectileEntity arrow = (PersistentProjectileEntity) entity;
            if (!isOwnedByPlayer(arrow, player)) {
                continue;
            }
            ShotAimContext context = freshestContext(worldTick);
            if (context == null) {
                seenArrowIds.add(entity.getId());
                continue;
            }

            TargetState targetStart = findTargetState(client, context, targetName).orElse(null);
            ActiveShot shot = ActiveShot.start(
                    nextShotId(),
                    arrow,
                    context,
                    targetStart,
                    clientTick,
                    worldTick,
                    System.nanoTime()
            );
            activeShots.put(entity.getId(), shot);
            seenArrowIds.add(entity.getId());
            writeShot(session, shot.toStartedJson());
        }
    }

    private void updateActiveShots(MinecraftClient client,
                                   DatasetSession session,
                                   long clientTick,
                                   long worldTick,
                                   String targetName) {
        Iterator<Map.Entry<Integer, ActiveShot>> iterator = activeShots.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Integer, ActiveShot> entry = iterator.next();
            ActiveShot shot = entry.getValue();
            Entity arrowEntity = findClientEntityById(client, entry.getKey()).orElse(null);
            TargetState target = findTargetState(client, shot.context(), targetName).orElse(null);
            if (arrowEntity != null) {
                shot.observeArrow(arrowEntity, target);
            }

            Finish finish = finishReason(shot, arrowEntity, target, worldTick);
            if (finish == null) {
                continue;
            }
            writeShot(session, shot.toFinishedJson(clientTick, worldTick, System.nanoTime(), target, finish));
            iterator.remove();
        }
    }

    private Finish finishReason(ActiveShot shot, Entity arrowEntity, TargetState target, long worldTick) {
        if (shot.hitConfirmed(target)) {
            return new Finish("hit_confirmed", true);
        }
        if (arrowEntity == null) {
            return new Finish("unconfirmed_removed", false);
        }
        if (isSettledProjectile(arrowEntity)) {
            return new Finish("miss_in_ground", false);
        }
        if (worldTick - shot.releaseWorldTick() >= maxFlightTicks) {
            return new Finish("miss_timeout", false);
        }
        return null;
    }

    private ShotAimContext freshestContext(long worldTick) {
        ShotAimContext best = null;
        best = fresher(best, latestOracleContext, worldTick);
        best = fresher(best, latestCvContext, worldTick);
        return best;
    }

    private ShotAimContext fresher(ShotAimContext best, ShotAimContext candidate, long worldTick) {
        if (candidate == null) {
            return best;
        }
        long age = worldTick - candidate.worldTick();
        if (age < 0L || age > contextMaxAgeTicks) {
            return best;
        }
        return best == null || candidate.worldTick() > best.worldTick() ? candidate : best;
    }

    private String nextShotId() {
        return "shot_" + String.format(java.util.Locale.ROOT, "%06d", nextShotIndex++);
    }

    private static boolean isArrow(Entity entity) {
        return entity instanceof ArrowEntity || entity instanceof SpectralArrowEntity;
    }

    private static boolean isOwnedByPlayer(PersistentProjectileEntity arrow, ClientPlayerEntity player) {
        if (player == null) {
            return false;
        }
        Entity owner = ((ProjectileEntity) arrow).getEffectCause();
        return owner != null && player.getUuidAsString().equals(owner.getUuidAsString());
    }

    private static boolean isSettledProjectile(Entity entity) {
        return entity instanceof PersistentProjectileEntity
                && entity.getVelocity().lengthSquared() <= 1.0e-6
                && (entity.horizontalCollision || entity.verticalCollision || entity.isOnGround());
    }

    private static Vec3d posOf(Entity entity) {
        return new Vec3d(entity.getX(), entity.getY(), entity.getZ());
    }

    private Optional<Entity> findClientEntityById(MinecraftClient client, int id) {
        for (Entity entity : client.world.getEntities()) {
            if (entity.getId() == id) {
                return Optional.of(entity);
            }
        }
        return Optional.empty();
    }

    private Optional<TargetState> findTargetState(MinecraftClient client, ShotAimContext context, String targetName) {
        Optional<TargetState> serverTarget = findServerTarget(client, context, targetName);
        return serverTarget.isPresent() ? serverTarget : findClientTarget(client, context, targetName);
    }

    private Optional<TargetState> findServerTarget(MinecraftClient client, ShotAimContext context, String targetName) {
        MinecraftServer server = client.getServer();
        if (server == null) {
            return Optional.empty();
        }
        String name = effectiveTargetName(context, targetName);
        if (!name.isBlank()) {
            ServerPlayerEntity byName = server.getPlayerManager().getPlayer(name);
            if (byName != null) {
                return Optional.of(TargetState.from(byName, "server"));
            }
        }

        UUID uuid = parseUuid(context.targetUuid());
        if (uuid != null) {
            ServerPlayerEntity byUuid = server.getPlayerManager().getPlayer(uuid);
            if (byUuid != null) {
                return Optional.of(TargetState.from(byUuid, "server"));
            }
        }

        if (client.player == null) {
            return Optional.empty();
        }
        String selfUuid = client.player.getUuidAsString();
        ServerPlayerEntity best = null;
        double bestDistance = Double.POSITIVE_INFINITY;
        for (ServerPlayerEntity candidate : server.getPlayerManager().getPlayerList()) {
            if (selfUuid.equals(candidate.getUuidAsString()) || !candidate.isAlive()) {
                continue;
            }
            double distance = candidate.squaredDistanceTo(client.player.getX(), client.player.getY(), client.player.getZ());
            if (distance < bestDistance) {
                best = candidate;
                bestDistance = distance;
            }
        }
        return best == null ? Optional.empty() : Optional.of(TargetState.from(best, "server"));
    }

    private Optional<TargetState> findClientTarget(MinecraftClient client, ShotAimContext context, String targetName) {
        String name = effectiveTargetName(context, targetName);
        UUID uuid = parseUuid(context.targetUuid());
        LivingEntity best = null;
        double bestDistance = Double.POSITIVE_INFINITY;
        for (Entity entity : client.world.getEntities()) {
            if (!(entity instanceof LivingEntity living) || entity == client.player || !entity.isAlive()) {
                continue;
            }
            if (!name.isBlank() && name.equals(entity.getName().getString())) {
                return Optional.of(TargetState.from(living, "client"));
            }
            if (uuid != null && uuid.toString().equals(entity.getUuidAsString())) {
                return Optional.of(TargetState.from(living, "client"));
            }
            if (entity instanceof net.minecraft.entity.player.PlayerEntity) {
                double distance = entity.squaredDistanceTo(client.player);
                if (distance < bestDistance) {
                    best = living;
                    bestDistance = distance;
                }
            }
        }
        return best == null ? Optional.empty() : Optional.of(TargetState.from(best, "client"));
    }

    private static String effectiveTargetName(ShotAimContext context, String targetName) {
        if (context.configuredTargetName() != null && !context.configuredTargetName().isBlank()) {
            return context.configuredTargetName();
        }
        return targetName == null ? "" : targetName;
    }

    private static UUID parseUuid(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static void writeShot(DatasetSession session, String json) {
        try {
            session.writeShot(json);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private record Finish(String outcome, boolean hitConfirmed) {}

    private record TargetState(
            String uuid,
            String name,
            Vec3d pos,
            Vec3d eye,
            Box box,
            double health,
            int stuckArrowCount,
            String source
    ) {
        static TargetState from(LivingEntity entity, String source) {
            return new TargetState(
                    entity.getUuidAsString(),
                    entity.getName().getString(),
                    posOf(entity),
                    entity.getEyePos(),
                    entity.getBoundingBox(),
                    entity.getHealth(),
                    entity.getStuckArrowCount(),
                    source
            );
        }

        String toJson() {
            return "{"
                    + "\"uuid\":\"" + AutoAimJson.escape(uuid) + "\","
                    + "\"name\":\"" + AutoAimJson.escape(name) + "\","
                    + "\"pos\":" + AutoAimJson.vec(pos) + ","
                    + "\"eye\":" + AutoAimJson.vec(eye) + ","
                    + "\"aabb\":" + AutoAimJson.box(box) + ","
                    + "\"health\":" + AutoAimJson.format(health) + ","
                    + "\"stuck_arrow_count\":" + stuckArrowCount + ","
                    + "\"source\":\"" + AutoAimJson.escape(source) + "\""
                    + "}";
        }
    }

    private static final class ActiveShot {
        private final String shotId;
        private final int arrowId;
        private final String arrowUuid;
        private final ShotAimContext context;
        private final long releaseClientTick;
        private final long releaseWorldTick;
        private final long releaseNanoTime;
        private final Vec3d releaseArrowPos;
        private final Vec3d releaseArrowVelocity;
        private final TargetState targetStart;
        private final double releaseDistanceHorizontal;
        private final double releaseDistance3d;
        private double minDistanceToTargetAabb;

        private ActiveShot(String shotId,
                           int arrowId,
                           String arrowUuid,
                           ShotAimContext context,
                           long releaseClientTick,
                           long releaseWorldTick,
                           long releaseNanoTime,
                           Vec3d releaseArrowPos,
                           Vec3d releaseArrowVelocity,
                           TargetState targetStart,
                           double releaseDistanceHorizontal,
                           double releaseDistance3d,
                           double minDistanceToTargetAabb) {
            this.shotId = shotId;
            this.arrowId = arrowId;
            this.arrowUuid = arrowUuid;
            this.context = context;
            this.releaseClientTick = releaseClientTick;
            this.releaseWorldTick = releaseWorldTick;
            this.releaseNanoTime = releaseNanoTime;
            this.releaseArrowPos = releaseArrowPos;
            this.releaseArrowVelocity = releaseArrowVelocity;
            this.targetStart = targetStart;
            this.releaseDistanceHorizontal = releaseDistanceHorizontal;
            this.releaseDistance3d = releaseDistance3d;
            this.minDistanceToTargetAabb = minDistanceToTargetAabb;
        }

        static ActiveShot start(String shotId,
                                PersistentProjectileEntity arrow,
                                ShotAimContext context,
                                TargetState targetStart,
                                long releaseClientTick,
                                long releaseWorldTick,
                                long releaseNanoTime) {
            Vec3d targetPos = targetStart == null ? context.aimTargetPos() : targetStart.pos();
            Vec3d targetEye = targetStart == null ? context.aimTargetEye() : targetStart.eye();
            Box targetBox = targetStart == null ? context.aimTargetBox() : targetStart.box();
            double initialMinDistance = distancePointToBox(posOf(arrow), targetBox);
            return new ActiveShot(
                    shotId,
                    arrow.getId(),
                    arrow.getUuidAsString(),
                    context,
                    releaseClientTick,
                    releaseWorldTick,
                    releaseNanoTime,
                    posOf(arrow),
                    arrow.getVelocity(),
                    targetStart,
                    horizontalDistance(context.playerPos(), targetPos),
                    context.playerEye().distanceTo(targetEye),
                    initialMinDistance
            );
        }

        ShotAimContext context() {
            return context;
        }

        long releaseWorldTick() {
            return releaseWorldTick;
        }

        void observeArrow(Entity arrow, TargetState target) {
            Box box = target == null ? context.aimTargetBox() : target.box();
            minDistanceToTargetAabb = Math.min(minDistanceToTargetAabb, distancePointToBox(posOf(arrow), box));
        }

        boolean hitConfirmed(TargetState target) {
            if (target == null || targetStart == null) {
                return false;
            }
            return target.stuckArrowCount() > targetStart.stuckArrowCount()
                    || target.health() < targetStart.health() - HEALTH_EPSILON;
        }

        String toStartedJson() {
            return baseJson("shot_started", releaseClientTick, releaseWorldTick, releaseNanoTime, null, null);
        }

        String toFinishedJson(long finishClientTick,
                              long finishWorldTick,
                              long finishNanoTime,
                              TargetState targetEnd,
                              Finish finish) {
            return baseJson("shot_finished", finishClientTick, finishWorldTick, finishNanoTime, targetEnd, finish);
        }

        private String baseJson(String event,
                                long rowClientTick,
                                long rowWorldTick,
                                long rowNanoTime,
                                TargetState targetEnd,
                                Finish finish) {
            StringBuilder json = new StringBuilder(2048);
            json.append("{")
                    .append("\"schema_version\":\"").append(SCHEMA_VERSION).append("\",")
                    .append("\"event\":\"").append(event).append("\",")
                    .append("\"shot_id\":\"").append(AutoAimJson.escape(shotId)).append("\",")
                    .append("\"mode\":\"").append(context.mode().jsonName()).append("\",")
                    .append("\"release_source\":\"").append(context.releaseSource()).append("\",")
                    .append("\"client_tick\":").append(rowClientTick).append(",")
                    .append("\"world_tick\":").append(rowWorldTick).append(",")
                    .append("\"nano_time\":").append(rowNanoTime).append(",")
                    .append("\"release_client_tick\":").append(releaseClientTick).append(",")
                    .append("\"release_world_tick\":").append(releaseWorldTick).append(",")
                    .append("\"release_nano_time\":").append(releaseNanoTime).append(",")
                    .append("\"arrow_id\":").append(arrowId).append(",")
                    .append("\"arrow_uuid\":\"").append(AutoAimJson.escape(arrowUuid)).append("\",")
                    .append("\"arrow_start_pos\":").append(AutoAimJson.vec(releaseArrowPos)).append(",")
                    .append("\"arrow_start_velocity\":").append(AutoAimJson.vec(releaseArrowVelocity)).append(",")
                    .append("\"target_uuid\":\"").append(AutoAimJson.escape(context.targetUuid())).append("\",")
                    .append("\"target_name\":\"").append(AutoAimJson.escape(context.targetName())).append("\",")
                    .append("\"configured_target_name\":\"")
                    .append(AutoAimJson.escape(context.configuredTargetName())).append("\",")
                    .append("\"release_distance_horizontal\":").append(AutoAimJson.format(releaseDistanceHorizontal)).append(",")
                    .append("\"release_distance_3d\":").append(AutoAimJson.format(releaseDistance3d)).append(",")
                    .append("\"player\":").append(playerJson()).append(",")
                    .append("\"aim_target\":").append(aimTargetJson()).append(",")
                    .append("\"target_start\":").append(targetStart == null ? "null" : targetStart.toJson()).append(",")
                    .append("\"bow\":").append(context.bow().toJson()).append(",")
                    .append("\"solution\":").append(context.solution().toJson()).append(",")
                    .append("\"track\":")
                    .append(context.track() == null ? "null" : context.track().toJson(context.worldTick())).append(",")
                    .append("\"aim_status\":\"").append(AutoAimJson.escape(context.aimStatus())).append("\",")
                    .append("\"auto_release_configured\":").append(context.autoReleaseConfigured()).append(",")
                    .append("\"detector\":")
                    .append(context.detector() == null ? "null" : context.detector().toJson(releaseWorldTick));
            if (finish != null) {
                json.append(",")
                        .append("\"finish_client_tick\":").append(rowClientTick).append(",")
                        .append("\"finish_world_tick\":").append(rowWorldTick).append(",")
                        .append("\"outcome\":\"").append(AutoAimJson.escape(finish.outcome())).append("\",")
                        .append("\"hit_confirmed\":").append(finish.hitConfirmed()).append(",")
                        .append("\"flight_ticks_actual\":").append(rowWorldTick - releaseWorldTick).append(",")
                        .append("\"target_end\":").append(targetEnd == null ? "null" : targetEnd.toJson()).append(",")
                        .append("\"target_health_delta\":").append(healthDeltaJson(targetEnd)).append(",")
                        .append("\"stuck_arrow_delta\":").append(stuckArrowDeltaJson(targetEnd)).append(",")
                        .append("\"min_distance_to_target_aabb\":")
                        .append(distanceJson(minDistanceToTargetAabb));
            }
            json.append("}");
            return json.toString();
        }

        private String playerJson() {
            return "{"
                    + "\"pos\":" + AutoAimJson.vec(context.playerPos()) + ","
                    + "\"eye\":" + AutoAimJson.vec(context.playerEye())
                    + "}";
        }

        private String aimTargetJson() {
            return "{"
                    + "\"pos\":" + AutoAimJson.vec(context.aimTargetPos()) + ","
                    + "\"eye\":" + AutoAimJson.vec(context.aimTargetEye()) + ","
                    + "\"aabb\":" + AutoAimJson.box(context.aimTargetBox())
                    + "}";
        }

        private String healthDeltaJson(TargetState targetEnd) {
            if (targetStart == null || targetEnd == null) {
                return "null";
            }
            return AutoAimJson.format(targetStart.health() - targetEnd.health());
        }

        private String stuckArrowDeltaJson(TargetState targetEnd) {
            if (targetStart == null || targetEnd == null) {
                return "null";
            }
            return Integer.toString(targetEnd.stuckArrowCount() - targetStart.stuckArrowCount());
        }

        private static double horizontalDistance(Vec3d a, Vec3d b) {
            double dx = a.x - b.x;
            double dz = a.z - b.z;
            return Math.sqrt(dx * dx + dz * dz);
        }

        private static double distancePointToBox(Vec3d point, Box box) {
            double dx = axisDistance(point.x, box.minX, box.maxX);
            double dy = axisDistance(point.y, box.minY, box.maxY);
            double dz = axisDistance(point.z, box.minZ, box.maxZ);
            return Math.sqrt(dx * dx + dy * dy + dz * dz);
        }

        private static double axisDistance(double value, double min, double max) {
            if (value < min) {
                return min - value;
            }
            if (value > max) {
                return value - max;
            }
            return 0.0;
        }

        private static String distanceJson(double distance) {
            return Double.isFinite(distance) ? AutoAimJson.format(distance) : "null";
        }
    }
}
