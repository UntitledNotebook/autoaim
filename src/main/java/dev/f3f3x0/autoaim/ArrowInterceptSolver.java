package dev.f3f3x0.autoaim;

import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

final class ArrowInterceptSolver {
    private static final double AIR_DRAG = 0.99;
    private static final double GRAVITY = 0.05;
    private static final double INV_ONE_MINUS_DRAG = 1.0 / (1.0 - AIR_DRAG);
    private static final double GRAVITY_OVER_ONE_MINUS_DRAG = GRAVITY / (1.0 - AIR_DRAG);
    private static final int MAX_FLIGHT_TICKS = 80;
    private static final int EXTRA_SIM_TICKS = 4;
    private static final double SPEED_TOLERANCE = 0.30;
    private static final double HITBOX_TOLERANCE = 0.20;

    AimSolution solve(ClientPlayerEntity player, TrackedTarget target, BowState bow, long worldTick) {
        if (bow.speed() <= 0.0) {
            return AimSolution.invalid("bow_speed_zero");
        }

        Vec3d spawn = new Vec3d(player.getX(), player.getEyeY() - 0.10000000149011612, player.getZ());
        Vec3d inherited = inheritedShooterVelocity(player);
        AimSolution best = null;
        double bestScore = Double.POSITIVE_INFINITY;

        for (int tau = 1; tau <= MAX_FLIGHT_TICKS; tau++) {
            Box predictedBox = target.aabbAt(worldTick + tau);
            for (Vec3d targetPoint : aimPoints(predictedBox)) {
                Vec3d requiredTotal = requiredVelocity(spawn, targetPoint, tau);
                if (!AutoAimMath.isFinite(requiredTotal)) {
                    continue;
                }
                Vec3d requiredBow = requiredTotal.subtract(inherited);
                double requiredBowSpeed = requiredBow.length();
                if (requiredBowSpeed <= 1.0e-9) {
                    continue;
                }
                double speedError = Math.abs(requiredBowSpeed - bow.speed());
                if (speedError > SPEED_TOLERANCE) {
                    continue;
                }

                Vec3d bowVelocity = requiredBow.normalize().multiply(bow.speed());
                Vec3d totalInitial = bowVelocity.add(inherited);
                HitPrediction hit = simulateHit(spawn, totalInitial, target, worldTick,
                        tau + EXTRA_SIM_TICKS);
                if (!hit.hit()) {
                    continue;
                }

                double score = speedError * 100.0 + tau + Math.abs(hit.tick() - tau) * 0.25;
                if (score < bestScore) {
                    bestScore = score;
                    best = solutionFromVelocity(bowVelocity, totalInitial, targetPoint,
                            speedError, tau, hit.tick());
                }
            }
        }

        return best == null ? AimSolution.invalid("no_intercept_solution") : best;
    }

    private static Vec3d inheritedShooterVelocity(ClientPlayerEntity player) {
        Vec3d movement = player.getMovement();
        return new Vec3d(movement.x, player.isOnGround() ? 0.0 : movement.y, movement.z);
    }

    private static Vec3d requiredVelocity(Vec3d spawn, Vec3d targetPoint, int ticks) {
        double dragTerm = INV_ONE_MINUS_DRAG * (1.0 - Math.pow(AIR_DRAG, ticks));
        Vec3d gravityOffset = new Vec3d(0.0, GRAVITY_OVER_ONE_MINUS_DRAG * ticks, 0.0);
        return targetPoint.subtract(spawn).add(gravityOffset)
                .multiply(1.0 / dragTerm)
                .subtract(0.0, GRAVITY_OVER_ONE_MINUS_DRAG, 0.0);
    }

    private static Vec3d[] aimPoints(Box box) {
        double centerX = (box.minX + box.maxX) * 0.5;
        double centerY = (box.minY + box.maxY) * 0.5;
        double centerZ = (box.minZ + box.maxZ) * 0.5;
        return new Vec3d[] {
                new Vec3d(centerX, centerY, centerZ),
                new Vec3d(centerX, box.minY + (box.maxY - box.minY) * 0.35, centerZ),
                new Vec3d(centerX, box.minY + (box.maxY - box.minY) * 0.55, centerZ),
                new Vec3d(centerX, box.minY + (box.maxY - box.minY) * 0.75, centerZ),
                new Vec3d(centerX, box.maxY - 0.15, centerZ)
        };
    }

    private static HitPrediction simulateHit(Vec3d spawn,
                                             Vec3d initialVelocity,
                                             TrackedTarget target,
                                             long worldTick,
                                             int maxTicks) {
        Vec3d pos = spawn;
        Vec3d velocity = initialVelocity;
        for (int tick = 1; tick <= maxTicks; tick++) {
            Vec3d next = pos.add(velocity);
            Box targetBox = target.aabbAt(worldTick + tick).expand(HITBOX_TOLERANCE);
            if (segmentIntersectsBox(pos, next, targetBox)) {
                return new HitPrediction(true, tick);
            }
            velocity = velocity.multiply(AIR_DRAG).add(0.0, -GRAVITY, 0.0);
            pos = next;
        }
        return new HitPrediction(false, -1);
    }

    private static boolean segmentIntersectsBox(Vec3d start, Vec3d end, Box box) {
        double tMin = 0.0;
        double tMax = 1.0;
        double[] starts = {start.x, start.y, start.z};
        double[] deltas = {end.x - start.x, end.y - start.y, end.z - start.z};
        double[] mins = {box.minX, box.minY, box.minZ};
        double[] maxes = {box.maxX, box.maxY, box.maxZ};
        for (int axis = 0; axis < 3; axis++) {
            double delta = deltas[axis];
            if (Math.abs(delta) < 1.0e-9) {
                if (starts[axis] < mins[axis] || starts[axis] > maxes[axis]) {
                    return false;
                }
                continue;
            }
            double inv = 1.0 / delta;
            double a = (mins[axis] - starts[axis]) * inv;
            double b = (maxes[axis] - starts[axis]) * inv;
            double near = Math.min(a, b);
            double far = Math.max(a, b);
            tMin = Math.max(tMin, near);
            tMax = Math.min(tMax, far);
            if (tMin > tMax) {
                return false;
            }
        }
        return true;
    }

    private static AimSolution solutionFromVelocity(Vec3d bowVelocity,
                                                    Vec3d totalInitial,
                                                    Vec3d targetPoint,
                                                    double speedError,
                                                    int flightTicks,
                                                    int hitTick) {
        double horizontal = Math.sqrt(bowVelocity.x * bowVelocity.x + bowVelocity.z * bowVelocity.z);
        double yaw = -Math.toDegrees(Math.atan2(bowVelocity.x, bowVelocity.z));
        double pitch = -Math.toDegrees(Math.atan2(bowVelocity.y, horizontal));
        return new AimSolution(true, yaw, pitch, flightTicks, hitTick,
                bowVelocity, totalInitial, targetPoint, speedError, "");
    }

    private record HitPrediction(boolean hit, int tick) {}
}
