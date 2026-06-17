package dev.f3f3x0.autoaim;

import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.Framebuffer;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.util.ScreenshotRecorder;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.concurrent.atomic.AtomicBoolean;

final class FrameCaptureService {
    private final GameStateSampler sampler = new GameStateSampler();
    private final AtomicBoolean captureInFlight = new AtomicBoolean(false);
    private CaptureRequest pendingRequest;

    synchronized boolean requestCapture(String reason, CapturedFrameConsumer consumer) {
        if (pendingRequest != null || captureInFlight.get()) {
            return false;
        }
        pendingRequest = new CaptureRequest(reason, consumer);
        return true;
    }

    void onWorldRender(MinecraftClient client, WorldRenderContext context, long clientTick) {
        CaptureRequest request;
        synchronized (this) {
            if (pendingRequest == null || captureInFlight.get()) {
                return;
            }
            request = pendingRequest;
            pendingRequest = null;
            captureInFlight.set(true);
        }

        Framebuffer framebuffer = client.getFramebuffer();
        if (framebuffer == null) {
            captureInFlight.set(false);
            return;
        }

        StateSnapshot state = sampler.sample(client, context, clientTick, request.reason());
        ScreenshotRecorder.takeScreenshot(framebuffer, image -> {
            try {
                request.consumer().accept(image, state, request.reason());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            } finally {
                image.close();
                captureInFlight.set(false);
            }
        });
    }

    @FunctionalInterface
    interface CapturedFrameConsumer {
        void accept(NativeImage image, StateSnapshot state, String reason) throws IOException;
    }

    private record CaptureRequest(String reason, CapturedFrameConsumer consumer) {}
}
