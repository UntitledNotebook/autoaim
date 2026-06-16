package dev.f3f3x0.autoaim;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.Framebuffer;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.util.InputUtil;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;

public final class AutoAimClient implements ClientModInitializer {
    private static final KeyBinding.Category AUTOAIM_CATEGORY =
            KeyBinding.Category.create(Identifier.of("autoaim", "dataset"));
    private static final int BURST_EVERY_TICKS = 5;

    private KeyBinding captureKey;
    private KeyBinding burstKey;
    private KeyBinding oracleAimKey;
    private DatasetSession session;
    private SparkyrageDatasetScenario sparkyrageScenario;
    private final OracleAimService oracleAim = new OracleAimService();
    private boolean burstEnabled;
    private boolean oracleAimEnabled;
    private long tickCounter;
    private boolean autoCapturePending;
    private boolean exitAfterAutocapture;
    private String scenarioName;
    private String pendingCaptureReason;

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
        oracleAimKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.autoaim.toggle_oracle_aim",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_O,
                AUTOAIM_CATEGORY
        ));

        autoCapturePending = Boolean.getBoolean("autoaim.autocapture");
        exitAfterAutocapture = Boolean.getBoolean("autoaim.exitAfterAutocapture");
        scenarioName = System.getProperty("autoaim.scenario", "");
        if (scenarioName.startsWith("sparkyrage")) {
            sparkyrageScenario = new SparkyrageDatasetScenario(
                    SparkyrageDatasetScenario.Config.fromSystemProperties(),
                    this::requestCapture,
                    this::sendStatus
            );
        }

        ClientTickEvents.END_CLIENT_TICK.register(this::onClientTick);
        WorldRenderEvents.END_MAIN.register(this::onWorldRenderEndMain);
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
        while (oracleAimKey.wasPressed()) {
            oracleAimEnabled = !oracleAimEnabled;
            oracleAim.reset();
            sendStatus(client, "autoaim oracle aim " + (oracleAimEnabled ? "enabled" : "disabled"));
        }

        if (sparkyrageScenario != null) {
            sparkyrageScenario.tick(client, tickCounter, oracleAimEnabled);
            runOracleAimTick(client);
            return;
        }

        runOracleAimTick(client);

        if (autoCapturePending && tickCounter > 80) {
            autoCapturePending = false;
            requestCapture(client, "auto_startup");
        }
        if (burstEnabled && tickCounter % BURST_EVERY_TICKS == 0) {
            requestCapture(client, "burst");
        }
    }

    private void runOracleAimTick(MinecraftClient client) {
        if (!oracleAimEnabled || client.player == null || client.world == null) {
            return;
        }
        ensureSession(client);
        oracleAim.tick(client, session, tickCounter, SparkyrageDatasetScenario.targetName());
    }

    private void requestCapture(MinecraftClient client, String reason) {
        ensureSession(client);
        if (session == null || session.captureInFlight().get() || pendingCaptureReason != null) {
            return;
        }

        pendingCaptureReason = reason;
    }

    private void onWorldRenderEndMain(WorldRenderContext context) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || pendingCaptureReason == null) {
            return;
        }

        ensureSession(client);
        if (session == null || session.captureInFlight().get()) {
            return;
        }

        String reason = pendingCaptureReason;
        pendingCaptureReason = null;

        captureFromRenderFrame(client, context, reason);
    }

    private void captureFromRenderFrame(MinecraftClient client, WorldRenderContext context, String reason) {
        Framebuffer framebuffer = client.getFramebuffer();
        if (framebuffer == null) {
            return;
        }

        StateSnapshot state = StateSnapshot.from(client, context, tickCounter, reason);
        session.captureInFlight().set(true);
        ScreenshotRecorder.takeScreenshot(framebuffer, image -> writeFrame(client, image, state, reason));
    }

    private void writeFrame(MinecraftClient client, NativeImage image, StateSnapshot state, String reason) {
        try (image) {
            session.writeFrame(image, state);
            sendStatus(client, "autoaim saved " + state.frameId() + ".png");
            if (exitAfterAutocapture && "auto_startup".equals(reason)) {
                client.scheduleStop();
            }
            if (sparkyrageScenario != null && reason.startsWith("sparkyrage_")) {
                sparkyrageScenario.onCaptureSaved(client, tickCounter);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            session.captureInFlight().set(false);
        }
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
        sendStatus(client, "autoaim session " + session.sessionId());
    }

    private void sendStatus(MinecraftClient client, String message) {
        if (client.player != null) {
            client.player.sendMessage(Text.literal(message), false);
        } else {
            System.out.println("[AutoAim] " + message);
        }
    }
}
