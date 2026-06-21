package dev.f3f3x0.autoaim;

import net.minecraft.entity.Entity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

record TargetObservation(
        String uuid,
        String name,
        long clientTick,
        long worldTick,
        long nanoTime,
        Vec3d pos,
        Vec3d eyePos,
        Vec3d velocity,
        Box box
) {
    static TargetObservation fromEntity(Entity target, long clientTick, long worldTick, long nanoTime) {
        Vec3d pos = new Vec3d(target.getX(), target.getY(), target.getZ());
        return new TargetObservation(
                target.getUuidAsString(),
                target.getName().getString(),
                clientTick,
                worldTick,
                nanoTime,
                pos,
                target.getEyePos(),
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
                + "\"eye\":" + AutoAimJson.vec(eyePos) + ","
                + "\"velocity\":" + AutoAimJson.vec(velocity) + ","
                + "\"aabb\":" + AutoAimJson.box(box)
                + "}";
    }
}
