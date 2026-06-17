package dev.f3f3x0.autoaim;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;

import java.io.IOException;

final class DatasetCollectionService {
    private final FrameCaptureService captureService;
    private final SessionProvider sessionProvider;
    private final StatusSender statusSender;
    private final PlayerDatasetScenario scenario;

    DatasetCollectionService(FrameCaptureService captureService,
                             SessionProvider sessionProvider,
                             StatusSender statusSender) {
        this.captureService = captureService;
        this.sessionProvider = sessionProvider;
        this.statusSender = statusSender;
        String scenarioName = System.getProperty("autoaim.scenario", "");
        if (!scenarioName.isBlank()) {
            scenario = new PlayerDatasetScenario(
                    PlayerDatasetScenario.Config.fromSystemProperties(),
                    this::requestCapture,
                    statusSender::send
            );
        } else {
            scenario = null;
        }
    }

    boolean enabled() {
        return scenario != null;
    }

    void tick(MinecraftClient client, long tickCounter, boolean oracleAimEnabled) {
        if (scenario != null) {
            scenario.tick(client, tickCounter, oracleAimEnabled);
        }
    }

    private boolean requestCapture(MinecraftClient client, String reason) {
        DatasetSession session = sessionProvider.get(client);
        return captureService.requestCapture(reason, (image, state, captureReason) ->
                writeFrame(client, session, image, state, captureReason));
    }

    private void writeFrame(MinecraftClient client,
                            DatasetSession session,
                            NativeImage image,
                            StateSnapshot state,
                            String reason) throws IOException {
        session.writeFrame(image, state);
        statusSender.send(client, "autoaim saved " + state.frameId() + ".png");
        if (scenario != null && reason.startsWith("player_")) {
            scenario.onCaptureSaved(client, state.clientTick());
        }
    }

    @FunctionalInterface
    interface SessionProvider {
        DatasetSession get(MinecraftClient client);
    }

    @FunctionalInterface
    interface StatusSender {
        void send(MinecraftClient client, String message);
    }
}
