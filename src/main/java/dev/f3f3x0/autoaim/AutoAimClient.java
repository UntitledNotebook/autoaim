package dev.f3f3x0.autoaim;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Path;

public final class AutoAimClient implements ClientModInitializer {
    private static final KeyBinding.Category AUTOAIM_CATEGORY =
            KeyBinding.Category.create(Identifier.of("autoaim", "controls"));

    private final FrameCaptureService frameCapture = new FrameCaptureService();
    private final ShotAccuracyTracker shotAccuracy = new ShotAccuracyTracker();
    private final OracleAimService oracleAim = new OracleAimService(shotAccuracy);
    private final CvAimService cvAim = new CvAimService(frameCapture, shotAccuracy);

    private KeyBinding oracleAimKey;
    private KeyBinding cvAimKey;
    private DatasetCollectionService datasetCollection;
    private DatasetSession session;
    private boolean oracleAimEnabled;
    private boolean cvAimEnabled;
    private long tickCounter;

    @Override
    public void onInitializeClient() {
        oracleAimKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.autoaim.toggle_oracle_aim",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_O,
                AUTOAIM_CATEGORY
        ));
        cvAimKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.autoaim.toggle_cv_aim",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_C,
                AUTOAIM_CATEGORY
        ));

        datasetCollection = new DatasetCollectionService(frameCapture, this::ensureSession, this::sendStatus);

        ClientTickEvents.END_CLIENT_TICK.register(this::onClientTick);
        WorldRenderEvents.END_MAIN.register(this::onWorldRenderEndMain);
    }

    private void onClientTick(MinecraftClient client) {
        tickCounter++;
        handleKeybinds(client);

        if (datasetCollection.enabled()) {
            datasetCollection.tick(client, tickCounter, oracleAimEnabled);
        }
        if (oracleAimEnabled) {
            oracleAim.tick(client, ensureSession(client), tickCounter, PlayerDatasetScenario.targetName());
        }
        if (cvAimEnabled) {
            boolean stillEnabled = cvAim.tick(client, ensureSession(client), tickCounter, this::sendStatus);
            if (!stillEnabled) {
                cvAimEnabled = false;
            }
        }
        if (session != null) {
            shotAccuracy.tick(client, session, tickCounter, PlayerDatasetScenario.targetName());
        }
    }

    private void handleKeybinds(MinecraftClient client) {
        while (oracleAimKey.wasPressed()) {
            oracleAimEnabled = !oracleAimEnabled;
            oracleAim.reset();
            if (oracleAimEnabled && cvAimEnabled) {
                cvAimEnabled = false;
                cvAim.disable();
                sendStatus(client, "autoaim cv aim disabled");
            }
            sendStatus(client, "autoaim oracle aim " + (oracleAimEnabled ? "enabled" : "disabled"));
        }
        while (cvAimKey.wasPressed()) {
            if (cvAimEnabled) {
                cvAimEnabled = false;
                cvAim.disable();
                sendStatus(client, "autoaim cv aim disabled");
                continue;
            }

            if (oracleAimEnabled) {
                oracleAimEnabled = false;
                oracleAim.reset();
                sendStatus(client, "autoaim oracle aim disabled");
            }
            cvAimEnabled = cvAim.enable(client, this::sendStatus);
        }
    }

    private void onWorldRenderEndMain(WorldRenderContext context) {
        frameCapture.onWorldRender(MinecraftClient.getInstance(), context, tickCounter);
    }

    private DatasetSession ensureSession(MinecraftClient client) {
        if (session != null) {
            return session;
        }
        Path root = client.runDirectory.toPath()
                .resolve("../../data/sessions")
                .normalize()
                .toAbsolutePath();
        session = DatasetSession.create(root);
        sendStatus(client, "autoaim session " + session.sessionId());
        return session;
    }

    private void sendStatus(MinecraftClient client, String message) {
        if (client.player != null) {
            client.player.sendMessage(Text.literal(message), false);
        } else {
            System.out.println("[AutoAim] " + message);
        }
    }
}
