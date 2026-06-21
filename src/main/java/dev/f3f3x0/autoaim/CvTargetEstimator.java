package dev.f3f3x0.autoaim;

import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.util.Optional;

final class CvTargetEstimator {
    private static final double MIN_BOX_AREA = 1.0;
    private static final double MIN_CORNER_DEPTH = 0.05;
    private static final double HIGH_LOSS = 1.0e99;
    private static final int MAX_REFINEMENT_STEPS = 240;

    private final CvAimConfig config;

    CvTargetEstimator(CvAimConfig config) {
        this.config = config;
    }

    Optional<TargetObservation> estimate(CvFrameContext frame, CvDetectionBox box, long receiveNanoTime) {
        Optional<CameraSnapshot> camera = frame.state().camera();
        Optional<ProjectionSnapshot> projection = frame.state().projection();
        if (camera.isEmpty() || projection.isEmpty()
                || frame.width() <= 1 || frame.height() <= 1
                || box.width() <= 1.0 || box.height() <= 1.0) {
            return Optional.empty();
        }

        CameraSnapshot cameraSnapshot = camera.get();
        ProjectionSnapshot projectionSnapshot = projection.get();
        Optional<Estimate> estimate = solvePosition(
                cameraSnapshot,
                projectionSnapshot,
                frame.width(),
                frame.height(),
                box
        );
        if (estimate.isEmpty()) {
            return Optional.empty();
        }

        Vec3d pos = estimate.get().pos();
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

    private Optional<Estimate> solvePosition(CameraSnapshot camera,
                                             ProjectionSnapshot projection,
                                             int imageWidth,
                                             int imageHeight,
                                             CvDetectionBox box) {
        double observedArea = box.width() * box.height();
        if (observedArea <= MIN_BOX_AREA || projection.focalX() <= 0.0 || projection.focalY() <= 0.0) {
            return Optional.empty();
        }

        ObservedBox observed = new ObservedBox(box.centerX(), box.centerY(), observedArea);
        CameraBasis basis = CameraBasis.from(camera);
        Vec3d[] guesses = initialPositions(basis, projection, observed);

        Estimate best = null;
        for (Vec3d guess : guesses) {
            if (guess == null || !AutoAimMath.isFinite(guess)) {
                continue;
            }
            Optional<Estimate> candidate = refinePosition(
                    basis,
                    projection,
                    imageWidth,
                    imageHeight,
                    observed,
                    guess
            );
            if (candidate.isPresent() && (best == null || candidate.get().loss() < best.loss())) {
                best = candidate.get();
            }
        }
        return Optional.ofNullable(best);
    }

    private Vec3d[] initialPositions(CameraBasis basis,
                                     ProjectionSnapshot projection,
                                     ObservedBox observed) {
        Vec3d[] guesses = new Vec3d[2];
        Vec3d origin = basis.origin();

        double depth = Math.sqrt(
                projection.focalX() * projection.focalY() * config.playerWidth() * config.playerHeight()
                        / observed.area()
        );
        if (Double.isFinite(depth) && depth > 0.0) {
            double cameraX = (observed.centerX() - projection.centerX()) * depth / projection.focalX();
            double cameraY = (projection.centerY() - observed.centerY()) * depth / projection.focalY();
            Vec3d center = origin
                    .add(basis.right().multiply(cameraX))
                    .add(basis.up().multiply(cameraY))
                    .add(basis.forward().multiply(depth));
            guesses[0] = new Vec3d(center.x, config.groundY(), center.z);
        }

        Vec3d ray = basis.forward()
                .add(basis.right().multiply((observed.centerX() - projection.centerX()) / projection.focalX()))
                .add(basis.up().multiply((projection.centerY() - observed.centerY()) / projection.focalY()))
                .normalize();
        double centerY = config.groundY() + config.playerHeight() * 0.5;
        if (Math.abs(ray.y) > 1.0e-6) {
            double distance = (centerY - origin.y) / ray.y;
            if (distance > 0.0 && Double.isFinite(distance)) {
                Vec3d point = origin.add(ray.multiply(distance));
                guesses[1] = new Vec3d(point.x, config.groundY(), point.z);
            }
        }
        return guesses;
    }

    private Optional<Estimate> refinePosition(CameraBasis basis,
                                              ProjectionSnapshot projection,
                                              int imageWidth,
                                              int imageHeight,
                                              ObservedBox observed,
                                              Vec3d initialPos) {
        double x = initialPos.x;
        double z = initialPos.z;
        double bestLoss = positionLoss(basis, projection, imageWidth, imageHeight, observed, initialPos);

        double stepX = 3.0;
        double stepZ = 3.0;
        for (int iteration = 0; iteration < MAX_REFINEMENT_STEPS; iteration++) {
            boolean improved = false;
            for (int axis = 0; axis < 2; axis++) {
                double step = axis == 0 ? stepX : stepZ;
                for (int signIndex = 0; signIndex < 2; signIndex++) {
                    double sign = signIndex == 0 ? 1.0 : -1.0;
                    double nextX = axis == 0 ? x + sign * step : x;
                    double nextZ = axis == 1 ? z + sign * step : z;
                    Vec3d candidate = new Vec3d(nextX, initialPos.y, nextZ);
                    double loss = positionLoss(basis, projection, imageWidth, imageHeight, observed, candidate);
                    if (loss < bestLoss) {
                        x = nextX;
                        z = nextZ;
                        bestLoss = loss;
                        improved = true;
                    }
                }
            }

            if (!improved) {
                stepX *= 0.5;
                stepZ *= 0.5;
                if (Math.max(stepX, stepZ) < 1.0e-4) {
                    break;
                }
            }
        }

        Vec3d pos = new Vec3d(x, initialPos.y, z);
        if (projectPlayerBox(basis, projection, imageWidth, imageHeight, pos).isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new Estimate(pos, bestLoss));
    }

    private double positionLoss(CameraBasis basis,
                                ProjectionSnapshot projection,
                                int imageWidth,
                                int imageHeight,
                                ObservedBox observed,
                                Vec3d pos) {
        Optional<PredictedBox> predicted = projectPlayerBox(basis, projection, imageWidth, imageHeight, pos);
        if (predicted.isEmpty() || predicted.get().area() <= 0.0) {
            return HIGH_LOSS;
        }

        PredictedBox predictedBox = predicted.get();
        double centerLoss = Math.pow((predictedBox.centerX() - observed.centerX()) / 2.0, 2.0)
                + Math.pow((predictedBox.centerY() - observed.centerY()) / 2.0, 2.0);
        double areaLoss = Math.pow(Math.log(predictedBox.area() / observed.area()) / 0.02, 2.0);
        if (!Double.isFinite(centerLoss) || !Double.isFinite(areaLoss)) {
            return HIGH_LOSS;
        }
        return centerLoss + areaLoss;
    }

    private Optional<PredictedBox> projectPlayerBox(CameraBasis basis,
                                                   ProjectionSnapshot projection,
                                                   int imageWidth,
                                                   int imageHeight,
                                                   Vec3d pos) {
        double halfWidth = config.playerWidth() * 0.5;
        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;

        for (int xIndex = 0; xIndex < 2; xIndex++) {
            double x = pos.x + (xIndex == 0 ? -halfWidth : halfWidth);
            for (int yIndex = 0; yIndex < 2; yIndex++) {
                double y = pos.y + (yIndex == 0 ? 0.0 : config.playerHeight());
                for (int zIndex = 0; zIndex < 2; zIndex++) {
                    double z = pos.z + (zIndex == 0 ? -halfWidth : halfWidth);
                    Vec3d rel = new Vec3d(x, y, z).subtract(basis.origin());
                    double cameraX = rel.dotProduct(basis.right());
                    double cameraY = rel.dotProduct(basis.up());
                    double depth = rel.dotProduct(basis.forward());
                    if (depth <= MIN_CORNER_DEPTH) {
                        return Optional.empty();
                    }

                    double screenX = projection.centerX() + projection.focalX() * cameraX / depth;
                    double screenY = projection.centerY() - projection.focalY() * cameraY / depth;
                    if (!AutoAimMath.isFinite(screenX) || !AutoAimMath.isFinite(screenY)) {
                        return Optional.empty();
                    }
                    minX = Math.min(minX, screenX);
                    minY = Math.min(minY, screenY);
                    maxX = Math.max(maxX, screenX);
                    maxY = Math.max(maxY, screenY);
                }
            }
        }

        double clippedMinX = AutoAimMath.clamp(minX, 0.0, imageWidth - 1.0);
        double clippedMinY = AutoAimMath.clamp(minY, 0.0, imageHeight - 1.0);
        double clippedMaxX = AutoAimMath.clamp(maxX, 0.0, imageWidth - 1.0);
        double clippedMaxY = AutoAimMath.clamp(maxY, 0.0, imageHeight - 1.0);
        if (clippedMaxX - clippedMinX <= 1.0 || clippedMaxY - clippedMinY <= 1.0) {
            return Optional.empty();
        }
        return Optional.of(new PredictedBox(clippedMinX, clippedMinY, clippedMaxX, clippedMaxY));
    }

    private record ObservedBox(double centerX, double centerY, double area) {
    }

    private record PredictedBox(double xMin, double yMin, double xMax, double yMax) {
        double centerX() {
            return (xMin + xMax) * 0.5;
        }

        double centerY() {
            return (yMin + yMax) * 0.5;
        }

        double area() {
            return Math.max(0.0, xMax - xMin) * Math.max(0.0, yMax - yMin);
        }
    }

    private record Estimate(Vec3d pos, double loss) {
    }

    private record CameraBasis(Vec3d origin, Vec3d right, Vec3d up, Vec3d forward) {
        static CameraBasis from(CameraSnapshot camera) {
            Vec3d origin = new Vec3d(camera.x(), camera.y(), camera.z());
            Vec3d forward = AutoAimMath.forwardVector(camera.yaw(), camera.pitch());
            Vec3d right = AutoAimMath.rightVector(camera.yaw());
            Vec3d up = AutoAimMath.upVector(right, forward);
            return new CameraBasis(origin, right, up, forward);
        }
    }
}
