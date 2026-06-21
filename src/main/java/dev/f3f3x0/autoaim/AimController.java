package dev.f3f3x0.autoaim;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;

final class AimController {
    private final ArrowInterceptSolver solver = new ArrowInterceptSolver();

    ControllerResult update(ClientPlayerEntity player, TrackedTarget target, BowState bow, long worldTick) {
        return update(player, null, target, bow, worldTick, false);
    }

    ControllerResult update(MinecraftClient client,
                            TrackedTarget target,
                            BowState bow,
                            long worldTick,
                            boolean autoRelease) {
        if (client == null || client.player == null) {
            return ControllerResult.skipped("no_player");
        }
        return update(client.player, client.interactionManager, target, bow, worldTick, autoRelease);
    }

    private ControllerResult update(ClientPlayerEntity player,
                                    ClientPlayerInteractionManager interactionManager,
                                    TrackedTarget target,
                                    BowState bow,
                                    long worldTick,
                                    boolean autoRelease) {
        if (target == null) {
            return ControllerResult.skipped("no_target_track");
        }
        if (!bow.holdingBow()) {
            return ControllerResult.skipped("not_holding_bow");
        }
        if (!bow.drawing()) {
            return ControllerResult.skipped("bow_not_drawing");
        }

        AimSolution solution = solver.solve(player, target, bow, worldTick);
        if (!solution.valid()) {
            return new ControllerResult(solution, false, solution.failureReason());
        }

        applyLook(player, solution);
        if (!autoRelease) {
            return new ControllerResult(solution, true,
                    bow.fullDraw() ? "aim_applied" : "aim_applied_wait_full_draw");
        }
        if (!bow.fullDraw()) {
            return new ControllerResult(solution, true, "aim_applied_wait_full_draw");
        }
        sendLookPacket(player, solution);
        if (interactionManager == null) {
            return new ControllerResult(solution, true, "aim_applied_no_interaction_manager");
        }
        interactionManager.stopUsingItem(player);
        return new ControllerResult(solution, true, "aim_applied_release_requested");
    }

    private static void applyLook(ClientPlayerEntity player, AimSolution solution) {
        player.setYaw((float) solution.yawDeg());
        player.setPitch((float) solution.pitchDeg());
        player.setHeadYaw((float) solution.yawDeg());
    }

    private static void sendLookPacket(ClientPlayerEntity player, AimSolution solution) {
        player.networkHandler.sendPacket(new PlayerMoveC2SPacket.LookAndOnGround(
                (float) solution.yawDeg(),
                (float) solution.pitchDeg(),
                player.isOnGround(),
                player.horizontalCollision
        ));
    }
}
