package dev.f3f3x0.autoaim;

import net.minecraft.client.render.GameRenderer;

import java.util.Optional;

final class ProjectedLabeler {
    Optional<ProjectedLabel> project(GameRenderer renderer,
                                     Optional<CameraSnapshot> camera,
                                     Optional<EntitySnapshot> target,
                                     int imageWidth,
                                     int imageHeight) {
        return ProjectedLabel.fromGameRenderer(renderer, camera, target, imageWidth, imageHeight);
    }
}
