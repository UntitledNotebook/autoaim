package dev.f3f3x0.autoaim;

import net.minecraft.util.math.Vec3d;

import java.util.ArrayDeque;
import java.util.Deque;

final class TargetTracker {
    private static final int DEFAULT_MAX_SAMPLES = 200;
    private static final double DEFAULT_TELEPORT_RESET_DISTANCE = 3.0;

    private final int maxSamples;
    private final double teleportResetDistance;
    private final Deque<TargetObservation> samples = new ArrayDeque<>();
    private TrackedTarget target;
    private String uuid;

    TargetTracker(String propertyPrefix) {
        this.maxSamples = AutoAimProperties.positiveInt(
                propertyPrefix + ".maxSamples",
                DEFAULT_MAX_SAMPLES
        );
        this.teleportResetDistance = AutoAimProperties.positiveDouble(
                propertyPrefix + ".teleportResetDistance",
                DEFAULT_TELEPORT_RESET_DISTANCE
        );
    }

    void reset() {
        samples.clear();
        target = null;
        uuid = null;
    }

    TrackedTarget currentTarget() {
        return target;
    }

    TrackedTarget add(TargetObservation sample) {
        if (uuid == null || !uuid.equals(sample.uuid())) {
            reset();
            uuid = sample.uuid();
        } else if (shouldResetForJump(sample)) {
            reset();
            uuid = sample.uuid();
        }

        samples.addLast(sample);
        while (samples.size() > maxSamples) {
            samples.removeFirst();
        }
        target = fit();
        return target;
    }

    private boolean shouldResetForJump(TargetObservation sample) {
        TargetObservation latest = samples.peekLast();
        if (latest == null) {
            return false;
        }
        TrackedTarget current = target;
        Vec3d expected = current == null ? latest.pos() : current.positionAt(sample.worldTick());
        return expected.distanceTo(sample.pos()) > teleportResetDistance;
    }

    private TrackedTarget fit() {
        TargetObservation first = samples.peekFirst();
        TargetObservation latest = samples.peekLast();
        if (first == null || latest == null) {
            return null;
        }
        if (samples.size() < 3) {
            return new TrackedTarget(latest.uuid(), samples.size(), latest.worldTick(), latest.pos(),
                    Vec3d.ZERO, latest, 0.0, false);
        }

        long originTick = first.worldTick();
        double sumT = 0.0;
        Vec3d sumP = Vec3d.ZERO;
        for (TargetObservation sample : samples) {
            double t = sample.worldTick() - originTick;
            sumT += t;
            sumP = sumP.add(sample.pos());
        }
        double n = samples.size();
        double meanT = sumT / n;
        Vec3d meanP = sumP.multiply(1.0 / n);
        double denom = 0.0;
        Vec3d numer = Vec3d.ZERO;
        for (TargetObservation sample : samples) {
            double dt = sample.worldTick() - originTick - meanT;
            denom += dt * dt;
            numer = numer.add(sample.pos().subtract(meanP).multiply(dt));
        }
        if (denom <= 1.0e-9) {
            return new TrackedTarget(latest.uuid(), samples.size(), latest.worldTick(), latest.pos(),
                    Vec3d.ZERO, latest, 0.0, false);
        }

        Vec3d velocity = numer.multiply(1.0 / denom);
        Vec3d posAtOrigin = meanP.subtract(velocity.multiply(meanT));
        double sumSquaredError = 0.0;
        for (TargetObservation sample : samples) {
            Vec3d predicted = posAtOrigin.add(velocity.multiply(sample.worldTick() - originTick));
            double error = predicted.distanceTo(sample.pos());
            sumSquaredError += error * error;
        }
        double rmsError = Math.sqrt(sumSquaredError / n);
        return new TrackedTarget(latest.uuid(), samples.size(), originTick, posAtOrigin,
                velocity, latest, rmsError, true);
    }
}
