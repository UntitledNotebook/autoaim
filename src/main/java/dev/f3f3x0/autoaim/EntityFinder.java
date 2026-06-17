package dev.f3f3x0.autoaim;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;

import java.util.Optional;

final class EntityFinder {
    private EntityFinder() {
    }

    static Optional<Entity> byName(MinecraftClient client, String name) {
        if (client.world == null || name == null || name.isBlank()) {
            return Optional.empty();
        }
        for (Entity entity : client.world.getEntities()) {
            if (name.equals(entity.getName().getString()) && entity.isAlive()) {
                return Optional.of(entity);
            }
        }
        return Optional.empty();
    }

    static Optional<Entity> nearestOther(MinecraftClient client) {
        if (client.world == null || client.player == null) {
            return Optional.empty();
        }
        Entity self = client.player;
        Entity best = null;
        double bestDist = Double.MAX_VALUE;
        for (Entity entity : client.world.getEntities()) {
            if (entity == self || !entity.isAlive()) {
                continue;
            }
            double dist = entity.squaredDistanceTo(self);
            if (dist < bestDist) {
                best = entity;
                bestDist = dist;
            }
        }
        return Optional.ofNullable(best);
    }

    static Optional<Entity> nearestOtherPlayer(MinecraftClient client) {
        if (client.world == null || client.player == null) {
            return Optional.empty();
        }
        Entity self = client.player;
        Entity best = null;
        double bestDist = Double.MAX_VALUE;
        for (Entity entity : client.world.getEntities()) {
            if (entity == self || !entity.isAlive() || !(entity instanceof PlayerEntity)) {
                continue;
            }
            double dist = entity.squaredDistanceTo(self);
            if (dist < bestDist) {
                best = entity;
                bestDist = dist;
            }
        }
        return Optional.ofNullable(best);
    }
}
