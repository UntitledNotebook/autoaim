package dev.f3f3x0.autoaim;

import net.minecraft.util.math.Vec3d;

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
