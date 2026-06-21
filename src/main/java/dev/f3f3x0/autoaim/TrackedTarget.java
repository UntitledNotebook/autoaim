package dev.f3f3x0.autoaim;

import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

record TrackedTarget(
        String uuid,
        int sampleCount,
        long originTick,
        Vec3d posAtOrigin,
        Vec3d velocityPerTick,
        TargetObservation latestSample,
        double rmsError,
        boolean fitted
) {
    Vec3d positionAt(double worldTick) {
        return posAtOrigin.add(velocityPerTick.multiply(worldTick - originTick));
    }

    Vec3d eyeAt(double worldTick) {
        Vec3d pos = positionAt(worldTick);
        Vec3d eyeOffset = latestSample.eyePos().subtract(latestSample.pos());
        return pos.add(eyeOffset);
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
                + "\"current_eye\":" + AutoAimJson.vec(eyeAt(currentWorldTick)) + ","
                + "\"rms_error\":" + AutoAimJson.format(rmsError)
                + "}";
    }
}
