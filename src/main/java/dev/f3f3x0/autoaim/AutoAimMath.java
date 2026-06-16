package dev.f3f3x0.autoaim;

import net.minecraft.util.math.Vec3d;

final class AutoAimMath {
    private AutoAimMath() {
    }

    static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    static Vec3d forwardVector(double yawDeg, double pitchDeg) {
        double yaw = Math.toRadians(yawDeg);
        double pitch = Math.toRadians(pitchDeg);
        return new Vec3d(
                -Math.sin(yaw) * Math.cos(pitch),
                -Math.sin(pitch),
                Math.cos(yaw) * Math.cos(pitch)
        ).normalize();
    }

    static Vec3d rightVector(double yawDeg) {
        double yaw = Math.toRadians(yawDeg);
        return new Vec3d(-Math.cos(yaw), 0.0, -Math.sin(yaw)).normalize();
    }

    static Vec3d upVector(Vec3d right, Vec3d forward) {
        return new Vec3d(
                right.y * forward.z - right.z * forward.y,
                right.z * forward.x - right.x * forward.z,
                right.x * forward.y - right.y * forward.x
        ).normalize();
    }

    static boolean isFinite(double value) {
        return !Double.isNaN(value) && !Double.isInfinite(value);
    }

    static boolean isFinite(Vec3d vec) {
        return isFinite(vec.x) && isFinite(vec.y) && isFinite(vec.z);
    }
}
