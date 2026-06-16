package dev.f3f3x0.autoaim;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.BowItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.Optional;

final class OracleAimService {
    private final TargetLineTracker tracker = new TargetLineTracker();
    private final OracleAimController controller = new OracleAimController();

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
        OracleSample sample = null;
        TargetLine line = tracker.currentLine();
        ControllerResult result;

        Optional<Entity> target = findOracleTarget(client, targetName);
        if (target.isEmpty()) {
            result = ControllerResult.skipped("no_target");
        } else if (!(target.get() instanceof PlayerEntity)) {
            result = ControllerResult.skipped("target_not_player");
        } else {
            sample = OracleSample.from(target.get(), clientTick, worldTick, nanoTime);
            line = tracker.add(sample);
            result = controller.update(player, line, bow, worldTick);
        }

        writeOracleAimLog(session, clientTick, worldTick, nanoTime, sample, line, bow, result);
    }

    private static Optional<Entity> findOracleTarget(MinecraftClient client, String targetName) {
        if (targetName != null && !targetName.isBlank()) {
            Optional<Entity> named = EntityFinder.byName(client, targetName);
            if (named.isPresent()) {
                return named;
            }
        }
        return EntityFinder.nearestOther(client);
    }

    private static void writeOracleAimLog(DatasetSession session,
                                          long clientTick,
                                          long worldTick,
                                          long nanoTime,
                                          OracleSample sample,
                                          TargetLine line,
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
                + "\"line\":" + (line == null ? "null" : line.toJson(worldTick)) + ","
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

record OracleSample(
        String uuid,
        String name,
        long clientTick,
        long worldTick,
        long nanoTime,
        Vec3d pos,
        Vec3d velocity,
        Box box
) {
    static OracleSample from(Entity target, long clientTick, long worldTick, long nanoTime) {
        Vec3d pos = new Vec3d(target.getX(), target.getY(), target.getZ());
        return new OracleSample(
                target.getUuidAsString(),
                target.getName().getString(),
                clientTick,
                worldTick,
                nanoTime,
                pos,
                target.getVelocity(),
                target.getBoundingBox()
        );
    }

    String toJson() {
        return "{"
                + "\"uuid\":\"" + AutoAimJson.escape(uuid) + "\","
                + "\"name\":\"" + AutoAimJson.escape(name) + "\","
                + "\"client_tick\":" + clientTick + ","
                + "\"world_tick\":" + worldTick + ","
                + "\"nano_time\":" + nanoTime + ","
                + "\"pos\":" + AutoAimJson.vec(pos) + ","
                + "\"velocity\":" + AutoAimJson.vec(velocity) + ","
                + "\"aabb\":" + AutoAimJson.box(box)
                + "}";
    }
}

record TargetLine(
        String uuid,
        int sampleCount,
        long originTick,
        Vec3d posAtOrigin,
        Vec3d velocityPerTick,
        OracleSample latestSample,
        double rmsError,
        boolean fitted
) {
    Vec3d positionAt(double worldTick) {
        return posAtOrigin.add(velocityPerTick.multiply(worldTick - originTick));
    }

    Box aabbAt(double worldTick) {
        Vec3d pos = positionAt(worldTick);
        Vec3d delta = pos.subtract(latestSample.pos());
        return latestSample.box().offset(delta.x, delta.y, delta.z);
    }

    String toJson(long currentWorldTick) {
        return "{"
                + "\"uuid\":\"" + AutoAimJson.escape(uuid) + "\","
                + "\"sample_count\":" + sampleCount + ","
                + "\"origin_tick\":" + originTick + ","
                + "\"fitted\":" + fitted + ","
                + "\"pos_at_origin\":" + AutoAimJson.vec(posAtOrigin) + ","
                + "\"velocity_per_tick\":" + AutoAimJson.vec(velocityPerTick) + ","
                + "\"current_pos\":" + AutoAimJson.vec(positionAt(currentWorldTick)) + ","
                + "\"rms_error\":" + AutoAimJson.format(rmsError)
                + "}";
    }
}

record BowState(
        boolean holdingBow,
        boolean drawing,
        boolean fullDraw,
        int useTicks,
        double pullProgress,
        double speed,
        String activeHand
) {
    static BowState from(ClientPlayerEntity player) {
        boolean mainBow = player.getMainHandStack().isOf(Items.BOW);
        boolean offBow = player.getOffHandStack().isOf(Items.BOW);
        boolean drawing = player.isUsingItem() && isBow(player.getActiveItem());
        int useTicks = drawing ? player.getItemUseTime() : 0;
        double pullProgress = drawing ? BowItem.getPullProgress(useTicks) : 0.0;
        boolean fullDraw = drawing && (useTicks >= 20 || pullProgress >= 0.999);
        String activeHand = drawing ? player.getActiveHand().name().toLowerCase(Locale.ROOT) : "none";
        return new BowState(mainBow || offBow || drawing, drawing, fullDraw, useTicks,
                pullProgress, 3.0 * pullProgress, activeHand);
    }

    private static boolean isBow(ItemStack stack) {
        return stack != null && stack.isOf(Items.BOW);
    }

    String toJson() {
        return "{"
                + "\"holding_bow\":" + holdingBow + ","
                + "\"drawing\":" + drawing + ","
                + "\"full_draw\":" + fullDraw + ","
                + "\"use_ticks\":" + useTicks + ","
                + "\"pull_progress\":" + AutoAimJson.format(pullProgress) + ","
                + "\"speed\":" + AutoAimJson.format(speed) + ","
                + "\"active_hand\":\"" + AutoAimJson.escape(activeHand) + "\""
                + "}";
    }
}

record AimSolution(
        boolean valid,
        double yawDeg,
        double pitchDeg,
        int flightTicks,
        int hitTick,
        Vec3d bowVelocity,
        Vec3d totalInitialVelocity,
        Vec3d targetPoint,
        double speedError,
        String failureReason
) {
    static AimSolution invalid(String reason) {
        return new AimSolution(false, 0.0, 0.0, -1, -1,
                Vec3d.ZERO, Vec3d.ZERO, Vec3d.ZERO, 0.0, reason);
    }

    String toJson() {
        return "{"
                + "\"valid\":" + valid + ","
                + "\"yaw_deg\":" + AutoAimJson.format(yawDeg) + ","
                + "\"pitch_deg\":" + AutoAimJson.format(pitchDeg) + ","
                + "\"flight_ticks\":" + flightTicks + ","
                + "\"hit_tick\":" + hitTick + ","
                + "\"bow_velocity\":" + AutoAimJson.vec(bowVelocity) + ","
                + "\"total_initial_velocity\":" + AutoAimJson.vec(totalInitialVelocity) + ","
                + "\"target_point\":" + AutoAimJson.vec(targetPoint) + ","
                + "\"speed_error\":" + AutoAimJson.format(speedError) + ","
                + "\"failure_reason\":\"" + AutoAimJson.escape(failureReason) + "\""
                + "}";
    }
}

record ControllerResult(AimSolution solution, boolean applied, String status) {
    static ControllerResult skipped(String status) {
        return new ControllerResult(AimSolution.invalid(status), false, status);
    }
}

final class TargetLineTracker {
    private static final int MAX_SAMPLES = 200;
    private static final double TELEPORT_RESET_DISTANCE = 3.0;
    private final Deque<OracleSample> samples = new ArrayDeque<>();
    private TargetLine line;
    private String uuid;

    void reset() {
        samples.clear();
        line = null;
        uuid = null;
    }

    TargetLine currentLine() {
        return line;
    }

    TargetLine add(OracleSample sample) {
        if (uuid == null || !uuid.equals(sample.uuid())) {
            reset();
            uuid = sample.uuid();
        } else if (shouldResetForJump(sample)) {
            reset();
            uuid = sample.uuid();
        }

        samples.addLast(sample);
        while (samples.size() > MAX_SAMPLES) {
            samples.removeFirst();
        }
        line = fit();
        return line;
    }

    private boolean shouldResetForJump(OracleSample sample) {
        OracleSample latest = samples.peekLast();
        if (latest == null) {
            return false;
        }
        TargetLine current = line;
        Vec3d expected = current == null ? latest.pos() : current.positionAt(sample.worldTick());
        return expected.distanceTo(sample.pos()) > TELEPORT_RESET_DISTANCE;
    }

    private TargetLine fit() {
        OracleSample first = samples.peekFirst();
        OracleSample latest = samples.peekLast();
        if (first == null || latest == null) {
            return null;
        }
        if (samples.size() < 3) {
            return new TargetLine(latest.uuid(), samples.size(), latest.worldTick(), latest.pos(),
                    Vec3d.ZERO, latest, 0.0, false);
        }

        long originTick = first.worldTick();
        double sumT = 0.0;
        Vec3d sumP = Vec3d.ZERO;
        for (OracleSample sample : samples) {
            double t = sample.worldTick() - originTick;
            sumT += t;
            sumP = sumP.add(sample.pos());
        }
        double n = samples.size();
        double meanT = sumT / n;
        Vec3d meanP = sumP.multiply(1.0 / n);
        double denom = 0.0;
        Vec3d numer = Vec3d.ZERO;
        for (OracleSample sample : samples) {
            double dt = sample.worldTick() - originTick - meanT;
            denom += dt * dt;
            numer = numer.add(sample.pos().subtract(meanP).multiply(dt));
        }
        if (denom <= 1.0e-9) {
            return new TargetLine(latest.uuid(), samples.size(), latest.worldTick(), latest.pos(),
                    Vec3d.ZERO, latest, 0.0, false);
        }

        Vec3d velocity = numer.multiply(1.0 / denom);
        Vec3d posAtOrigin = meanP.subtract(velocity.multiply(meanT));
        double sumSquaredError = 0.0;
        for (OracleSample sample : samples) {
            Vec3d predicted = posAtOrigin.add(velocity.multiply(sample.worldTick() - originTick));
            double error = predicted.distanceTo(sample.pos());
            sumSquaredError += error * error;
        }
        double rmsError = Math.sqrt(sumSquaredError / n);
        return new TargetLine(latest.uuid(), samples.size(), originTick, posAtOrigin,
                velocity, latest, rmsError, true);
    }
}

final class OracleAimController {
    private final ArrowInterceptSolver solver = new ArrowInterceptSolver();

    ControllerResult update(ClientPlayerEntity player, TargetLine line, BowState bow, long worldTick) {
        if (line == null) {
            return ControllerResult.skipped("no_line");
        }
        if (!bow.holdingBow()) {
            return ControllerResult.skipped("not_holding_bow");
        }
        if (!bow.drawing()) {
            return ControllerResult.skipped("bow_not_drawing");
        }

        AimSolution solution = solver.solve(player, line, bow, worldTick);
        if (!solution.valid()) {
            return new ControllerResult(solution, false, solution.failureReason());
        }
        if (!bow.fullDraw()) {
            return new ControllerResult(solution, false, "bow_not_full_draw");
        }

        player.setYaw((float) solution.yawDeg());
        player.setPitch((float) solution.pitchDeg());
        return new ControllerResult(solution, true, "aim_applied");
    }
}

final class ArrowInterceptSolver {
    private static final double AIR_DRAG = 0.99;
    private static final double GRAVITY = 0.05;
    private static final double INV_ONE_MINUS_DRAG = 1.0 / (1.0 - AIR_DRAG);
    private static final double GRAVITY_OVER_ONE_MINUS_DRAG = GRAVITY / (1.0 - AIR_DRAG);
    private static final int MAX_FLIGHT_TICKS = 80;
    private static final int EXTRA_SIM_TICKS = 4;
    private static final double SPEED_TOLERANCE = 0.30;
    private static final double HITBOX_TOLERANCE = 0.20;

    AimSolution solve(ClientPlayerEntity player, TargetLine targetLine, BowState bow, long worldTick) {
        if (bow.speed() <= 0.0) {
            return AimSolution.invalid("bow_speed_zero");
        }

        Vec3d spawn = new Vec3d(player.getX(), player.getEyeY() - 0.10000000149011612, player.getZ());
        Vec3d inherited = inheritedShooterVelocity(player);
        AimSolution best = null;
        double bestScore = Double.POSITIVE_INFINITY;

        for (int tau = 1; tau <= MAX_FLIGHT_TICKS; tau++) {
            Box predictedBox = targetLine.aabbAt(worldTick + tau);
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
                HitPrediction hit = simulateHit(spawn, totalInitial, targetLine, worldTick,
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
                                             TargetLine targetLine,
                                             long worldTick,
                                             int maxTicks) {
        Vec3d pos = spawn;
        Vec3d velocity = initialVelocity;
        for (int tick = 1; tick <= maxTicks; tick++) {
            Vec3d next = pos.add(velocity);
            Box targetBox = targetLine.aabbAt(worldTick + tick).expand(HITBOX_TOLERANCE);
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
