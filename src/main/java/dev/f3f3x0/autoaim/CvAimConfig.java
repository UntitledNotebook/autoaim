package dev.f3f3x0.autoaim;

record CvAimConfig(
        String host,
        int port,
        int captureEveryTicks,
        int maxResultAgeTicks,
        double minConfidence,
        double groundY,
        double playerWidth,
        double playerHeight,
        boolean autoRelease
) {
    static CvAimConfig fromSystemProperties() {
        return new CvAimConfig(
                AutoAimProperties.stringValue("autoaim.cv.host", "127.0.0.1"),
                AutoAimProperties.positiveInt("autoaim.cv.port", 47651),
                AutoAimProperties.positiveInt("autoaim.cv.captureEveryTicks", 2),
                AutoAimProperties.positiveInt("autoaim.cv.maxResultAgeTicks", 3),
                AutoAimProperties.positiveDouble("autoaim.cv.minConfidence", 0.50),
                AutoAimProperties.doubleValue("autoaim.cv.groundY", -60.0),
                AutoAimProperties.positiveDouble("autoaim.cv.playerWidth", 0.6),
                AutoAimProperties.positiveDouble("autoaim.cv.playerHeight", 1.8),
                AutoAimProperties.booleanValue("autoaim.cv.autoRelease", false)
        );
    }
}
