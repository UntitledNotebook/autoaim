package dev.f3f3x0.autoaim;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.Framebuffer;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.util.InputUtil;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.entity.Entity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.rule.GameRules;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

public final class AutoAimClient implements ClientModInitializer {
    private static final DateTimeFormatter SESSION_FORMAT =
            DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss").withZone(ZoneOffset.UTC);
    private static final KeyBinding.Category AUTOAIM_CATEGORY =
            KeyBinding.Category.create(Identifier.of("autoaim", "dataset"));
    private static final double SCENE_GROUND_Y = -60.0;
    private static final double SCENE_TARGET_Z = 8.0;

    private KeyBinding captureKey;
    private KeyBinding burstKey;
    private DatasetSession session;
    private boolean burstEnabled;
    private int burstEveryTicks = 5;
    private long tickCounter;
    private boolean autoCapturePending;
    private boolean exitAfterAutocapture;
    private boolean exitAfterScenarioCapture;
    private String scenario;
    private String targetName;
    private int scenarioPhase;
    private long scenarioPhaseStartTick;
    private long lastPositionCommandTick;
    private boolean scenarioCaptureRequested;

    @Override
    public void onInitializeClient() {
        captureKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.autoaim.capture_frame",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_K,
                AUTOAIM_CATEGORY
        ));
        burstKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.autoaim.toggle_burst",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_B,
                AUTOAIM_CATEGORY
        ));

        autoCapturePending = Boolean.getBoolean("autoaim.autocapture");
        exitAfterAutocapture = Boolean.getBoolean("autoaim.exitAfterAutocapture");
        exitAfterScenarioCapture = Boolean.getBoolean("autoaim.exitAfterScenarioCapture");
        scenario = System.getProperty("autoaim.scenario", "");
        targetName = System.getProperty("autoaim.targetName", "sparkyrage");
        ClientTickEvents.END_CLIENT_TICK.register(this::onClientTick);
    }

    private void onClientTick(MinecraftClient client) {
        tickCounter++;
        ensureSession(client);

        while (captureKey.wasPressed()) {
            requestCapture(client, "manual_key");
        }
        while (burstKey.wasPressed()) {
            burstEnabled = !burstEnabled;
            sendStatus(client, "autoaim burst capture " + (burstEnabled ? "enabled" : "disabled"));
        }

        if ("sparkyrage".equals(scenario)) {
            runSparkyrageScenario(client);
            return;
        }

        if (autoCapturePending && tickCounter > 80) {
            autoCapturePending = false;
            requestCapture(client, "auto_startup");
        }
        if (burstEnabled && tickCounter % burstEveryTicks == 0) {
            requestCapture(client, "burst");
        }
    }

    private void requestCapture(MinecraftClient client, String reason) {
        ensureSession(client);
        if (session == null || session.captureInFlight.get()) {
            return;
        }

        Framebuffer framebuffer = client.getFramebuffer();
        if (framebuffer == null) {
            return;
        }

        StateSnapshot state = StateSnapshot.from(client, tickCounter, reason);
        session.captureInFlight.set(true);
        ScreenshotRecorder.takeScreenshot(framebuffer, image -> {
            try (image) {
                session.writeFrame(image, state);
                sendStatus(client, "autoaim saved " + state.frameId + ".png");
                if (exitAfterAutocapture && "auto_startup".equals(reason)) {
                    client.scheduleStop();
                }
                if (exitAfterScenarioCapture && reason.startsWith("sparkyrage_")) {
                    client.scheduleStop();
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            } finally {
                session.captureInFlight.set(false);
            }
        });
    }

    private void runSparkyrageScenario(MinecraftClient client) {
        if (client.player == null || client.world == null || client.getServer() == null) {
            return;
        }

        if (scenarioPhase == 0) {
            scenarioPhase = 1;
            scenarioPhaseStartTick = tickCounter;
            sendStatus(client, "autoaim preparing superflat sparkyrage scene");
            disableSpawningRules(client);
            runServerCommand(client, "difficulty peaceful");
            runServerCommand(client, "kill @e[type=!minecraft:player]");
            runServerCommand(client, "time set noon");
            runServerCommand(client, "weather clear");
            runServerCommand(client, "player " + targetName + " spawn");
            return;
        }

        if (scenarioPhase == 1 && tickCounter - scenarioPhaseStartTick > 60) {
            scenarioPhase = 2;
            scenarioPhaseStartTick = tickCounter;
            sendStatus(client, "autoaim positioning sparkyrage");
        }

        if (scenarioPhase >= 2) {
            keepScenePositioned(client);
        }

        Optional<Entity> target = findEntityByName(client, targetName);
        if (scenarioPhase == 2 && target.isPresent() && tickCounter - scenarioPhaseStartTick > 80) {
            scenarioPhase = 3;
            scenarioPhaseStartTick = tickCounter;
            sendStatus(client, "autoaim target visible; capturing projected label");
        }

        if (scenarioPhase == 3 && !scenarioCaptureRequested && target.isPresent()) {
            scenarioCaptureRequested = true;
            requestCapture(client, "sparkyrage_inworld");
        }
    }

    private void keepScenePositioned(MinecraftClient client) {
        client.player.setYaw(0.0f);
        client.player.setPitch(0.0f);

        if (tickCounter - lastPositionCommandTick < 10) {
            return;
        }
        lastPositionCommandTick = tickCounter;

        String selfName = client.player.getName().getString();
        runServerCommand(client, "gamemode creative " + selfName);
        runServerCommand(client, "tp " + selfName + " 0 " + SCENE_GROUND_Y + " 0 0 0");
        runServerCommand(client, "gamemode survival " + targetName);
        runServerCommand(client, "tp " + targetName + " 0 " + SCENE_GROUND_Y + " " + SCENE_TARGET_Z + " 180 0");
        runServerCommand(client, "effect give " + targetName + " minecraft:glowing 30 0 true");
        runServerCommand(client, "kill @e[type=!minecraft:player]");
        runServerCommand(client, "time set noon");
        runServerCommand(client, "weather clear");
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

    private void ensureSession(MinecraftClient client) {
        if (session != null) {
            return;
        }
        Path root = client.runDirectory.toPath()
                .resolve("../../data/sessions")
                .normalize()
                .toAbsolutePath();
        session = DatasetSession.create(root);
        sendStatus(client, "autoaim session " + session.sessionId);
    }

    private void sendStatus(MinecraftClient client, String message) {
        if (client.player != null) {
            client.player.sendMessage(Text.literal(message), false);
        } else {
            System.out.println("[AutoAim] " + message);
        }
    }

    private record DatasetSession(
            String sessionId,
            Path directory,
            Path framesDirectory,
            Path metadataFile,
            AtomicBoolean captureInFlight
    ) {
        static DatasetSession create(Path root) {
            String sessionId = SESSION_FORMAT.format(Instant.now()) + "_" + UUID.randomUUID().toString().substring(0, 8);
            Path directory = root.resolve(sessionId);
            Path framesDirectory = directory.resolve("frames");
            Path metadataFile = directory.resolve("frames.jsonl");
            try {
                Files.createDirectories(framesDirectory);
                Files.writeString(metadataFile, "", StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return new DatasetSession(sessionId, directory, framesDirectory, metadataFile, new AtomicBoolean(false));
        }

        void writeFrame(NativeImage image, StateSnapshot state) throws IOException {
            Path framePath = framesDirectory.resolve(state.frameId + ".png");
            image.writeTo(framePath);
            String relativePath = directory.relativize(framePath).toString().replace('\\', '/');
            Files.writeString(metadataFile, state.toJson(relativePath, image.getWidth(), image.getHeight()) + "\n",
                    StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        }
    }

    private record StateSnapshot(
            String frameId,
            String reason,
            long clientTick,
            long worldTick,
            long nanoTime,
            double fovDeg,
            String dimension,
            Optional<EntitySnapshot> player,
            Optional<EntitySnapshot> target
    ) {
        static StateSnapshot from(MinecraftClient client, long tickCounter, String reason) {
            long worldTick = client.world == null ? -1L : client.world.getTime();
            double fovDeg = client.options == null ? 70.0 : client.options.getFov().getValue();
            String dimension = client.world == null ? "none" : client.world.getRegistryKey().getValue().toString();
            Optional<EntitySnapshot> player = Optional.ofNullable(client.player).map(EntitySnapshot::from);
            Optional<EntitySnapshot> target = findTargetEntity(client).map(EntitySnapshot::from);
            String frameId = String.format(Locale.ROOT, "frame_%08d", tickCounter);
            return new StateSnapshot(frameId, reason, tickCounter, worldTick, System.nanoTime(),
                    fovDeg, dimension, player, target);
        }

        private static Optional<Entity> findTargetEntity(MinecraftClient client) {
            String configuredTarget = System.getProperty("autoaim.targetName", "");
            if (!configuredTarget.isBlank()) {
                Optional<Entity> named = findEntityByName(client, configuredTarget);
                if (named.isPresent()) {
                    return named;
                }
            }
            return findNearestOtherEntity(client);
        }

        private static Optional<Entity> findNearestOtherEntity(MinecraftClient client) {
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

        String toJson(String imagePath, int width, int height) {
            String label = ProjectedLabel.from(player, target, width, height, fovDeg)
                    .map(ProjectedLabel::toJson)
                    .orElse("{\"source\":\"none\",\"class_id\":0,\"visible\":false}");
            return "{"
                    + "\"schema_version\":\"autoaim_frame_v0\","
                    + "\"frame_id\":\"" + frameId + "\","
                    + "\"image_path\":\"" + escape(imagePath) + "\","
                    + "\"width\":" + width + ","
                    + "\"height\":" + height + ","
                    + "\"capture_reason\":\"" + escape(reason) + "\","
                    + "\"client_tick\":" + clientTick + ","
                    + "\"world_tick\":" + worldTick + ","
                    + "\"nano_time\":" + nanoTime + ","
                    + "\"fov_deg\":" + format(fovDeg) + ","
                    + "\"dimension\":\"" + escape(dimension) + "\","
                    + "\"player\":" + player.map(EntitySnapshot::toJson).orElse("null") + ","
                    + "\"oracle_target\":" + target.map(EntitySnapshot::toJson).orElse("null") + ","
                    + "\"label_2d\":" + label
                    + "}";
        }
    }

    private record EntitySnapshot(
            String uuid,
            String name,
            String type,
            double x,
            double y,
            double z,
            double vx,
            double vy,
            double vz,
            double eyeX,
            double eyeY,
            double eyeZ,
            float yaw,
            float pitch,
            Box box
    ) {
        static EntitySnapshot from(Entity entity) {
            Vec3d pos = new Vec3d(entity.getX(), entity.getY(), entity.getZ());
            Vec3d velocity = entity.getVelocity();
            Vec3d eye = entity.getEyePos();
            return new EntitySnapshot(entity.getUuidAsString(), entity.getName().getString(), entity.getType().toString(),
                    pos.x, pos.y, pos.z, velocity.x, velocity.y, velocity.z,
                    eye.x, eye.y, eye.z,
                    entity.getYaw(), entity.getPitch(), entity.getBoundingBox());
        }

        String toJson() {
            return "{"
                    + "\"uuid\":\"" + escape(uuid) + "\","
                    + "\"name\":\"" + escape(name) + "\","
                    + "\"type\":\"" + escape(type) + "\","
                    + "\"pos\":[" + format(x) + "," + format(y) + "," + format(z) + "],"
                    + "\"velocity\":[" + format(vx) + "," + format(vy) + "," + format(vz) + "],"
                    + "\"eye\":[" + format(eyeX) + "," + format(eyeY) + "," + format(eyeZ) + "],"
                    + "\"yaw_deg\":" + format(yaw) + ","
                    + "\"pitch_deg\":" + format(pitch) + ","
                    + "\"aabb\":{"
                    + "\"min\":[" + format(box.minX) + "," + format(box.minY) + "," + format(box.minZ) + "],"
                    + "\"max\":[" + format(box.maxX) + "," + format(box.maxY) + "," + format(box.maxZ) + "]"
                    + "}"
                    + "}";
        }
    }

    private record ProjectedLabel(
            double xCenter,
            double yCenter,
            double width,
            double height,
            double xMin,
            double yMin,
            double xMax,
            double yMax,
            int projectedCorners
    ) {
        static Optional<ProjectedLabel> from(Optional<EntitySnapshot> player,
                                             Optional<EntitySnapshot> target,
                                             int imageWidth,
                                             int imageHeight,
                                             double fovDeg) {
            if (player.isEmpty() || target.isEmpty()) {
                return Optional.empty();
            }

            EntitySnapshot camera = player.get();
            EntitySnapshot entity = target.get();
            double yaw = Math.toRadians(camera.yaw);
            double pitch = Math.toRadians(camera.pitch);

            Vec3d forward = new Vec3d(
                    -Math.sin(yaw) * Math.cos(pitch),
                    -Math.sin(pitch),
                    Math.cos(yaw) * Math.cos(pitch)
            ).normalize();
            Vec3d right = new Vec3d(Math.cos(yaw), 0.0, Math.sin(yaw)).normalize();
            Vec3d up = forward.crossProduct(right).normalize();
            Vec3d origin = new Vec3d(camera.eyeX, camera.eyeY, camera.eyeZ);

            double verticalFov = Math.toRadians(fovDeg);
            double aspect = (double) imageWidth / (double) imageHeight;
            double horizontalFov = 2.0 * Math.atan(Math.tan(verticalFov / 2.0) * aspect);
            double tanHalfHorizontal = Math.tan(horizontalFov / 2.0);
            double tanHalfVertical = Math.tan(verticalFov / 2.0);

            double minX = Double.POSITIVE_INFINITY;
            double minY = Double.POSITIVE_INFINITY;
            double maxX = Double.NEGATIVE_INFINITY;
            double maxY = Double.NEGATIVE_INFINITY;
            int projected = 0;

            double[] xs = {entity.box.minX, entity.box.maxX};
            double[] ys = {entity.box.minY, entity.box.maxY};
            double[] zs = {entity.box.minZ, entity.box.maxZ};
            for (double x : xs) {
                for (double y : ys) {
                    for (double z : zs) {
                        Vec3d rel = new Vec3d(x, y, z).subtract(origin);
                        double depth = rel.dotProduct(forward);
                        if (depth <= 0.05) {
                            continue;
                        }
                        double camX = rel.dotProduct(right);
                        double camY = rel.dotProduct(up);
                        double screenX = imageWidth * 0.5 + (camX / (depth * tanHalfHorizontal)) * imageWidth * 0.5;
                        double screenY = imageHeight * 0.5 - (camY / (depth * tanHalfVertical)) * imageHeight * 0.5;
                        minX = Math.min(minX, screenX);
                        minY = Math.min(minY, screenY);
                        maxX = Math.max(maxX, screenX);
                        maxY = Math.max(maxY, screenY);
                        projected++;
                    }
                }
            }

            if (projected == 0) {
                return Optional.empty();
            }

            double clippedMinX = clamp(minX, 0.0, imageWidth);
            double clippedMinY = clamp(minY, 0.0, imageHeight);
            double clippedMaxX = clamp(maxX, 0.0, imageWidth);
            double clippedMaxY = clamp(maxY, 0.0, imageHeight);
            double boxWidth = clippedMaxX - clippedMinX;
            double boxHeight = clippedMaxY - clippedMinY;
            if (boxWidth <= 1.0 || boxHeight <= 1.0) {
                return Optional.empty();
            }

            return Optional.of(new ProjectedLabel(
                    (clippedMinX + clippedMaxX) * 0.5,
                    (clippedMinY + clippedMaxY) * 0.5,
                    boxWidth,
                    boxHeight,
                    clippedMinX,
                    clippedMinY,
                    clippedMaxX,
                    clippedMaxY,
                    projected
            ));
        }

        String toJson() {
            return "{"
                    + "\"source\":\"projected_oracle_aabb\","
                    + "\"class_id\":0,"
                    + "\"class_name\":\"player\","
                    + "\"visible\":true,"
                    + "\"x_center\":" + format(xCenter) + ","
                    + "\"y_center\":" + format(yCenter) + ","
                    + "\"width\":" + format(width) + ","
                    + "\"height\":" + format(height) + ","
                    + "\"bbox_xyxy\":[" + format(xMin) + "," + format(yMin) + ","
                    + format(xMax) + "," + format(yMax) + "],"
                    + "\"projected_corners\":" + projectedCorners
                    + "}";
        }
    }

    private static Optional<Entity> findEntityByName(MinecraftClient client, String name) {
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

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private static String format(double value) {
        return String.format(Locale.ROOT, "%.6f", value);
    }

    private static String escape(String text) {
        return text.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
