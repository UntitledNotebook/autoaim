package dev.f3f3x0.autoaim;

import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.util.Optional;

final class CvTargetEstimator {
    private final CvAimConfig config;

    CvTargetEstimator(CvAimConfig config) {
        this.config = config;
    }

    Optional<TargetObservation> estimate(CvFrameContext frame, CvDetectionBox box, long receiveNanoTime) {
        Optional<CameraSnapshot> camera = frame.state().camera();
        Optional<ProjectionSnapshot> projection = frame.state().projection();
        if (camera.isEmpty() || projection.isEmpty() || box.width() <= 1.0 || box.height() <= 1.0) {
            return Optional.empty();
        }

        CameraSnapshot cameraSnapshot = camera.get();
        ProjectionSnapshot projectionSnapshot = projection.get();
        Vec3d pos = estimateGroundPosition(cameraSnapshot, projectionSnapshot, box)
                .orElseGet(() -> estimateByHeight(cameraSnapshot, projectionSnapshot, box));
        if (!AutoAimMath.isFinite(pos)) {
            return Optional.empty();
        }

        double halfWidth = config.playerWidth() * 0.5;
        Box targetBox = new Box(
                pos.x - halfWidth,
                pos.y,
                pos.z - halfWidth,
                pos.x + halfWidth,
                pos.y + config.playerHeight(),
                pos.z + halfWidth
        );
        return Optional.of(new TargetObservation(
                "cv:player_body",
                "cv_player_body",
                frame.state().clientTick(),
                frame.state().worldTick(),
                receiveNanoTime,
                pos,
                new Vec3d(pos.x, pos.y + config.playerHeight() * 0.9, pos.z),
                Vec3d.ZERO,
                targetBox
        ));
    }

    private Optional<Vec3d> estimateGroundPosition(CameraSnapshot camera,
                                                   ProjectionSnapshot projection,
                                                   CvDetectionBox box) {
        Vec3d origin = new Vec3d(camera.x(), camera.y(), camera.z());
        Vec3d direction = rayDirection(camera, projection, box.centerX(), box.yMax());
        if (Math.abs(direction.y) <= 1.0e-6) {
            return Optional.empty();
        }
        double t = (config.groundY() - origin.y) / direction.y;
        if (t <= 0.0 || !Double.isFinite(t)) {
            return Optional.empty();
        }
        return Optional.of(origin.add(direction.multiply(t)));
    }

    private Vec3d estimateByHeight(CameraSnapshot camera,
                                   ProjectionSnapshot projection,
                                   CvDetectionBox box) {
        Vec3d origin = new Vec3d(camera.x(), camera.y(), camera.z());
        Vec3d direction = rayDirection(camera, projection, box.centerX(), box.centerY());
        double depth = projection.focalY() * config.playerHeight() / box.height();
        Vec3d approximate = origin.add(direction.multiply(depth));
        return new Vec3d(approximate.x, config.groundY(), approximate.z);
    }

    private static Vec3d rayDirection(CameraSnapshot camera,
                                      ProjectionSnapshot projection,
                                      double imageX,
                                      double imageY) {
        Vec3d forward = AutoAimMath.forwardVector(camera.yaw(), camera.pitch());
        Vec3d right = AutoAimMath.rightVector(camera.yaw());
        Vec3d up = AutoAimMath.upVector(right, forward);
        double cameraX = (imageX - projection.centerX()) / projection.focalX();
        double cameraY = (projection.centerY() - imageY) / projection.focalY();
        return forward.add(right.multiply(cameraX)).add(up.multiply(cameraY)).normalize();
    }
}
