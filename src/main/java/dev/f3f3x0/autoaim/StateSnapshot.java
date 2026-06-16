package dev.f3f3x0.autoaim;

import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.util.Window;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.util.Locale;
import java.util.Optional;

record StateSnapshot(
        String frameId,
        String reason,
        long clientTick,
        long worldTick,
        long nanoTime,
        double fovDeg,
        String dimension,
        Optional<ProjectionSnapshot> projection,
        Optional<CameraSnapshot> camera,
        Optional<EntitySnapshot> player,
        Optional<EntitySnapshot> target,
        Optional<ProjectedLabel> label2d
) {
    static StateSnapshot from(MinecraftClient client, WorldRenderContext context, long tickCounter, String reason) {
        long worldTick = client.world == null ? -1L : client.world.getTime();
        double fovDeg = client.options == null ? 70.0 : client.options.getFov().getValue();
        String dimension = client.world == null ? "none" : client.world.getRegistryKey().getValue().toString();
        float tickProgress = renderTickProgress(context);
        Optional<CameraSnapshot> camera = CameraSnapshot.from(context);
        Optional<EntitySnapshot> player = Optional.ofNullable(client.player)
                .map(entity -> EntitySnapshot.from(entity, tickProgress));
        Optional<EntitySnapshot> target = findTargetEntity(client)
                .map(entity -> EntitySnapshot.from(entity, tickProgress));
        Window window = client.getWindow();
        int imageWidth = window.getFramebufferWidth();
        int imageHeight = window.getFramebufferHeight();
        Optional<ProjectionSnapshot> projection = ProjectionSnapshot.fromGameRenderer(
                context.gameRenderer(), camera, imageWidth, imageHeight);
        Optional<ProjectedLabel> label = ProjectedLabel.fromGameRenderer(
                context.gameRenderer(), camera, target,
                imageWidth, imageHeight);
        String frameId = String.format(Locale.ROOT, "frame_%08d", tickCounter);
        return new StateSnapshot(frameId, reason, tickCounter, worldTick, System.nanoTime(),
                fovDeg, dimension, projection, camera, player, target, label);
    }

    private static float renderTickProgress(WorldRenderContext context) {
        Camera camera = context.gameRenderer().getCamera();
        return camera == null ? 1.0f : camera.getLastTickProgress();
    }

    private static Optional<Entity> findTargetEntity(MinecraftClient client) {
        String configuredTarget = System.getProperty("autoaim.targetName", "");
        if (!configuredTarget.isBlank()) {
            Optional<Entity> named = EntityFinder.byName(client, configuredTarget);
            if (named.isPresent()) {
                return named;
            }
        }
        return EntityFinder.nearestOther(client);
    }

    String toJson(String imagePath, int width, int height) {
        String label = label2d.map(ProjectedLabel::toJson)
                .orElse("{\"source\":\"none\",\"class_id\":0,\"visible\":false}");
        return "{"
                + "\"schema_version\":\"autoaim_frame_v0\","
                + "\"frame_id\":\"" + frameId + "\","
                + "\"image_path\":\"" + AutoAimJson.escape(imagePath) + "\","
                + "\"width\":" + width + ","
                + "\"height\":" + height + ","
                + "\"capture_reason\":\"" + AutoAimJson.escape(reason) + "\","
                + "\"client_tick\":" + clientTick + ","
                + "\"world_tick\":" + worldTick + ","
                + "\"nano_time\":" + nanoTime + ","
                + "\"fov_deg\":" + AutoAimJson.format(fovDeg) + ","
                + "\"dimension\":\"" + AutoAimJson.escape(dimension) + "\","
                + "\"projection\":" + projection.map(ProjectionSnapshot::toJson).orElse("null") + ","
                + "\"camera\":" + camera.map(CameraSnapshot::toJson).orElse("null") + ","
                + "\"player\":" + player.map(EntitySnapshot::toJson).orElse("null") + ","
                + "\"oracle_target\":" + target.map(EntitySnapshot::toJson).orElse("null") + ","
                + "\"label_2d\":" + label
                + "}";
    }
}

record ProjectionSnapshot(
        double focalX,
        double focalY,
        double centerX,
        double centerY,
        double effectiveFovYDeg
) {
    private static final double PROBE_DEPTH = 10.0;

    static Optional<ProjectionSnapshot> fromGameRenderer(GameRenderer renderer,
                                                         Optional<CameraSnapshot> camera,
                                                         int imageWidth,
                                                         int imageHeight) {
        if (renderer == null || camera.isEmpty() || imageWidth <= 1 || imageHeight <= 1) {
            return Optional.empty();
        }

        CameraSnapshot cameraSnapshot = camera.get();
        Vec3d origin = new Vec3d(cameraSnapshot.x(), cameraSnapshot.y(), cameraSnapshot.z());
        Vec3d forward = AutoAimMath.forwardVector(cameraSnapshot.yaw(), cameraSnapshot.pitch());
        Vec3d right = AutoAimMath.rightVector(cameraSnapshot.yaw());
        Vec3d up = AutoAimMath.upVector(right, forward);
        Vec3d centerWorld = origin.add(forward.multiply(PROBE_DEPTH));

        Vec3d center = toScreen(renderer.project(centerWorld), imageWidth, imageHeight);
        Vec3d rightPoint = toScreen(renderer.project(centerWorld.add(right)), imageWidth, imageHeight);
        Vec3d upPoint = toScreen(renderer.project(centerWorld.add(up)), imageWidth, imageHeight);
        if (!AutoAimMath.isFinite(center.x) || !AutoAimMath.isFinite(center.y)
                || !AutoAimMath.isFinite(rightPoint.x) || !AutoAimMath.isFinite(upPoint.y)) {
            return Optional.empty();
        }

        double focalX = Math.abs(rightPoint.x - center.x) * PROBE_DEPTH;
        double focalY = Math.abs(center.y - upPoint.y) * PROBE_DEPTH;
        if (focalX <= 0.0 || focalY <= 0.0) {
            return Optional.empty();
        }

        double fovY = Math.toDegrees(2.0 * Math.atan(imageHeight / (2.0 * focalY)));
        return Optional.of(new ProjectionSnapshot(focalX, focalY, center.x, center.y, fovY));
    }

    private static Vec3d toScreen(Vec3d projectedPoint, int imageWidth, int imageHeight) {
        return new Vec3d(
                (projectedPoint.x * 0.5 + 0.5) * imageWidth,
                (1.0 - (projectedPoint.y * 0.5 + 0.5)) * imageHeight,
                projectedPoint.z
        );
    }

    String toJson() {
        return "{"
                + "\"source\":\"game_renderer_probe\","
                + "\"focal_px\":[" + AutoAimJson.format(focalX) + "," + AutoAimJson.format(focalY) + "],"
                + "\"principal_px\":[" + AutoAimJson.format(centerX) + "," + AutoAimJson.format(centerY) + "],"
                + "\"effective_fov_y_deg\":" + AutoAimJson.format(effectiveFovYDeg)
                + "}";
    }
}

record CameraSnapshot(
        double x,
        double y,
        double z,
        float yaw,
        float pitch
) {
    static Optional<CameraSnapshot> from(WorldRenderContext context) {
        Camera camera = context.gameRenderer().getCamera();
        if (camera == null) {
            return Optional.empty();
        }
        Vec3d pos = camera.getCameraPos();
        return Optional.of(new CameraSnapshot(pos.x, pos.y, pos.z, camera.getYaw(), camera.getPitch()));
    }

    String toJson() {
        return "{"
                + "\"pos\":[" + AutoAimJson.format(x) + "," + AutoAimJson.format(y) + ","
                + AutoAimJson.format(z) + "],"
                + "\"yaw_deg\":" + AutoAimJson.format(yaw) + ","
                + "\"pitch_deg\":" + AutoAimJson.format(pitch)
                + "}";
    }
}

record EntitySnapshot(
        String uuid,
        String name,
        String type,
        double x,
        double y,
        double z,
        double vx,
        double vy,
        double vz,
        double eyeX,
        double eyeY,
        double eyeZ,
        float yaw,
        float pitch,
        Box box
) {
    static EntitySnapshot from(Entity entity, float tickProgress) {
        Vec3d currentPos = new Vec3d(entity.getX(), entity.getY(), entity.getZ());
        Vec3d pos = entity.getLerpedPos(tickProgress);
        Vec3d velocity = entity.getVelocity();
        Vec3d eyeOffset = entity.getEyePos().subtract(currentPos);
        Vec3d eye = pos.add(eyeOffset);
        Box renderBox = entity.getBoundingBox().offset(
                pos.x - currentPos.x,
                pos.y - currentPos.y,
                pos.z - currentPos.z
        );
        return new EntitySnapshot(entity.getUuidAsString(), entity.getName().getString(), entity.getType().toString(),
                pos.x, pos.y, pos.z, velocity.x, velocity.y, velocity.z,
                eye.x, eye.y, eye.z,
                entity.getYaw(), entity.getPitch(), renderBox);
    }

    String toJson() {
        return "{"
                + "\"uuid\":\"" + AutoAimJson.escape(uuid) + "\","
                + "\"name\":\"" + AutoAimJson.escape(name) + "\","
                + "\"type\":\"" + AutoAimJson.escape(type) + "\","
                + "\"pos\":[" + AutoAimJson.format(x) + "," + AutoAimJson.format(y) + ","
                + AutoAimJson.format(z) + "],"
                + "\"velocity\":[" + AutoAimJson.format(vx) + "," + AutoAimJson.format(vy) + ","
                + AutoAimJson.format(vz) + "],"
                + "\"eye\":[" + AutoAimJson.format(eyeX) + "," + AutoAimJson.format(eyeY) + ","
                + AutoAimJson.format(eyeZ) + "],"
                + "\"yaw_deg\":" + AutoAimJson.format(yaw) + ","
                + "\"pitch_deg\":" + AutoAimJson.format(pitch) + ","
                + "\"aabb\":" + AutoAimJson.box(box)
                + "}";
    }
}

record ProjectedLabel(
        double xCenter,
        double yCenter,
        double width,
        double height,
        double xMin,
        double yMin,
        double xMax,
        double yMax,
        int projectedCorners
) {
    static Optional<ProjectedLabel> fromGameRenderer(GameRenderer renderer,
                                                     Optional<CameraSnapshot> camera,
                                                     Optional<EntitySnapshot> target,
                                                     int imageWidth,
                                                     int imageHeight) {
        if (renderer == null || camera.isEmpty() || target.isEmpty()
                || imageWidth <= 1 || imageHeight <= 1) {
            return Optional.empty();
        }

        CameraSnapshot cameraSnapshot = camera.get();
        EntitySnapshot entity = target.get();
        Vec3d origin = new Vec3d(cameraSnapshot.x(), cameraSnapshot.y(), cameraSnapshot.z());
        Vec3d forward = AutoAimMath.forwardVector(cameraSnapshot.yaw(), cameraSnapshot.pitch());

        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        int projected = 0;

        double[] xs = {entity.box().minX, entity.box().maxX};
        double[] ys = {entity.box().minY, entity.box().maxY};
        double[] zs = {entity.box().minZ, entity.box().maxZ};
        for (double x : xs) {
            for (double y : ys) {
                for (double z : zs) {
                    Vec3d rel = new Vec3d(x, y, z).subtract(origin);
                    double depth = rel.dotProduct(forward);
                    if (depth <= 0.05) {
                        continue;
                    }

                    Vec3d projectedPoint = renderer.project(new Vec3d(x, y, z));
                    if (!AutoAimMath.isFinite(projectedPoint.x) || !AutoAimMath.isFinite(projectedPoint.y)) {
                        continue;
                    }

                    double screenX = (projectedPoint.x * 0.5 + 0.5) * imageWidth;
                    double screenY = (1.0 - (projectedPoint.y * 0.5 + 0.5)) * imageHeight;
                    minX = Math.min(minX, screenX);
                    minY = Math.min(minY, screenY);
                    maxX = Math.max(maxX, screenX);
                    maxY = Math.max(maxY, screenY);
                    projected++;
                }
            }
        }

        if (projected == 0) {
            return Optional.empty();
        }

        double clippedMinX = AutoAimMath.clamp(minX, 0.0, imageWidth - 1.0);
        double clippedMinY = AutoAimMath.clamp(minY, 0.0, imageHeight - 1.0);
        double clippedMaxX = AutoAimMath.clamp(maxX, 0.0, imageWidth - 1.0);
        double clippedMaxY = AutoAimMath.clamp(maxY, 0.0, imageHeight - 1.0);
        double boxWidth = clippedMaxX - clippedMinX;
        double boxHeight = clippedMaxY - clippedMinY;
        if (boxWidth <= 1.0 || boxHeight <= 1.0) {
            return Optional.empty();
        }

        return Optional.of(new ProjectedLabel(
                (clippedMinX + clippedMaxX) * 0.5,
                (clippedMinY + clippedMaxY) * 0.5,
                boxWidth,
                boxHeight,
                clippedMinX,
                clippedMinY,
                clippedMaxX,
                clippedMaxY,
                projected
        ));
    }

    String toJson() {
        return "{"
                + "\"source\":\"minecraft_game_renderer_projected_aabb\","
                + "\"class_id\":0,"
                + "\"class_name\":\"player\","
                + "\"visible\":true,"
                + "\"x_center\":" + AutoAimJson.format(xCenter) + ","
                + "\"y_center\":" + AutoAimJson.format(yCenter) + ","
                + "\"width\":" + AutoAimJson.format(width) + ","
                + "\"height\":" + AutoAimJson.format(height) + ","
                + "\"bbox_xyxy\":[" + AutoAimJson.format(xMin) + "," + AutoAimJson.format(yMin) + ","
                + AutoAimJson.format(xMax) + "," + AutoAimJson.format(yMax) + "],"
                + "\"projected_corners\":" + projectedCorners
                + "}";
    }
}
