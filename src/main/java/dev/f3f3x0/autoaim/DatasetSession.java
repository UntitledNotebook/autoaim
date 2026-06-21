package dev.f3f3x0.autoaim;

import net.minecraft.client.texture.NativeImage;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

record DatasetSession(
        String sessionId,
        Path directory,
        Path framesDirectory,
        Path metadataFile,
        Path oracleAimFile,
        Path cvAimFile,
        Path shotsFile
) {
    private static final DateTimeFormatter SESSION_FORMAT =
            DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss").withZone(ZoneOffset.UTC);

    static DatasetSession create(Path root) {
        String sessionId = SESSION_FORMAT.format(Instant.now()) + "_" + UUID.randomUUID().toString().substring(0, 8);
        Path directory = root.resolve(sessionId);
        Path framesDirectory = directory.resolve("frames");
        Path metadataFile = directory.resolve("frames.jsonl");
        Path oracleAimFile = directory.resolve("oracle_aim.jsonl");
        Path cvAimFile = directory.resolve("cv_aim.jsonl");
        Path shotsFile = directory.resolve("shots.jsonl");
        try {
            Files.createDirectories(framesDirectory);
            Files.writeString(metadataFile, "", StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
            Files.writeString(oracleAimFile, "", StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
            Files.writeString(cvAimFile, "", StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
            Files.writeString(shotsFile, "", StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return new DatasetSession(sessionId, directory, framesDirectory, metadataFile, oracleAimFile, cvAimFile, shotsFile);
    }

    void writeFrame(NativeImage image, StateSnapshot state) throws IOException {
        Path framePath = framesDirectory.resolve(state.frameId() + ".png");
        image.writeTo(framePath);
        String relativePath = directory.relativize(framePath).toString().replace('\\', '/');
        Files.writeString(metadataFile, state.toJson(relativePath, image.getWidth(), image.getHeight()) + "\n",
                StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    void writeOracleAim(String json) throws IOException {
        Files.writeString(oracleAimFile, json + "\n",
                StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    void writeCvAim(String json) throws IOException {
        Files.writeString(cvAimFile, json + "\n",
                StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    void writeShot(String json) throws IOException {
        Files.writeString(shotsFile, json + "\n",
                StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }
}
