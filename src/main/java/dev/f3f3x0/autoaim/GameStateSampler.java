package dev.f3f3x0.autoaim;

import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.Camera;
import net.minecraft.client.util.Window;
import net.minecraft.entity.Entity;

import java.util.Locale;
import java.util.Optional;

final class GameStateSampler {
    private final ProjectedLabeler projectedLabeler = new ProjectedLabeler();

    StateSnapshot sample(MinecraftClient client, WorldRenderContext context, long clientTick, String reason) {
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
        Optional<ProjectedLabel> label = projectedLabeler.project(
                context.gameRenderer(), camera, target, imageWidth, imageHeight);
        String frameId = String.format(Locale.ROOT, "frame_%08d", clientTick);
        return new StateSnapshot(frameId, reason, clientTick, worldTick, System.nanoTime(),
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
        return EntityFinder.nearestOtherPlayer(client);
    }
}
