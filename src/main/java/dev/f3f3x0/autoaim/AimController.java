package dev.f3f3x0.autoaim;

import net.minecraft.client.network.ClientPlayerEntity;

final class AimController {
    private final ArrowInterceptSolver solver = new ArrowInterceptSolver();

    ControllerResult update(ClientPlayerEntity player, TrackedTarget target, BowState bow, long worldTick) {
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
        if (!bow.fullDraw()) {
            return new ControllerResult(solution, false, "bow_not_full_draw");
        }

        player.setYaw((float) solution.yawDeg());
        player.setPitch((float) solution.pitchDeg());
        return new ControllerResult(solution, true, "aim_applied");
    }
}
