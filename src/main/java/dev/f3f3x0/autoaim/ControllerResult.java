package dev.f3f3x0.autoaim;

record ControllerResult(AimSolution solution, boolean applied, String status) {
    static ControllerResult skipped(String status) {
        return new ControllerResult(AimSolution.invalid(status), false, status);
    }
}
