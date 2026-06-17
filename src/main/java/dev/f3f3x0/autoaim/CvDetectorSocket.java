package dev.f3f3x0.autoaim;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

final class CvDetectorSocket implements Closeable {
    private static final int CONNECT_TIMEOUT_MS = 300;
    private static final int READ_TIMEOUT_MS = 10_000;

    private final CvAimConfig config;
    private Socket socket;
    private DataInputStream input;
    private DataOutputStream output;

    CvDetectorSocket(CvAimConfig config) {
        this.config = config;
    }

    synchronized void connect() throws IOException {
        if (socket != null && socket.isConnected() && !socket.isClosed()) {
            return;
        }
        close();
        Socket next = new Socket();
        next.connect(new InetSocketAddress(config.host(), config.port()), CONNECT_TIMEOUT_MS);
        next.setSoTimeout(READ_TIMEOUT_MS);
        socket = next;
        input = new DataInputStream(new BufferedInputStream(next.getInputStream()));
        output = new DataOutputStream(new BufferedOutputStream(next.getOutputStream()));
    }

    synchronized CvDetectionResult sendAndReceive(CvFrameContext context, byte[] rgbBytes) throws IOException {
        connect();
        byte[] header = context.headerJson().getBytes(StandardCharsets.UTF_8);
        output.writeInt(header.length);
        output.writeInt(rgbBytes.length);
        output.write(header);
        output.write(rgbBytes);
        output.flush();

        int responseLength = input.readInt();
        if (responseLength <= 0 || responseLength > 16 * 1024 * 1024) {
            throw new IOException("invalid detector response length: " + responseLength);
        }
        byte[] response = input.readNBytes(responseLength);
        if (response.length != responseLength) {
            throw new IOException("truncated detector response");
        }
        return CvDetectionResult.parse(new String(response, StandardCharsets.UTF_8));
    }

    @Override
    public synchronized void close() throws IOException {
        IOException failure = null;
        if (input != null) {
            try {
                input.close();
            } catch (IOException e) {
                failure = e;
            }
        }
        if (output != null) {
            try {
                output.close();
            } catch (IOException e) {
                if (failure == null) {
                    failure = e;
                }
            }
        }
        if (socket != null) {
            try {
                socket.close();
            } catch (IOException e) {
                if (failure == null) {
                    failure = e;
                }
            }
        }
        input = null;
        output = null;
        socket = null;
        if (failure != null) {
            throw failure;
        }
    }
}
