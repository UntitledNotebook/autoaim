package dev.f3f3x0.autoaim;

enum AimMode {
    ORACLE("oracle"),
    CV("cv");

    private final String jsonName;

    AimMode(String jsonName) {
        this.jsonName = jsonName;
    }

    String jsonName() {
        return jsonName;
    }
}
