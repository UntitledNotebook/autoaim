package dev.f3f3x0.autoaim;

record CvFrameContext(
        StateSnapshot state,
        int width,
        int height
) {
    String headerJson() {
        return "{"
                + "\"schema_version\":\"autoaim_cv_frame_v0\","
                + "\"frame_id\":\"" + AutoAimJson.escape(state.frameId()) + "\","
                + "\"client_tick\":" + state.clientTick() + ","
                + "\"world_tick\":" + state.worldTick() + ","
                + "\"capture_nano_time\":" + state.nanoTime() + ","
                + "\"width\":" + width + ","
                + "\"height\":" + height + ","
                + "\"pixel_format\":\"rgb24\","
                + "\"camera\":" + state.camera().map(CameraSnapshot::toJson).orElse("null") + ","
                + "\"projection\":" + state.projection().map(ProjectionSnapshot::toJson).orElse("null") + ","
                + "\"player\":" + state.player().map(EntitySnapshot::toJson).orElse("null")
                + "}";
    }
}
