package dev.f3f3x0.autoaim;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.rule.GameRules;

import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

final class SparkyrageDatasetScenario {
    private static final double SCENE_PLAYER_X = 0.5;
    private static final double SCENE_PLAYER_Z = 0.5;
    private static final double SCENE_GROUND_Y = -60.0;
    private static final int PREPARE_TICKS = 60;
    private static final int DEFAULT_TARGET_READY_TICKS = 80;
    private static final int DEFAULT_CAPTURE_DELAY_TICKS = 220;

    private final Config config;
    private final CaptureRequester captureRequester;
    private final StatusSender statusSender;
    private int phase;
    private long phaseStartTick;
    private int capturedCount;
    private boolean captureRequested;
    private boolean scenePositioned;
    private SceneCase currentCase;

    SparkyrageDatasetScenario(Config config, CaptureRequester captureRequester, StatusSender statusSender) {
        this.config = config;
        this.captureRequester = captureRequester;
        this.statusSender = statusSender;
    }

    static String targetName() {
        return System.getProperty("autoaim.targetName", "sparkyrage");
    }

    void tick(MinecraftClient client, long tickCounter, boolean oracleAimEnabled) {
        if (client.player == null || client.world == null || client.getServer() == null) {
            return;
        }

        if (phase == 0) {
            phase = 1;
            phaseStartTick = tickCounter;
            scenePositioned = false;
            currentCase = nextCase();
            statusSender.send(client, "autoaim preparing sparkyrage dataset: "
                    + config.captureTarget + " capture(s), mode=" + config.caseMode);
            prepareWorld(client);
            runServerCommand(client, "player " + config.targetName + " spawn");
            return;
        }

        if (phase == 1 && tickCounter - phaseStartTick > PREPARE_TICKS) {
            phase = 2;
            phaseStartTick = tickCounter;
            scenePositioned = false;
            statusSender.send(client, "autoaim positioning sparkyrage");
        }

        Optional<Entity> target = EntityFinder.byName(client, config.targetName);
        if (phase >= 2 && target.isPresent() && !scenePositioned) {
            placeSceneOnce(client, oracleAimEnabled);
            phaseStartTick = tickCounter;
        }

        if (phase == 2 && scenePositioned && target.isPresent()
                && tickCounter - phaseStartTick > config.targetReadyTicks) {
            phase = 3;
            phaseStartTick = tickCounter;
            statusSender.send(client, "autoaim target visible; waiting for clean capture");
        }

        if (phase == 3
                && !captureRequested
                && target.isPresent()
                && tickCounter - phaseStartTick > config.captureDelayTicks) {
            captureRequested = true;
            captureRequester.request(client, "sparkyrage_inworld");
        }
    }

    void onCaptureSaved(MinecraftClient client, long tickCounter) {
        capturedCount++;
        statusSender.send(client, "autoaim scenario capture "
                + capturedCount + "/" + config.captureTarget + " " + currentCase.summary());
        if (capturedCount >= config.captureTarget) {
            runServerCommand(client, "player " + config.targetName + " stop");
            if (config.exitAfterCapture) {
                client.scheduleStop();
            }
            return;
        }

        captureRequested = false;
        scenePositioned = false;
        currentCase = nextCase();
        phase = 2;
        phaseStartTick = tickCounter;
    }

    private void prepareWorld(MinecraftClient client) {
        disableSpawningRules(client);
        runServerCommand(client, "difficulty peaceful");
        runServerCommand(client, "kill @e[type=!minecraft:player]");
        runServerCommand(client, "time set noon");
        runServerCommand(client, "weather clear");
    }

    private SceneCase nextCase() {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        boolean centered = "sparkyrage_center".equals(config.scenarioName);
        boolean cameraAir = config.cameraMode.chooseAir(random);
        boolean walking = config.targetMotion.chooseWalking(random);

        double playerY = cameraAir ? SCENE_GROUND_Y + random.nextDouble(3.0, 8.0) : SCENE_GROUND_Y;
        float playerYaw = (float) random.nextDouble(-180.0, 180.0);
        float playerPitch = cameraAir
                ? (float) random.nextDouble(14.0, 34.0)
                : (float) random.nextDouble(-6.0, 10.0);

        double depth = randomRange(random, config.depthMin, config.depthMax);
        double lateralLimit = depth * (walking ? 0.38 : 0.48);
        double lateral = centered ? 0.0 : random.nextDouble(-lateralLimit, lateralLimit);
        Vec3d targetPos = localGroundPoint(playerYaw, depth, lateral);

        double targetYaw = config.targetYawMode.chooseYaw(random, targetPos.x, targetPos.z);
        double targetPitch = random.nextDouble(-35.0, 35.0);

        return new SceneCase(
                playerY,
                playerYaw,
                playerPitch,
                targetPos.x,
                targetPos.z,
                targetYaw,
                targetPitch,
                walking ? TargetMotion.WALKING : TargetMotion.STANDING,
                cameraAir
        );
    }

    private void placeSceneOnce(MinecraftClient client, boolean oracleAimEnabled) {
        scenePositioned = true;
        SceneCase scene = currentCase == null ? nextCase() : currentCase;

        runServerCommand(client, "player " + config.targetName + " stop");

        if (config.lockScenePlayer) {
            String selfName = client.player.getName().getString();
            runServerCommand(client, "gamemode creative " + selfName);
            runServerCommand(client, String.format(Locale.ROOT,
                    "tp %s %.6f %.6f %.6f %.6f %.6f",
                    selfName,
                    SCENE_PLAYER_X,
                    scene.playerY,
                    SCENE_PLAYER_Z,
                    scene.playerYaw,
                    scene.playerPitch));
            client.player.setYaw(scene.playerYaw);
            client.player.setPitch(scene.playerPitch);
            client.player.setVelocity(Vec3d.ZERO);
            setFlyingState(client.player, scene.cameraAir);
        }

        runServerCommand(client, "gamemode survival " + config.targetName);
        runServerCommand(client, String.format(Locale.ROOT,
                "tp %s %.6f %.6f %.6f %.6f %.6f",
                config.targetName,
                scene.targetX,
                SCENE_GROUND_Y,
                scene.targetZ,
                scene.targetYaw,
                scene.targetPitch));
        runServerCommand(client, "effect give " + config.targetName + " minecraft:glowing 30 0 true");
        if (scene.targetMotion == TargetMotion.WALKING) {
            runServerCommand(client, "player " + config.targetName + " move forward");
        }
        if (!oracleAimEnabled) {
            runServerCommand(client, "kill @e[type=!minecraft:player]");
        }
        runServerCommand(client, "time set noon");
        runServerCommand(client, "weather clear");
    }

    private static void setFlyingState(ClientPlayerEntity player, boolean flying) {
        player.getAbilities().allowFlying = flying || player.getAbilities().creativeMode;
        player.getAbilities().flying = flying;
        player.sendAbilitiesUpdate();
    }

    private static Vec3d localGroundPoint(double yawDeg, double depth, double lateral) {
        Vec3d forward = AutoAimMath.forwardVector(yawDeg, 0.0);
        Vec3d right = AutoAimMath.rightVector(yawDeg);
        return new Vec3d(SCENE_PLAYER_X, SCENE_GROUND_Y, SCENE_PLAYER_Z)
                .add(forward.multiply(depth))
                .add(right.multiply(lateral));
    }

    private static double yawFacingCamera(double targetX, double targetZ) {
        double dx = SCENE_PLAYER_X - targetX;
        double dz = SCENE_PLAYER_Z - targetZ;
        return Math.toDegrees(Math.atan2(-dx, dz));
    }

    private static double randomRange(ThreadLocalRandom random, double min, double max) {
        if (max <= min) {
            return min;
        }
        return random.nextDouble(min, max);
    }

    private void runServerCommand(MinecraftClient client, String command) {
        MinecraftServer server = client.getServer();
        if (server == null) {
            return;
        }
        server.execute(() -> server.getCommandManager().parseAndExecute(server.getCommandSource(), command));
    }

    private void disableSpawningRules(MinecraftClient client) {
        MinecraftServer server = client.getServer();
        if (server == null) {
            return;
        }
        server.execute(() -> server.getWorlds().forEach(world -> {
            GameRules rules = world.getGameRules();
            rules.setValue(GameRules.DO_MOB_SPAWNING, false, server);
            rules.setValue(GameRules.SPAWN_MONSTERS, false, server);
            rules.setValue(GameRules.SPAWN_PATROLS, false, server);
            rules.setValue(GameRules.SPAWN_PHANTOMS, false, server);
            rules.setValue(GameRules.SPAWN_WANDERING_TRADERS, false, server);
            rules.setValue(GameRules.SPAWN_WARDENS, false, server);
            rules.setValue(GameRules.SPAWNER_BLOCKS_WORK, false, server);
            rules.setValue(GameRules.DO_MOB_GRIEFING, false, server);
        }));
    }

    record Config(
            String scenarioName,
            String targetName,
            int captureTarget,
            int targetReadyTicks,
            int captureDelayTicks,
            double depthMin,
            double depthMax,
            boolean exitAfterCapture,
            boolean lockScenePlayer,
            CaseMode caseMode,
            CameraMode cameraMode,
            TargetMotionMode targetMotion,
            TargetYawMode targetYawMode
    ) {
        static Config fromSystemProperties() {
            String scenario = System.getProperty("autoaim.scenario", "sparkyrage_mixed_random");
            String targetName = SparkyrageDatasetScenario.targetName();
            boolean exitAfterCapture = Boolean.getBoolean("autoaim.exitAfterScenarioCapture");
            boolean lockScenePlayer = Boolean.getBoolean("autoaim.lockScenePlayer") || exitAfterCapture;

            double depthMin = AutoAimProperties.positiveDouble("autoaim.scenarioDepthMin", 5.0);
            double depthMax = AutoAimProperties.positiveDouble("autoaim.scenarioDepthMax", 25.0);
            if (Double.isFinite(depthMin) && Double.isFinite(depthMax) && depthMax < depthMin) {
                double tmp = depthMin;
                depthMin = depthMax;
                depthMax = tmp;
            }

            CaseMode caseMode = CaseMode.from(System.getProperty("autoaim.scenarioCaseMode", "mixed"));
            CameraMode cameraMode = CameraMode.from(
                    System.getProperty("autoaim.scenarioCameraMode", defaultCameraMode(scenario)));
            TargetMotionMode targetMotion = TargetMotionMode.from(
                    System.getProperty("autoaim.scenarioTargetMotion", "mixed"));
            TargetYawMode targetYawMode = TargetYawMode.from(
                    System.getProperty("autoaim.scenarioTargetYawMode", defaultYawMode(scenario)));

            return new Config(
                    scenario,
                    targetName,
                    AutoAimProperties.positiveInt("autoaim.scenarioCaptures", 1),
                    AutoAimProperties.nonNegativeInt("autoaim.scenarioTargetReadyTicks", DEFAULT_TARGET_READY_TICKS),
                    AutoAimProperties.nonNegativeInt("autoaim.scenarioCaptureDelayTicks", DEFAULT_CAPTURE_DELAY_TICKS),
                    depthMin,
                    depthMax,
                    exitAfterCapture,
                    lockScenePlayer,
                    caseMode,
                    cameraMode,
                    targetMotion,
                    targetYawMode
            );
        }

        private static String defaultCameraMode(String scenario) {
            if ("sparkyrage_air_random".equals(scenario)
                    || "sparkyrage_air".equals(scenario)
                    || "sparkyrage_case2".equals(scenario)) {
                return "air";
            }
            if ("sparkyrage_ground_random".equals(scenario) || "sparkyrage_center".equals(scenario)) {
                return "ground";
            }
            return "mixed";
        }

        private static String defaultYawMode(String scenario) {
            return "sparkyrage_center".equals(scenario) ? "face_camera" : "mixed";
        }
    }

    private record SceneCase(
            double playerY,
            float playerYaw,
            float playerPitch,
            double targetX,
            double targetZ,
            double targetYaw,
            double targetPitch,
            TargetMotion targetMotion,
            boolean cameraAir
    ) {
        String summary() {
            return (cameraAir ? "air" : "ground") + "/" + targetMotion.name().toLowerCase(Locale.ROOT);
        }
    }

    enum CaseMode {
        MIXED;

        static CaseMode from(String value) {
            return MIXED;
        }
    }

    enum CameraMode {
        MIXED,
        GROUND,
        AIR;

        boolean chooseAir(ThreadLocalRandom random) {
            return switch (this) {
                case AIR -> true;
                case GROUND -> false;
                case MIXED -> random.nextBoolean();
            };
        }

        static CameraMode from(String value) {
            if ("air".equalsIgnoreCase(value)) {
                return AIR;
            }
            if ("ground".equalsIgnoreCase(value)) {
                return GROUND;
            }
            return MIXED;
        }
    }

    enum TargetMotionMode {
        MIXED,
        STANDING,
        WALKING;

        boolean chooseWalking(ThreadLocalRandom random) {
            return switch (this) {
                case WALKING -> true;
                case STANDING -> false;
                case MIXED -> random.nextBoolean();
            };
        }

        static TargetMotionMode from(String value) {
            if ("walking".equalsIgnoreCase(value) || "walk".equalsIgnoreCase(value)) {
                return WALKING;
            }
            if ("standing".equalsIgnoreCase(value) || "stand".equalsIgnoreCase(value)) {
                return STANDING;
            }
            return MIXED;
        }
    }

    enum TargetMotion {
        STANDING,
        WALKING
    }

    enum TargetYawMode {
        MIXED,
        RANDOM,
        FACE_CAMERA;

        double chooseYaw(ThreadLocalRandom random, double targetX, double targetZ) {
            return switch (this) {
                case FACE_CAMERA -> yawFacingCamera(targetX, targetZ);
                case RANDOM -> random.nextDouble(-180.0, 180.0);
                case MIXED -> random.nextBoolean()
                        ? yawFacingCamera(targetX, targetZ)
                        : random.nextDouble(-180.0, 180.0);
            };
        }

        static TargetYawMode from(String value) {
            if ("random".equalsIgnoreCase(value)) {
                return RANDOM;
            }
            if ("face_camera".equalsIgnoreCase(value) || "facing".equalsIgnoreCase(value)) {
                return FACE_CAMERA;
            }
            return MIXED;
        }
    }

    @FunctionalInterface
    interface CaptureRequester {
        void request(MinecraftClient client, String reason);
    }

    @FunctionalInterface
    interface StatusSender {
        void send(MinecraftClient client, String message);
    }
}
